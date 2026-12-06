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

package com.android.documentsui.demoapp.model

import android.graphics.Bitmap
import android.net.Uri

/** Data model representing metadata for a file or document. */
data class FileMetadata(
    val uri: Uri,
    val name: String,
    val mimeType: String,
    val size: Long,
    val authority: String,
    val providerName: String,
    val lastModified: Long,
    val flags: Int,
    val thumbnail: Bitmap? = null,
    val rawColumns: Map<String, String> = emptyMap(),
) {
    /** A list of human-readable capabilities derived from [flags]. */
    val capabilities: List<String> = buildList {
        if (android.provider.DocumentsContract.Document.FLAG_SUPPORTS_WRITE and flags != 0)
            add("Write")
        if (android.provider.DocumentsContract.Document.FLAG_SUPPORTS_DELETE and flags != 0)
            add("Delete")
        if (android.provider.DocumentsContract.Document.FLAG_SUPPORTS_THUMBNAIL and flags != 0)
            add("Thumbnail")
        if (android.provider.DocumentsContract.Document.FLAG_SUPPORTS_RENAME and flags != 0)
            add("Rename")
        if (android.provider.DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE and flags != 0)
            add("Create Dir")
        if (android.provider.DocumentsContract.Document.FLAG_SUPPORTS_COPY and flags != 0)
            add("Copy")
        if (android.provider.DocumentsContract.Document.FLAG_SUPPORTS_MOVE and flags != 0)
            add("Move")
        if (android.provider.DocumentsContract.Document.FLAG_VIRTUAL_DOCUMENT and flags != 0)
            add("Virtual")
    }
}
