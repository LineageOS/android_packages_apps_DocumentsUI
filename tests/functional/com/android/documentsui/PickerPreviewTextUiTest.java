/*
 * Copyright (C) 2018 The Android Open Source Project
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

import static com.android.documentsui.flags.Flags.FLAG_PICKER_FILTER_SHOWS_GRAYED_OUT;
import static com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.Intent;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.provider.DocumentsContract;

import androidx.test.core.app.ActivityScenario;
import androidx.test.filters.LargeTest;

import com.android.documentsui.picker.PickActivity;
import com.android.documentsui.rules.OverrideFlagsRule;
import com.android.documentsui.rules.TestFilesRule;

import org.junit.Rule;
import org.junit.Test;

@LargeTest
public class PickerPreviewTextUiTest extends ActivityTestJunit4<PickActivity> {

    @Rule public final OverrideFlagsRule mOverrideFlagsRule = new OverrideFlagsRule();

    @Rule public final TestFilesRule mTestFilesRule = new TestFilesRule();

    @Override
    protected void launchActivity() {
        final Intent intent = new Intent(context, PickActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.setAction(Intent.ACTION_GET_CONTENT);
        if (getInitialRoot() != null) {
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, getInitialRoot().getUri());
        }
        intent.setType("text/*");
        mActivityScenario = ActivityScenario.launch(intent);
    }

    @Test
    public void testPreviewInvisible_directory_listMode() throws Exception {
        bots.main.switchToListMode();
        bots.directory.assertDocumentEnabled(TestFilesRule.DIR_NAME_1);
        assertFalse(bots.directory.hasDocumentPreview(TestFilesRule.DIR_NAME_1));
    }

    @Test
    public void testPreviewVisible_enabled_gridMode() throws Exception {
        assumeTrue(
                "Skipping test: show_preview_icon is disabled by configuration.",
                context.getResources().getBoolean(R.bool.show_preview_icon));
        bots.main.switchToGridMode();
        bots.directory.assertDocumentEnabled(TestFilesRule.FILE_NAME_1);
        assertTrue(bots.directory.hasDocumentPreview(TestFilesRule.FILE_NAME_1));
    }

    @Test
    public void testPreviewVisible_enabled_listMode() throws Exception {
        assumeTrue(
                "Skipping test: show_preview_icon is disabled by configuration.",
                context.getResources().getBoolean(R.bool.show_preview_icon));
        bots.main.switchToListMode();
        bots.directory.assertDocumentEnabled(TestFilesRule.FILE_NAME_1);
        assertTrue(bots.directory.hasDocumentPreview(TestFilesRule.FILE_NAME_1));
    }

    @Test
    @EnableFlags({FLAG_USE_MATERIAL3})
    @DisableFlags({FLAG_PICKER_FILTER_SHOWS_GRAYED_OUT})
    public void testMimeTypeFilter_Hide() throws Exception {
        doTestMimeTypeFilter(false);
    }

    @Test
    @EnableFlags({FLAG_USE_MATERIAL3, FLAG_PICKER_FILTER_SHOWS_GRAYED_OUT})
    public void testMimeTypeFilter_ShowsGrayedOut() throws Exception {
        doTestMimeTypeFilter(true);
    }

    private void doTestMimeTypeFilter(boolean showsGrayedOut) throws Exception {
        bots.main.switchToListMode();

        // The TestFilesRule default constructor sets up:
        //  - FILE_NAME_1 is "file1.log"  with MIME type "text/plain".
        //  - FILE_NAME_2 is "file12.png" with MIME type "image/png".
        //
        // The launchActivity method in this class also sets:
        //  - intent.setType("text/*");
        //
        // Therefore, the document named FILE_NAME_1 is inside and the document
        // named FILE_NAME_2 is outside the MIME type filter.

        bots.directory.assertDocumentEnabled(TestFilesRule.FILE_NAME_1);

        if (!showsGrayedOut) {
            assertFalse(bots.directory.hasDocument(TestFilesRule.FILE_NAME_2));
            return;
        }

        assertTrue(bots.directory.hasDocument(TestFilesRule.FILE_NAME_2));
        bots.directory.assertDocumentDisabled(TestFilesRule.FILE_NAME_2);

        bots.directory.findSelectionHotspot(TestFilesRule.FILE_NAME_1).click();
        device.waitForIdle();
        bots.directory.assertSelection(1);

        bots.directory.findSelectionHotspot(TestFilesRule.FILE_NAME_2).click();
        device.waitForIdle();
        bots.directory.assertNoSelection();
    }
}
