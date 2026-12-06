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

package com.android.documentsui.peek

import android.os.Build
import android.os.ext.SdkExtensions
import android.widget.FrameLayout
import androidx.fragment.app.FragmentManager
import com.android.documentsui.base.DocumentInfo
import kotlinx.coroutines.CoroutineScope

/** Factory class for creating [FileTypeHandler] instances. */
open class FileTypeHandlerFactory {

    open fun createHandler(
        doc: DocumentInfo,
        previewFrame: FrameLayout,
        childFragmentManager: FragmentManager,
        coroutineScope: CoroutineScope,
        onExtraMetadataLoaded: ((String?, Map<String, String>) -> Unit)? = null,
    ): FileTypeHandler {
        val mimeType = doc.mimeType ?: ""
        return when {
            isWebViewSupported(mimeType) -> WebViewTypeHandler(previewFrame, coroutineScope)
            mimeType.startsWith("image/") ->
                ImageTypeHandler(previewFrame, coroutineScope, onExtraMetadataLoaded)
            mimeType.startsWith("audio/") || mimeType.startsWith("video/") ->
                AudioAndVideoTypeHandler(previewFrame, coroutineScope, onExtraMetadataLoaded)
            mimeType.startsWith("application/pdf") && isPdfSupported() ->
                PdfTypeHandler(
                    previewFrame,
                    childFragmentManager,
                    coroutineScope,
                    onExtraMetadataLoaded,
                )
            else -> UnsupportedFileTypeHandler(previewFrame, coroutineScope)
        }
    }

    private fun isWebViewSupported(mimeType: String): Boolean {
        return mimeType.startsWith("text/") ||
            mimeType == "application/json" ||
            mimeType == "application/xml" ||
            mimeType == "image/svg+xml" ||
            mimeType == "multipart/related" || // For .mht files
            mimeType == "message/rfc822" || // For .eml files
            mimeType == "application/x-mimearchive"
    }

    private fun isPdfSupported(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13
    }
}
