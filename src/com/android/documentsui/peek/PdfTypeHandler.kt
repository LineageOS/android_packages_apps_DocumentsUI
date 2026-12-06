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

import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import android.widget.FrameLayout
import androidx.annotation.RequiresExtension
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.pdf.PdfDocument
import androidx.pdf.viewer.fragment.PdfViewerFragment
import com.android.documentsui.R
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.SharedMinimal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** File type handler for PDF files. */
@RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
open class PdfTypeHandler(
    previewFrame: FrameLayout,
    private val fm: FragmentManager,
    coroutineScope: CoroutineScope,
    private val onExtraMetadataLoaded: ((String?, Map<String, String>) -> Unit)? = null,
    private val pdfFragmentProvider: (() -> Fragment)? = null,
) : FileTypeHandler(previewFrame, coroutineScope) {
    companion object {
        private const val TAG = "PdfTypeHandler"
    }

    private var pdfFragment: Fragment? = null
    private var docInfo: DocumentInfo? = null

    override fun getExtraMetadataTitle(context: Context): String? {
        return context.getString(R.string.peek_metadata_pdf_info_title)
    }

    override fun renderFile(doc: DocumentInfo?) {
        if (doc == null) {
            Log.i(TAG, "No document provided to render file for PdfTypeHandler.")
            onRenderFailed(null)
            return
        }

        previewFrame.contentDescription =
            previewFrame.context.getString(R.string.a11y_peek_pdf_preview, doc.displayName)

        showLoadingIndicator()
        val fragment =
            pdfFragmentProvider?.invoke()
                ?: object : PdfViewerFragment() {
                    override fun onLoadDocumentSuccess(document: PdfDocument) {
                        super.onLoadDocumentSuccess(document)
                        hideLoadingIndicator()
                        val pageCount = document.pageCount
                        if (pageCount > 0) {
                            val context = previewFrame.context
                            // Call the view model to update the extra metadata.
                            coroutineScope.launch(Dispatchers.Main) {
                                onExtraMetadataLoaded?.invoke(
                                    getExtraMetadataTitle(previewFrame.context),
                                    mapOf(
                                        context.getString(R.string.metadata_pages) to
                                            pageCount.toString()
                                    ),
                                )
                            }
                        }
                    }

                    override fun onLoadDocumentError(error: Throwable) {
                        super.onLoadDocumentError(error)
                        hideLoadingIndicator()
                        Log.e(
                            TAG,
                            "Failed to load PDF document: ${SharedMinimal.redact(doc.derivedUri)}",
                            error,
                        )
                        previewFrame.contentDescription = null
                        onRenderFailed(docInfo)
                    }
                }

        pdfFragment = fragment
        docInfo = doc

        fm.beginTransaction().replace(previewFrame.id, fragment).commitNow()
        setPdfUri(doc.documentUri)
    }

    open fun setPdfUri(uri: Uri?) {
        (pdfFragment as? PdfViewerFragment)?.documentUri = uri
    }

    override fun clear() {
        previewFrame.contentDescription = null
        pdfFragment?.let {
            fm.beginTransaction().remove(it).commitAllowingStateLoss()
            pdfFragment = null
        }
        docInfo = null
        super.clear()
    }
}
