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

package com.android.documentsui.demoapp.utils

import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.android.documentsui.demoapp.model.FileMetadata

/** Validates the integrity of a URI's access permissions by performing a series of checks. */
fun checkAccessIntegrity(context: Context, uri: Uri) {
    val sb = StringBuilder()
    var allPassed = true

    // 1. Query
    try {
        context.contentResolver.query(uri, null, null, null, null)?.use {
            sb.append("✅ Query: OK\n")
        }
            ?: run {
                sb.append("❌ Query: Returned NULL cursor\n")
                allPassed = false
            }
    } catch (e: Exception) {
        sb.append("❌ Query: Failed (${e.javaClass.simpleName})\n")
        allPassed = false
    }

    // 2. Open FileDescriptor
    try {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { sb.append("✅ Open FD: OK\n") }
    } catch (e: Exception) {
        sb.append("❌ Open FD: Failed (${e.javaClass.simpleName})\n")
        allPassed = false
    }

    // 3. Read Stream
    try {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            if (stream.read() != -1) {
                sb.append("✅ Read Stream: OK\n")
            } else {
                sb.append("⚠️ Read Stream: Empty File\n")
            }
        }
    } catch (e: Exception) {
        sb.append("❌ Read Stream: Failed (${e.javaClass.simpleName})\n")
        allPassed = false
    }

    val message =
        if (allPassed) "All Access Checks Passed! The URI is fully valid."
        else "Issues Detected:\n$sb"

    AlertDialog.Builder(context)
        .setTitle("Access Integrity Report")
        .setMessage(message)
        .setPositiveButton("OK", null)
        .show()
}

/** Retrieves detailed metadata for a given URI. */
fun getFileMetadata(context: Context, uri: Uri): FileMetadata {
    val contentResolver = context.contentResolver
    val mimeType = contentResolver.getType(uri) ?: "Unknown"
    var displayName = "Unknown"
    var size: Long = -1
    var lastModified: Long = 0
    var flags: Int = 0

    val rawColumns = mutableMapOf<String, String>()
    contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            // Try standard columns first
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)

            // These columns might not be in OpenableColumns but are standard for DocumentsContract
            val lastModifiedIndex =
                cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val flagsIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)

            if (nameIndex != -1) displayName = cursor.getString(nameIndex) ?: "Unknown"
            if (sizeIndex != -1) size = cursor.getLong(sizeIndex)
            if (lastModifiedIndex != -1) lastModified = cursor.getLong(lastModifiedIndex)
            if (flagsIndex != -1) flags = cursor.getInt(flagsIndex)

            // Populate raw columns
            cursor.columnNames.forEach { col ->
                val index = cursor.getColumnIndex(col)
                val value =
                    try {
                        cursor.getString(index) ?: "null"
                    } catch (e: Exception) {
                        "error reading"
                    }
                rawColumns[col] = value
            }
        }
    }

    val authority = uri.authority ?: "Unknown"
    val providerName =
        when (authority) {
            "com.android.externalstorage.documents" -> "External Storage Provider"
            "com.android.providers.downloads.documents" -> "Download Storage Provider"
            "com.android.providers.media.documents" -> "Media Documents Provider"
            "com.google.android.apps.docs.storage" -> "Google Drive/Docs Provider"
            else -> "Unknown Provider"
        }

    var thumbnail: android.graphics.Bitmap? = null
    if (flags and DocumentsContract.Document.FLAG_SUPPORTS_THUMBNAIL != 0) {
        try {
            // Using a fixed size for thumbnail request
            thumbnail =
                DocumentsContract.getDocumentThumbnail(
                    contentResolver,
                    uri,
                    android.graphics.Point(300, 300),
                    null,
                )
        } catch (e: Exception) {
            // Ignore thumbnail loading errors
        }
    }

    return FileMetadata(
        uri = uri,
        name = displayName,
        mimeType = mimeType,
        size = size,
        authority = authority,
        providerName = providerName,
        lastModified = lastModified,
        flags = flags,
        thumbnail = thumbnail,
        rawColumns = rawColumns,
    )
}
