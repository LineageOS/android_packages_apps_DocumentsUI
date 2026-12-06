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
import static com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3;

import static junit.framework.Assert.fail;

import android.os.Build;
import android.platform.test.annotations.EnableFlags;
import android.view.KeyEvent;

import androidx.test.filters.LargeTest;
import androidx.test.filters.SdkSuppress;

import com.android.documentsui.base.RootInfo;
import com.android.documentsui.files.FilesActivity;
import com.android.documentsui.rules.OverrideFlagsRule;
import com.android.documentsui.rules.TestFilesRule;
import com.android.documentsui.sorting.SortDimension;
import com.android.documentsui.sorting.SortModel;

import org.junit.Ignore;
import org.junit.Rule;
import org.junit.Test;

@LargeTest
public class KeyboardNavigationUiTest extends ActivityTestJunit4<FilesActivity> {

    @Rule
    public final OverrideFlagsRule mOverrideFlagsRule = new OverrideFlagsRule();

    @Rule
    public final TestFilesRule mTestFilesRule =
            new TestFilesRule()
                    .createTestFiles(
                            (docsHelper) -> {
                                final RootInfo root = docsHelper.getRoot(ROOT_0_ID);
                                docsHelper.createDocument(root, "image/png", "files1.png");
                                docsHelper.createDocument(root, "image/png", "files2.png");
                                docsHelper.createDocument(root, "image/png", "files3.png");
                            });

    // Tests that pressing tab switches focus between the roots and directory listings.
    @Ignore
    @Test
    public void testKeyboard_tab() {
        bots.keyboard.pressKey(KeyEvent.KEYCODE_TAB);
        bots.roots.assertHasFocus();
        bots.keyboard.pressKey(KeyEvent.KEYCODE_TAB);
        bots.directory.assertHasFocus();
    }

    // Tests that arrow keys do not switch focus away from the dir list.
    @Ignore
    @Test
    public void testKeyboard_arrowsDirList() {
        for (int i = 0; i < 10; i++) {
            bots.keyboard.pressKey(KeyEvent.KEYCODE_DPAD_LEFT);
            bots.directory.assertHasFocus();
        }
        for (int i = 0; i < 10; i++) {
            bots.keyboard.pressKey(KeyEvent.KEYCODE_DPAD_RIGHT);
            bots.directory.assertHasFocus();
        }
    }

    @Ignore
    @Test
    public void testKeyboard_tabFocuses() {
        bots.roots.closeDrawer();
        if (bots.main.inFixedLayout()) {
            // Tablet devices need to press one more tab since it focuses on root list first
            bots.keyboard.pressKey(KeyEvent.KEYCODE_TAB);
        }
        bots.keyboard.pressKey(KeyEvent.KEYCODE_TAB);
        bots.directory.assertFirstDocumentHasFocus();

        // This should not cause any exceptions
        bots.keyboard.pressKey(KeyEvent.KEYCODE_F);
    }

    // Tests that arrow keys do not switch focus away from the roots list.
    @Test
    public void testKeyboard_arrowsRootsList() throws Exception {

        // Open the drawer so we can ensure root list available even for phones
        bots.roots.openDrawer();

        // Press tab to move the focus into the Root list.
        // Different layouts (M3 enabled, tablet) require varying number of tab
        // presses.
        for (int i = 0; i < 5 && !bots.roots.anyRootHasFocus(); i++) {
            bots.keyboard.pressKey(KeyEvent.KEYCODE_TAB);
        }
        bots.roots.assertHasFocus();

        for (int i = 0; i < 10; i++) {
            bots.keyboard.pressKey(KeyEvent.KEYCODE_DPAD_RIGHT);
            bots.roots.assertHasFocus();
        }
        for (int i = 0; i < 10; i++) {
            bots.keyboard.pressKey(KeyEvent.KEYCODE_DPAD_LEFT);
            bots.roots.assertHasFocus();
        }
    }

    @Test
    @EnableFlags({FLAG_USE_MATERIAL3})
    public void testKeyboard_arrowDownSelectsFirstItem() {
        for (int i = 0; !bots.directory.anyDocumentHasFocus(); i++) {
            if (i > 3) {
                fail("could not focus a document after 3 arrow down press");
            }
            bots.keyboard.pressKey(KeyEvent.KEYCODE_DPAD_DOWN);
        }

        bots.directory.assertFirstDocumentHasFocus();
        bots.directory.assertSelection(1);
    }

    @Test
    @EnableFlags({FLAG_USE_MATERIAL3})
    public void testKeyboard_shiftArrowKeys_rangeSelection() throws Exception {
        // Make sure it's in List mode because we are assuming files are laid out vertically when
        // pressing arrow up/down.
        bots.main.switchToListMode();
        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_TITLE, SortDimension.SORT_DIRECTION_ASCENDING);

        bots.directory.selectDocument("files2.png", 1);

        // Press Shift+ArrowUp -> files1 and files2 are selected.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.META_SHIFT_ON);
        bots.directory.assertSelection(2);
        bots.directory.assertDocumentsSelected("files1.png", "files2.png");

        // Press Shift+ArrowDown -> files2 are selected, files1 is unselected.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON);
        bots.directory.assertSelection(1);
        bots.directory.assertDocumentsSelected("files2.png");

        // Press Shift+ArrowDown -> files2 and files3 are selected.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON);
        bots.directory.assertSelection(2);
        bots.directory.assertDocumentsSelected("files2.png", "files3.png");
    }

    @Test
    @EnableFlags({FLAG_USE_MATERIAL3})
    public void testKeyboard_ctrlArrowKeys_moveFocus() throws Exception {
        // Make sure it's in List mode because we are assuming files are laid out vertically when
        // pressing arrow up/down.
        bots.main.switchToListMode();
        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_TITLE, SortDimension.SORT_DIRECTION_ASCENDING);

        bots.directory.selectDocument("files1.png", 1);

        bots.keyboard.pressKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_CTRL_ON);
        bots.directory.assertDocumentHasFocus("files2.png");
        // It doesn't change selection, still only files1 is selected.
        bots.directory.assertSelection(1);
        bots.directory.assertDocumentsSelected("files1.png");

        bots.keyboard.pressKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_CTRL_ON);
        bots.directory.assertDocumentHasFocus("files3.png");
        // It doesn't change selection, still only files1 is selected.
        bots.directory.assertSelection(1);
        bots.directory.assertDocumentsSelected("files1.png");
    }

    @Test
    @EnableFlags({FLAG_USE_MATERIAL3})
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    public void testKeyboard_ctrlArrowKeys_isolatedSelection() throws Exception {
        // Make sure it's in List mode because we are assuming files are laid out vertically when
        // pressing arrow up/down.
        bots.main.switchToListMode();
        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_TITLE, SortDimension.SORT_DIRECTION_ASCENDING);

        bots.directory.selectDocument("files1.png", 1);

        bots.keyboard.pressKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_CTRL_ON);
        bots.keyboard.pressKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_CTRL_ON);
        bots.directory.assertDocumentHasFocus("files3.png");
        // It doesn't change selection, still only files1 is selected.
        bots.directory.assertSelection(1);
        bots.directory.assertDocumentsSelected("files1.png");

        bots.keyboard.pressKey(KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_LEFT_ON);
        // Now files3 gets added to the selection.
        bots.directory.assertSelection(2);
        bots.directory.assertDocumentsSelected("files1.png", "files3.png");
        bots.keyboard.pressKey(KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_LEFT_ON);
        // Now files3 gets removed to the selection.
        bots.directory.assertSelection(1);
        bots.directory.assertDocumentsSelected("files1.png");
    }

    @Test
    @EnableFlags({FLAG_USE_MATERIAL3})
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    public void testKeyboard_tabNavigation_moveToDirectoryList() throws Exception {
        for (int i = 0; !bots.directory.anyDocumentHasFocus(); i++) {
            if (i > 99) {
                fail("could not focus a document");
            }
            bots.keyboard.pressKey(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON);
        }

        // There's an item in directory list focused, it should also be selected.
        bots.directory.assertSelection(1);
    }

    @Test
    @EnableFlags({FLAG_USE_MATERIAL3})
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    public void testKeyboard_tabNavigation_inAndOutOfDirectoryList() throws Exception {
        bots.directory.selectDocument("files1.png", 1);
        bots.directory.assertDocumentHasFocus("files1.png");

        // Shift+Tab should move the focus out of the directory list.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON);
        bots.directory.assertHasNoFocus();

        // Tab should move the focus back into the directory list.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_TAB);
        bots.directory.assertDocumentHasFocus("files1.png");
        bots.directory.assertDocumentsSelected("files1.png");

        // A second Tab should move the focus out of the directory list.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_TAB);
        bots.directory.assertHasNoFocus();

        // Another Shift+Tab should move the focus back into the directory list.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON);
        bots.directory.assertDocumentHasFocus("files1.png");
        bots.directory.assertDocumentsSelected("files1.png");
    }

    @Test
    @EnableFlags({FLAG_USE_MATERIAL3})
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    public void testKeyboard_tabNavigation_focusLastFocusedItem() throws Exception {
        // Make sure it's in List mode because we are assuming files are laid out vertically when
        // pressing arrow up/down.
        bots.main.switchToListMode();
        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_TITLE, SortDimension.SORT_DIRECTION_ASCENDING);

        bots.directory.selectDocument("files2.png", 1);
        bots.directory.assertDocumentHasFocus("files2.png");

        // Arrow down moves the focus/selection to the next file.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_DPAD_DOWN);
        bots.directory.assertDocumentHasFocus("files3.png");
        bots.directory.assertDocumentsSelected("files3.png");

        // Tab should move the focus out of the directory list.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_TAB);
        bots.directory.assertHasNoFocus();

        // Shift+Tab should move the focus back into the directory list, back to files3.png, not the
        // first files1.png.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON);
        bots.directory.assertDocumentHasFocus("files3.png");
        bots.directory.assertDocumentsSelected("files3.png");
    }

    @Test
    @EnableFlags({FLAG_USE_MATERIAL3})
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    public void testKeyboard_tabNavigation_inAndOutOfDirectoryList_configChange() throws Exception {
        bots.directory.selectDocument("files2.png", 1);
        bots.directory.assertDocumentHasFocus("files2.png");

        // Simulate a configuration change.
        mActivityScenario.recreate();
        bots.directory.assertDocumentsSelected("files2.png");

        // After configuration change, the focus could be back to root container or window bar, move
        // the focus to the directory list first by keep pressing Shift+Tab.
        for (int i = 0; !bots.directory.anyDocumentHasFocus(); i++) {
            if (i > 10) {
                fail("could not focus a document");
            }
            bots.keyboard.pressKey(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON);
        }
        // It should focus on the last focused file before configuration change.
        bots.directory.assertDocumentHasFocus("files2.png");

        // Shift+Tab should move the focus out of the directory list.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON);
        bots.directory.assertHasNoFocus();

        // Tab should move the focus back into the directory list.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_TAB);
        bots.directory.assertDocumentHasFocus("files2.png");
        bots.directory.assertDocumentsSelected("files2.png");
    }

    @Test
    @EnableFlags({FLAG_USE_MATERIAL3})
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    public void testKeyboard_tabNavigation_focusLastFocusedItem_configChange() throws Exception {
        // Make sure it's in List mode because we are assuming files are laid out vertically when
        // pressing arrow up/down.
        bots.main.switchToListMode();
        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_TITLE, SortDimension.SORT_DIRECTION_ASCENDING);

        bots.directory.selectDocument("files2.png", 1);
        bots.directory.assertDocumentHasFocus("files2.png");

        // Simulate a configuration change.
        mActivityScenario.recreate();
        bots.directory.assertDocumentsSelected("files2.png");

        // After configuration change, the focus could be back to root container or window bar, move
        // the focus to the directory list first by keep pressing Arrow down.
        for (int i = 0; !bots.directory.anyDocumentHasFocus(); i++) {
            if (i > 3) {
                fail("could not focus a document after 3 arrow down press");
            }
            bots.keyboard.pressKey(KeyEvent.KEYCODE_DPAD_DOWN);
        }
        // It should focus on the last focused file before configuration change.
        bots.directory.assertDocumentHasFocus("files2.png");

        // Arrow down moves the focus/selection to the next file.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_DPAD_DOWN);
        bots.directory.assertDocumentHasFocus("files3.png");
        bots.directory.assertDocumentsSelected("files3.png");
    }
}
