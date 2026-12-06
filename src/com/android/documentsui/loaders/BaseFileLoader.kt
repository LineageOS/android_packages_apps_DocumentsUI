/*
 * Copyright (C) 2024 The Android Open Source Project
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

import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.database.MergeCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Trace
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import androidx.loader.content.AsyncTaskLoader
import com.android.documentsui.DirectoryResult
import com.android.documentsui.DocumentsApplication
import com.android.documentsui.base.Lookup
import com.android.documentsui.base.Providers
import com.android.documentsui.base.RootInfo
import com.android.documentsui.base.Shared
import com.android.documentsui.base.SharedMinimal.DEBUG
import com.android.documentsui.roots.RootCursorWrapper
import com.android.documentsui.util.FlagUtils.Companion.isDocumentsProviderAsyncSequenceNumberEnabled

val FILE_ENTRY_COLUMNS =
    arrayOf(
        Document.COLUMN_DOCUMENT_ID,
        Document.COLUMN_MIME_TYPE,
        Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_LAST_MODIFIED,
        Document.COLUMN_FLAGS,
        Document.COLUMN_SUMMARY,
        Document.COLUMN_SIZE,
        Document.COLUMN_ICON,
    )

fun emptyCursor(): Cursor {
    return MatrixCursor(FILE_ENTRY_COLUMNS)
}

/** Merges MIME types specs supplied by V1 and V2 of search. */
fun computeAcceptableMimeTypes(queryOptions: QueryOptions): Array<String>? {
    var mimeTypes = queryOptions.acceptableMimeTypes
    val otherMimeTypes =
        queryOptions.otherQueryArgs.getStringArray(DocumentsContract.QUERY_ARG_MIME_TYPES)
    if (mimeTypes == null) {
        mimeTypes = otherMimeTypes
    } else if (otherMimeTypes != null) {
        mimeTypes = (mimeTypes + otherMimeTypes).toSet().toTypedArray()
    }
    // TODO(b/450381836): Optimize. Remove duplicates; if */* remove all but */*.
    return mimeTypes
}

/**
 * Helper function that returns a single, non-null cursor constructed from the given list of
 * cursors.
 */
fun toSingleCursor(cursorList: List<Cursor>): Cursor {
    if (cursorList.isEmpty()) {
        return emptyCursor()
    }
    if (cursorList.size == 1) {
        return cursorList[0]
    }
    return MergeCursor(cursorList.toTypedArray())
}

/**
 * The base class for search and directory loaders. This class implements common functionality
 * shared by these loaders. The extending classes should implement loadInBackground, which should
 * call the queryLocation method.
 */
abstract class BaseFileLoader(
    context: Context,
    protected val mimeTypeLookup: Lookup<String, String>,
) : AsyncTaskLoader<DirectoryResult>(context) {

    companion object {
        const val TAG = "SearchV2"
        const val EMPTY_SEQUENCE_NUMBER = -1
        var instanceCounter = 0
    }

    val myInstance = ++instanceCounter

    /**
     * The sequence number to be used for a re-query if the previous result was still loading and
     * contained a sequence number.
     */
    private var lastRequerySequence = EMPTY_SEQUENCE_NUMBER

    /**
     * Single-threaded fallback cancellation signal passed to the `client.query()` method. Extending
     * classes need to set it to a non-null value if they wish to cancel queries in progress.
     *
     * Note: Highly concurrent subclasses (like ContinuousSearchLoader) must NOT use this shared
     * variable, as it would cancel all sub-tasks. Instead, they should pass isolated, per-task
     * signals directly into the `queryLocation()` method's `signal` parameter.
     */
    protected var cancelNotifier: CancellationSignal? = null
    private var storedResult: DirectoryResult? = null

    /** A convenience debug logging method. */
    protected fun debugLog(message: String, e: Exception? = null) {
        if (DEBUG) {
            Log.d(TAG, "${this::class.simpleName}#$myInstance: $message", e)
        }
    }

    /** Applies the async query arguments if applicable. */
    protected fun applyAsyncQueryArgs(authority: String?, queryArgs: Bundle) {
        if (
            authority == null ||
                !isDocumentsProviderAsyncSequenceNumberEnabled() ||
                !Providers.isSystemProvider(authority)
        ) {
            return
        }

        queryArgs.putBoolean(Shared.QUERY_ARG_USE_ASYNC, true)
        if (lastRequerySequence != EMPTY_SEQUENCE_NUMBER) {
            debugLog(
                "applyAsyncQueryArgs - applying QUERY_ARG_REQUERY_SEQUENCE: $lastRequerySequence"
            )
            queryArgs.putInt(Shared.QUERY_ARG_REQUERY_SEQUENCE, lastRequerySequence)
        }
    }

    /**
     * Overrides the default implementation to notify content provider clients with still running
     * queries that the loading has been canceled. This only takes place if the cancelNotifier
     * instance variable has been initialized by extending classes.
     */
    override fun cancelLoadInBackground() {
        debugLog("cancelLoadInBackground")
        super.cancelLoadInBackground()

        synchronized(this) { cancelNotifier?.cancel() }
    }

    override fun deliverResult(result: DirectoryResult?) {
        debugLog("deliverResult")
        if (isReset) {
            closeResult(result)
            return
        }

        // Downstream system DocumentsProviders support async loading by returning a sequence number
        // if we (DocumentsUI) have passed QUERY_ARG_USE_ASYNC. Capture the sequence number from the
        // result if it's still loading. This ensures the same sequence is used for subsequent
        // re-query.
        val extras = result?.cursor?.extras
        if (isDocumentsProviderAsyncSequenceNumberEnabled() && extras != null) {
            if (extras.getBoolean(DocumentsContract.EXTRA_LOADING, false)) {
                val seq = extras.getInt(Shared.QUERY_ARG_REQUERY_SEQUENCE, EMPTY_SEQUENCE_NUMBER)
                if (seq != EMPTY_SEQUENCE_NUMBER) {
                    debugLog("deliverResult - captured sequence from extras: $seq")
                    lastRequerySequence = seq
                }
            } else {
                if (lastRequerySequence != EMPTY_SEQUENCE_NUMBER) {
                    debugLog(
                        "deliverResult - loading complete," +
                            "resetting sequence number (was: $lastRequerySequence)"
                    )
                }
                lastRequerySequence = EMPTY_SEQUENCE_NUMBER
            }
        }

        val oldResult: DirectoryResult? = storedResult
        storedResult = result

        if (isStarted) {
            super.deliverResult(result)
        }

        if (oldResult != null && oldResult !== result) {
            closeResult(oldResult)
        }
    }

    override fun onStartLoading() {
        debugLog("onStartLoading")
        val isCursorStale: Boolean = checkIfCursorStale(storedResult)
        if (storedResult != null && !isCursorStale) {
            deliverResult(storedResult)
        }
        if (isCursorStale) {
            resetInternal()
        }
        if (takeContentChanged() || storedResult == null || isCursorStale) {
            forceLoad()
        }
    }

    /** Used when start loading detects stale cursor or content changed to reset internal data. */
    open fun resetInternal() {}

    override fun onStopLoading() {
        debugLog("onStopLoading")
        cancelLoad()
    }

    override fun onCanceled(result: DirectoryResult?) {
        debugLog("onCanceled")
        closeResult(result)
    }

    override fun onReset() {
        debugLog("onReset")
        super.onReset()

        // Ensure the loader is stopped
        onStopLoading()

        closeResult(storedResult)
        storedResult = null
    }

    /** Quietly closes the result cursor, if results are still available. */
    fun closeResult(result: DirectoryResult?) {
        executor.execute {
            try {
                result?.close()
            } catch (e: Exception) {
                debugLog("Failed to close result", e)
            }
        }
    }

    private fun checkIfCursorStale(result: DirectoryResult?): Boolean {
        if (result == null) {
            return true
        }
        val cursor = result.cursor ?: return true
        if (cursor.isClosed) {
            return true
        }
        debugLog("Long check of cursor staleness")
        val count = cursor.count
        // Do not check if moveToPosition succeeded (returned true), as moveToPosition(-1) always
        // returns false.
        cursor.moveToPosition(-1)
        for (i in 1..count) {
            if (!cursor.moveToNext()) {
                return true
            }
        }
        return false
    }

    /**
     * A function that, for the specified location rooted in the root with the given rootId attempts
     * to obtain a non-null cursor from the content provider client obtained for the given
     * locationUri. It returns a non-null cursor, if it can access the location given by the
     * `locationUri`, or null, if it fails to query the given location for the current user.
     *
     * @param signal The local CancellationSignal for overriding the class scope. Highly concurrent
     *   loaders (like ContinuousSearchLoader) need to construct multiple independent task signals
     *   because they cannot safely share the base class cancelNotifier instance across threads
     *   without collisions.
     */
    fun queryLocation(
        rootInfo: RootInfo,
        locationUri: Uri,
        queryArgs: Bundle?,
        signal: CancellationSignal? = null,
    ): Cursor? {
        try {
            Trace.beginSection("documentsui.searchv2.BaseFileLoader#queryLocation")
            return queryLocationTraced(rootInfo, locationUri, queryArgs, signal)
        } finally {
            Trace.endSection()
        }
    }

    /** A queryLocation code run within a trace. */
    private fun queryLocationTraced(
        rootInfo: RootInfo,
        locationUri: Uri,
        queryArgs: Bundle?,
        signal: CancellationSignal? = null,
    ): Cursor? {
        val authority = locationUri.authority ?: return null
        val resolver = rootInfo.userId.getContentResolver(context) ?: return null
        DocumentsApplication.acquireUnstableProviderOrThrow(resolver, authority).use { client ->
            val cursor =
                client.query(locationUri, null, queryArgs, signal ?: cancelNotifier) ?: return null
            try {
                return createRootCursorWrapper(rootInfo, locationUri, cursor)
            } catch (e: Exception) {
                // If cursor wrapper extraction (like reading extras) throws a timeout, we must
                // close the raw cursor to prevent IPC binder resource leaks!
                Log.w(TAG, "Exception during cursor wrapping. Closing raw cursor.", e)
                cursor.close()
                throw e
            }
        }
    }

    /**
     * A method to create RootCursorWrapper given a result Cursor from the query. This allows
     * subclass to override the creation, such as specifying max result or authority.
     */
    open fun createRootCursorWrapper(
        rootInfo: RootInfo,
        locationUri: Uri,
        cursor: Cursor,
    ): RootCursorWrapper =
        RootCursorWrapper(
            rootInfo.userId,
            locationUri.authority,
            rootInfo.rootId,
            rootInfo.hasLimitedFunctionalityWhenOffline(),
            cursor,
            ALL_RESULTS,
        )
}
