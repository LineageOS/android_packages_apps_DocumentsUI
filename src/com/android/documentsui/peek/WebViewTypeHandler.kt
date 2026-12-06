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

import android.graphics.Color
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.FrameLayout.LayoutParams
import androidx.core.text.htmlEncode
import com.android.documentsui.R
import com.android.documentsui.base.DocumentInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** File type handler for Web and Text files that can be rendered inside a WebView. */
open class WebViewTypeHandler(previewFrame: FrameLayout, coroutineScope: CoroutineScope) :
    FileTypeHandler(previewFrame, coroutineScope) {

    companion object {
        private const val TAG = "WebViewTypeHandler"
        private const val MAX_PREVIEW_CHARS = 50_000
    }

    private var webView: WebView? = null
    private var job: Job? = null

    override fun renderFile(doc: DocumentInfo?) {
        if (doc == null) {
            Log.i(TAG, "No document provided to render file.")
            onRenderFailed(null)
            return
        }

        showLoadingIndicator()
        previewFrame.contentDescription =
            previewFrame.context.getString(R.string.a11y_peek_web_preview, doc.displayName)
        webView = createWebView()
        previewFrame.addView(webView)

        if (isDirectLoad(doc.mimeType)) {
            webView?.loadUrl(doc.derivedUri.toString())
        } else {
            loadAsyncTextDocument(doc)
        }
    }

    override fun clear() {
        job?.cancel()
        job = null
        webView?.let {
            previewFrame.removeView(it)
            it.destroy()
            webView = null
        }
        super.clear()
    }

    open fun createWebView(): WebView {
        return object : WebView(previewFrame.context) {
                override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
                    if (
                        event != null &&
                            (event.keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                                event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                                event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                                event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)
                    ) {
                        return false
                    }
                    return super.dispatchKeyEvent(event)
                }

                override fun onResolvePointerIcon(
                    event: MotionEvent,
                    pointerIndex: Int,
                ): PointerIcon {
                    return PointerIcon.getSystemIcon(context, PointerIcon.TYPE_DEFAULT)
                }
            }
            .apply {
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                setBackgroundColor(Color.TRANSPARENT)
                settings.allowContentAccess = true // Allow content:// URI loads.
                settings.allowFileAccess = false // Disallow file:// URI access.
                settings.allowFileAccessFromFileURLs = false // Block file-to-file URI cross-access.
                settings.allowUniversalAccessFromFileURLs = false // Block file cross-origin access.
                settings.blockNetworkLoads = true
                settings.saveFormData = false // Disable form data saving.
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                settings.javaScriptEnabled = false
                settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK // Prefer cache.

                CookieManager.getInstance().let {
                    // Disable cookies entirely to prevent state tracking.
                    it.setAcceptCookie(false)
                    it.setAcceptThirdPartyCookies(this, false)
                }

                webViewClient =
                    object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            return true // Always block navigation to other URLs
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            setBackgroundColor(Color.WHITE)
                            hideLoadingIndicator()
                        }
                    }
            }
    }

    private fun isDirectLoad(mimeType: String?): Boolean {
        return mimeType == "text/html" ||
            mimeType == "image/svg+xml" ||
            mimeType == "multipart/related" ||
            mimeType == "message/rfc822" ||
            mimeType == "application/x-mimearchive"
    }

    private fun loadAsyncTextDocument(doc: DocumentInfo) {
        job?.cancel()

        job = coroutineScope.launch {
            val result: Pair<String, Boolean>? =
                withContext(Dispatchers.IO) {
                    try {
                        previewFrame.context.contentResolver.openInputStream(doc.derivedUri)?.use {
                            stream ->
                            stream.bufferedReader().use { reader ->
                                val buffer = CharArray(MAX_PREVIEW_CHARS)
                                var charsRead = 0
                                // Loop to ensure we read as close to the limit as possible
                                while (charsRead < MAX_PREVIEW_CHARS) {
                                    val read =
                                        reader.read(
                                            buffer,
                                            charsRead,
                                            MAX_PREVIEW_CHARS - charsRead,
                                        )
                                    if (read == -1) break
                                    charsRead += read
                                }
                                val text = if (charsRead == 0) "" else String(buffer, 0, charsRead)
                                val hasMore = reader.read() != -1
                                Pair(text, hasMore)
                            }
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Error reading text document: ${e.message}", e)
                        null
                    }
                }

            if (result != null) {
                val (content, hasMore) = result
                val escapedContent = content.htmlEncode()
                val fadeElement = if (hasMore) "<div class=\"fade-overlay\"></div>" else ""

                val htmlTemplate =
                    """
                        <html>
                        <head>
                            <meta name="viewport" content="width=device-width, initial-scale=1.0">
                            <style>
                                body {
                                    margin: 16px 16px 0 16px;
                                    color: black;
                                    background-color: white;
                                    display: inline-block;
                                    min-width: 100%;
                                    position: relative;
                                }
                                .fade-overlay {
                                    position: absolute;
                                    bottom: 0;
                                    width: 100%;
                                    height: 30vh;
                                    background: linear-gradient(to bottom, rgba(255, 255, 255, 0) 0%, rgba(255, 255, 255, 1) 100%);
                                    pointer-events: none;
                                }
                            </style>
                        </head>
                        <body><pre>$escapedContent</pre>$fadeElement</body>
                        </html>
                    """
                        .trimIndent()

                webView?.loadDataWithBaseURL(null, htmlTemplate, "text/html", "utf-8", null)
            } else {
                webView?.let {
                    previewFrame.removeView(it)
                    it.destroy()
                    webView = null
                }
                hideLoadingIndicator()
                onRenderFailed(doc)
            }
        }
    }
}
