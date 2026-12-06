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

package com.android.documentsui.provider

import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.Cursor
import android.icu.text.MessageFormat
import android.net.Uri
import android.os.Bundle
import android.os.DeadObjectException
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import android.view.KeyEvent
import androidx.annotation.Keep
import androidx.annotation.VisibleForTesting
import androidx.core.content.IntentCompat
import androidx.core.os.BundleCompat
import com.android.documentsui.DocumentsApplication
import com.android.documentsui.R
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.DocumentStack
import com.android.documentsui.base.Providers.AUTHORITY_STORAGE
import com.android.documentsui.base.Providers.HOME_SCREEN_SHORTCUT_TITLE
import com.android.documentsui.base.Providers.ROOT_ID_DEVICE
import com.android.documentsui.base.Providers.isMediaDocumentsProviderUri
import com.android.documentsui.base.Providers.isMediaStoreUri
import com.android.documentsui.base.Providers.isPrimaryStorageUri
import com.android.documentsui.base.RootInfo
import com.android.documentsui.base.UserId
import com.android.documentsui.clipping.UrisSupplier
import com.android.documentsui.services.FileOperation
import com.android.documentsui.services.FileOperationService
import com.android.documentsui.services.FileOperationService.OpType
import com.android.documentsui.services.FileOperations
import com.android.documentsui.services.JobProgress
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.takeWhile

/**
 * A ContentProvider that allows Launcher to initiate file operations (move/copy) to the Home screen
 * directory or its subdirectories.
 *
 * This only supports [ContentProvider.call] {move,copy}ToHomeScreen methods, with no support for
 * [ContentProvider.query], [ContentProvider.insert], or any other standard method.
 *
 * TODO(b/515094741): Figure out a way to get r8 to strip this class out when the flag is disable
 *   without breaking tests.
 */
@Keep
class HomeScreenFileOperationProvider : ContentProvider() {

    private val coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val progressFlow: SharedFlow<List<JobProgress>> by lazy {
        callbackFlow {
                val receiver =
                    object : BroadcastReceiver() {
                        override fun onReceive(context: Context, intent: Intent) {
                            if (FileOperationService.ACTION_PROGRESS != intent.action) return

                            val progresses =
                                IntentCompat.getParcelableArrayListExtra(
                                    intent,
                                    FileOperationService.EXTRA_PROGRESS,
                                    JobProgress::class.java,
                                ) ?: return

                            trySend(progresses)
                        }
                    }
                val filter = IntentFilter(FileOperationService.ACTION_PROGRESS)
                requireContext().registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)

                awaitClose { requireContext().unregisterReceiver(receiver) }
            }
            .shareIn(scope = coroutineScope, started = SharingStarted.WhileSubscribed(), replay = 0)
    }

    /**
     * Handle call requests, supports {move,copy}ToHomeScreen methods.
     *
     * @param method the method to call.
     * @param destination destination of the operation. If nullOrEmpty, defaults to the root of
     *   homescreen.
     * @param extras the extras to the method. The extras Bundle should include:
     *     * `uris: ArrayList<String>` source uris for the operation.
     *     * `finalDestination: String` When nullOrEmpty, defaults to the root of homescreen.
     *       Launcher uses a temp directory as the destination for homescreen file operations. This
     *       parameter tells DocumentsUI the actual final destination of the operation to be used in
     *       visual signal/notification and used for checks to prevent directories being
     *       copied/moved into themselves.
     *     * `callback: Messenger` job status callback.
     *
     * @return the result of the call, `success: boolean` in a Bundle.
     */
    override fun call(method: String, destination: String?, extras: Bundle?): Bundle? {
        Log.d(TAG, "Operation request received: method=$method, destination=$destination")

        if (method !in listOf(METHOD_COPY, METHOD_MOVE, METHOD_MOVE_OR_COPY)) {
            Log.w(TAG, "Unsupported method: $method")
            return Bundle().apply { putBoolean(RET_SUCCESS, false) }
        }

        if (extras == null) {
            Log.w(TAG, "No extras provided")
            return Bundle().apply { putBoolean(RET_SUCCESS, false) }
        }

        val callback = BundleCompat.getParcelable(extras, ARG_CALLBACK, Messenger::class.java)
        val uris = BundleCompat.getParcelableArrayList(extras, ARG_URIS, Uri::class.java)
        if (uris.isNullOrEmpty()) {
            Log.w(TAG, "No URIs provided")
            return Bundle().apply { putBoolean(RET_SUCCESS, false) }
        }

        val finalDestination = extras.getString(ARG_FINAL_DESTINATION) ?: ""

        if (hasInvalidOperation(uris, finalDestination)) {
            Log.w(TAG, "Cannot move a directory into itself or its descendant")
            return Bundle().apply { putBoolean(RET_SUCCESS, false) }
        }

        val isCtrlPressed = (extras.getInt(ARG_META_STATE, 0) and KeyEvent.META_CTRL_ON) != 0
        val opType = getOpType(method, uris, isCtrlPressed)

        try {
            startOperation(opType, uris, destination, finalDestination, callback)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start file operation", e)
            return Bundle().apply { putBoolean(RET_SUCCESS, false) }
        }

        return Bundle().apply { putBoolean(RET_SUCCESS, true) }
    }

    /**
     * Check if a directory being moved/copied into itself.
     *
     * <p>Launcher uses a temp directory as a staging area to prevent race condition between events
     * from DocumentsUI and MediaStore. Because of this, the normal check preventing a directory
     * being moved/copied into itself doesn't catch these operations. We need to manually check for
     * this using the `finalDestination` provided by Launcher.
     */
    private fun hasInvalidOperation(uris: List<Uri>, finalDestination: String): Boolean {
        // Since ESP URIs encode the path in the documentId, we can check if final destination is
        // equal to or a descendant of any of the source URIs by doing a prefix match.
        val finalDestinationDocId = buildString {
            append("$ROOT_ID_DEVICE:$HOME_SCREEN_SHORTCUT_TITLE")
            if (finalDestination.isNotEmpty()) {
                append("/$finalDestination")
            }
        }

        return uris.any { uri ->
            if (isPrimaryStorageUri(uri)) {
                val docId = DocumentsContract.getDocumentId(uri)
                docId != null &&
                    (finalDestinationDocId == docId || finalDestinationDocId.startsWith("$docId/"))
            } else {
                false
            }
        }
    }

    /** Create a DocumentStack for either the root of homescreen or a subdirectory. */
    private fun buildDestinationStack(subdirectory: String?): DocumentStack {
        val root =
            RootInfo().apply {
                authority = AUTHORITY_STORAGE
                rootId = ROOT_ID_DEVICE
                documentId = "$ROOT_ID_DEVICE:"
                title = ROOT_ID_DEVICE
                userId = UserId.of(Process.myUserHandle())
            }

        val docIds = buildList {
            add("$ROOT_ID_DEVICE:" to ROOT_ID_DEVICE)
            add("$ROOT_ID_DEVICE:$HOME_SCREEN_SHORTCUT_TITLE" to HOME_SCREEN_SHORTCUT_TITLE)
            if (!subdirectory.isNullOrEmpty()) {
                add("$ROOT_ID_DEVICE:$HOME_SCREEN_SHORTCUT_TITLE/$subdirectory" to subdirectory)
            }
        }

        val docInfos = docIds.map { (docId, name) ->
            DocumentInfo().apply {
                authority = AUTHORITY_STORAGE
                documentId = docId
                displayName = name
                derivedUri = DocumentsContract.buildDocumentUri(AUTHORITY_STORAGE, docId)
                userId = UserId.of(Process.myUserHandle())
                mimeType = DocumentsContract.Document.MIME_TYPE_DIR
            }
        }

        return DocumentStack(root, docInfos)
    }

    private fun getSkippedMessage(jobProgress: JobProgress): String {
        val stringId =
            if (jobProgress.operationType == FileOperationService.OPERATION_MOVE) {
                R.string.move_completed_with_skipped
            } else {
                R.string.copy_completed_with_skipped
            }
        val args = mapOf("count" to jobProgress.skippedFilesCount)
        return MessageFormat(requireContext().getString(stringId), Locale.getDefault()).format(args)
    }

    /**
     * Start a file operation and reports the status back to the callback.
     *
     * @param opType the type of file operation.
     * @param uris the list of URIs to process.
     * @param destination the optional subdirectory destination.
     * @param finalDestination the final destination (if destination is a temp dir).
     * @param callback the callback to report status to.
     */
    private fun startOperation(
        @OpType opType: Int,
        uris: List<Uri>,
        destination: String?,
        finalDestination: String?,
        callback: Messenger?,
    ) {
        val clipStore = DocumentsApplication.getClipStore(requireContext())
        val urisSupplier = UrisSupplier.create(uris, clipStore)
        val destinationStack = buildDestinationStack(destination)
        val finalDestinationStack = buildDestinationStack(finalDestination)

        val operation =
            FileOperation.Builder()
                .withOpType(opType)
                .withSrcs(urisSupplier)
                .withDestination(destinationStack)
                .withHomescreenDestination(finalDestinationStack)
                .build()

        HomeScreenFileOperation(operation, callback).start()
    }

    override fun onCreate(): Boolean = true

    /** Unsupported operation. */
    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor? = throw UnsupportedOperationException("Unsupported operation")

    /** Unsupported operation. */
    override fun getType(uri: Uri): String? =
        throw UnsupportedOperationException("Unsupported operation")

    /** Unsupported operation. */
    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("Unsupported operation")

    /** Unsupported operation. */
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int =
        throw UnsupportedOperationException("Unsupported operation")

    /** Unsupported operation. */
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<String>?,
    ): Int = throw UnsupportedOperationException("Unsupported operation")

    /** Determine the operation type based on method, URIs and keyboard modifiers. */
    @VisibleForTesting
    fun getOpType(method: String, uris: List<Uri>, isCtrlPressed: Boolean): Int {
        return when (method) {
            METHOD_MOVE_OR_COPY -> {
                val localCount = uris.count {
                    isMediaStoreUri(it) ||
                        isPrimaryStorageUri(it) ||
                        isMediaDocumentsProviderUri(it)
                }
                val nonLocalCount = uris.size - localCount

                if (localCount > 0 && nonLocalCount > 0) {
                    Log.d(TAG, "Mixed batch (local and non-local URIs) falling back to copy.")
                    FileOperationService.OPERATION_COPY
                } else if (localCount > 0) {
                    if (isCtrlPressed) {
                        FileOperationService.OPERATION_COPY
                    } else {
                        FileOperationService.OPERATION_MOVE
                    }
                } else {
                    FileOperationService.OPERATION_COPY
                }
            }
            METHOD_MOVE -> FileOperationService.OPERATION_MOVE
            else -> FileOperationService.OPERATION_COPY
        }
    }

    /**
     * Add created and failed URIs to the result bundle.
     *
     * Since Launcher cannot access ExternalStorageProvider URIs, we convert the URIs to MediaStore
     * URIs before returning them.
     *
     * @param jobProgress the JobProgress.
     * @param out the bundle to populate.
     */
    @VisibleForTesting
    fun addUrisToBundle(jobProgress: JobProgress, out: Bundle) {
        val sourceUris = jobProgress.createdSourceUris
        val destinationUris = jobProgress.createdUris

        check(sourceUris.size == destinationUris.size) {
            "Source and destination URI lists must have the same size. " +
                "Source size: ${sourceUris.size}, destination size: ${destinationUris.size}"
        }

        // We use mapTo to ensure that even if MediaStore resolution fails, we still add a null to
        // maintain a 1:1 mapping between source and destination URIs.
        val convertedDestinationUris =
            destinationUris.mapTo(ArrayList<Uri?>()) { dstUri ->
                runCatching { MediaStore.getMediaUri(requireContext(), dstUri) }
                    .onFailure { Log.e(TAG, "Failed to get media store URI", it) }
                    .getOrNull()
            }

        val allFailedUris = ArrayList<Uri>(jobProgress.failedUris)
        jobProgress.failedDocs.mapTo(allFailedUris) { it.derivedUri }

        out.putParcelableArrayList(CB_ARG_CREATED_SOURCE_URIS, sourceUris.toCollection(ArrayList()))
        out.putParcelableArrayList(CB_ARG_CREATED_URIS, convertedDestinationUris)
        out.putParcelableArrayList(CB_ARG_FAILED_URIS, allFailedUris)
    }

    /**
     * A wrapper around FileOperation that handles status messages and forwards them back to the
     * callback.
     */
    private inner class HomeScreenFileOperation(
        private val operation: FileOperation,
        private val callback: Messenger?,
    ) {
        private var jobId: String? = null

        /** Start the file operation. */
        fun start() {
            jobId = FileOperations.start(requireContext(), operation, null, null)
            Log.d(TAG, "Operation started with jobId=$jobId")
            if (callback != null) {
                progressFlow
                    .mapNotNull { progresses -> progresses.find { it.id == jobId } }
                    .takeWhile { jobProgress ->
                        if (jobProgress.isFinal) {
                            Log.d(
                                TAG,
                                "Sending finish message for jobId ${jobProgress.id} to callback",
                            )
                            val finishData =
                                Bundle().apply {
                                    putInt(
                                        CB_ARG_SKIPPED_FILES_COUNT,
                                        jobProgress.skippedFilesCount,
                                    )
                                    if (jobProgress.skippedFilesCount > 0) {
                                        putString(
                                            CB_ARG_WARNING_MESSAGE,
                                            getSkippedMessage(jobProgress),
                                        )
                                    }
                                    addUrisToBundle(jobProgress, this)
                                }
                            sendMessage(callback, CB_MSG_FINISH, finishData)

                            // Job finished. Stop collecting.
                            false
                        } else {
                            Log.d(
                                TAG,
                                "Sending progress message for jobId ${jobProgress.id} to callback",
                            )
                            val progressData =
                                Bundle().apply {
                                    putInt(CB_ARG_PROGRESS, jobProgress.toPercent().toInt())
                                    putInt(
                                        CB_ARG_SKIPPED_FILES_COUNT,
                                        jobProgress.skippedFilesCount,
                                    )
                                    addUrisToBundle(jobProgress, this)
                                }

                            // Stop collecting if message failed to be sent.
                            sendMessage(callback, CB_MSG_PROGRESS, progressData)
                        }
                    }
                    .launchIn(coroutineScope)
            }
        }

        /**
         * Add created and failed URIs to the result bundle.
         *
         * Since Launcher cannot access ExternalStorageProvider URIs, we convert the URIs to
         * MediaStore URIs before returning them.
         *
         * @param jobProgress the JobProgress.
         * @param out the bundle to populate.
         */
        private fun addUrisToBundle(jobProgress: JobProgress, out: Bundle) {
            this@HomeScreenFileOperationProvider.addUrisToBundle(jobProgress, out)
        }
    }

    companion object {
        private const val TAG = "HomeScreenFileOpProv"

        // The informal "API surface" of this ContentProvider
        private const val METHOD_MOVE = "moveToHomeScreen"
        private const val METHOD_COPY = "copyToHomeScreen"
        private const val METHOD_MOVE_OR_COPY = "moveOrCopyToHomeScreen"
        private const val ARG_URIS = "uris"
        private const val ARG_CALLBACK = "callback"
        private const val ARG_FINAL_DESTINATION = "finalDestination"
        private const val ARG_META_STATE = "metaState"
        private const val RET_SUCCESS = "success"
        private const val CB_ARG_PROGRESS = "progress"
        private const val CB_ARG_CREATED_SOURCE_URIS = "createdSourceUris"
        private const val CB_ARG_CREATED_URIS = "createdUris"
        private const val CB_ARG_FAILED_URIS = "failedUris"
        private const val CB_ARG_SKIPPED_FILES_COUNT = "skippedFilesCount"
        private const val CB_ARG_WARNING_MESSAGE = "warningMessage"
        private const val CB_MSG_PROGRESS = 1
        private const val CB_MSG_FINISH = 2

        /**
         * Helper function to send a message with an optional bundle. Returns true if the message
         * was sent successfully (or unknown exception), false if the callback is dead.
         */
        private fun sendMessage(callback: Messenger?, what: Int, data: Bundle?): Boolean {
            callback ?: return false

            val msg =
                Message.obtain().apply {
                    this.what = what
                    if (data != null) {
                        this.data = data
                    }
                }
            return try {
                callback.send(msg)
                true
            } catch (e: DeadObjectException) {
                Log.w(TAG, "Failed to send message, callback is dead", e)
                false
            } catch (e: Exception) {
                Log.e(TAG, "Failed to send message", e)
                true
            }
        }
    }
}
