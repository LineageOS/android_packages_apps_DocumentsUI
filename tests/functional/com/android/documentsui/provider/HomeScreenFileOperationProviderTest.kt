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
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.icu.text.MessageFormat
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.DeadObjectException
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Parcel
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.provider.DocumentsContract
import android.view.KeyEvent
import androidx.core.content.IntentCompat
import androidx.core.os.BundleCompat
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.AndroidJUnit4
import com.android.documentsui.DocumentsProviderHelper
import com.android.documentsui.R
import com.android.documentsui.StubProvider
import com.android.documentsui.base.Providers.HOME_SCREEN_SHORTCUT_TITLE
import com.android.documentsui.base.Providers.ROOT_ID_DEVICE
import com.android.documentsui.base.RootInfo
import com.android.documentsui.base.UserId
import com.android.documentsui.flags.Flags.FLAG_HOMESCREEN_FILE_OPERATIONS_CONTENTPROVIDER
import com.android.documentsui.services.FileOperationService
import com.android.documentsui.services.JobProgress
import com.google.common.truth.Truth.assertThat
import java.util.ArrayList
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import junit.framework.Assert.assertNotNull
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
@RequiresFlagsEnabled(FLAG_HOMESCREEN_FILE_OPERATIONS_CONTENTPROVIDER)
class HomeScreenFileOperationProviderTest {

    @get:Rule val checkFlags = DeviceFlagsValueProvider.createCheckFlagsRule()

    private lateinit var context: Context
    private lateinit var provider: HomeScreenFileOperationProvider
    private lateinit var storageHelper: DocumentsProviderHelper
    private lateinit var remoteHelper: DocumentsProviderHelper
    private lateinit var storageRoot: RootInfo
    private lateinit var remoteRoot: RootInfo
    private lateinit var homeScreenFolderUri: Uri
    private lateinit var homeScreenDocId: String
    private lateinit var remoteSourceDirUri: Uri
    private lateinit var storageSourceDirUri: Uri
    private lateinit var destDirUri: Uri
    private lateinit var tempDirUri: Uri

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        provider = HomeScreenFileOperationProvider()
        provider.attachInfo(context, null)

        storageHelper = DocumentsProviderHelper.setupStorageAuthorityDocsHelper(context)
        remoteHelper =
            DocumentsProviderHelper(
                UserId.DEFAULT_USER,
                StubProvider.DEFAULT_AUTHORITY,
                context,
                StubProvider.DEFAULT_AUTHORITY,
            )

        storageRoot = storageHelper.getRoot(ROOT_ID_DEVICE)
        remoteRoot = remoteHelper.getRoot(StubProvider.ROOT_0_ID)

        val homeScreenDir =
            storageHelper.findDocument(storageRoot.documentId, HOME_SCREEN_SHORTCUT_TITLE)
        homeScreenFolderUri =
            homeScreenDir?.derivedUri
                ?: storageHelper.createFolder(storageRoot, HOME_SCREEN_SHORTCUT_TITLE)
        homeScreenDocId = DocumentsContract.getDocumentId(homeScreenFolderUri)

        remoteSourceDirUri =
            remoteHelper.findDocument(remoteRoot.documentId, SOURCE_DIR)?.derivedUri
                ?: remoteHelper.createFolder(remoteRoot, SOURCE_DIR)
        storageSourceDirUri =
            storageHelper.findDocument(homeScreenFolderUri, SOURCE_DIR)?.derivedUri
                ?: storageHelper.createFolder(homeScreenFolderUri, SOURCE_DIR)
        destDirUri =
            storageHelper.findDocument(homeScreenFolderUri, DEST_DIR)?.derivedUri
                ?: storageHelper.createFolder(homeScreenFolderUri, DEST_DIR)
        tempDirUri =
            storageHelper.findDocument(homeScreenFolderUri, TEMP_DIR)?.derivedUri
                ?: storageHelper.createFolder(homeScreenFolderUri, TEMP_DIR)
    }

    @After
    fun tearDown() {
        // StubProvider doesn't do recursive delete
        remoteHelper.listChildren(remoteSourceDirUri).forEach { doc ->
            remoteHelper.deleteDocument(doc.derivedUri)
        }
        remoteHelper.deleteDocument(remoteSourceDirUri)
        storageHelper.deleteDocument(storageSourceDirUri)
        storageHelper.deleteDocument(destDirUri)
        storageHelper.deleteDocument(tempDirUri)
    }

    @Test
    fun testCopyToHomeScreen() {
        val numFiles = 5
        val uris = createTestFiles(remoteHelper, remoteSourceDirUri, "test_file", numFiles)

        val extras = Bundle().apply { putParcelableArrayList(ARG_URIS, uris) }
        val finishData = executeAndAwaitFinish(METHOD_COPY, DEST_DIR, extras)

        for (i in 0 until numFiles) {
            storageHelper.assertHasFile(destDirUri, "test_file_$i.txt")
        }

        val receivedSourceUris = finishData.getCreatedSourceUris()
        val receivedDestinationUris = finishData.getCreatedUris()

        assertThat(receivedSourceUris).hasSize(numFiles)
        assertThat(receivedDestinationUris).hasSize(numFiles)
        for (i in 0 until numFiles) {
            assertThat(receivedSourceUris!![i]).isEqualTo(uris[i])
            assertThat(receivedDestinationUris!![i]).isNotNull()
        }
    }

    @Test
    fun testMoveToHomeScreen() {
        val numFiles = 3
        val uris = createTestFiles(remoteHelper, remoteSourceDirUri, "test_file", numFiles)

        val extras = Bundle().apply { putParcelableArrayList(ARG_URIS, uris) }
        val finishData = executeAndAwaitFinish(METHOD_MOVE, DEST_DIR, extras)

        storageHelper.assertChildCount(destDirUri, numFiles)
        for (i in 0 until numFiles) {
            storageHelper.assertHasFile(destDirUri, "test_file_$i.txt")
        }

        remoteHelper.assertChildCount(remoteSourceDirUri, 0)

        assertThat(finishData.getCreatedSourceUris()).hasSize(numFiles)
        assertThat(finishData.getCreatedUris()).hasSize(numFiles)
    }

    @Test
    fun testCallbackDeadObjectException_stopsCollection() {
        val numFiles = 5
        val uris = createTestFiles(remoteHelper, remoteSourceDirUri, "test_file", numFiles)

        // Special case: we need a dead binder, so we don't use executeAndAwaitFinish
        var transactCount = 0
        val deadBinder =
            object : Binder() {
                override fun onTransact(
                    code: Int,
                    data: Parcel,
                    reply: Parcel?,
                    flags: Int,
                ): Boolean {
                    transactCount++
                    throw DeadObjectException()
                }
            }

        val extras =
            Bundle().apply {
                putParcelableArrayList(ARG_URIS, uris)
                putParcelable(ARG_CALLBACK, Messenger(deadBinder))
            }

        provider.call(METHOD_COPY, DEST_DIR, extras)

        // Since the callback is dead, we must poll the destination
        var allCopied = false
        for (i in 0 until 30) {
            if (storageHelper.listChildren(destDirUri).size == 5) {
                allCopied = true
                break
            }
            Thread.sleep(500)
        }

        assertThat(allCopied).isTrue()
        assertThat(transactCount).isEqualTo(1)
    }

    @Test
    fun testMoveOrCopyToHomeScreen_Copy() {
        val numFiles = 2
        val uris = createTestFiles(remoteHelper, remoteSourceDirUri, "test_file", numFiles)

        val extras = Bundle().apply { putParcelableArrayList(ARG_URIS, uris) }
        executeAndAwaitFinish(METHOD_MOVE_OR_COPY, DEST_DIR, extras)

        for (i in 0 until numFiles) {
            storageHelper.assertHasFile(destDirUri, "test_file_$i.txt")
        }

        remoteHelper.assertChildCount(remoteSourceDirUri, numFiles)
    }

    @Test
    fun testMoveOrCopyToHomeScreen_Move() {
        val numFiles = 2
        val uris = createTestFiles(storageHelper, storageSourceDirUri, "test_file", numFiles)

        val extras = Bundle().apply { putParcelableArrayList(ARG_URIS, uris) }
        executeAndAwaitFinish(METHOD_MOVE_OR_COPY, DEST_DIR, extras)

        for (i in 0 until numFiles) {
            storageHelper.assertHasFile(destDirUri, "test_file_$i.txt")
        }

        storageHelper.assertChildCount(storageSourceDirUri, 0)
    }

    @Test
    fun testMoveOrCopyToHomeScreen_Mixed() {
        val uris =
            ArrayList<Uri>().apply {
                addAll(createTestFiles(remoteHelper, remoteSourceDirUri, "remote", 1))
                addAll(createTestFiles(storageHelper, storageSourceDirUri, "storage", 1))
            }

        val extras = Bundle().apply { putParcelableArrayList(ARG_URIS, uris) }
        executeAndAwaitFinish(METHOD_MOVE_OR_COPY, DEST_DIR, extras)

        storageHelper.assertHasFile(destDirUri, "remote_0.txt")
        storageHelper.assertHasFile(destDirUri, "storage_0.txt")

        // Verify that it was a copy, not a move
        remoteHelper.assertChildCount(remoteSourceDirUri, 1)
        storageHelper.assertChildCount(storageSourceDirUri, 1)
    }

    @Test
    fun testMoveOrCopyToHomeScreen_RemoteToLocal_WithCtrlStaysCopy() {
        val numFiles = 2
        val uris = createTestFiles(remoteHelper, remoteSourceDirUri, "test_file", numFiles)

        val extras =
            Bundle().apply {
                putParcelableArrayList(ARG_URIS, uris)
                putInt(ARG_META_STATE, KeyEvent.META_CTRL_ON)
            }
        executeAndAwaitFinish(METHOD_MOVE_OR_COPY, DEST_DIR, extras)

        for (i in 0 until numFiles) {
            storageHelper.assertHasFile(destDirUri, "test_file_$i.txt")
        }

        remoteHelper.assertChildCount(remoteSourceDirUri, numFiles)
    }

    @Test
    fun testMoveOrCopyToHomeScreen_LocalToLocal_WithCtrlTogglesToCopy() {
        val numFiles = 2
        val uris = createTestFiles(storageHelper, storageSourceDirUri, "test_file", numFiles)

        val extras =
            Bundle().apply {
                putParcelableArrayList(ARG_URIS, uris)
                putInt(ARG_META_STATE, KeyEvent.META_CTRL_ON)
            }
        executeAndAwaitFinish(METHOD_MOVE_OR_COPY, DEST_DIR, extras)

        for (i in 0 until numFiles) {
            storageHelper.assertHasFile(destDirUri, "test_file_$i.txt")
        }

        storageHelper.assertChildCount(storageSourceDirUri, numFiles)
    }

    @Test
    fun testMoveToHomeScreen_nullSubdirectory() {
        val uris = createTestFiles(remoteHelper, remoteSourceDirUri, "test_file", 1)

        try {
            val extras = Bundle().apply { putParcelableArrayList(ARG_URIS, uris) }
            val finishData = executeAndAwaitFinish(METHOD_MOVE, null, extras)

            val movedFile = storageHelper.findDocument(homeScreenFolderUri, "test_file_0.txt")
            assertNotNull("File should have been moved to the home screen", movedFile)
        } finally {
            // Manually delete the test file since we only automatically delete test directories,
            // not files on the root of homescreen.
            storageHelper.findDocument(homeScreenFolderUri, "test_file_0.txt").let {
                storageHelper.deleteDocument(it.derivedUri)
            }
        }
    }

    @Test
    fun testCopyToHomeScreen_populatesMappingsOnFinish() {
        val numFiles = 10
        val uris = createTestFiles(remoteHelper, remoteSourceDirUri, "test_file", numFiles)

        val extras = Bundle().apply { putParcelableArrayList(ARG_URIS, uris) }
        val progressLatch = CountDownLatch(1)
        var progressMappingsReceived = false

        val finishData =
            executeAndAwaitFinish(METHOD_COPY, DEST_DIR, extras) { data ->
                if (
                    !data.getCreatedSourceUris().isNullOrEmpty() &&
                        !data.getCreatedUris().isNullOrEmpty()
                ) {
                    progressMappingsReceived = true
                }
                progressLatch.countDown()
            }

        // Wait for at least one progress message
        assertThat(progressLatch.await(10, TimeUnit.SECONDS)).isTrue()
        assertThat(progressMappingsReceived).isFalse()

        assertThat(finishData.getCreatedSourceUris()).hasSize(numFiles)
        assertThat(finishData.getCreatedUris()).hasSize(numFiles)
    }

    @Test
    fun testCopyToHomeScreen_mappingsContainMediaStoreUris() {
        val uris = createTestFiles(remoteHelper, remoteSourceDirUri, "test_file", 1)

        val extras = Bundle().apply { putParcelableArrayList(ARG_URIS, uris) }
        val finishData = executeAndAwaitFinish(METHOD_COPY, DEST_DIR, extras)

        assertThat(finishData.getCreatedSourceUris()!![0]).isEqualTo(uris[0])
        // Destination URI should be a MediaStore URI, not an ExternalStorageProvider URI
        assertThat(finishData.getCreatedUris()!![0].authority).isEqualTo("media")
    }

    @Test
    fun testMoveToHomeScreen_HomescreenFolderToItself_viaTempDir_isPrevented() {
        val uris = arrayListOf(homeScreenFolderUri)

        val extras =
            Bundle().apply {
                putParcelableArrayList(ARG_URIS, uris)
                putString(ARG_FINAL_DESTINATION, null)
            }
        val returnData = provider.call(METHOD_MOVE, "temp_dir", extras)

        assertThat(returnData!!.getBoolean(RET_SUCCESS)).isFalse()
    }

    @Test
    fun testMoveToHomeScreen_ViaTempDir_displaysFinalDestination() {
        val uris = createTestFiles(remoteHelper, remoteSourceDirUri, "test_file", 1)

        val progressLatch = CountDownLatch(1)
        var receivedDestination: String? = null

        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (FileOperationService.ACTION_PROGRESS == intent.action) {
                        val progresses =
                            IntentCompat.getParcelableArrayListExtra(
                                intent,
                                FileOperationService.EXTRA_PROGRESS,
                                JobProgress::class.java,
                            ) ?: return

                        progresses.forEach { progress ->
                            if (progress.homescreenDestination?.title == DEST_DIR) {
                                receivedDestination = progress.homescreenDestination?.title
                                progressLatch.countDown()
                            }
                        }
                    }
                }
            }

        val filter = IntentFilter(FileOperationService.ACTION_PROGRESS)
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)

        try {
            val extras = Bundle().apply { putParcelableArrayList(ARG_URIS, uris) }
            val finishData =
                executeAndAwaitFinish(METHOD_MOVE, TEMP_DIR, extras, finalDestination = DEST_DIR)

            assertThat(progressLatch.await(10, TimeUnit.SECONDS)).isTrue()
            assertThat(receivedDestination).isEqualTo(DEST_DIR)
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    @Test
    fun testCopyToHomeScreen_virtualFilesIncreaseSkippedCount() {
        val testUri = remoteHelper.createFolder(remoteSourceDirUri, "test_skipped")
        remoteHelper.createVirtualFile(
            remoteRoot,
            "/$SOURCE_DIR/test_skipped/virtual.sth",
            "virtual/mime-type",
            byteArrayOf(1, 2, 3),
            "application/pdf",
        )

        val uris = arrayListOf(testUri)
        val extras = Bundle().apply { putParcelableArrayList(ARG_URIS, uris) }
        val finishData = executeAndAwaitFinish(METHOD_COPY, DEST_DIR, extras)

        assertThat(finishData.getInt("skippedFilesCount")).isEqualTo(1)

        val expectedMessage =
            MessageFormat(
                    context.getString(R.string.copy_completed_with_skipped),
                    Locale.getDefault(),
                )
                .format(mapOf("count" to 1))
        assertThat(finishData.getString("warningMessage")).isEqualTo(expectedMessage)
    }

    private fun createTestFiles(
        helper: DocumentsProviderHelper,
        parent: Uri,
        prefix: String,
        count: Int,
    ): ArrayList<Uri> {
        val uris = ArrayList<Uri>()
        for (i in 0 until count) {
            val name = "${prefix}_$i.txt"
            uris.add(helper.createDocument(parent, "text/plain", name))
        }
        return uris
    }

    private fun executeAndAwaitFinish(
        method: String,
        arg: String?,
        extras: Bundle,
        finalDestination: String? = arg,
        timeout: Long = 30,
        onProgress: ((Bundle) -> Unit)? = null,
    ): Bundle {
        extras.putString(ARG_FINAL_DESTINATION, finalDestination ?: "")
        val finishLatch = CountDownLatch(1)
        var finishData: Bundle? = null
        val callback =
            Messenger(
                object : Handler(Looper.getMainLooper()) {
                    override fun handleMessage(msg: Message) {
                        when (msg.what) {
                            CB_MSG_PROGRESS -> onProgress?.invoke(msg.data)
                            CB_MSG_FINISH -> {
                                finishData = msg.data
                                finishLatch.countDown()
                            }
                        }
                    }
                }
            )
        extras.putParcelable(ARG_CALLBACK, callback)
        provider.call(method, arg, extras)
        assertThat(finishLatch.await(timeout, TimeUnit.SECONDS)).isTrue()
        return finishData!!
    }

    private fun Bundle.getCreatedSourceUris(): ArrayList<Uri>? =
        BundleCompat.getParcelableArrayList(this, CB_ARG_CREATED_SOURCE_URIS, Uri::class.java)

    private fun Bundle.getCreatedUris(): ArrayList<Uri>? =
        BundleCompat.getParcelableArrayList(this, CB_ARG_CREATED_URIS, Uri::class.java)

    private fun Bundle.getFailedUris(): ArrayList<Uri>? =
        BundleCompat.getParcelableArrayList(this, CB_ARG_FAILED_URIS, Uri::class.java)

    companion object {
        private const val SOURCE_DIR = "test_source"
        private const val DEST_DIR = "test_dest"
        private const val TEMP_DIR = "test_temp"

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
        private const val CB_MSG_PROGRESS = 1
        private const val CB_MSG_FINISH = 2
    }
}
