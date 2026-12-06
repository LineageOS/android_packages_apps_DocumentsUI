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
import android.database.CursorWrapper
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.Trace
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import com.android.documentsui.ContentLock
import com.android.documentsui.DirectoryResult
import com.android.documentsui.LockingContentObserver
import com.android.documentsui.MultiRootDocumentsLoader
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.FilteringCursorWrapper
import com.android.documentsui.base.Lookup
import com.android.documentsui.base.RootInfo
import com.android.documentsui.base.SharedMinimal
import com.android.documentsui.base.UserId
import com.android.documentsui.prefs.LocalPreferences
import com.android.documentsui.queries.SearchableLocation
import com.android.documentsui.roots.RootCursorWrapper
import com.android.documentsui.sorting.SortModel
import com.android.documentsui.util.FlagUtils.Companion.isInMemorySortingEnabled
import com.android.documentsui.util.FlagUtils.Companion.isObserveUriEnabled
import com.android.documentsui.util.FlagUtils.Companion.isSyncStateEnabled
import com.android.documentsui.util.FlagUtils.Companion.isUseLocalSearchProviderEnabled
import java.util.Collections
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicReferenceArray
import java.util.function.Supplier
import kotlin.time.measureTime

/**
 * ContinuousSearchLoader is an evolution of the SearchLoader that handles cursor content change
 * notifications internally.
 */
class ContinuousSearchLoader
@JvmOverloads
constructor(
    context: Context,
    searchableLocations: Collection<SearchableLocation>,
    private val semanticSearchRootInfo: RootInfo?,
    mimeTypeLookup: Lookup<String, String>,
    private val lock: ContentLock,
    private val query: String?,
    private val options: QueryOptions,
    private val sortModel: SortModel,
    private val observerManagerFactory:
        (Context, UserId, LockingContentObserver) -> ObserverRegistrationManager =
        ::ObserverRegistrationManager,
) : BaseFileLoader(context, mimeTypeLookup) {

    companion object {
        /**
         * The extra arg of URI to pass the context where the search is performed at.
         * DocumentsProvider may use this information to apply the appropriate scope to the search.
         */
        const val EXTRA_URI = "uri"
    }

    private val handler = Handler(Looper.getMainLooper())

    /**
     * Enumerates possible states of the search task. PENDING for a task that either has not yet
     * been run, or needs to be re-run, RUNNING for a task currently being executed, and COMPLETED
     * for a task that is done and has results ready.
     */
    private enum class SearchTaskState {
        PENDING,
        RUNNING,
        COMPLETED,
    }

    private val executorService =
        Executors.newFixedThreadPool(MultiRootDocumentsLoader.MAX_OUTSTANDING_TASK)

    /**
     * Helper class that runs query on a single root for the given parameters, until the first
     * queried URI is successful.
     */
    inner class SearchTask(
        private val context: Context,
        internal val rootInfo: RootInfo,
        internal val searchUris: List<Uri>,
        private val queryArgs: Bundle,
    ) : Supplier<Cursor?> {
        private val cursor = AtomicReference<Cursor?>()
        private var observedCursor: Cursor? = null
        private val supersededCursors = Collections.synchronizedList(mutableListOf<Cursor>())
        internal val taskId: String
            get() = searchUris.joinToString()

        private var state = AtomicReference(SearchTaskState.PENDING)
        private val taskFuture = AtomicReference<CompletableFuture<Cursor?>?>(null)
        /**
         * A dedicated cancellation signal mapped strictly to this specific query task. It allows
         * reset() to independently kill active background tasks at the native Binder level when the
         * LoaderManager terminates the loader or when tasks are specifically reset, preventing
         * overlapping tasks from continuing to act on orphaned cursors.
         */
        internal var cancelSignal = CancellationSignal()

        private val observer: LockingContentObserver =
            LockingContentObserver(handler, lock) {
                    if (!isObserveUriEnabled()) {
                        // Once a content change notification has been received, stop observing the
                        // cursor registered as being observed. It soon is going to be replaced with
                        // a new cursor, created due to this task being re-run. To ensure that the
                        // task is re-run, reset its state to PENDING, which clobbers whatever state
                        // the task had.
                        stopObserving()
                    }
                    taskFuture.getAndSet(null)?.cancel(true)
                    state.set(SearchTaskState.PENDING)
                    debugLog("$taskId: observer triggered, calling onContentChanged()")
                    handler.post { onContentChanged() }
                }
                .apply { setTag(taskId) }

        // Manages registering and unregistering [observer] on notification URIs (when available)
        // or falling back to Cursors. All calls to this manager are guarded behind
        // [FLAG_OBSERVE_URI] to preserve original Cursor observation behavior when the flag is
        // disabled.
        val observerRegistrationManager = observerManagerFactory(context, rootInfo.userId, observer)

        private fun tryQuery(searchUri: Uri): Cursor? {
            var result: Cursor? = null

            val queryDuration = measureTime {
                try {
                    result = queryLocation(rootInfo, searchUri, queryArgs, cancelSignal)
                } catch (e: Exception) {
                    debugLog("failed to get cursor for ${searchUri.authority}", e)
                }
            }
            debugLog("$taskId: query on ${searchUri.authority} took $queryDuration")

            return result
        }

        private fun applyFilter(result: Cursor, searchUri: Uri): Cursor? {
            var filteredResult: Cursor? = null
            try {
                // Pause observer because we have a result that we're processing. We'll unpause at
                // the end of the processing.
                setObserverPaused(true)
                if (isObserveUriEnabled()) {
                    observerRegistrationManager.onInFlight(result)
                } else {
                    startObserving(result)
                }

                val filterDuration = measureTime {
                    val filtered = FilteringCursorWrapper(result)
                    filtered.filterHiddenFiles(options.showHidden)
                    filtered.filterMimes(
                        computeAcceptableMimeTypes(options),
                        if (query.isNullOrEmpty()) arrayOf(Document.MIME_TYPE_DIR) else null,
                    )
                    val rejectBeforeTimestamp = options.getRejectBeforeTimestamp()
                    if (rejectBeforeTimestamp > 0L) {
                        filtered.filterLastModified(rejectBeforeTimestamp)
                    }
                    filteredResult = filtered
                }
                debugLog("filtering on ${searchUri.authority} took $filterDuration")
            } catch (e: Exception) {
                debugLog("failed to filter cursor for ${searchUri.authority}", e)
                // DO NOT close() here! We must keep the cursor open so it receive the
                // notifyChange().
                // We add it to supersededCursors so it is cleanly closed during the next successful
                // deliverResult.
                // We return `null` here because the result couldn't be processed. If the provider
                // doesn't any update the content for this provider will be missing.
                supersededCursors.add(result)
                return null
            }
            return filteredResult
        }

        override fun get(): Cursor? {
            // Only run PENDING tasks. For those, change the state to RUNNING.
            if (state.compareAndSet(SearchTaskState.PENDING, SearchTaskState.RUNNING)) {
                try {
                    Trace.beginSection("documentsui.searchv2.ContinuousSearchLoader.SearchTask#run")
                    val previousCursor = cursor.getAndSet(null)
                    if (previousCursor != null) {
                        supersededCursors.add(previousCursor)
                    }

                    for (searchUri in searchUris) {
                        val rawResult = tryQuery(searchUri)
                        if (isLoadInBackgroundCanceled) {
                            rawResult?.close()
                            break
                        }
                        if (rawResult == null) continue

                        val result = applyFilter(rawResult, searchUri)
                        if (isLoadInBackgroundCanceled) {
                            // Here it's ok to close because it's at a cancellation stage.
                            result?.close()
                            break
                        }
                        if (result != null) {
                            cursor.set(result)
                            break
                        }
                    }
                    // Only mark COMPLETED if it was RUNNING. Content changes may flip task state
                    // from RUNNING TO PENDING.
                    if (state.compareAndSet(SearchTaskState.RUNNING, SearchTaskState.COMPLETED)) {
                        maybeRefreshContent(taskId)
                    }
                } finally {
                    Trace.endSection()
                }
            }
            return cursor.get()
        }

        /**
         * Gets the future for this task. If the task is already completed or running, it returns
         * the existing future. Otherwise, it starts a new asynchronous execution.
         */
        fun getTaskFuture(executor: ExecutorService): CompletableFuture<Cursor?> {
            val currentFuture = taskFuture.get()
            if (currentFuture != null && !currentFuture.isCompletedExceptionally) {
                return currentFuture
            }

            val newFuture = CompletableFuture.supplyAsync(this, executor)
            if (taskFuture.compareAndSet(currentFuture, newFuture)) {
                return newFuture
            }
            return taskFuture.get() ?: newFuture
        }

        /** Returns if the future is done, either successfully or exceptionally */
        fun isCompleted() = taskFuture.get()?.isDone == true

        fun hasFailed() = taskFuture.get()?.isCompletedExceptionally == true

        fun getCursor() = cursor.get()

        /** Resets the task state and returns the current cursors, removing them from the task. */
        fun reset(): List<Cursor> {
            taskFuture.getAndSet(null)?.cancel(true)
            cancelSignal.cancel()
            cancelSignal = CancellationSignal()
            state.set(SearchTaskState.PENDING)
            if (isObserveUriEnabled()) {
                observerRegistrationManager.stopObservingAll()
            } else {
                try {
                    stopObserving()
                } catch (_: IllegalStateException) {
                    // Ignore if observer was not registered directly on cursor (e.g. flag reset
                    // after test).
                    Log.d(TAG, "Observer was not registered directly on cursor during reset")
                }
            }
            val toClose = mutableListOf<Cursor>()
            cursor.getAndSet(null)?.let { toClose.add(it) }
            synchronized(supersededCursors) {
                toClose.addAll(supersededCursors)
                supersededCursors.clear()
            }
            return toClose
        }

        /**
         * Closes cursors from prior query passes that were superseded when a new pass started. Make
         * sure observers are unregistered on these cursors before closing.
         */
        fun closeSupersededCursors() {
            synchronized(supersededCursors) {
                for (cursor in supersededCursors) {
                    if (isObserveUriEnabled() && observerRegistrationManager.isObserving(cursor)) {
                        Log.e(
                            TAG,
                            "Attempting to close superseded cursor while observers are still registered.",
                        )
                    }
                    cursor.close()
                }
                supersededCursors.clear()
            }
        }

        private fun startObserving(cursor: Cursor?) {
            observedCursor?.unregisterContentObserver(observer)
            observedCursor = cursor
            observedCursor?.registerContentObserver(observer)
        }

        internal fun stopObserving() {
            observedCursor?.unregisterContentObserver(observer)
            observedCursor = null
        }

        fun setObserverPaused(paused: Boolean) {
            if (paused) {
                observer.setPaused(true)
            } else if (state.get() == SearchTaskState.COMPLETED) {
                observer.setPaused(false)
            } else {
                debugLog(
                    "$taskId: setObserverPaused($paused) ignored current: ${observer.getDbgState()}"
                )
            }
        }

        fun isPending() = state.get() == SearchTaskState.PENDING
    }

    override fun createRootCursorWrapper(
        rootInfo: RootInfo,
        locationUri: Uri,
        cursor: Cursor,
    ): RootCursorWrapper =
        RootCursorWrapper(
            rootInfo.userId,
            if (shouldUseSemanticSearch(rootInfo)) rootInfo.authority else locationUri.authority,
            rootInfo.rootId,
            rootInfo.hasLimitedFunctionalityWhenOffline(),
            cursor,
            options.maxResults * searchTaskList.length(),
        )

    private val searchTaskList = AtomicReferenceArray<SearchTask>(searchableLocations.size)

    init {
        val rejectBeforeTimestamp = options.getRejectBeforeTimestamp()
        for ((index, location) in searchableLocations.withIndex()) {
            // Create a task that will set the cursor, once query call completes.
            val searchUris = createContentProviderQuery(location)
            val queryArgs = createQueryArgs(location, rejectBeforeTimestamp)
            sortModel.addQuerySortArgs(queryArgs)
            debugLog("querying ${searchUris.map { it.authority }}")
            searchTaskList[index] = SearchTask(context, location.rootInfo, searchUris, queryArgs)
        }
    }

    private val firstSearchRunDone = AtomicBoolean(false)

    // Creates a directory result object corresponding to the current parameters of the loader.
    override fun loadInBackground(): DirectoryResult {
        try {
            Trace.beginSection("documentsui.searchv2.ContinuousSearchLoader#loadInBackground")
            return loadInBackgroundTraced()
        } finally {
            Trace.endSection()
        }
    }

    /**
     * Forces content refresh if the first pass has been done. This method is called by each search
     * tasks that completes. If the call is made after the first pass, it triggers onContentChanged
     * call, which results in re-run for loadInBackground. This re-run causes another pass over
     * incomplete futures, giving them a chance to contribute to total results.
     */
    private fun maybeRefreshContent(taskId: String) {
        if (firstSearchRunDone.get()) {
            debugLog("forcing refresh on cursor $taskId completed")
            handler.post { onContentChanged() }
        }
    }

    /** Creates a list of futures from all still pending tasks. */
    private fun createSearchTaskFutures(): Array<CompletableFuture<Cursor?>> {
        val futures = mutableListOf<CompletableFuture<Cursor?>>()
        for (i in 0 until searchTaskList.length()) {
            val task = searchTaskList[i] ?: continue
            if (task.isPending()) {
                futures.add(task.getTaskFuture(executorService))
            }
        }
        return futures.toTypedArray()
    }

    /** Overrides base to reset the first-load flag and unpause observer. */
    override fun onStartLoading() {
        debugLog("onStartLoading: unpausing content change notifications")
        firstSearchRunDone.set(false)
        for (i in 0 until searchTaskList.length()) {
            searchTaskList[i]?.setObserverPaused(false)
        }
        super.onStartLoading()
    }

    /** The loadInBackground code run within a trace. */
    private fun loadInBackgroundTraced(): DirectoryResult {
        if (searchTaskList.length() > 0) {
            val futures = createSearchTaskFutures()
            try {
                waitForTasks(futures)
            } catch (e: Exception) {
                when (e) {
                    is InterruptedException,
                    is ExecutionException,
                    is TimeoutException -> {
                        debugLog("interrupted or timed out during search pass: $e")
                    }
                    else -> throw RuntimeException(e)
                }
            } finally {
                firstSearchRunDone.set(true)
            }
        }

        // Collect cursors from done tasks.
        var allDone = true
        val cursorList = mutableListOf<Cursor>()
        var limitedOfflineFunctionality = false
        val failedSearchUris = mutableListOf<String>()
        for (i in 0 until searchTaskList.length()) {
            if (isLoadInBackgroundCanceled) {
                break
            }
            val task = searchTaskList[i] ?: continue
            // TODO(b:388336095): Record a metric for each done and not done task.
            if (!task.isCompleted()) {
                allDone = false
                if (task.hasFailed()) {
                    debugLog("failed searchTask: ${task.searchUris.joinToString(", ")}")
                    failedSearchUris.add(task.searchUris.joinToString { SharedMinimal.redact(it) })
                }
            } else {
                val cursor = task.getCursor()
                // TODO(b:388336095): Record a metric for null and not null cursor.
                cursor?.let { cursorList.add(it) }
                if (
                    isSyncStateEnabled() &&
                        task.rootInfo.hasLimitedFunctionalityWhenOffline() &&
                        (searchTaskList.length() == 1 || (cursor?.count ?: 0) > 0)
                ) {
                    // We set this condition when:
                    // - the only root in the result has limited functionality when offline (no
                    //   files need to be present)
                    // - or when there are multiple roots and there is at least one file present
                    //   from a root that has limited functionality when offline
                    limitedOfflineFunctionality = true
                }
            }
        }

        debugLog("search complete with ${cursorList.size} cursors collected")
        if (cursorList.isEmpty() && !isLoadInBackgroundCanceled) {
            Log.e(TAG, "Failed to get any cursors for ${failedSearchUris.joinToString("|")}")
        }

        debugLog("Merging cursors allDone: $allDone")

        // Assign the cursor, after adding filtering and sorting, to the results.
        val cursorExtras = Bundle().apply { putBoolean(DocumentsContract.EXTRA_LOADING, !allDone) }
        val mergedCursor = toSingleCursor(cursorList).apply { setExtras(cursorExtras) }
        val nonClosingCursor =
            object : CursorWrapper(mergedCursor) {
                override fun close() {
                    debugLog("ignoring close action; closing in onReset")
                }
            }
        val oneSortedSource =
            cursorList.size == 1 &&
                cursorList[0].extras.containsKey(ContentResolver.QUERY_ARG_SORT_COLUMNS)
        val result = DirectoryResult()
        // TODO(b:378590632): If root list has one root use it to construct result.doc
        result.doc = DocumentInfo()
        result.hasLimitedFunctionalityWhenOffline = limitedOfflineFunctionality
        result.queryOptions = options
        result.query = query
        result.cursor =
            if (isInMemorySortingEnabled()) {
                sortModel.sortCursor(nonClosingCursor, mimeTypeLookup, true)
            } else if (oneSortedSource) {
                nonClosingCursor
            } else {
                sortModel.sortCursor(nonClosingCursor, mimeTypeLookup)
            }

        // TODO(b:388336095): Record the total time it took to complete search.
        return result
    }

    private fun waitForTasks(futures: Array<CompletableFuture<Cursor?>>) {
        if (options.isQueryTimeUnlimited()) {
            debugLog("waiting for results with no time limit")
            CompletableFuture.allOf(*futures).get()
        } else {
            debugLog("waiting ${options.maxQueryTime!!.toMillis()}ms for results")
            CompletableFuture.allOf(*futures)
                .get(options.maxQueryTime.toMillis(), TimeUnit.MILLISECONDS)
        }
    }

    /**
     * Determines if the query is for recent or search.
     *
     * NOTE: recent document URI does not respect query-arg-mime-types restrictions. Thus, we only
     * create the recents URI if both the query and other args are empty.
     */
    private fun isRecentQuery(): Boolean = query.isNullOrEmpty() && options.otherQueryArgs.isEmpty

    private fun shouldUseSemanticSearch(rootInfo: RootInfo): Boolean {
        // If we are searching recents, or the local search (which is the only place where semantic
        // search should be run) is disabled, quickly answer in the negative.
        if (isRecentQuery() || !isUseLocalSearchProviderEnabled()) return false

        // Report no semantic search is to be used, if the root does not support it.
        if (semanticSearchRootInfo?.supportsSearch() != true) {
            return false
        }

        // Finally semantic search is only run in local or recent roots, if summary is also enabled.
        return (rootInfo.isLocalProvider || rootInfo.isRecents) &&
            LocalPreferences.isSummaryEnabled(context)
    }

    /** Gets semantic search URI if applicable, or null otherwise. */
    private fun maybeGetSemanticSearchUri(rootInfo: RootInfo): Uri? {
        if (!shouldUseSemanticSearch(rootInfo)) {
            return null
        }
        return semanticSearchRootInfo?.let { rootToSearchUri(it.uri, query) }
    }

    /** Constructs the standard search Documents URI for the given location and query. */
    private fun buildSearchDocumentsUri(location: SearchableLocation): Uri {
        val subtreeUri = location.documentInfoForSubtree?.derivedUri
        return if (location.supportsSubtreeSearch && subtreeUri != null) {
            DocumentsContract.buildSearchDocumentsUri(subtreeUri, query)
        } else {
            DocumentsContract.buildSearchDocumentsUri(
                location.rootInfo.authority,
                location.rootInfo.rootId,
                query,
            )
        }
    }

    private fun createContentProviderQuery(location: SearchableLocation): List<Uri> {
        val semanticSearchUri = maybeGetSemanticSearchUri(location.rootInfo)

        return if (isRecentQuery()) {
            listOf(
                DocumentsContract.buildRecentDocumentsUri(
                    location.rootInfo.authority,
                    location.rootInfo.rootId,
                )
            )
        } else if (semanticSearchUri != null) {
            listOf(semanticSearchUri, buildSearchDocumentsUri(location))
        } else {
            listOf(buildSearchDocumentsUri(location))
        }
    }

    /** Validates if the given URI is a root URI and converts it to a search URI. */
    private fun rootToSearchUri(rootUri: Uri, query: String?): Uri? {
        if (DocumentsContract.isRootUri(context, rootUri)) {
            val rootId = DocumentsContract.getRootId(rootUri)
            return DocumentsContract.buildSearchDocumentsUri(rootUri.authority, rootId, query)
        } else {
            Log.w(
                TAG,
                "The provided URI is not a valid root URI: $rootUri, " +
                    "falling back to regular search.",
            )
            return null
        }
    }

    private fun createQueryArgs(location: SearchableLocation, rejectBeforeTimestamp: Long): Bundle {
        val queryArgs = Bundle()
        sortModel.addQuerySortArgs(queryArgs)
        if (rejectBeforeTimestamp > 0L) {
            queryArgs.putLong(
                DocumentsContract.QUERY_ARG_LAST_MODIFIED_AFTER,
                rejectBeforeTimestamp,
            )
        }
        if (!query.isNullOrEmpty()) {
            queryArgs.putString(DocumentsContract.QUERY_ARG_DISPLAY_NAME, query)
        }
        if (
            location.rootInfo.supportsSearchResultLimit() && options.maxResultsPerRoot > ALL_RESULTS
        ) {
            queryArgs.putInt(ContentResolver.QUERY_ARG_LIMIT, options.maxResultsPerRoot)
        }
        if (shouldUseSemanticSearch(location.rootInfo)) {
            val documentId =
                location.documentInfoForSubtree?.documentId?.takeIf {
                    location.supportsSubtreeSearch
                } ?: location.rootInfo.documentId
            queryArgs.putParcelable(
                EXTRA_URI,
                DocumentsContract.buildDocumentUri(location.rootInfo.authority, documentId),
            )
        }
        queryArgs.putAll(options.otherQueryArgs)
        return queryArgs
    }

    override fun deliverResult(result: DirectoryResult?) {
        super.deliverResult(result)
        debugLog("deliverResult: unpausing content change notifications")
        for (i in 0 until searchTaskList.length()) {
            searchTaskList[i]?.apply {
                // Observers should be unregistered before closing old cursors. When the manager is
                // being used, unregistration occurs on delivery. Otherwise, unregistration occurs
                // earlier, on each change notification.
                if (isObserveUriEnabled()) {
                    observerRegistrationManager.onDelivered()
                }
                setObserverPaused(false)
                closeSupersededCursors()
            }
        }
    }

    override fun onCanceled(result: DirectoryResult?) {
        // ContinuousSearchLoader defers all the cancellation to `onStopLoading()` and `onReset()`,
        // because Task and AsyncTaskLoader call `onCanceled()` and `cancelLoadInBackground()` when
        // `onContentChanged()` is called which happens in:
        // 1. When we have partial results and the 500ms threshold is reached; or
        // 2. When an observer gets a notification to reload.
    }

    override fun cancelLoadInBackground() {
        // ContinuousSearchLoader defers all the cancellation to `onStopLoading()` and `onReset()`,
        // because Task and AsyncTaskLoader call `onCanceled()` and `cancelLoadInBackground()` when
        // `onContentChanged()` is called which happens in:
        // 1. When we have partial results and the 500ms threshold is reached; or
        // 2. When an observer gets a notification to reload.
    }

    override fun onStopLoading() {
        debugLog("pausing content change notifications")
        // If this loader is stopped, do not deliver any change notifications.
        for (i in 0 until searchTaskList.length()) {
            searchTaskList[i]?.setObserverPaused(true)
        }
        super.onStopLoading()
    }

    override fun onReset() {
        resetInternal()
        super.onReset()
        debugLog("Shutting down executor service")
        // Shutting down executor, as at this point new results are already delivered and results
        // generated by this loader are not used, and being closed in resetInternal. Do not use
        // onAbandon, as that one can be called without onReset being invoked.
        executorService.shutdown()
    }

    /** Overrides the method called to clean up internal state, dispose tasks, and close cursors. */
    override fun resetInternal() {
        debugLog("resetting internal data structures")
        val toClose = mutableListOf<Cursor>()
        for (i in 0 until searchTaskList.length()) {
            searchTaskList[i]?.let { toClose.addAll(it.reset()) }
        }
        if (isExecutorShutDown()) {
            // Executing slow cursor closing on the main thread.
            debugLog("Slow cursor shutdown")
            for (cursor in toClose) {
                cursor.close()
            }
        } else {
            // Delegating cursor closing to background tasks.
            executorService.execute {
                for (cursor in toClose) {
                    cursor.close()
                }
            }
        }
    }

    /** Returns whether the executor is shutdown. */
    fun isExecutorShutDown(): Boolean {
        return executorService.isShutdown
    }
}
