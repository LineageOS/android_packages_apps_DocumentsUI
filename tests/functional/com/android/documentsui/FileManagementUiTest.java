/*
 * Copyright (C) 2015 The Android Open Source Project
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

package com.android.documentsui;

import static com.android.documentsui.StubProvider.ROOT_0_ID;
import static com.android.documentsui.StubProvider.ROOT_1_ID;
import static com.android.documentsui.util.FlagUtils.isUseMaterial3FlagEnabled;

import static org.junit.Assert.assertEquals;

import android.graphics.Point;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.platform.test.annotations.DesktopTest;
import android.platform.test.annotations.EnableFlags;
import android.view.KeyEvent;

import androidx.test.filters.LargeTest;
import androidx.test.uiautomator.UiObject;

import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.base.RootInfo;
import com.android.documentsui.files.FilesActivity;
import com.android.documentsui.filters.HugeLongTest;
import com.android.documentsui.flags.Flags;
import com.android.documentsui.rules.OverrideFlagsRule;
import com.android.documentsui.rules.TestFilesRule;
import com.android.modules.utils.build.SdkLevel;

import org.junit.Rule;
import org.junit.Test;

import java.util.List;

@LargeTest
public class FileManagementUiTest extends ActivityTestJunit4<FilesActivity> {

    @Rule public final OverrideFlagsRule mOverrideFlagsRule = new OverrideFlagsRule();

    @Rule
    public final TestFilesRule mTestFilesRule =
            new TestFilesRule()
                    .createTestFiles(
                            (docsHelper) -> {
                                final RootInfo root = docsHelper.getRoot(ROOT_0_ID);
                                final Uri dir1 =
                                        docsHelper.createFolder(root, TestFilesRule.DIR_NAME_1);
                                docsHelper.createFolder(dir1, "ChildDir1");
                                docsHelper.createDocument(root, "text/plain", "file0.log");
                                docsHelper.createDocument(root, "image/png", "file1.png");
                                docsHelper.createDocument(root, "text/csv", "file2.csv");
                                docsHelper.createDocument(root, "text/plain", "anotherFile0.log");
                                docsHelper.createDocument(root, "text/plain", "poodles.text");
                            });

    @Test
    @EnableFlags(Flags.FLAG_USE_MATERIAL3)
    public void testCreateDirectory() throws Exception {
        // Disable the root notification because it triggers root list update which then triggers
        // the fragment recreation, which impacts the focus behavior.
        Bundle bundle = new Bundle();
        bundle.putBoolean(StubProvider.EXTRA_ENABLE_ROOT_NOTIFICATION, false);
        mDocsHelper.configure(null, bundle);

        final String newFolderName = "Kung fu Panda";
        bots.main.clickToolbarOverflowItem(context.getString(R.string.menu_create_dir));
        device.waitForIdle();

        bots.main.setDialogText(newFolderName);
        device.waitForIdle();

        // Pressing enter to commit the new folder creation and close the dialog.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_ENTER);

        bots.directory.waitForDocument(newFolderName);

        // Focus the newly created directory on S/T doesn't work reliably somehow, the
        // requestFocus() returns false on both versions. Wrapping the requestFocus() call inside
        // view.post() fixes the issue on S, but still fail on T, hence we only check U+ here.
        if (SdkLevel.isAtLeastU()) {
            bots.directory.assertDocumentHasFocus(newFolderName);
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_USE_MATERIAL3)
    public void testCreateDirectoryTrimTrailingSpaces() throws Exception {
        // Disable the root notification because it triggers root list update which then triggers
        // the fragment recreation, which impacts the focus behavior.
        Bundle bundle = new Bundle();
        bundle.putBoolean(StubProvider.EXTRA_ENABLE_ROOT_NOTIFICATION, false);
        mDocsHelper.configure(null, bundle);

        final String newFolderName = "Kung fu Panda  ";
        bots.main.clickToolbarOverflowItem(context.getString(R.string.menu_create_dir));
        device.waitForIdle();

        bots.main.setDialogText(newFolderName);
        device.waitForIdle();

        // Pressing enter to commit the new folder creation and close the dialog.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_ENTER);

        String trimmedName = newFolderName.trim();
        bots.directory.waitForDocument(trimmedName);

        // Focus the newly created directory on S/T doesn't work reliably somehow, the
        // requestFocus() returns false on both versions. Wrapping the requestFocus() call inside
        // view.post() fixes the issue on S, but still fail on T, hence we only check U+ here.
        if (SdkLevel.isAtLeastU()) {
            bots.directory.assertDocumentHasFocus(trimmedName);
        }
    }

    @Test
    public void testDeleteDocument() throws Exception {
        bots.directory.selectDocument("file1.png", 1);
        device.waitForIdle();
        bots.keyboard.performDeleteAction();

        bots.main.clickDialogOkButton(/* closeSoftKeyboard */ false);
        device.waitForIdle();

        bots.directory.waitUntilDocumentDoesNotExist("file1.png");
    }

    @HugeLongTest
    @Test
    public void testKeyboard_CutDocument() throws Exception {
        bots.directory.selectDocument("file1.png", 1);
        device.waitForIdle();
        bots.keyboard.pressKey(KeyEvent.KEYCODE_X, KeyEvent.META_CTRL_ON);

        device.waitForIdle();

        if (isUseMaterial3FlagEnabled()) {
            // file1.png is still selected.
            bots.directory.assertSelection(1);
        }

        // Keep using the old openRoot. The copy action triggers a system popup and a DocsUI
        // snackbar. The new openRoot is too fast and ends up clicking on the popup/snackbar.
        bots.roots.openRoot(ROOT_1_ID);
        bots.keyboard.pressKey(KeyEvent.KEYCODE_V, KeyEvent.META_CTRL_ON);
        bots.directory.waitForDocument("file1.png");

        switchRoot(ROOT_0_ID);
        bots.directory.waitUntilDocumentDoesNotExist("file1.png");
    }

    @DesktopTest(cujs = {"b/434068359"})
    @HugeLongTest
    @Test
    public void testKeyboard_CopyDocument() throws Exception {
        bots.directory.selectDocument("file1.png", 1);
        device.waitForIdle();
        bots.keyboard.pressKey(KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_ON);

        device.waitForIdle();

        if (isUseMaterial3FlagEnabled()) {
            // file1.png is still selected.
            bots.directory.assertSelection(1);
        }

        // Keep using the old openRoot. The copy action triggers a system popup and a DocsUI
        // snackbar. The new openRoot is too fast and ends up clicking on the popup/snackbar.
        bots.roots.openRoot(ROOT_1_ID);
        bots.keyboard.pressKey(KeyEvent.KEYCODE_V, KeyEvent.META_CTRL_ON);

        bots.directory.waitForDocument("file1.png");

        switchRoot(ROOT_0_ID);
        bots.directory.waitForDocument("file1.png");
    }

    @HugeLongTest
    @Test
    public void testKeyboard_PasteDocumentWhileSelectionActive() throws Exception {
        bots.directory.selectDocument("file1.png", 1);
        bots.keyboard.pressKey(KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_ON);

        if (isUseMaterial3FlagEnabled()) {
            bots.directory.clearSelection();
        }

        bots.navigation.openFolder("Dir1", mActivityScenario);
        bots.directory.selectDocument("ChildDir1", 1);

        bots.keyboard.pressKey(KeyEvent.KEYCODE_V, KeyEvent.META_CTRL_ON);
        device.waitForIdle();

        bots.directory.waitForDocument("file1.png");
    }

    @Test
    public void testDeleteDocument_Cancel() throws Exception {
        bots.directory.selectDocument("file1.png", 1);
        device.waitForIdle();
        bots.keyboard.performDeleteAction();

        bots.main.clickDialogCancelButton(/* closeSoftKeyboard */ false);

        bots.directory.waitForDocument("file1.png");
    }

    @HugeLongTest
    @Test
    public void testKeyboard_CopyAllDocuments() throws Exception {
        final Uri test = mDocsHelper.createFolder(rootDir0, "test");
        final Uri target = mDocsHelper.createFolder(rootDir0, "target");
        String nameOfLastFile = "";
        int numFiles = 5;
        for (int i = 0; i < 5; ++i) {
            final String name = i + ".txt";
            final Uri doc =
                    mDocsHelper.createDocument(test, "text/plain", name);
            mDocsHelper.writeDocument(doc, Integer.toString(i).getBytes());
            nameOfLastFile = nameOfLastFile.compareTo(name) < 0 ? name : nameOfLastFile;
        }

        // Use keyboard shortcuts in place of manually clicking/tapping to copy all documents.
        bots.navigation.openFolder("test", mActivityScenario);
        bots.directory.waitForDocument("0.txt");
        bots.keyboard.pressKey(
                KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_LEFT_ON | KeyEvent.META_CTRL_ON);
        bots.keyboard.pressKey(
                KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_LEFT_ON | KeyEvent.META_CTRL_ON);

        switchRoot(ROOT_0_ID);

        // Do not use openDocument here as it can select target instead of opening it.
        bots.navigation.openFolder("target", mActivityScenario);

        bots.directory.pasteFilesFromClipboard();

        // Check all documents exist.
        for (int i = 0; i < 5; ++i) {
            final String name = i + ".txt";
            bots.directory.waitForDocument(name);
        }

        // Check the expected number of documents are listed.
        List<DocumentInfo> children = mDocsHelper.listChildren(target, -1);
        assertEquals(numFiles, children.size());
    }

    @EnableFlags(Flags.FLAG_USE_MATERIAL3)
    @HugeLongTest
    @Test
    // This test is not redundant.
    // It is required to confirm that the option menu do not steal focus
    // from documentsui which would cause ClipboardService to fail.
    public void testContextMenu_CopyPasteDocument() throws Exception {
        String fileName = "file1.png";
        bots.directory.rightClickDocument(fileName);
        bots.menu.clickMenuItem(context.getString(R.string.menu_copy_to_clipboard));

        device.waitForIdle();
        switchRoot(ROOT_1_ID);

        // Right click empty area to paste.
        UiObject dirList = bots.directory.findDocumentsList();
        Rect bounds = dirList.getVisibleBounds();
        // Right click in the middle of the list. In ROOT_1 it should be empty initially.
        bots.directory.rightClick(new Point(bounds.centerX(), bounds.centerY()));
        bots.menu.clickMenuItem(context.getString(R.string.menu_paste_from_clipboard));

        // Validate that document exists in both the destination and source location
        bots.directory.waitForDocument(fileName);
        switchRoot(ROOT_0_ID);
        bots.directory.waitForDocument(fileName);
    }
}
