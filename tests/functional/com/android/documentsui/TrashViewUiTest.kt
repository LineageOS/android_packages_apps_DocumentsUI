/*
 * Copyright (C) 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.documentsui

import android.content.Context
import android.icu.text.MessageFormat
import android.os.Build
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.provider.MediaStore
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.StubProvider.ROOT_0_ID
import com.android.documentsui.files.FilesActivity
import com.android.documentsui.flags.Flags
import com.android.documentsui.rules.DisableAnimationsRule
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.rules.TestFilesRule
import com.android.modules.utils.build.SdkLevel
import java.util.Locale
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * UI tests for verifying the functionality of the Trash view, including moving items to trash,
 * viewing them, and using the "Empty Trash" feature.
 */
@LargeTest
@EnableFlags(Flags.FLAG_ENABLE_TRASH_FLOW_RO, Flags.FLAG_USE_MATERIAL3)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
class TrashViewUiTest : ActivityTestJunit4<FilesActivity>() {

    @get:Rule val setFlags = OverrideFlagsRule()

    @get:Rule val checkFlagsRule: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()
    @get:Rule val disableAnimationsRule = DisableAnimationsRule()
    var trashTitle = ""

    @get:Rule
    val mTestFilesRule: TestFilesRule =
        TestFilesRule().createTestFiles { docsHelper: DocumentsProviderHelper ->
            createTempFiles(docsHelper)
        }

    @Before
    @Throws(Exception::class)
    fun setUpTest() {
        if (SdkLevel.isAtLeastR()) {
            MediaStore.waitForIdle(context!!.contentResolver)
        }
        trashTitle = context!!.getString(R.string.root_trash)

        setNotificationAccess(true)
    }

    /**
     * Creates a temporary directory and populates it with test files.
     *
     * @param docsHelper The helper for interacting with the document provider.
     */
    private fun createTempFiles(docsHelper: DocumentsProviderHelper) {
        val root = docsHelper.getRoot(ROOT_0_ID)
        val dirUri = docsHelper.createFolder(root.documentId, TestFilesRule.DIR_NAME_1)
        val prefix = "file-${System.nanoTime()}-"

        for (i in 0 until TEST_FILE_COUNT) {
            val fileName = "$prefix$i.txt"
            docsHelper.createDocument(dirUri, "text/plain", fileName)
        }
    }

    /**
     * Verifies that when files are moved to the trash, they correctly appear in the Trash view and
     * the "Empty Trash" banner is displayed.
     */
    @Test
    fun testMoveToTrashDisplaysItemsInTrashView() {
        val trashedFileNames = moveFilesToTrash()

        switchRoot(trashTitle)

        trashedFileNames.forEach { bots.directory.waitForDocument(it) }
    }

    /**
     * Verifies that clicking the "Empty trash now" button and confirming the dialog permanently
     * deletes all items from the trash.
     */
    @Test
    fun testEmptyTrashPermanentlyDeletesAllItems() {
        val trashedFileNames = moveFilesToTrash()
        switchRoot(trashTitle)

        // First, check that the trashed files are visible in the UI.
        trashedFileNames.forEach { bots.directory.waitForDocument(it) }

        // Then, ensure the "Empty Trash" banner is visible.
        bots.main.assertEmptyTrashBannerIsVisible()

        // Check that the "Empty Trash" button is enabled.
        bots.main.assertEmptyTrashNowButtonEnabled(true)

        // Trigger the "Empty Trash" flow and confirm.
        bots.main.clickEmptyTrashNowButton()
        device!!.waitForIdle()
        bots.main.clickDialogOkButton(false)
        device!!.waitForIdle()

        // Verify that the previously trashed files are now gone.
        trashedFileNames.forEach { bots.directory.waitUntilDocumentDoesNotExist(it) }

        // Verify that the empty trash banner is completely removed.
        bots.main.assertEmptyTrashBannerDoesNotExist()
    }

    /** Tests that permanently deleting selected items from the Trash view works correctly. */
    @Test
    fun testTrashPermanentlyDeleteItem() {
        val trashedFileNames = moveFilesToTrash()
        switchRoot(trashTitle)

        // First, check that the trashed files are visible in the UI.
        trashedFileNames.forEach { bots.directory.waitForDocument(it) }

        // Select the first two files to permanently delete.
        val filesToPermanentlyDelete = trashedFileNames.take(2)
        filesToPermanentlyDelete.forEachIndexed { index, fileName ->
            bots.directory.selectDocument(fileName, index + 1)
        }

        // Click the permanent delete button in the toolbar.
        bots.main.clickToolbarItem(R.id.action_menu_delete)
        device!!.waitForIdle()

        // Confirm the permanent delete dialog.
        bots.main.clickDialogOkButton(false)
        device!!.waitForIdle()

        // Verify that the selected files are now gone.
        filesToPermanentlyDelete.forEach { bots.directory.waitUntilDocumentDoesNotExist(it) }

        // Verify that the remaining files are still in the trash.
        val remainingFiles = trashedFileNames.drop(2)
        remainingFiles.forEach { bots.directory.waitForDocument(it) }
    }

    /** Tests permanently deleting items from within a trashed folder. */
    @Test
    fun testPermanentlyDeleteItemsFromTrashedFolder() {
        val trashedFolderName = moveFolderToTrash()
        switchRoot(trashTitle)

        // Open the trashed folder.
        bots.navigation.openFolder(trashedFolderName, mActivityScenario)
        device!!.waitForIdle()

        val dirDocumentId =
            mDocsHelper!!
                .getAllTrashItems(ROOT_0_ID)
                .first { it.displayName == trashedFolderName }
                .documentId
        val documents = mDocsHelper!!.listChildren(dirDocumentId)
        val trashedFileNames = documents.map { it.displayName }
        assert(trashedFileNames.size == TEST_FILE_COUNT) {
            "Expected $TEST_FILE_COUNT files in the folder, but found ${trashedFileNames.size}"
        }

        // Check that the files are visible inside the folder.
        trashedFileNames.forEach { bots.directory.waitForDocument(it) }

        // Select the first two files to permanently delete.
        val filesToPermanentlyDelete = trashedFileNames.take(2)
        filesToPermanentlyDelete.forEachIndexed { index, fileName ->
            bots.directory.selectDocument(fileName, index + 1)
        }

        // Click the permanent delete button in the toolbar.
        bots.main.clickToolbarItem(R.id.action_menu_delete)
        device!!.waitForIdle()

        // Confirm the permanent delete dialog.
        bots.main.clickDialogOkButton(false)
        device!!.waitForIdle()

        // Verify that the selected files are now gone from the folder.
        filesToPermanentlyDelete.forEach { bots.directory.waitUntilDocumentDoesNotExist(it) }

        // Verify that the remaining files are still in the folder.
        val remainingFiles = trashedFileNames.drop(2)
        remainingFiles.forEach { bots.directory.waitForDocument(it) }

        // Go back to the trash root and verify the folder is still there.
        device!!.pressBack()
        device!!.waitForIdle()
        bots.directory.waitForDocument(trashedFolderName)
    }

    /** Tests that restoring selected items from the Trash view works correctly. */
    @Test
    fun testRestoreFromTrash() {
        // This test relies on the force_material3 config value being true in the out of process
        // FileOperationService which invokes RestoreJob, which we cannot easily force from test.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.resources.getBoolean(R.bool.force_material3))

        val trashedFileNames = moveFilesToTrash()
        switchRoot(trashTitle)

        // First, check that the trashed files are visible in the UI.
        trashedFileNames.forEach { bots.directory.waitForDocument(it) }

        // Select the first two files to restore.
        val filesToRestore = trashedFileNames.take(2)
        filesToRestore.forEachIndexed { index, fileName ->
            bots.directory.selectDocument(fileName, index + 1)
        }

        // Click the restore button in the toolbar.
        bots.main.clickActionItem("Restore")
        device!!.waitForIdle()

        // Verify that the selected files are now gone from the trash.
        filesToRestore.forEach { bots.directory.waitUntilDocumentDoesNotExist(it) }

        // Verify that the remaining files are still in the trash.
        val remainingFiles = trashedFileNames.drop(2)
        remainingFiles.forEach { bots.directory.waitForDocument(it) }

        // Go back to the original directory and verify the files are restored.
        switchRoot(ROOT_0_ID)
        bots.navigation.openFolder(TestFilesRule.DIR_NAME_1, mActivityScenario)
        filesToRestore.forEach { bots.directory.waitForDocument(it) }
    }

    /** Verifies that opening a file from within a trashed folder shows the restore dialog. */
    @Test
    fun testRestoreFileFromTrashedFolder() {
        // This test relies on the force_material3 config value being true in the out of process
        // FileOperationService which invokes RestoreJob, which we cannot easily force from test.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.resources.getBoolean(R.bool.force_material3))

        val trashedFolderName = moveFolderToTrash()
        switchRoot(trashTitle)

        // Open the trashed folder.
        bots.navigation.openFolder(trashedFolderName, mActivityScenario)
        device!!.waitForIdle()

        val dirDocumentId =
            mDocsHelper!!
                .getAllTrashItems(ROOT_0_ID)
                .first { it.displayName == trashedFolderName }
                .documentId
        val documents = mDocsHelper!!.listChildren(dirDocumentId)
        val trashedFileNames = documents.map { it.displayName }
        assert(trashedFileNames.isNotEmpty()) { "Trashed folder should not be empty" }

        // Select the first two files to restore.
        val filesToRestore = trashedFileNames.take(2)
        filesToRestore.forEachIndexed { index, fileName ->
            bots.directory.selectDocument(fileName, index + 1)
        }

        // Click the restore button in the toolbar.
        bots.main.clickActionItem("Restore")

        // Verify that the selected files are now gone from the trash.
        filesToRestore.forEach { bots.directory.waitUntilDocumentDoesNotExist(it) }

        // Verify that the remaining files are still in the trash.
        val remainingFiles = trashedFileNames.drop(2)
        remainingFiles.forEach { bots.directory.waitForDocument(it) }

        // Go back to the original directory and verify the files are restored.
        switchRoot(ROOT_0_ID)
        bots.navigation.openFolder(trashedFolderName, mActivityScenario)
        filesToRestore.forEach { bots.directory.waitForDocument(it) }
    }

    /** Verifies that attempting to open a trashed item shows a dialog to restore it. */
    @Test
    fun testOpenTrashedItemShowsRestoreDialog() {
        // This test relies on the force_material3 config value being true in the out of process
        // FileOperationService which invokes RestoreJob, which we cannot easily force from test.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.resources.getBoolean(R.bool.force_material3))

        val trashedFileNames = moveFilesToTrash()
        switchRoot(trashTitle)

        // Check that the trashed files are visible in the UI.
        trashedFileNames.forEach { bots.directory.waitForDocument(it) }

        // Attempt to open the first trashed file.
        bots.directory.openDocument(trashedFileNames.first())
        device!!.waitForIdle()

        // Verify that the restore dialog is shown.
        val title = getFormattedString(context, R.string.file_open_in_trash_dialog_title)
        val description = getFormattedString(context, R.string.file_open_in_trash_dialog_message)
        bots.main.assertDialogTitle(title)
        bots.main.assertDialogMessage(description)

        // Click "Cancel" and ensure the file remains in the trash.
        bots.main.clickDialogCancelButton(false)
        bots.main.waitForDialogToDisappear()
        device!!.waitForIdle()

        // Attempt to open the file again.
        bots.directory.openDocument(trashedFileNames.first())
        device!!.waitForIdle()

        // This time, click "Restore file".
        bots.main.clickDialogOkButton(false)
        device!!.waitForIdle()

        // Verify that the file is no longer in the trash.
        bots.directory.waitUntilDocumentDoesNotExist(trashedFileNames.first())

        // Verify that the file is now back in its original location.
        switchRoot(ROOT_0_ID)
        bots.navigation.openFolder(TestFilesRule.DIR_NAME_1, mActivityScenario)
        bots.directory.waitForDocument(trashedFileNames.first())
    }

    /** Verifies that opening a file from within a trashed folder shows the restore dialog. */
    @Test
    fun testOpenItemFromTrashedFolderShowsRestoreDialog() {
        // This test relies on the force_material3 config value being true in the out of process
        // FileOperationService which invokes RestoreJob, which we cannot easily force from test.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.resources.getBoolean(R.bool.force_material3))

        val trashedFolderName = moveFolderToTrash()
        switchRoot(trashTitle)

        // Open the trashed folder.
        bots.navigation.openFolder(trashedFolderName, mActivityScenario)
        device!!.waitForIdle()

        val dirDocumentId =
            mDocsHelper!!
                .getAllTrashItems(ROOT_0_ID)
                .first { it.displayName == trashedFolderName }
                .documentId
        val documents = mDocsHelper!!.listChildren(dirDocumentId)
        val trashedFileNames = documents.map { it.displayName }
        assert(trashedFileNames.isNotEmpty()) { "Trashed folder should not be empty" }

        val fileToOpen = trashedFileNames.first()

        // Attempt to open the file.
        bots.directory.openDocument(fileToOpen)
        device!!.waitForIdle()

        // Verify that the restore dialog is shown.
        val title = getFormattedString(context, R.string.file_open_in_trash_dialog_title)
        val description = getFormattedString(context, R.string.file_open_in_trash_dialog_message)
        bots.main.assertDialogTitle(title)
        bots.main.assertDialogMessage(description)

        // Click "Cancel" and ensure the file is still in the folder.
        bots.main.clickDialogCancelButton(false)
        bots.main.waitForDialogToDisappear()
        device!!.waitForIdle()

        // Attempt to open the file again.
        bots.directory.openDocument(fileToOpen)
        device!!.waitForIdle()

        // This time, click "Restore file".
        bots.main.clickDialogOkButton(false)
        device!!.waitForIdle()

        // Verify the file is no longer in the trashed folder.
        bots.directory.waitUntilDocumentDoesNotExist(fileToOpen)

        // Go back to the trash root. The folder should still be there.
        device!!.pressBack()
        bots.directory.waitForDocument(trashedFolderName)

        // Now, check that the restored file is in its original location.
        switchRoot(ROOT_0_ID)
        bots.navigation.openFolder(TestFilesRule.DIR_NAME_1, mActivityScenario)
        bots.directory.waitForDocument(fileToOpen)
    }

    /**
     * Verifies that restoring a file from the hidden .trash-storage directory works correctly. This
     * test reproduces the scenario in b/475737649 where restoration from the hidden directory fails
     * to physically move files back, despite reporting success.
     */
    @Test
    fun testRestoreFromHiddenTrashStorage() {
        // This test relies on the force_material3 config value being true in the out of process
        // FileOperationService which invokes RestoreJob, which we cannot easily force from test.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.resources.getBoolean(R.bool.force_material3))

        val trashedFileNames = moveFilesToTrash()

        // Navigate to the hidden .trash-storage directory within the root.
        switchRoot(ROOT_0_ID)
        device!!.waitForIdle()
        // Enable "Show hidden files" from the overflow menu to reveal hidden folders.
        bots.main.showHiddenFilesIfNeeded()
        bots.navigation.openFolder(".trash-storage", mActivityScenario)

        // Navigate into the subfolder corresponding to the original parent directory.
        // For this test environment, the files are moved from DIR_NAME_1.
        bots.navigation.openFolder(TestFilesRule.DIR_NAME_1, mActivityScenario)
        device!!.waitForIdle()

        // Identify the trashed file and verify it is present in the hidden folder.
        val fileToRestore = trashedFileNames.first()
        bots.directory.waitForDocument(fileToRestore)

        // Select the file and click "Restore" from the menu.
        bots.directory.selectDocument(fileToRestore, 1)
        bots.main.clickActionItem("Restore")
        device!!.waitForIdle()

        // Verify that the file is physically removed from the hidden trash folder.
        bots.directory.waitUntilDocumentDoesNotExist(fileToRestore)

        // Navigate back to the original directory and verify the file is restored.
        switchRoot(ROOT_0_ID)
        bots.navigation.openFolder(TestFilesRule.DIR_NAME_1, mActivityScenario)
        bots.directory.waitForDocument(fileToRestore)
    }

    /** Verifies that the sort header visibility is correct across Trash and normal roots. */
    @Test
    fun testSortHeaderVisibility_TrashAndNormalRoots() {
        // Material 3 is required for recursive folder deletion in the background service
        // process, which cannot inherit programmatic flag overrides from the test.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.resources.getBoolean(R.bool.force_material3))

        // Normal root with content -> Visible
        switchRoot(ROOT_0_ID)
        bots.main.switchToListMode()
        bots.sort.assertHeaderShow()

        // Move the test folder to trash
        moveFolderToTrash()
        device!!.waitForIdle()

        // Normal root is now empty -> Still Visible
        bots.sort.assertHeaderShow()

        // Trash root now has content -> Visible
        switchRoot(trashTitle)
        device!!.waitForIdle()
        bots.main.switchToListMode()
        bots.sort.assertHeaderShow()

        // Empty the trash
        switchRoot(trashTitle)
        device!!.waitForIdle()
        bots.main.clickEmptyTrashNowButton()
        device!!.waitForIdle()
        bots.main.clickDialogOkButton(false)
        device!!.waitForIdle()

        // Wait for the directory list to reload
        bots.main.waitForTrashIsEmptyMessage()

        // Trash root is empty again -> Hidden
        bots.sort.assertHeaderHide()

        // Normal root is still empty -> Still Visible
        switchRoot(ROOT_0_ID)
        bots.main.switchToListMode()
        bots.sort.assertHeaderShow()
    }

    /**
     * Navigates into the test directory, selects a subset of files, and moves them to the trash.
     *
     * @return A list of filenames that were moved to the trash.
     */
    @Throws(Exception::class)
    private fun moveFilesToTrash(): List<String> {
        switchRoot(ROOT_0_ID)
        bots.navigation.openFolder(TestFilesRule.DIR_NAME_1, mActivityScenario)

        val rootInfo = mDocsHelper!!.getRoot(ROOT_0_ID)
        val dirDocumentId =
            mDocsHelper!!.findDocument(rootInfo.documentId, TestFilesRule.DIR_NAME_1)!!.documentId
        val documents = mDocsHelper!!.listChildren(dirDocumentId)
        assert(documents.size == TEST_FILE_COUNT) { "Documents size should be $TEST_FILE_COUNT" }

        val filesToTrash = documents.take(3).map { it.displayName }

        filesToTrash.forEach { bots.directory.waitForDocument(it) }

        filesToTrash.forEachIndexed { index, fileName ->
            bots.directory.selectDocument(fileName, index + 1)
        }

        bots.main.clickToolbarItem(R.id.action_menu_move_to_trash)
        device!!.waitForIdle()

        return filesToTrash
    }

    private fun getFormattedString(context: Context, resId: Int, count: Int = 1): String {
        val formatArgs = mapOf("count" to count)
        return MessageFormat(context.getString(resId), Locale.getDefault()).format(formatArgs)
    }

    /**
     * Moves the test directory and all its contents to the trash.
     *
     * @return The name of the folder moved to the trash.
     */
    @Throws(Exception::class)
    private fun moveFolderToTrash(): String {
        switchRoot(ROOT_0_ID)
        device!!.waitForIdle()

        // Select and move the entire directory to the trash.
        bots.directory.selectDocument(TestFilesRule.DIR_NAME_1, 1)
        bots.main.clickToolbarItem(R.id.action_menu_move_to_trash)

        bots.directory.waitUntilDocumentDoesNotExist(TestFilesRule.DIR_NAME_1)

        device!!.waitForIdle()

        return TestFilesRule.DIR_NAME_1
    }

    companion object {
        private const val TEST_FILE_COUNT = 10
    }
}
