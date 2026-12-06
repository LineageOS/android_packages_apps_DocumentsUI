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

package com.android.documentsui.clipping

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.PersistableBundle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.DocumentsAccess
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.DocumentStack
import com.android.documentsui.flags.Flags
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.services.FileOperationService
import com.android.documentsui.services.FileOperations
import com.android.documentsui.testing.ClipDatas
import com.android.documentsui.testing.TestEventListener
import com.android.documentsui.testing.TestProvidersAccess
import java.util.concurrent.Executor
import org.junit.Assert
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@RunWith(AndroidJUnit4::class)
@SmallTest
class RuntimeDocumentClipperTest {

    @get:Rule val overrideFlagsRule = OverrideFlagsRule()

    @get:Rule var folder: TemporaryFolder = TemporaryFolder()

    private lateinit var clipper: RuntimeDocumentClipper
    private lateinit var context: Context
    private lateinit var pref: SharedPreferences

    private lateinit var storage: ClipStorage

    private val callbackListener = TestEventListener<Int>()
    private val callback =
        FileOperations.Callback { status, _, _ -> callbackListener.accept(status) }
    private lateinit var clipboard: ClipboardManager
    private lateinit var docsAccess: DocumentsAccess
    private lateinit var bgExecutor: Executor
    private lateinit var mainExecutor: Executor

    @Before
    fun setUp() {
        pref =
            InstrumentationRegistry.getInstrumentation()
                .targetContext
                .getSharedPreferences("pref", 0)
        val clipDir = ClipStorage.prepareStorage(folder.getRoot())
        storage = ClipStorage(clipDir, pref)

        context = Mockito.mock(Context::class.java)
        clipboard = Mockito.mock(ClipboardManager::class.java)
        docsAccess = Mockito.mock(DocumentsAccess::class.java)
        bgExecutor = Executor { it.run() }
        mainExecutor = Executor { it.run() }
        clipper = RuntimeDocumentClipper(context, storage, clipboard, bgExecutor, mainExecutor)
    }

    @Test
    fun testWhenOpTypeIndeterminableOperationIsRejected() {
        val stack = DocumentStack()

        val description = ClipDescription("", emptyArray<String>())
        val clipData = ClipDatas.createTestClipData(description)

        clipper.copyFromClipData(stack, clipData, docsAccess, callback)
        callbackListener.assertLastArgument(FileOperations.Callback.STATUS_REJECTED)
    }

    @Test
    fun testImagePastedOnClipboardWithNoOperationTypeIsRejected() {
        val stack = DocumentStack()

        val description = ClipDescription("", emptyArray<String>())

        // This extras is present on a clipboard with an image attached, however, it doesn't contain
        // the operation type that we use to determine a copy / move operation. An empty bundle is
        // fine here as the operation type will not be found and go to default and still reject.
        description.extras = PersistableBundle()
        val clipData = ClipDatas.createTestClipData(description)

        clipper.copyFromClipData(stack, clipData, docsAccess, callback)
        callbackListener.assertLastArgument(FileOperations.Callback.STATUS_REJECTED)
    }

    @Test
    fun testImagePastedOnClipboardWithUnknownOperationTypeIsRejected() {
        val stack = DocumentStack()

        val description = ClipDescription("", emptyArray<String>())

        // The opType is out of bounds. This will throw an exception and get caught when trying to
        // use FileOperationService.build(), which gets bubbled up to a rejected status.
        description.extras = PersistableBundle().apply { putInt("clipper:opType", 9999) }
        val clipData = ClipDatas.createTestClipData(description)

        clipper.copyFromClipData(stack, clipData, docsAccess, callback)
        callbackListener.assertLastArgument(FileOperations.Callback.STATUS_REJECTED)
    }

    fun testCopyFromClipDataSameSourceAndDestFolder(expectedStatus: Int) {
        val destDoc = DocumentInfo()
        destDoc.derivedUri = TestProvidersAccess.HAMMY.uri
        destDoc.mimeType = Document.MIME_TYPE_DIR
        destDoc.flags = destDoc.flags or Document.FLAG_DIR_SUPPORTS_CREATE
        val stack = DocumentStack(TestProvidersAccess.HAMMY, destDoc)
        val description = ClipDescription("", emptyArray<String>())

        // Provide the same source and destination folder in the clip data and stack so that the
        // move operation is expectedStatus.
        description.extras =
            PersistableBundle().apply {
                putString("clipper:srcParent", destDoc.documentUri.toString())
                putInt("clipper:opType", FileOperationService.OPERATION_MOVE)
            }
        val mockItem = Mockito.mock(ClipData.Item::class.java)
        whenever(mockItem.uri).thenReturn("some-uri".toUri())
        val clipData = ClipDatas.createTestClipData(description, listOf(mockItem))

        clipper.copyFromClipData(stack, clipData, docsAccess, callback)
        callbackListener.assertLastArgument(expectedStatus)
    }

    @Test
    @DisableFlags(Flags.FLAG_USE_MATERIAL3)
    fun testCopyFromClipDataSameSourceAndDestFolder_UseMaterial3Off() {
        testCopyFromClipDataSameSourceAndDestFolder(FileOperations.Callback.STATUS_REJECTED)
    }

    @Test
    @EnableFlags(Flags.FLAG_USE_MATERIAL3)
    fun testCopyFromClipDataSameSourceAndDestFolder_UseMaterial3On() {
        testCopyFromClipDataSameSourceAndDestFolder(FileOperations.Callback.STATUS_ACCEPTED)
    }

    @Test
    fun testCopyFromClipDataMoveOpClearClipData() {
        val destDoc = DocumentInfo()
        destDoc.derivedUri = TestProvidersAccess.HAMMY.uri
        destDoc.mimeType = Document.MIME_TYPE_DIR
        destDoc.flags = destDoc.flags or Document.FLAG_DIR_SUPPORTS_CREATE
        val stack = DocumentStack(TestProvidersAccess.HAMMY, destDoc)
        val description = ClipDescription("", emptyArray<String>())

        // Provide a different source to the destination in the clip data and stack  so that a move
        // operation can be performed and the clipboard will be cleared as a result.
        description.extras =
            PersistableBundle().apply {
                putString("clipper:srcParent", TestProvidersAccess.HOME.uri.toString())
                putInt("clipper:opType", FileOperationService.OPERATION_MOVE)
            }
        val mockItem = Mockito.mock(ClipData.Item::class.java)
        whenever(mockItem.uri).thenReturn("some-uri".toUri())
        val clipData = ClipDatas.createTestClipData(description, listOf(mockItem))

        clipper.copyFromClipData(stack, clipData, docsAccess, callback)
        callbackListener.assertLastArgument(FileOperations.Callback.STATUS_ACCEPTED)
        verify(clipboard).clearPrimaryClip()
    }

    @Test
    @EnableFlags(Flags.FLAG_HOMESCREEN_FILE_OPERATIONS_CONTENTPROVIDER)
    fun testCopyFromClipData_invalidDestinationAuthority_isRejected() {
        val destDoc = DocumentInfo()
        destDoc.derivedUri = TestProvidersAccess.HAMMY.uri
        destDoc.mimeType = Document.MIME_TYPE_DIR
        destDoc.flags = destDoc.flags or Document.FLAG_DIR_SUPPORTS_CREATE
        val stack = DocumentStack(TestProvidersAccess.HAMMY, destDoc)
        val description = ClipDescription("", emptyArray<String>())

        description.extras =
            PersistableBundle().apply {
                putInt("clipper:opType", FileOperationService.OPERATION_COPY)
                putString(
                    ClipperSupportedDestination.EXTRA_SUPPORTED_DESTINATION_AUTHORITY,
                    "auth1",
                )
            }
        val clipData = ClipDatas.createTestClipData(description)

        clipper.copyFromClipData(stack, clipData, docsAccess, callback)
        callbackListener.assertLastArgument(FileOperations.Callback.STATUS_REJECTED)
    }

    @Test
    fun testMediaStoreUriIsConverted() {
        val destDoc = DocumentInfo()
        destDoc.derivedUri = TestProvidersAccess.HAMMY.uri
        destDoc.mimeType = Document.MIME_TYPE_DIR
        destDoc.flags = destDoc.flags or Document.FLAG_DIR_SUPPORTS_CREATE
        val stack = DocumentStack(TestProvidersAccess.HAMMY, destDoc)

        val description = ClipDescription("", emptyArray<String>())

        val mockItem = Mockito.mock(ClipData.Item::class.java)
        val mediaStoreUri = "content://media/external/images/media/123".toUri()
        whenever(mockItem.uri).thenReturn(mediaStoreUri)
        val clipData = ClipDatas.createTestClipData(description, listOf(mockItem))

        val documentUri =
            "content://com.android.providers.media.documents/document/image%3A123".toUri()
        whenever(docsAccess.getDocumentUri(mediaStoreUri)).thenReturn(documentUri)
        whenever(docsAccess.isDocumentUri(documentUri)).thenReturn(true)

        clipper.copyFromClipData(stack, clipData, docsAccess, callback)
        callbackListener.assertLastArgument(FileOperations.Callback.STATUS_ACCEPTED)
    }

    @Test
    fun testHasItemsToPaste_nullPrimaryClip_returnsFalse() {
        whenever(clipboard.hasPrimaryClip()).thenReturn(true)
        whenever(clipboard.primaryClip).thenReturn(null)

        Assert.assertFalse(clipper.hasItemsToPaste())
    }

    @Test
    fun testCopyFromClipData_rewriteClipDataReturnsNull_rejected() {
        val stack = DocumentStack()

        val description = ClipDescription("", emptyArray<String>())

        val mockItem = Mockito.mock(ClipData.Item::class.java)
        val uri = "some-uri".toUri()
        whenever(mockItem.uri).thenReturn(uri)
        val clipData = ClipDatas.createTestClipData(description, listOf(mockItem))

        whenever(docsAccess.isDocumentUri(uri)).thenReturn(false)

        clipper.copyFromClipData(stack, clipData, docsAccess, callback)
        callbackListener.assertLastArgument(FileOperations.Callback.STATUS_REJECTED)
    }
}
