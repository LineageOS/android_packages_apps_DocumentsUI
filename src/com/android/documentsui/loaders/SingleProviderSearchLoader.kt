/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.documentsui.loaders

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.Trace
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.text.TextUtils
import android.util.Log
import com.android.documentsui.ContentLock
import com.android.documentsui.DirectoryResult
import com.android.documentsui.LockingContentObserver
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.FilteringCursorWrapper
import com.android.documentsui.base.Lookup
import com.android.documentsui.base.RootInfo
import com.android.documentsui.base.UserId
import com.android.documentsui.prefs.LocalPreferences
import com.android.documentsui.queries.SearchableLocation
import com.android.documentsui.roots.RootCursorWrapper
import com.android.documentsui.sorting.SortModel
import com.android.documentsui.util.FlagUtils.Companion.isInMemorySortingEnabled
import com.android.documentsui.util.FlagUtils.Companion.isObserveUriEnabled
import com.android.documentsui.util.FlagUtils.Companion.isSyncStateEnabled
import com.android.documentsui.util.FlagUtils.Companion.isUseLocalSearchProviderEnabled

/**
 * SingleProviderSearchLoader is a standalone synchronous loader designed for single-root searches.
 *
 * This class is introduced because the legacy SearchLoader improperly handles content observers by
 * recreating tasks and clearing results upon every notification. This "task blowing away" behavior
 * is incompatible with modern asynchronous providers that rely on stable sequence numbers and
 * incremental re-queries.
 *
 * This loader mimics the robust design of FolderLoader. It performs queries directly in
 * loadInBackground (on a background thread managed by AsyncTaskLoader) and manages its own internal
 * LockingContentObserver. When a content change is detected, it triggers forceLoad() which causes
 * the loader to perform a full synchronous re-query. This allows BaseFileLoader to correctly apply
 * captured sequence numbers for the subsequent request.
 *
 * Unlike the general SearchLoader, this class does not use parallel execution or synchronization
 * latches, making it significantly more efficient and easier to maintain for single-provider cases.
 */
class SingleProviderSearchLoader
@JvmOverloads
constructor(
    context: Context,
    private val location: SearchableLocation,
    private val semanticSearchRootInfo: RootInfo?,
    private val query: String?,
    private val options: QueryOptions,
    private val sortModel: SortModel,
    mimeTypeLookup: Lookup<String, String>,
    contentLock: ContentLock,
    observerManagerFactory:
        (Context, UserId, LockingContentObserver) -> ObserverRegistrationManager =
        ::ObserverRegistrationManager,
) : BaseFileLoader(context, mimeTypeLookup) {

    private val root: RootInfo = location.rootInfo

    /**
     * An internal observer that monitors the result cursor for changes. When a provider updates its
     * results (e.g., after an async search completes), this observer triggers a re-load.
     */
    private val observer = LockingContentObserver(contentLock, ::onContentChanged)

    // Manages registering and unregistering [observer] on notification URIs (when available)
    // or falling back to Cursors. All calls to this manager are guarded behind
    // [FLAG_OBSERVE_URI] to preserve original Cursor observation behavior when the flag is
    // disabled.
    val observerRegistrationManager = observerManagerFactory(context, root.userId, observer)

    /** Remembers the current cursor so we can properly unregister the observer during reset. */
    private var currentCursor: Cursor? = null

    /** Determines if the current request is for "Recents" rather than a specific text search. */
    private val isRecentQuery: Boolean
        get() = TextUtils.isEmpty(query) && options.otherQueryArgs.isEmpty

    /** Determines if semantic search fallback logic should be active for this root. */
    private val isSemanticSearchEnabled: Boolean
        get() =
            !isRecentQuery &&
                isUseLocalSearchProviderEnabled() &&
                semanticSearchRootInfo?.supportsSearch() == true &&
                (root.isLocalProvider() || root.isRecents()) &&
                LocalPreferences.isSummaryEnabled(context)

    override fun loadInBackground(): DirectoryResult? {
        try {
            Trace.beginSection("documentsui.loaders.SingleProviderSearchLoader#loadInBackground")

            // Pause notifications while we are performing the query to avoid redundant cycles.
            observer.setPaused(true)

            val queryArgs = createQueryArgs()

            // Execute queries sequentially, returning the first successful cursor.
            val finalCursor =
                getQueryUris()
                    .asSequence()
                    .takeWhile { !isLoadInBackgroundCanceled }
                    .firstNotNullOfOrNull { uri ->
                        runCatching { queryLocation(root, uri, queryArgs) }
                            .onFailure { debugLog("Query failed for $uri", it as? Exception) }
                            .getOrNull()
                    } ?: emptyCursor()

            if (isObserveUriEnabled()) {
                observerRegistrationManager.onInFlight(finalCursor)
            } else {
                currentCursor = finalCursor.apply { registerContentObserver(observer) }
            }

            val rejectBeforeTimestamp = options.getRejectBeforeTimestamp()
            val rejectAfterTimestamp = options.getRejectAfterTimestamp()

            val filteredCursor = FilteringCursorWrapper(finalCursor)
            filteredCursor.filterHiddenFiles(options.showHidden)
            val defaultMimes =
                if (TextUtils.isEmpty(query)) arrayOf(Document.MIME_TYPE_DIR) else null
            filteredCursor.filterMimes(computeAcceptableMimeTypes(options), defaultMimes)
            if (rejectBeforeTimestamp > 0L || rejectAfterTimestamp > 0L) {
                filteredCursor.filterLastModified(rejectBeforeTimestamp, rejectAfterTimestamp)
            }

            val honoredArgs = finalCursor.extras.getStringArray(ContentResolver.EXTRA_HONORED_ARGS)
            val isSorted =
                honoredArgs?.let {
                    it.contains(ContentResolver.QUERY_ARG_SORT_COLUMNS) &&
                        it.contains(ContentResolver.QUERY_ARG_SORT_DIRECTION)
                } ?: false

            val sortedCursor =
                if (isInMemorySortingEnabled()) {
                    // Attempt to use in-memory sorting when available.
                    sortModel.sortCursor(filteredCursor, mimeTypeLookup, true)
                } else if (isSorted) {
                    Log.d(TAG, "Skipping sort of pre-sorted search cursor.")
                    filteredCursor
                } else {
                    sortModel.sortCursor(filteredCursor, mimeTypeLookup)
                }

            return DirectoryResult().apply {
                this.queryOptions = options
                this.doc = DocumentInfo()
                this.query = this@SingleProviderSearchLoader.query
                this.cursor = sortedCursor
                if (isSyncStateEnabled()) {
                    this.hasLimitedFunctionalityWhenOffline =
                        root.hasLimitedFunctionalityWhenOffline()
                }
            }
        } finally {
            Trace.endSection()
        }
    }

    override fun deliverResult(result: DirectoryResult?) {
        super.deliverResult(result)
        debugLog("deliverResult: unpausing content change notifications")
        if (isObserveUriEnabled()) {
            observerRegistrationManager.onDelivered()
        }
        // Resume notifications once the result has been delivered to the UI.
        observer.setPaused(false)
    }

    override fun onCanceled(result: DirectoryResult?) {
        if (isObserveUriEnabled()) {
            observerRegistrationManager.onCanceled()
        }
        super.onCanceled(result)
    }

    override fun onStartLoading() {
        debugLog("onStartLoading: unpausing content change notifications")
        observer.setPaused(false)
        super.onStartLoading()
    }

    override fun onStopLoading() {
        // Pause notifications when the loader is stopped to avoid unnecessary work.
        observer.setPaused(true)
        super.onStopLoading()
    }

    override fun onReset() {
        // Ensure the observer is paused and cleaned up when the loader is fully reset.
        observer.setPaused(true)
        if (isObserveUriEnabled()) {
            observerRegistrationManager.stopObservingAll()
        } else {
            try {
                currentCursor?.unregisterContentObserver(observer)
            } catch (_: IllegalStateException) {
                // Ignore if observer was not registered directly on cursor (e.g. flag reset after
                // test).
                Log.d(TAG, "Observer was not registered directly on cursor during reset")
            }
            currentCursor = null
        }
        super.onReset()
    }

    override fun createRootCursorWrapper(
        rootInfo: RootInfo,
        locationUri: Uri,
        cursor: Cursor,
    ): RootCursorWrapper =
        RootCursorWrapper(
            rootInfo.userId,
            if (isSemanticSearchEnabled) rootInfo.authority else locationUri.authority,
            rootInfo.rootId,
            rootInfo.hasLimitedFunctionalityWhenOffline(),
            cursor,
            options.maxResults,
        )

    /** Returns an ordered list of URIs to attempt to query, supporting semantic fallback. */
    private fun getQueryUris(): List<Uri> = buildList {
        if (isSemanticSearchEnabled) {
            rootToSearchUri(semanticSearchRootInfo?.uri, query)?.let(::add)
        }

        if (isRecentQuery) {
            add(DocumentsContract.buildRecentDocumentsUri(root.authority, root.rootId))
        } else {
            add(buildSearchDocumentsUri())
        }
    }

    /** Constructs the standard search Documents URI for the current location and query. */
    private fun buildSearchDocumentsUri(): Uri {
        val subtreeUri = location.documentInfoForSubtree?.derivedUri
        return if (location.supportsSubtreeSearch && subtreeUri != null) {
            DocumentsContract.buildSearchDocumentsUri(subtreeUri, query)
        } else {
            DocumentsContract.buildSearchDocumentsUri(root.authority, root.rootId, query)
        }
    }

    /** Helper to convert a root URI into a search URI, validating root status first. */
    private fun rootToSearchUri(rootUri: Uri?, query: String?): Uri? {
        if (rootUri == null || !DocumentsContract.isRootUri(context, rootUri)) return null
        return DocumentsContract.buildSearchDocumentsUri(
            rootUri.authority,
            DocumentsContract.getRootId(rootUri),
            query,
        )
    }

    /** Creates the Bundle of query arguments for the search request. */
    private fun createQueryArgs(): Bundle =
        Bundle().apply {
            sortModel.addQuerySortArgs(this)

            val rejectBeforeTimestamp = options.getRejectBeforeTimestamp()
            if (rejectBeforeTimestamp > 0L) {
                putLong(DocumentsContract.QUERY_ARG_LAST_MODIFIED_AFTER, rejectBeforeTimestamp)
            }

            if (!TextUtils.isEmpty(query)) {
                putString(DocumentsContract.QUERY_ARG_DISPLAY_NAME, query)
            }

            if (root.supportsSearchResultLimit() && options.maxResultsPerRoot > ALL_RESULTS) {
                putInt(ContentResolver.QUERY_ARG_LIMIT, options.maxResultsPerRoot)
            }

            if (isSemanticSearchEnabled) {
                val documentId =
                    location.documentInfoForSubtree?.documentId?.takeIf {
                        location.supportsSubtreeSearch
                    } ?: root.documentId
                putParcelable(
                    EXTRA_URI,
                    DocumentsContract.buildDocumentUri(root.authority, documentId),
                )
            }

            putAll(options.otherQueryArgs)
            // Explicitly apply asynchronous query arguments to enable sequence number support.
            applyAsyncQueryArgs(root.authority, this)
        }
}
