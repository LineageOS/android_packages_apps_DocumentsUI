/*
 * Copyright (C) 2016 The Android Open Source Project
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
import static com.android.documentsui.flags.Flags.FLAG_DESKTOP_FILE_HANDLING_RO;
import static com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3;
import static com.android.documentsui.flags.Flags.FLAG_USE_NEW_OPEN_WITH;
import static com.android.documentsui.flags.Flags.FLAG_ZIP_NG_RO;

import android.graphics.Point;
import android.graphics.Rect;
import android.net.Uri;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.view.KeyEvent;

import androidx.annotation.StringRes;
import androidx.test.filters.LargeTest;

import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.base.RootInfo;
import com.android.documentsui.files.FilesActivity;
import com.android.documentsui.rules.OverrideFlagsRule;
import com.android.documentsui.rules.TestFilesRule;
import com.android.documentsui.util.FileUtils;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

@LargeTest
public class ContextMenuUiTest extends ActivityTestJunit4<FilesActivity> {
    private static final @StringRes int EXTRACT = R.string.menu_extract_here;
    private static final @StringRes int BROWSE = R.string.menu_browse;
    private static final @StringRes int SHARE = R.string.menu_share;
    private static final @StringRes int OPEN = R.string.menu_open;
    private static final @StringRes int OPEN_WITH = R.string.menu_open_with;
    private static final @StringRes int CUT = R.string.menu_cut_to_clipboard;
    private static final @StringRes int COPY = R.string.menu_copy_to_clipboard;
    private static final @StringRes int RENAME = R.string.menu_rename;
    private static final @StringRes int DELETE_FOREVER = R.string.menu_permanently_delete;
    private static final @StringRes int OPEN_IN_NEW_WINDOW = R.string.menu_open_in_new_window;
    private static final @StringRes int SELECT_ALL = R.string.menu_select_all;
    private static final @StringRes int NEW_FOLDER = R.string.menu_create_dir;

    @Rule
    public final OverrideFlagsRule mOverrideFlagsRule = new OverrideFlagsRule();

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
                                docsHelper.createDocument(root, "application/zip", "archive.zip");
                                docsHelper.createDocument(root, "text/plain", "anotherFile0.log");
                                docsHelper.createDocument(root, "text/plain", "poodles.text");
                            });

    // Menu items and whether they should be visible.
    private Map<Integer, Boolean> mMenuItems;

    @Before
    public void setUpTest() {
        bots.roots.closeDrawer();
        mMenuItems = new HashMap<>();

        mMenuItems.put(EXTRACT, false);
        mMenuItems.put(BROWSE, false);
        mMenuItems.put(SHARE, false);
        mMenuItems.put(OPEN, false);
        mMenuItems.put(OPEN_WITH, false);
        mMenuItems.put(CUT, false);
        mMenuItems.put(COPY, false);
        mMenuItems.put(RENAME, false);
        mMenuItems.put(DELETE_FOREVER, false);
        mMenuItems.put(OPEN_IN_NEW_WINDOW, false);
        mMenuItems.put(SELECT_ALL, false);
        mMenuItems.put(NEW_FOLDER, false);
    }

    private int[] shouldBeVisibleItems() {
        return mMenuItems.entrySet().stream()
                .filter(item -> item.getValue().booleanValue())
                .mapToInt(Map.Entry::getKey)
                .toArray();
    }

    private int[] shouldBeGoneItems() {
        return mMenuItems.entrySet().stream()
                .filter(item -> !item.getValue().booleanValue())
                .mapToInt(Map.Entry::getKey)
                .toArray();
    }

    @Test
    @DisableFlags({FLAG_DESKTOP_FILE_HANDLING_RO})
    public void testContextMenu_onFile() {
        mMenuItems.put(SHARE, true);
        mMenuItems.put(OPEN, false);
        mMenuItems.put(OPEN_WITH, true);
        mMenuItems.put(CUT, true);
        mMenuItems.put(COPY, true);
        mMenuItems.put(RENAME, true);
        mMenuItems.put(DELETE_FOREVER, true);

        bots.directory.rightClickDocument("file1.png");
        bots.menu.assertListMenuItemsVisibleAndEnabled(shouldBeVisibleItems());
        bots.menu.assertListMenuItemsGone(shouldBeGoneItems());
    }

    /*
     * Test files with <2 opening apps don't get open-with when file handling flag is enabled but
     * new open-with is disabled.
     *
     * PNGs usually have 2+ opening apps. This test is repeated with CSV below.
     */
    @Test
    @EnableFlags({FLAG_DESKTOP_FILE_HANDLING_RO})
    @DisableFlags({FLAG_USE_NEW_OPEN_WITH})
    public void testContextMenu_onFilePngDesktop_oldOpenWith() throws Exception {
        RootInfo root = mDocsHelper.getRoot(ROOT_0_ID);
        DocumentInfo doc = mDocsHelper.findFile(root.documentId, "file1.png");
        int pngOpeningApps = FileUtils.countOpeningApps(doc, context.getPackageManager());

        mMenuItems.put(SHARE, true);
        mMenuItems.put(OPEN, true);
        // On desktop, "open with" is only shown when the file has multiple opening apps.
        // Ideally we would mock this, but we can't in these functional tests.
        mMenuItems.put(OPEN_WITH, pngOpeningApps > 1);
        mMenuItems.put(CUT, true);
        mMenuItems.put(COPY, true);
        mMenuItems.put(RENAME, true);
        mMenuItems.put(DELETE_FOREVER, true);

        bots.directory.rightClickDocument("file1.png");
        bots.menu.assertListMenuItemsVisibleAndEnabled(shouldBeVisibleItems());
        bots.menu.assertListMenuItemsGone(shouldBeGoneItems());
    }

    /*
     * Repeating the OnFile test again with a CSV to test the behaviour when there are no opening
     * apps. Obviously we cannot enforce this but this is likely on most devices.
     *
     * The test will still pass even if the device has 2+ opening apps for CSV, it just doesn't
     * verify that we are hiding "open with" when it needs to be.
     */
    @Test
    @EnableFlags({FLAG_DESKTOP_FILE_HANDLING_RO})
    @DisableFlags({FLAG_USE_NEW_OPEN_WITH})
    public void testContextMenu_onFileCsvDesktop_oldOpenWith() throws Exception {
        RootInfo root = mDocsHelper.getRoot(ROOT_0_ID);
        DocumentInfo doc = mDocsHelper.findFile(root.documentId, "file2.csv");
        int csvOpeningApps = FileUtils.countOpeningApps(doc, context.getPackageManager());

        mMenuItems.put(SHARE, true);
        mMenuItems.put(OPEN, true);
        // On desktop, "open with" is only shown when the file has multiple opening apps.
        // Ideally we would mock this, but we can't in these functional tests.
        mMenuItems.put(OPEN_WITH, csvOpeningApps > 1);
        mMenuItems.put(CUT, true);
        mMenuItems.put(COPY, true);
        mMenuItems.put(RENAME, true);
        mMenuItems.put(DELETE_FOREVER, true);

        bots.directory.rightClickDocument("file2.csv");
        bots.menu.assertListMenuItemsVisibleAndEnabled(shouldBeVisibleItems());
        bots.menu.assertListMenuItemsGone(shouldBeGoneItems());
    }

    @Test
    @EnableFlags({FLAG_DESKTOP_FILE_HANDLING_RO, FLAG_USE_NEW_OPEN_WITH})
    public void testContextMenu_onFileDesktop_newOpenWith() {
        mMenuItems.put(SHARE, true);
        mMenuItems.put(OPEN, true);
        // New open-with doesn't auto-launch so it shows for all files (not just files with 2+
        // opening apps). There is no guarantee that CSV has <2 opening apps but it's likely.
        // Ideally we would mock the number of opening apps but it's not possible in these
        // functional tests.
        mMenuItems.put(OPEN_WITH, true);
        mMenuItems.put(CUT, true);
        mMenuItems.put(COPY, true);
        mMenuItems.put(RENAME, true);
        mMenuItems.put(DELETE_FOREVER, true);

        bots.directory.rightClickDocument("file2.csv");
        bots.menu.assertListMenuItemsVisibleAndEnabled(shouldBeVisibleItems());
        bots.menu.assertListMenuItemsGone(shouldBeGoneItems());
    }

    @Test
    @EnableFlags({FLAG_USE_MATERIAL3, FLAG_ZIP_NG_RO})
    public void testContextMenu_onArchive_shouldHaveBrowseMenuItem() {
        mMenuItems.clear();
        mMenuItems.put(EXTRACT, true);
        mMenuItems.put(BROWSE, true);

        bots.directory.rightClickDocument("archive.zip");
        bots.menu.assertListMenuItemsVisibleAndEnabled(shouldBeVisibleItems());
        bots.menu.assertListMenuItemsGone(shouldBeGoneItems());
    }

    @Test
    @DisableFlags({FLAG_ZIP_NG_RO})
    public void testContextMenu_onArchive_shouldNotHaveBrowseMenuItem() {
        mMenuItems.clear();
        mMenuItems.put(EXTRACT, false);
        mMenuItems.put(BROWSE, false);

        bots.directory.rightClickDocument("archive.zip");
        bots.menu.assertListMenuItemsVisibleAndEnabled(shouldBeVisibleItems());
        bots.menu.assertListMenuItemsGone(shouldBeGoneItems());
    }

    @Test
    public void testContextMenu_onDir() {
        mMenuItems.put(CUT, true);
        mMenuItems.put(COPY, true);
        mMenuItems.put(OPEN_IN_NEW_WINDOW, true);
        mMenuItems.put(RENAME, true);
        mMenuItems.put(DELETE_FOREVER, true);
        bots.directory.rightClickDocument("Dir1");
        bots.menu.assertListMenuItemsVisibleAndEnabled(shouldBeVisibleItems());
        bots.menu.assertListMenuItemsGone(shouldBeGoneItems());
    }

    @Test
    public void testContextMenu_onMixedFileDir() throws Exception {
        mMenuItems.put(CUT, true);
        mMenuItems.put(COPY, true);
        mMenuItems.put(DELETE_FOREVER, true);
        bots.directory.selectDocument("anotherFile0.log", 1);
        bots.directory.selectDocument("Dir1", 2);
        bots.directory.rightClickDocument("Dir1");
        bots.menu.assertListMenuItemsVisibleAndEnabled(shouldBeVisibleItems());
        bots.menu.assertListMenuItemsGone(shouldBeGoneItems());
    }

    @Test
    public void testContextMenu_onEmptyArea() throws Exception {
        mMenuItems.put(SELECT_ALL, true);
        mMenuItems.put(NEW_FOLDER, true);
        Rect dirListBounds = bots.directory.findDocumentsList().getBounds();
        Rect dirBounds = bots.directory.findDocumentBounds(TestFilesRule.DIR_NAME_1);

        bots.main.switchToGridMode();
        // right side of dir1 area
        bots.directory.rightClick(new Point(dirListBounds.right - 1, dirBounds.centerY()));
        bots.menu.assertListMenuItemsVisibleAndEnabled(shouldBeVisibleItems());
        bots.menu.assertListMenuItemsGone(shouldBeGoneItems());
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testContextMenu_keyboardShortcut() throws Exception {
        bots.directory.selectDocument("file1.png", 1);
        bots.keyboard.pressKey(KeyEvent.KEYCODE_F10, KeyEvent.META_SHIFT_ON);
        // Check if the menu popup shows: use the common "Copy" menu item.
        bots.menu.findListMenuItem(context.getString(R.string.menu_copy_to_clipboard));
    }
}
