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

import static com.android.documentsui.flags.Flags.FLAG_IN_MEMORY_SORTING;
import static com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3;
import static com.android.documentsui.util.FlagUtils.isUseMaterial3FlagEnabled;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import android.net.Uri;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.view.KeyEvent;

import androidx.annotation.StringRes;
import androidx.test.filters.LargeTest;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;

import com.android.documentsui.base.RootInfo;
import com.android.documentsui.files.FilesActivity;
import com.android.documentsui.rules.OverrideFlagsRule;
import com.android.documentsui.rules.TestFilesRule;
import com.android.documentsui.sorting.SortDimension;
import com.android.documentsui.sorting.SortModel;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

@LargeTest
@DisableFlags(FLAG_IN_MEMORY_SORTING)
public class SortDocumentUiTest extends ActivityTestJunit4<FilesActivity> {

    protected static final String DIR_1 = "folder_1";
    protected static final String DIR_2 = "dir_2";

    protected static final String FILE_1 = "file_1";
    protected static final String FILE_2 = "doc_2";
    protected static final String FILE_3 = "image_3";

    protected static final String MIME_1 = "text/plain"; // Plain text
    protected static final String MIME_2 = "text/html"; // HTML document
    protected static final String MIME_3 = "image/jpeg"; // JPG image

    protected static final String[] FILES = {FILE_1, FILE_3, FILE_2};
    protected static final String[] FILES_IN_MODIFIED_DESC = reverse(FILES);
    protected static final String[] MIMES = {MIME_1, MIME_3, MIME_2};
    protected static final String[] DIRS = {DIR_1, DIR_2};
    protected static final String[] DIRS_IN_MODIFIED_DESC = reverse(DIRS);
    protected static final String[] DIRS_IN_NAME_ASC = {DIR_2, DIR_1};
    protected static final String[] DIRS_IN_NAME_DESC = reverse(DIRS_IN_NAME_ASC);
    protected static final String[] FILES_IN_NAME_ASC = {FILE_2, FILE_1, FILE_3};
    protected static final String[] FILES_IN_NAME_DESC = reverse(FILES_IN_NAME_ASC);
    protected static final String[] FILES_IN_SIZE_ASC = {FILE_2, FILE_1, FILE_3};
    protected static final String[] FILES_IN_SIZE_DESC = reverse(FILES_IN_SIZE_ASC);
    protected static final String[] FILES_IN_TYPE_ASC = {FILE_2, FILE_3, FILE_1};
    protected static final String[] FILES_IN_TYPE_DESC = reverse(FILES_IN_TYPE_ASC);

    @Rule
    public final OverrideFlagsRule mOverrideFlagsRule = new OverrideFlagsRule();

    @Rule
    public final TestFilesRule mTestFilesRule = new TestFilesRule(/* skipCreation */ true);

    private static String[] reverse(String[] array) {
        String[] ret = new String[array.length];

        for (int i = 0; i < array.length; ++i) {
            ret[ret.length - i - 1] = array[i];
        }

        return ret;
    }

    @Before
    public void setUpTest() {
        bots.roots.closeDrawer();
    }

    protected void initFiles() throws Exception {
        initFiles(0);
    }

    /**
     * Initiate test files. It allows waiting between creations of files, so that we can assure the
     * modified date of each document is different.
     *
     * @param sleep time to sleep in ms
     */
    protected void initFiles(long sleep) throws Exception {
        RootInfo root = mTestFilesRule.docsHelper.getRoot(StubProvider.ROOT_0_ID);
        for (int i = 0; i < FILES.length; ++i) {
            Uri uri =
                    mTestFilesRule.docsHelper.createDocument(root, MIMES[i], FILES[i]);
            mTestFilesRule.docsHelper.writeDocument(uri, FILES[i].getBytes());

            Thread.sleep(sleep);
        }

        for (String dir : DIRS) {
            mTestFilesRule.docsHelper.createFolder(root, dir);

            Thread.sleep(sleep);
        }
    }

    @Test
    public void testDefaultSortByNameAscending_M3Disabled() throws Exception {
        // With use_material3 enabled, the initial sorting order is not predictable (based on the
        // local preference).
        // Do not use DisableFlags(FLAG_USE_MATERIAL3) annotation here because the subclass
        // InMemorySortDocumentUiTest requires use_material3 flag to be true, there will be a flag
        // conflict during test setup.
        assumeFalse(
                "skip when use_material3 flag is ON because the default sorting is not predictable",
                isUseMaterial3FlagEnabled());
        initFiles();
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_NAME_ASC);
    }

    @Test
    public void testSortByName_Descending_listMode() throws Exception {
        initFiles();

        bots.main.switchToListMode();

        bots.sort.sortBy(
                SortModel.SORT_DIMENSION_ID_TITLE, SortDimension.SORT_DIRECTION_DESCENDING);
        bots.directory.assertOrder(DIRS_IN_NAME_DESC, FILES_IN_NAME_DESC);
    }

    @Test
    public void testSortBySize_Ascending_listMode() throws Exception {
        initFiles();

        bots.main.switchToListMode();

        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_SIZE, SortDimension.SORT_DIRECTION_ASCENDING);
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_SIZE_ASC);
    }

    @Test
    public void testSortBySize_Descending_listMode() throws Exception {
        initFiles();

        bots.main.switchToListMode();

        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_SIZE, SortDimension.SORT_DIRECTION_DESCENDING);
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_SIZE_DESC);
    }

    @Test
    public void testSortByModified_Ascending_listMode() throws Exception {
        initFiles(1000);

        bots.main.switchToListMode();

        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_DATE, SortDimension.SORT_DIRECTION_ASCENDING);
        bots.directory.assertOrder(DIRS, FILES);
    }

    @Test
    public void testSortByModified_Descending_listMode() throws Exception {
        initFiles(1000);

        bots.main.switchToListMode();

        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_DATE, SortDimension.SORT_DIRECTION_DESCENDING);
        bots.directory.assertOrder(DIRS_IN_MODIFIED_DESC, FILES_IN_MODIFIED_DESC);
    }

    @Test
    public void testSortByType_Ascending_listMode() throws Exception {
        initFiles();

        bots.main.switchToListMode();

        bots.sort.sortBy(
                SortModel.SORT_DIMENSION_ID_FILE_TYPE, SortDimension.SORT_DIRECTION_ASCENDING);
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_TYPE_ASC);
    }

    @Test
    public void testSortByType_Descending_listMode() throws Exception {
        initFiles();

        bots.main.switchToListMode();

        bots.sort.sortBy(
                SortModel.SORT_DIMENSION_ID_FILE_TYPE, SortDimension.SORT_DIRECTION_DESCENDING);
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_TYPE_DESC);
    }

    @Test
    public void testSortByName_Descending_gridMode() throws Exception {
        initFiles();

        bots.main.switchToGridMode();

        bots.sort.sortBy(
                SortModel.SORT_DIMENSION_ID_TITLE, SortDimension.SORT_DIRECTION_DESCENDING);
        bots.directory.assertOrder(DIRS_IN_NAME_DESC, FILES_IN_NAME_DESC);
    }

    @Test
    public void testSortBySize_Ascending_gridMode() throws Exception {
        initFiles();

        bots.main.switchToGridMode();

        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_SIZE, SortDimension.SORT_DIRECTION_ASCENDING);
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_SIZE_ASC);
    }

    @Test
    public void testSortBySize_Descending_gridMode() throws Exception {
        initFiles();

        bots.main.switchToGridMode();

        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_SIZE, SortDimension.SORT_DIRECTION_DESCENDING);
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_SIZE_DESC);
    }

    @Test
    public void testSortByModified_Ascending_gridMode() throws Exception {
        initFiles(1000);

        bots.main.switchToGridMode();

        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_DATE, SortDimension.SORT_DIRECTION_ASCENDING);
        bots.directory.assertOrder(DIRS, FILES);
    }

    @Test
    public void testSortByModified_Descending_gridMode() throws Exception {
        initFiles(1000);

        bots.main.switchToGridMode();

        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_DATE, SortDimension.SORT_DIRECTION_DESCENDING);
        bots.directory.assertOrder(DIRS_IN_MODIFIED_DESC, FILES_IN_MODIFIED_DESC);
    }

    @Test
    public void testSortByType_Ascending_gridMode() throws Exception {
        initFiles();

        bots.main.switchToGridMode();

        bots.sort.sortBy(
                SortModel.SORT_DIMENSION_ID_FILE_TYPE, SortDimension.SORT_DIRECTION_ASCENDING);
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_TYPE_ASC);
    }

    @Test
    public void testSortByType_Descending_gridMode() throws Exception {
        initFiles();

        bots.main.switchToGridMode();

        bots.sort.sortBy(
                SortModel.SORT_DIMENSION_ID_FILE_TYPE, SortDimension.SORT_DIRECTION_DESCENDING);
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_TYPE_DESC);
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testSortByArrowIcon() throws Exception {
        initFiles();

        bots.main.switchToListMode();

        // Set up the sort in descending direction to allow deterministic behaviour of the sort
        // icon.
        bots.sort.sortBy(
                SortModel.SORT_DIMENSION_ID_TITLE, SortDimension.SORT_DIRECTION_DESCENDING);
        bots.directory.assertOrder(DIRS_IN_NAME_DESC, FILES_IN_NAME_DESC);

        // Tab in reverse order until the sort icon is the focus (this avoids tabbing through the
        // roots list which is quite long in tests).
        while (!bots.sort.isSortIconFocused()) {
            bots.keyboard.pressKey(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON);
        }

        // Press enter on the sort icon and ensure the sort direction is changed.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_ENTER);
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_NAME_ASC);

        // Space should also work in the same way as the ENTER key.
        bots.keyboard.pressKey(KeyEvent.KEYCODE_SPACE);
        bots.directory.assertOrder(DIRS_IN_NAME_DESC, FILES_IN_NAME_DESC);
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testSort_ApplyOnDone_M3() throws Exception {
        initFiles();

        bots.sort.clickMenuSort();
        bots.sort.selectItem(
                SortModel.SORT_DIMENSION_ID_SIZE, SortDimension.SORT_DIRECTION_ASCENDING);

        // Click "Done"
        bots.main.clickDialogOkButton(false);

        // Verify list IS sorted by Size Asc
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_SIZE_ASC);
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testSort_Cancel_DoesNotApply_M3() throws Exception {
        initFiles();
        // Force initial sorting by Name.
        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_TITLE, SortDimension.SORT_DIRECTION_ASCENDING);

        bots.sort.clickMenuSort();
        bots.sort.selectItem(
                SortModel.SORT_DIMENSION_ID_SIZE, SortDimension.SORT_DIRECTION_ASCENDING);

        // Click "Cancel"
        bots.main.clickDialogCancelButton(false);

        // Verify list is NOT sorted (still Name Asc)
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_NAME_ASC);
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testSort_PersistenceOnRotation_M3() throws Exception {
        initFiles();

        bots.sort.clickMenuSort();
        @StringRes
        int labelRes =
                bots.sort.selectItem(
                        SortModel.SORT_DIMENSION_ID_SIZE, SortDimension.SORT_DIRECTION_ASCENDING);

        // Rotate
        device.setOrientationLeft();
        device.waitForIdle();

        // Verify selection is preserved (checked state)
        // Must scroll to avoid errors when label is not displayed on certain form factors
        String label = context.getString(labelRes);
        bots.sort.scrollIntoView(label);
        UiObject2 verifyLabel = device.wait(Until.findObject(By.text(label)), TIMEOUT);
        assertNotNull("Sort label should be present after rotation", verifyLabel);
        assertTrue("Selection should be preserved after rotation", verifyLabel.isChecked());

        // Click "Done"
        bots.main.clickDialogOkButton(false);

        // Verify list IS sorted
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_SIZE_ASC);

        // Reset orientation
        device.setOrientationNatural();
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testSort_KeyboardSelection_M3() throws Exception {
        initFiles();

        bots.sort.clickMenuSort();

        // Use DPAD to focus and select "Size"
        // In default sort order, we need to go down to find Size Asc.
        // Title Asc (0), Title Desc (1), Date Desc (2), Date Asc (3), Type Asc (4), Type Desc (5),
        // Size Desc (6), Size Asc (7).
        // Since Title Asc is already selected, we start from there.
        // The first KEYCODE_DPAD_DOWN will bring focus to the already selected item.
        // This is why we must loop one additional iteration.
        for (int i = 0; i < 8; i++) {
            bots.keyboard.pressKey(KeyEvent.KEYCODE_DPAD_DOWN);
        }
        bots.keyboard.pressKey(KeyEvent.KEYCODE_ENTER);

        // Click "Done"
        bots.main.clickDialogOkButton(false);

        // Verify list IS sorted by Size Asc
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_SIZE_ASC);
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testSort_PersistOrderAfterAppRestart() throws Exception {
        initFiles();
        bots.main.switchToListMode();

        bots.sort.sortBy(
                SortModel.SORT_DIMENSION_ID_FILE_TYPE, SortDimension.SORT_DIRECTION_ASCENDING);
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_TYPE_ASC);

        // Simulate app restart.
        mActivityScenario.recreate();

        switchRoot(StubProvider.ROOT_0_ID);
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_TYPE_ASC);
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testSort_ForceDateSortInRecents() throws Exception {
        initFiles();
        bots.main.switchToListMode();

        bots.sort.sortBy(
                SortModel.SORT_DIMENSION_ID_FILE_TYPE, SortDimension.SORT_DIRECTION_ASCENDING);
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_TYPE_ASC);

        // Switch to Recent and check its order is always "Modified Date".
        switchRoot("Recent");
        bots.directory.assertSortOrderByMenuLabel(R.string.sort_dimension_date_descending);
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testSort_ChangeSortInRecentNotAffectOthers() throws Exception {
        initFiles();
        bots.main.switchToListMode();
        bots.sort.sortBy(
                SortModel.SORT_DIMENSION_ID_FILE_TYPE, SortDimension.SORT_DIRECTION_ASCENDING);
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_TYPE_ASC);

        // Switch to Recent and change sort order.
        switchRoot("Recent");
        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_SIZE, SortDimension.SORT_DIRECTION_ASCENDING);
        bots.directory.assertSortOrderByMenuLabel(R.string.sort_dimension_size_ascending);

        // Go back to ROOT_0, the sorting order is still the "Type".
        switchRoot(StubProvider.ROOT_0_ID);
        bots.directory.assertOrder(DIRS_IN_NAME_ASC, FILES_IN_TYPE_ASC);

        // Go back to Recent, the sorting order is still the "Date", i.e. sorting order change in
        // Recent won't be persisted.
        switchRoot("Recent");
        bots.directory.assertSortOrderByMenuLabel(R.string.sort_dimension_date_descending);
    }
}
