/*
 * Copyright (C) 2025 The Android Open Source Project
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
package com.android.documentsui.peek

import android.content.Context
import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.distinctUntilChanged
import androidx.lifecycle.viewModelScope
import com.android.documentsui.DocumentsApplication
import com.android.documentsui.R
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.PathExtractor
import com.android.documentsui.base.SharedMinimal
import com.android.documentsui.files.getinfo.DefaultInfoFormatter
import com.android.documentsui.util.FlagUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Manages the UI state for Peek. */
class PeekViewModel : ViewModel() {
    companion object {
        private const val TAG = "PeekViewModel"
        private const val TRASH_DIRECTORY_NAME = ".trash-storage"
    }

    // Peek fragment's state.
    private val _docInfo: MutableLiveData<DocumentInfo> = MutableLiveData(null)
    val docInfo: LiveData<DocumentInfo> = _docInfo.distinctUntilChanged()
    private val _metadataSheetExpanded: MutableLiveData<Boolean> = MutableLiveData(true)
    val metadataSheetExpanded: LiveData<Boolean> = _metadataSheetExpanded.distinctUntilChanged()

    data class MetadataPayload(
        val generalInfo: Map<String, String> = emptyMap(),
        var extraTitle: String? = null,
        val extraInfo: Map<String, String> = emptyMap(),
        val debugInfo: Map<String, String> = emptyMap(),
    )

    private val _metadata: MutableLiveData<MetadataPayload> = MutableLiveData(MetadataPayload())
    val metadata: LiveData<MetadataPayload> = _metadata.distinctUntilChanged()

    private var metadataJob: Job? = null

    fun clear() {
        _docInfo.value = null
        _metadata.value = MetadataPayload()
        cancelMetadataLoad()
    }

    /** Sets the DocumentInfo for preview and initiates metadata loading. */
    fun setDocInfoAndLoadMetadata(context: Context, docInfo: DocumentInfo, showDebug: Boolean) {
        _metadata.value = MetadataPayload()
        _docInfo.value = docInfo
        cancelMetadataLoad()
        loadMetadata(context, docInfo, showDebug)
    }

    fun updateMetadata(generalInfo: Map<String, String>, debugInfo: Map<String, String>) {
        val current = _metadata.value ?: MetadataPayload()
        _metadata.value = current.copy(generalInfo = generalInfo, debugInfo = debugInfo)
    }

    fun updateExtraMetadata(extraTitle: String?, extraInfo: Map<String, String>) {
        val current = _metadata.value ?: MetadataPayload()
        _metadata.value = current.copy(extraTitle = extraTitle, extraInfo = extraInfo)
    }

    fun toggleMetadataSheet(expanded: Boolean) {
        _metadataSheetExpanded.value = expanded
    }

    fun loadMetadata(context: Context, docInfo: DocumentInfo, showDebug: Boolean) {
        val appContext = context.applicationContext
        cancelMetadataLoad()
        metadataJob =
            viewModelScope.launch(Dispatchers.IO) {
                val baseMetadata = mutableMapOf<String, String>()
                if (!docInfo.summary.isNullOrEmpty()) {
                    baseMetadata[appContext.getString(R.string.peek_metadata_description)] =
                        docInfo.summary
                }
                baseMetadata[appContext.getString(R.string.peek_metadata_type)] =
                    formatMimeType(appContext, docInfo.mimeType)
                if (docInfo.size >= 0) {
                    baseMetadata[appContext.getString(R.string.peek_metadata_size)] =
                        DefaultInfoFormatter.formatFileSize(appContext, docInfo.size)
                }
                if (docInfo.lastModified > 0) {
                    baseMetadata[appContext.getString(R.string.peek_metadata_date_modified)] =
                        DefaultInfoFormatter.formatDate(appContext, docInfo.lastModified)
                }
                val locationMetadata = getLocationMetadata(appContext, docInfo)
                baseMetadata.putAll(locationMetadata)

                val debugMetadata =
                    if (showDebug) {
                        getDebugMetadata(appContext, docInfo)
                    } else {
                        emptyMap()
                    }

                withContext(Dispatchers.Main) {
                    if (this@PeekViewModel.docInfo.value == docInfo) {
                        updateMetadata(baseMetadata, debugMetadata)
                    }
                }
            }
    }

    fun cancelMetadataLoad() {
        metadataJob?.cancel()
        metadataJob = null
    }

    private suspend fun getLocationMetadata(
        context: Context,
        docInfo: DocumentInfo,
    ): Map<String, String> =
        withContext(Dispatchers.IO) {
            val metadata = mutableMapOf<String, String>()
            val isTrash = docInfo.isRestoreSupported

            try {
                val providersCache = DocumentsApplication.getProvidersCache(context)
                val pathExtractor = PathExtractor(context, providersCache)
                val stack = pathExtractor.getDocumentStack(docInfo)
                if (stack != null && stack.isInitialized) {
                    val pathBuilder = StringBuilder()
                    val rootTitle = stack.root?.title
                    if (rootTitle == null) {
                        metadata[context.getString(R.string.metadata_file_location)] =
                            "No location available"
                        return@withContext metadata
                    }
                    pathBuilder.append(rootTitle)

                    val size = stack.size()
                    for (i in 1 until (size - 1)) {
                        val folder = stack[i]
                        if (
                            folder != null &&
                                !folder.displayName.isNullOrEmpty() &&
                                folder.displayName != TRASH_DIRECTORY_NAME
                        ) {
                            if (pathBuilder.isNotEmpty()) {
                                pathBuilder.append(" > ")
                            }
                            pathBuilder.append(folder.displayName)
                        }
                    }

                    val pathString = pathBuilder.toString()
                    if (pathString.isNotEmpty()) {
                        val labelKey =
                            if (isTrash) {
                                R.string.metadata_original_location
                            } else {
                                R.string.metadata_file_location
                            }
                        metadata[context.getString(labelKey)] = pathString
                    }
                }
            } catch (e: Exception) {
                Log.w(
                    TAG,
                    "Failed to extract path for ${SharedMinimal.redact(docInfo.derivedUri)}",
                    e,
                )
            }
            metadata
        }

    private fun formatMimeType(context: Context, mimeType: String?): String {
        if (mimeType == null) return ""
        val fileTypeLookup = DocumentsApplication.getFileTypeLookup(context)
        return fileTypeLookup.lookup(mimeType) ?: mimeType
    }

    private suspend fun getDebugMetadata(context: Context, doc: DocumentInfo): Map<String, String> =
        withContext(Dispatchers.IO) {
            val debugMap = mutableMapOf<String, String>()

            debugMap[context.getString(R.string.debug_user_id)] = doc.userId.toString()
            debugMap[context.getString(R.string.debug_content_uri)] =
                doc.derivedUri?.toString() ?: ""
            debugMap[context.getString(R.string.debug_document_id)] = doc.documentId ?: ""
            debugMap[context.getString(R.string.debug_raw_mimetype)] = doc.mimeType ?: ""
            debugMap[context.getString(R.string.debug_raw_size)] = doc.size.toString()
            debugMap[context.getString(R.string.debug_is_archive)] = doc.isArchive.toString()
            debugMap[context.getString(R.string.debug_is_blocked_from_tree)] =
                doc.isBlockedFromTree.toString()
            debugMap[context.getString(R.string.debug_is_container)] = doc.isContainer.toString()
            debugMap[context.getString(R.string.debug_is_partial)] = doc.isPartial.toString()
            debugMap[context.getString(R.string.debug_is_virtual)] = doc.isVirtual.toString()
            debugMap[context.getString(R.string.debug_supports_create)] =
                doc.isCreateSupported.toString()
            debugMap[context.getString(R.string.debug_supports_delete)] =
                doc.isDeleteSupported.toString()
            debugMap[context.getString(R.string.debug_supports_trash)] =
                doc.isTrashSupported.toString()
            debugMap[context.getString(R.string.debug_supports_restore_from_trash)] =
                doc.isRestoreSupported.toString()
            debugMap[context.getString(R.string.debug_supports_metadata)] =
                doc.isMetadataSupported.toString()
            debugMap[context.getString(R.string.debug_supports_move)] =
                doc.isMoveSupported.toString()
            debugMap[context.getString(R.string.debug_supports_remove)] =
                doc.isRemoveSupported.toString()
            debugMap[context.getString(R.string.debug_supports_rename)] =
                doc.isRenameSupported.toString()
            if (FlagUtils.isSubtreeSearchEnabled()) {
                debugMap[context.getString(R.string.debug_supports_search)] =
                    doc.supportsSubtreeSearch().toString()
            }
            debugMap[context.getString(R.string.debug_supports_settings)] =
                doc.isSettingsSupported.toString()
            debugMap[context.getString(R.string.debug_supports_thumbnail)] =
                doc.isThumbnailSupported.toString()
            debugMap[context.getString(R.string.debug_supports_weblink)] =
                doc.isWeblinkSupported.toString()
            debugMap[context.getString(R.string.debug_supports_write)] =
                doc.isWriteSupported.toString()

            try {
                val resolver = doc.userId.getContentResolver(context)
                val streamTypes =
                    resolver.getStreamTypes(doc.derivedUri, "*/*")?.contentToString() ?: "[]"
                debugMap[context.getString(R.string.debug_stream_types)] = streamTypes
            } catch (e: Exception) {
                Log.w(
                    TAG,
                    "Failed to load stream types for ${SharedMinimal.redact(doc.derivedUri)}",
                    e,
                )
                debugMap[context.getString(R.string.debug_stream_types)] = "[]"
            }

            debugMap
        }
}
