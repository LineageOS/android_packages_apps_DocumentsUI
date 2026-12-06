/*
 * Copyright (C) 2017 The Android Open Source Project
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

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.android.documentsui.flags.Flags.FLAG_DESKTOP_FILE_HANDLING_RO;
import static com.android.documentsui.flags.Flags.FLAG_UPDATE_LOADING_STATE_ON_NULL_EXTRAS;
import static com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3;
import static com.android.documentsui.flags.Flags.FLAG_ZIP_NG_RO;

import static org.junit.Assert.assertNotNull;

import android.net.Uri;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.view.KeyEvent;
import android.view.View;

import androidx.test.filters.LargeTest;
import androidx.test.uiautomator.UiObjectNotFoundException;

import com.android.documentsui.files.FilesActivity;
import com.android.documentsui.rules.OverrideFlagsRule;
import com.android.documentsui.rules.TestFilesRule;

import org.junit.Rule;
import org.junit.Test;

import java.io.InputStream;

@LargeTest
public class ArchiveUiTest extends ActivityTestJunit4<FilesActivity> {
    @Rule
    public final OverrideFlagsRule mOverrideFlagsRule = new OverrideFlagsRule();

    @Rule
    public final TestFilesRule mTestFilesRule = new TestFilesRule();

    @Test
    @DisableFlags({FLAG_ZIP_NG_RO})
    @EnableFlags({FLAG_UPDATE_LOADING_STATE_ON_NULL_EXTRAS})
    public void browseArchiveViaDefaultAction() {
        switchRoot("ResourcesProvider");
        bots.directory.openDocument("archive.zip");
        bots.directory.waitForDocument("file1.txt");
        bots.directory.waitForDocument("dir2");
        bots.navigation.openFolder("dir1", mActivityScenario);
        bots.directory.waitForDocument("cherries.txt");
    }

    @Test
    @EnableFlags({
        FLAG_USE_MATERIAL3,
        FLAG_ZIP_NG_RO,
        FLAG_UPDATE_LOADING_STATE_ON_NULL_EXTRAS
    })
    public void extractArchiveViaDefaultAction() throws Exception {
        createArchiveInRootDir0();
        bots.directory.openDocument("archive.zip");
        assertExtractedArchive();
    }

    @Test
    @EnableFlags({FLAG_USE_MATERIAL3, FLAG_ZIP_NG_RO})
    public void extractArchiveViaEnterKey() throws Exception {
        createArchiveInRootDir0();
        bots.directory.waitForDocument("archive.zip");
        bots.directory.selectDocument("archive.zip", 1);
        bots.keyboard.pressKey(KeyEvent.KEYCODE_ENTER);
        // Clear selection so that clicking to open the archive doesn't end up selecting it.
        bots.directory.clearSelection();
        assertExtractedArchive();
    }

    @Test
    @EnableFlags({FLAG_USE_MATERIAL3, FLAG_ZIP_NG_RO})
    public void cannotExtractArchiveInReadOnlyFolder() {
        switchRoot("ResourcesProvider");
        bots.directory.openDocument("archive.zip");
        assertNotNull("Expect an error snackbar", bots.directory.getSnackbar(
                context.getString(R.string.cannot_extract_in_read_only_folder)));
    }

    @Test
    @EnableFlags({
        FLAG_USE_MATERIAL3,
        FLAG_ZIP_NG_RO,
        FLAG_UPDATE_LOADING_STATE_ON_NULL_EXTRAS
    })
    public void extractArchiveViaContextMenu() throws Exception {
        createArchiveInRootDir0();
        bots.directory.rightClickDocument("archive.zip");
        bots.menu.clickMenuItem("Extract");
        assertExtractedArchive();
    }

    @Test
    @EnableFlags({
        FLAG_USE_MATERIAL3,
        FLAG_ZIP_NG_RO,
        FLAG_UPDATE_LOADING_STATE_ON_NULL_EXTRAS
    })
    public void browseArchiveViaContextMenu() throws Exception {
        switchRoot("ResourcesProvider");
        bots.directory.rightClickDocument("archive.zip");
        bots.menu.clickMenuItem("Browse");
        bots.directory.waitForDocument("file1.txt");
        bots.breadcrumb.assertBreadcrumbHasVisibility(R.id.horizontal_breadcrumb, View.VISIBLE);
        bots.breadcrumb.assertBreadcrumbHasVisibility(R.id.breadcrumb_view_v2, View.GONE);
        bots.directory.waitForDocument("dir2");
        bots.navigation.openFolder("dir1", mActivityScenario);
        bots.directory.waitForDocument("cherries.txt");
    }

    @Test
    @EnableFlags({
        FLAG_USE_MATERIAL3,
        FLAG_ZIP_NG_RO,
        FLAG_UPDATE_LOADING_STATE_ON_NULL_EXTRAS
    })
    public void extractArchiveViaActionMenu() throws Exception {
        createArchiveInRootDir0();
        bots.directory.selectDocument("archive.zip", 1);
        bots.main.clickActionItem("Extract");
        assertExtractedArchive();
    }

    @Test
    @EnableFlags({
        FLAG_USE_MATERIAL3,
        FLAG_ZIP_NG_RO,
        FLAG_UPDATE_LOADING_STATE_ON_NULL_EXTRAS
    })
    public void browseArchiveViaActionMenu() throws Exception {
        switchRoot("ResourcesProvider");
        bots.directory.selectDocument("archive.zip", 1);
        bots.main.clickActionItem("Browse");
        bots.directory.waitForDocument("file1.txt");
        bots.directory.waitForDocument("dir2");
        bots.navigation.openFolder("dir1", mActivityScenario);
        bots.directory.waitForDocument("cherries.txt");
    }

    @Test
    @EnableFlags({
        FLAG_USE_MATERIAL3,
        FLAG_DESKTOP_FILE_HANDLING_RO,
        FLAG_UPDATE_LOADING_STATE_ON_NULL_EXTRAS
    })
    @DisableFlags({FLAG_ZIP_NG_RO})
    public void openArchiveViaContextMenu() throws Exception {
        switchRoot("ResourcesProvider");
        bots.directory.rightClickDocument("archive.zip");
        bots.menu.clickMenuItem("Open");
        bots.directory.waitForDocument("file1.txt");
        bots.directory.waitForDocument("dir2");
        bots.navigation.openFolder("dir1", mActivityScenario);
        bots.directory.waitForDocument("cherries.txt");
    }

    @Test
    @DisableFlags({FLAG_ZIP_NG_RO})
    @EnableFlags({FLAG_UPDATE_LOADING_STATE_ON_NULL_EXTRAS})
    public void browseInvalidArchiveViaDefaultAction() throws Exception {
        switchRoot("ResourcesProvider");
        bots.directory.openDocument("broken.zip");
        bots.directory.waitAndAssertPlaceholderMessageText(context.getString(R.string.empty));
    }

    @Test
    @EnableFlags({
        FLAG_USE_MATERIAL3,
        FLAG_ZIP_NG_RO,
        FLAG_UPDATE_LOADING_STATE_ON_NULL_EXTRAS
    })
    public void browseInvalidArchiveViaContextMenu() throws Exception {
        switchRoot("ResourcesProvider");
        bots.directory.rightClickDocument("broken.zip");
        bots.menu.clickMenuItem("Browse");
        bots.directory.waitAndAssertPlaceholderMessageText(context.getString(R.string.empty));
    }

    @Test
    @EnableFlags({
        FLAG_USE_MATERIAL3,
        FLAG_DESKTOP_FILE_HANDLING_RO,
        FLAG_UPDATE_LOADING_STATE_ON_NULL_EXTRAS
    })
    @DisableFlags({FLAG_ZIP_NG_RO})
    public void openInvalidArchiveViaContextMenu() throws Exception {
        switchRoot("ResourcesProvider");
        bots.directory.rightClickDocument("broken.zip");
        bots.menu.clickMenuItem("Open");
        bots.directory.waitAndAssertPlaceholderMessageText(context.getString(R.string.empty));
    }

    /** Creates a ZIP file in the test root 0, which is a writable folder. */
    private void createArchiveInRootDir0() throws Exception {
        assert mDocsHelper != null;
        assert rootDir0 != null;
        final Uri uri = mDocsHelper.createDocument(rootDir0, "application/zip", "archive.zip");
        try (InputStream it = getInstrumentation().getContext().getAssets().open(
                "archives/zip/hello.zip")) {
            mDocsHelper.writeDocument(uri, it);
        }
    }

    private void assertExtractedArchive() throws UiObjectNotFoundException {
        bots.navigation.openFolder("archive", mActivityScenario);
        bots.navigation.openFolder("hello", mActivityScenario);
        bots.directory.waitForDocument("hello.txt");
        bots.directory.waitForDocument("hello2.txt");
        bots.navigation.openFolder("inside_folder", mActivityScenario);
        bots.directory.waitForDocument("hello_insside.txt");
    }
}
