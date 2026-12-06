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

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.platform.test.annotations.EnableFlags
import android.provider.DocumentsContract
import android.util.Size
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.annotation.RequiresExtension
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.FragmentTransaction
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.test.annotation.UiThreadTest
import androidx.test.espresso.matcher.ViewMatchers.hasDescendant
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.R
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.testing.TestEventListener
import com.android.documentsui.util.FlagUtils
import com.android.documentsui.util.Material3Config.Companion.getRes
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.hamcrest.Description
import org.hamcrest.Matcher
import org.hamcrest.TypeSafeMatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.kotlin.mock

@SmallTest
@EnableFlags(FLAG_USE_MATERIAL3)
@RunWith(AndroidJUnit4::class)
class FileTypeHandlerTest {
    @get:Rule val setFlags = OverrideFlagsRule()

    private lateinit var context: Context
    private lateinit var parentFrame: FrameLayout
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        context =
            ContextThemeWrapper(
                InstrumentationRegistry.getInstrumentation().targetContext,
                getRes(R.style.DocumentsDefaultTheme),
            )
        parentFrame = FrameLayout(context)
        scope = CoroutineScope(Dispatchers.Main + Job())
        assumeTrue(
            "Skipping test because FLAG_USE_PEEK_PREVIEW_RO is disabled",
            FlagUtils.isUsePeekPreviewFlagEnabled(),
        )
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun createMockPlayer(): Player {
        val mockPlayer = mock(Player::class.java)
        `when`(mockPlayer.applicationLooper).thenReturn(Looper.getMainLooper())
        `when`(mockPlayer.playbackParameters).thenReturn(PlaybackParameters.DEFAULT)
        `when`(mockPlayer.currentTimeline).thenReturn(Timeline.EMPTY)
        `when`(mockPlayer.currentTracks).thenReturn(Tracks.EMPTY)
        return mockPlayer
    }

    @Test
    @UiThreadTest
    fun testUnsupportedFileTypeHandler_renderAndClear() {
        val handler = UnsupportedFileTypeHandler(parentFrame, scope)
        // Render the "No preview" view
        handler.renderFile(/* doc= */ null)
        assertEquals(1, parentFrame.childCount)
        val view = parentFrame.getChildAt(0)
        assertTrue(view is FrameLayout)

        // Clear Peek.
        handler.clear()
        assertEquals(0, parentFrame.childCount)
    }

    @Test
    @UiThreadTest
    fun testImageTypeHandler_renderAndClear() {
        val docInfo =
            DocumentInfo().apply {
                displayName = "test.jpg"
                mimeType = "image/jpeg"
                derivedUri = Uri.parse("content://com.android.documentsui/document/test")
            }
        var imageLoaderCalled = false
        var loadedImageView: ImageView? = null
        var loadedUri: Uri? = null
        val handler =
            ImageTypeHandler(
                previewFrame = parentFrame,
                coroutineScope = scope,
                imageLoader = { iv, uri ->
                    imageLoaderCalled = true
                    loadedImageView = iv
                    loadedUri = uri
                },
            )

        // Render the file
        handler.renderFile(docInfo)
        assertTrue(imageLoaderCalled)
        assertEquals(1, parentFrame.childCount)
        val view = parentFrame.getChildAt(0)
        assertTrue(view is ImageView)
        assertEquals(view, loadedImageView)
        assertEquals(docInfo.derivedUri, loadedUri)
        assertEquals(
            context.getString(R.string.a11y_peek_image_preview, docInfo.displayName),
            parentFrame.contentDescription,
        )

        // Clear Peek
        handler.clear()
        assertEquals(0, parentFrame.childCount)
        assertEquals(null, parentFrame.contentDescription)
    }

    @Test
    @UiThreadTest
    fun testAudioAndVideoTypeHandler_renderAndClear() {
        val docInfo =
            DocumentInfo().apply {
                displayName = "test.mp4"
                mimeType = "video/mp4"
                derivedUri = Uri.parse("content://com.android.documentsui/document/test")
            }
        val mockPlayer = createMockPlayer()
        val handler = AudioAndVideoTypeHandler(parentFrame, scope, playerFactory = { mockPlayer })

        // Render the file
        handler.renderFile(docInfo)
        assertEquals(1, parentFrame.childCount)
        assertEquals(
            context.getString(R.string.a11y_peek_video_preview, docInfo.displayName),
            parentFrame.contentDescription,
        )
        assertEquals(ViewGroup.FOCUS_BEFORE_DESCENDANTS, parentFrame.descendantFocusability)

        // Clear Peek
        handler.clear()
        assertEquals(0, parentFrame.childCount)
        assertEquals(null, parentFrame.contentDescription)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, parentFrame.descendantFocusability)
        verify(mockPlayer).release()
    }

    @Test
    @RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
    fun testPdfTypeHandler_renderAndClear() {
        val docInfo =
            DocumentInfo().apply {
                displayName = "test.pdf"
                mimeType = "application/pdf"
                derivedUri = Uri.parse("content://com.android.documentsui/document/test")
            }
        val mockFm = mock(FragmentManager::class.java)
        val mockFt = mock(FragmentTransaction::class.java)
        `when`(mockFm.beginTransaction()).thenReturn(mockFt)
        `when`(mockFt.replace(anyInt(), any(Fragment::class.java))).thenReturn(mockFt)
        `when`(mockFt.remove(any(Fragment::class.java))).thenReturn(mockFt)

        val mockFragment = mock(Fragment::class.java)
        val handler =
            object :
                PdfTypeHandler(
                    previewFrame = parentFrame,
                    fm = mockFm,
                    coroutineScope = scope,
                    pdfFragmentProvider = { mockFragment },
                ) {
                val pdfUri = TestEventListener<Uri?>()

                override fun setPdfUri(uri: Uri?) {
                    pdfUri.accept(uri)
                }
            }

        // Render the file
        handler.renderFile(docInfo)

        // Verify content description is set for accessibility
        assertEquals(
            context.getString(R.string.a11y_peek_pdf_preview, docInfo.displayName),
            parentFrame.contentDescription,
        )

        handler.pdfUri.assertCalled()
        handler.pdfUri.assertLastArgument(docInfo.documentUri)

        // Verify that replace transaction was committed
        verify(mockFt).replace(eq(parentFrame.id), eq(mockFragment))
        verify(mockFt).commitNow()

        // Clear Peek
        handler.clear()
        assertEquals(null, parentFrame.contentDescription)

        // Verify fragment removal was committed
        verify(mockFt).remove(eq(mockFragment))
        verify(mockFt).commitAllowingStateLoss()
    }

    @Test
    @UiThreadTest
    fun testWebViewTypeHandler_renderAndClear_direct() {
        val docInfo =
            DocumentInfo().apply {
                displayName = "test.html"
                mimeType = "text/html"
                derivedUri = Uri.parse("content://com.android.documentsui/document/test")
            }

        val handler = WebViewTypeHandler(parentFrame, scope)

        // Render the file
        handler.renderFile(docInfo)

        // Verify WebView was instantiated and added
        assertEquals(1, parentFrame.childCount)
        val child = parentFrame.getChildAt(0)
        assertTrue(child is WebView)
        assertEquals(
            context.getString(R.string.a11y_peek_web_preview, docInfo.displayName),
            parentFrame.contentDescription,
        )

        // Clear
        handler.clear()
        assertEquals(0, parentFrame.childCount)
        assertEquals(null, parentFrame.contentDescription)
    }

    @Test
    @UiThreadTest
    fun testWebViewTypeHandler_renderSvg_direct() {
        val docInfo =
            DocumentInfo().apply {
                displayName = "test.svg"
                mimeType = "image/svg+xml"
                derivedUri = Uri.parse("content://com.android.documentsui/document/test")
            }

        val handler = WebViewTypeHandler(parentFrame, scope)

        // Render the file
        handler.renderFile(docInfo)

        // Verify WebView was instantiated and added
        assertEquals(1, parentFrame.childCount)
        val child = parentFrame.getChildAt(0)
        assertTrue(child is WebView)
        assertEquals(
            context.getString(R.string.a11y_peek_web_preview, docInfo.displayName),
            parentFrame.contentDescription,
        )

        // Clear
        handler.clear()
        assertEquals(0, parentFrame.childCount)
        assertEquals(null, parentFrame.contentDescription)
    }

    @Test
    fun testWebViewTypeHandler_renderAndClear_asyncFailure() {
        // Use a dummy content URI that cannot be resolved in the unit test context.
        // This causes openInputStream() in loadAsyncTextDocument() to throw an exception,
        // triggering the catch block and leading to a load failure.
        val docInfo =
            DocumentInfo().apply {
                displayName = "test.txt"
                mimeType = "text/plain"
                derivedUri = Uri.parse("content://com.android.documentsui/document/test")
            }

        val handler = WebViewTypeHandler(parentFrame, scope)

        // Render the file on the UI thread
        InstrumentationRegistry.getInstrumentation().runOnMainSync { handler.renderFile(docInfo) }

        // Wait up to 2 seconds for the background task to fail and inflate the "No preview" screen
        waitUntilExists(
            parentFrame,
            withContentDescription(context.getString(R.string.peek_no_preview)),
        )
    }

    private fun waitUntilExists(
        parent: ViewGroup,
        matcher: Matcher<View>,
        timeoutMs: Long = 2000,
    ): View {
        val startTime = System.currentTimeMillis()
        var view: View? = null
        while (view == null && System.currentTimeMillis() - startTime < timeoutMs) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                view = findView(parent, matcher)
            }
            if (view == null) {
                Thread.sleep(50)
            }
        }
        assertNotNull("Timed out waiting for view matching $matcher to exist", view)
        return view!!
    }

    private fun findView(view: View, matcher: Matcher<View>): View? {
        if (matcher.matches(view)) {
            return view
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                val found = findView(child, matcher)
                if (found != null) {
                    return found
                }
            }
        }
        return null
    }

    private fun matchesWebViewLoaded(htmlSupplier: () -> String?): Matcher<View> {
        return object : TypeSafeMatcher<View>() {
            override fun describeTo(description: Description?) {
                description?.appendText("WebView with loaded html")
            }

            override fun matchesSafely(item: View?): Boolean {
                return item is WebView && htmlSupplier() != null
            }
        }
    }

    @Test
    @UiThreadTest
    fun testWebViewTypeHandler_webViewSettingsAndOverrides() {
        val docInfo =
            DocumentInfo().apply {
                displayName = "test.html"
                mimeType = "text/html"
                derivedUri = Uri.parse("content://com.android.documentsui/document/test")
            }

        val handler = WebViewTypeHandler(parentFrame, scope)

        // Render the file
        handler.renderFile(docInfo)

        // Verify WebView was instantiated and added
        assertEquals(1, parentFrame.childCount)
        val webView = parentFrame.getChildAt(0) as WebView
        assertEquals(
            context.getString(R.string.a11y_peek_web_preview, docInfo.displayName),
            parentFrame.contentDescription,
        )

        // Verify custom settings
        val settings = webView.settings
        assertFalse(settings.allowFileAccess)
        assertFalse(settings.allowFileAccessFromFileURLs)
        assertFalse(settings.allowUniversalAccessFromFileURLs)
        assertTrue(settings.blockNetworkLoads)
        @Suppress("DEPRECATION") assertFalse(settings.saveFormData)
        assertFalse(settings.javaScriptEnabled)

        // Verify key dispatching overrides: DPAD navigation keys are NOT consumed (return false)
        val dpadDown = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        val dpadUp = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)
        val dpadLeft = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)
        val dpadRight = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)

        assertFalse(webView.dispatchKeyEvent(dpadDown))
        assertFalse(webView.dispatchKeyEvent(dpadUp))
        assertFalse(webView.dispatchKeyEvent(dpadLeft))
        assertFalse(webView.dispatchKeyEvent(dpadRight))

        // Verify pointer icon resolution: always returns default type icon
        val motionEvent = MotionEvent.obtain(0, 0, MotionEvent.ACTION_HOVER_MOVE, 0f, 0f, 0)
        val defaultIcon = PointerIcon.getSystemIcon(context, PointerIcon.TYPE_DEFAULT)
        assertEquals(defaultIcon, webView.onResolvePointerIcon(motionEvent, 0))
    }

    @Test
    fun testUnsupportedFileTypeHandler_thumbnailFallbackSuccess() {
        val mockResolver = mock(ContentResolver::class.java)
        val testContext =
            object :
                ContextThemeWrapper(
                    InstrumentationRegistry.getInstrumentation().targetContext,
                    getRes(R.style.DocumentsDefaultTheme),
                ) {
                override fun getContentResolver(): ContentResolver {
                    return mockResolver
                }
            }

        val docInfo =
            DocumentInfo().apply {
                displayName = "Google Doc"
                mimeType = "application/vnd.google-apps.document"
                derivedUri = Uri.parse("content://com.android.documentsui/document/test")
                flags = DocumentsContract.Document.FLAG_SUPPORTS_THUMBNAIL
            }

        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        `when`(mockResolver.loadThumbnail(eq(docInfo.derivedUri!!), any(Size::class.java), any()))
            .thenReturn(bitmap)

        val localParentFrame = FrameLayout(testContext)
        val handler = UnsupportedFileTypeHandler(localParentFrame, scope)

        InstrumentationRegistry.getInstrumentation().runOnMainSync { handler.renderFile(docInfo) }

        // Wait up to 2 seconds for the background task to fail and inflate the "No preview" screen
        waitUntilExists(
            localParentFrame,
            withContentDescription(
                testContext.getString(R.string.a11y_peek_thumbnail_preview, docInfo.displayName)
            ),
        )
    }

    @Test
    fun testUnsupportedFileTypeHandler_thumbnailFallbackFailure() {
        val mockResolver = mock(ContentResolver::class.java)
        val testContext =
            object :
                ContextThemeWrapper(
                    InstrumentationRegistry.getInstrumentation().targetContext,
                    getRes(R.style.DocumentsDefaultTheme),
                ) {
                override fun getContentResolver(): ContentResolver {
                    return mockResolver
                }
            }

        val docInfo =
            DocumentInfo().apply {
                displayName = "Google Doc"
                mimeType = "application/vnd.google-apps.document"
                derivedUri = Uri.parse("content://com.android.documentsui/document/test")
                flags = DocumentsContract.Document.FLAG_SUPPORTS_THUMBNAIL
            }

        // Stub to throw exception on thumbnail load
        `when`(mockResolver.loadThumbnail(eq(docInfo.derivedUri!!), any(Size::class.java), any()))
            .thenThrow(RuntimeException("Thumbnail load failure"))

        val localParentFrame = FrameLayout(testContext)
        val handler = UnsupportedFileTypeHandler(localParentFrame, scope)

        InstrumentationRegistry.getInstrumentation().runOnMainSync { handler.renderFile(docInfo) }

        // Wait up to 2 seconds for the background task to fail and inflate the "No preview" screen
        waitUntilExists(
            localParentFrame,
            withContentDescription(
                testContext.getString(R.string.a11y_peek_no_preview, docInfo.displayName)
            ),
        )
    }

    @Test
    fun testImageTypeHandler_getExtraMetadataTitle() {
        val handler = ImageTypeHandler(parentFrame, scope)
        val title = handler.getExtraMetadataTitle(context)
        assertEquals(context.getString(R.string.peek_metadata_image_info_title), title)
    }

    @Test
    @UiThreadTest
    fun testAudioAndVideoTypeHandler_getExtraMetadataTitle() {
        val audioDoc =
            DocumentInfo().apply {
                displayName = "test.mp3"
                mimeType = "audio/mpeg"
                derivedUri = Uri.parse("content://com.android.documentsui/document/audio_test")
            }
        val mockPlayer1 = createMockPlayer()
        val audioHandler =
            AudioAndVideoTypeHandler(parentFrame, scope, playerFactory = { mockPlayer1 })
        audioHandler.renderFile(audioDoc)
        assertEquals(
            context.getString(R.string.peek_metadata_audio_info_title),
            audioHandler.getExtraMetadataTitle(context),
        )
        audioHandler.clear()

        val videoDoc =
            DocumentInfo().apply {
                displayName = "test.mp4"
                mimeType = "video/mp4"
                derivedUri = Uri.parse("content://com.android.documentsui/document/video_test")
            }
        val mockPlayer2 = createMockPlayer()
        val videoHandler =
            AudioAndVideoTypeHandler(parentFrame, scope, playerFactory = { mockPlayer2 })
        videoHandler.renderFile(videoDoc)
        assertEquals(
            context.getString(R.string.peek_metadata_video_info_title),
            videoHandler.getExtraMetadataTitle(context),
        )
        videoHandler.clear()
    }

    @Test
    fun testFileTypeHandlerFactory_createsCorrectHandlers() {
        val factory = FileTypeHandlerFactory()
        val mockFm = mock(FragmentManager::class.java)

        val imageDoc =
            DocumentInfo().apply {
                displayName = "test.jpg"
                mimeType = "image/jpeg"
                derivedUri = Uri.parse("content://com.android.documentsui/document/test")
            }
        assertTrue(factory.createHandler(imageDoc, parentFrame, mockFm, scope) is ImageTypeHandler)

        val videoDoc =
            DocumentInfo().apply {
                displayName = "test.mp4"
                mimeType = "video/mp4"
                derivedUri = Uri.parse("content://com.android.documentsui/document/test")
            }
        assertTrue(
            factory.createHandler(videoDoc, parentFrame, mockFm, scope) is AudioAndVideoTypeHandler
        )

        val textDoc =
            DocumentInfo().apply {
                displayName = "test.txt"
                mimeType = "text/plain"
                derivedUri = Uri.parse("content://com.android.documentsui/document/test")
            }
        assertTrue(factory.createHandler(textDoc, parentFrame, mockFm, scope) is WebViewTypeHandler)

        val unknownDoc =
            DocumentInfo().apply {
                displayName = "test.bin"
                mimeType = "application/octet-stream"
                derivedUri = Uri.parse("content://com.android.documentsui/document/test")
            }
        assertTrue(
            factory.createHandler(unknownDoc, parentFrame, mockFm, scope)
                is UnsupportedFileTypeHandler
        )
    }

    @Test
    fun testPdfTypeHandler_getExtraMetadataTitle() {
        val handler = PdfTypeHandler(parentFrame, mock<FragmentManager>(), scope)
        assertEquals(
            context.getString(R.string.peek_metadata_pdf_info_title),
            handler.getExtraMetadataTitle(context),
        )
    }

    @Test
    fun testLoadingIndicator_showAndHide() {
        val handler =
            object : FileTypeHandler(parentFrame, scope) {
                override fun renderFile(doc: DocumentInfo?) {
                    showLoadingIndicator(delayMs = 0)
                }

                fun triggerHide() {
                    hideLoadingIndicator()
                }
            }

        // Initially no children
        assertEquals(0, parentFrame.childCount)

        // Show the loading indicator and verify it is added
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            handler.renderFile(null)
            assertEquals(1, parentFrame.childCount)
            val child = parentFrame.getChildAt(0)
            assertTrue(child is ImageView)
        }

        // Hide the loading indicator and verify it is removed
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            handler.triggerHide()
            assertEquals(0, parentFrame.childCount)
        }
    }

    @Test
    fun testWebViewTypeHandler_textCapping_lessThanMaxChars() {
        val testFile = File(context.cacheDir, "test_less.txt")
        testFile.writeText("line1\nline2\nline3\nline4\nline5")

        val docInfo =
            DocumentInfo().apply {
                displayName = "test_less.txt"
                mimeType = "text/plain"
                derivedUri = Uri.fromFile(testFile)
            }

        var loadedHtml: String? = null
        val handler =
            object : WebViewTypeHandler(parentFrame, scope) {
                override fun createWebView(): WebView {
                    return object : WebView(context) {
                        override fun loadDataWithBaseURL(
                            baseUrl: String?,
                            data: String,
                            mimeType: String?,
                            encoding: String?,
                            historyUrl: String?,
                        ) {
                            loadedHtml = data
                            super.loadDataWithBaseURL(baseUrl, data, mimeType, encoding, historyUrl)
                        }
                    }
                }
            }

        InstrumentationRegistry.getInstrumentation().runOnMainSync { handler.renderFile(docInfo) }

        // Wait for the background coroutine to finish reading stream and loading data
        waitUntilExists(parentFrame, hasDescendant(matchesWebViewLoaded { loadedHtml }))

        // Verify loaded HTML contains the text but NO fade-overlay
        assertNotNull(loadedHtml)
        assertTrue(loadedHtml!!.contains("line1"))
        assertTrue(loadedHtml!!.contains("line5"))
        assertFalse(loadedHtml!!.contains("class=\"fade-overlay\""))

        // Cleanup
        testFile.delete()
    }

    @Test
    fun testWebViewTypeHandler_textCapping_moreThanMaxChars() {
        val testFile = File(context.cacheDir, "test_more.txt")
        val textContent = "a".repeat(50_005)
        testFile.writeText(textContent)

        val docInfo =
            DocumentInfo().apply {
                displayName = "test_more.txt"
                mimeType = "text/plain"
                derivedUri = Uri.fromFile(testFile)
            }

        var loadedHtml: String? = null
        val handler =
            object : WebViewTypeHandler(parentFrame, scope) {
                override fun createWebView(): WebView {
                    return object : WebView(context) {
                        override fun loadDataWithBaseURL(
                            baseUrl: String?,
                            data: String,
                            mimeType: String?,
                            encoding: String?,
                            historyUrl: String?,
                        ) {
                            loadedHtml = data
                            super.loadDataWithBaseURL(baseUrl, data, mimeType, encoding, historyUrl)
                        }
                    }
                }
            }

        InstrumentationRegistry.getInstrumentation().runOnMainSync { handler.renderFile(docInfo) }

        // Wait for the background coroutine to finish reading stream and loading data
        waitUntilExists(parentFrame, hasDescendant(matchesWebViewLoaded { loadedHtml }))

        // Verify loaded HTML contains the first 50000 characters but NOT the characters after
        // 50000,
        // and contains fade-overlay
        assertNotNull(loadedHtml)
        assertTrue(loadedHtml!!.contains("a".repeat(50_000)))
        assertFalse(loadedHtml!!.contains("a".repeat(50_001)))
        assertTrue(loadedHtml!!.contains("class=\"fade-overlay\""))

        // Cleanup
        testFile.delete()
    }
}
