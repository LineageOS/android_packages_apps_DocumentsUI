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

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

import static com.android.documentsui.StubProvider.ROOT_0_ID;
import static com.android.documentsui.flags.Flags.FLAG_DESKTOP_UX_PHASE_2_RO;
import static com.android.documentsui.flags.Flags.FLAG_HIDE_NON_SEARCH_CHIPS;
import static com.android.documentsui.flags.Flags.FLAG_INCLUDE_REMOTE_ROOTS_IN_RECENTS;
import static com.android.documentsui.flags.Flags.FLAG_USE_ALLFILES_ROOT_FOR_RECENTS;
import static com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3;
import static com.android.documentsui.flags.Flags.FLAG_USE_SEARCH_V2_READ_ONLY;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import android.net.Uri;
import android.os.RemoteException;
import android.os.SystemClock;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.view.View;
import android.widget.HorizontalScrollView;

import androidx.test.filters.LargeTest;

import com.android.documentsui.actions.WaitForCheckState;
import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.base.Providers;
import com.android.documentsui.base.RootInfo;
import com.android.documentsui.bots.DirectoryListBot;
import com.android.documentsui.bots.EspressoBotsKt;
import com.android.documentsui.files.FilesActivity;
import com.android.documentsui.queries.SearchViewManager;
import com.android.documentsui.rules.ExternalStorageProviderTestFilesRule;
import com.android.documentsui.rules.OverrideFlagsRule;

import junit.framework.AssertionFailedError;

import org.junit.After;
import org.junit.Before;
import org.junit.Ignore;
import org.junit.Rule;
import org.junit.Test;

@LargeTest
public class RecentsViewUiTest extends ActivityTestJunit4<FilesActivity> {
    @Rule
    public final OverrideFlagsRule mOverrideFlagsRule = new OverrideFlagsRule();

    @Rule
    public final CheckFlagsRule mCheckFlagsRule =
            DeviceFlagsValueProvider.createCheckFlagsRule();

    private String mFileImagePng;
    private String mFileDocumentPdf;
    private String mFileAudioMp3;
    private String mFileVideoMp4;
    private String mFileOctetStream;
    private String mFileZip;

    @Rule
    public final ExternalStorageProviderTestFilesRule mTestFilesRule =
            new ExternalStorageProviderTestFilesRule()
                    .createTestFilesWithRule(
                            rule -> {
                                final String tempDir =
                                        ExternalStorageProviderTestFilesRule
                                                .TEMPORARY_FILES_DIR_NAME;
                                mFileImagePng =
                                        rule.createRandomFile("image/png", tempDir, "png", "photo");
                                mFileDocumentPdf =
                                        rule.createRandomFile(
                                                "text/plain", tempDir, "txt", "document");
                                mFileAudioMp3 =
                                        rule.createRandomFile(
                                                "audio/mpeg", tempDir, "mp3", "audio");
                                mFileVideoMp4 =
                                        rule.createRandomFile("video/mp4", tempDir, "mp4", "video");
                                mFileOctetStream =
                                        rule.createRandomFile(
                                                "application/octet-stream", tempDir, "bin", "data");
                                mFileZip =
                                        rule.createRandomFile(
                                                "application/zip", tempDir, "zip", "archive");
                            });

    private DocumentsProviderHelper mCloudDocsHelper;

    @Before
    public void setUpTest() {
        mCloudDocsHelper =
                new DocumentsProviderHelper(
                        userId, TestCloudProvider.AUTHORITY, context, TestCloudProvider.AUTHORITY);
    }

    @After
    public void tearDownTest() throws RemoteException {
        mCloudDocsHelper.cleanUpProvider();
    }

    /**
     * Ensure that Recents shows all file types if the flag is enabled.
     *
     * Note that this feature requires the enable_media_documents_provider_allfiles_root flag to be
     * enabled in MediaProvider. We cannot force that from these tests. Don't force our flag on (as
     * the test will fail if the MediaProvider feature is disabled), but do test the feature if the
     * flag is on (we will ramp the two flags simultaneously).
     */
    @Test
    @RequiresFlagsEnabled({FLAG_USE_ALLFILES_ROOT_FOR_RECENTS, FLAG_USE_MATERIAL3,
            FLAG_USE_SEARCH_V2_READ_ONLY})
    public void testRecentsContainsAllFileTypes() throws Exception {
        switchRoot("Recent");

        bots.directory.waitForDocument(mFileImagePng);
        bots.directory.waitForDocument(mFileDocumentPdf);
        bots.directory.waitForDocument(mFileAudioMp3);
        bots.directory.waitForDocument(mFileVideoMp4);
        bots.directory.waitForDocument(mFileOctetStream);
        bots.directory.waitForDocument(mFileZip);
    }

    @Test
    @DisableFlags({FLAG_USE_ALLFILES_ROOT_FOR_RECENTS})
    public void testRecentsDoesNotContainAllFileTypes() throws Exception {
        switchRoot("Recent");

        // When the flag is disabled, DocumentsUI Recents should continue using the old combination
        // of multiple MediaDocumentsProvider and DownloadStorageProvider roots, which means that
        // some file types will not be available.
        bots.directory.waitForDocument(mFileImagePng);
        bots.directory.waitForDocument(mFileDocumentPdf);
        bots.directory.waitUntilDocumentDoesNotExist(mFileAudioMp3);
        bots.directory.waitForDocument(mFileVideoMp4);
        bots.directory.waitUntilDocumentDoesNotExist(mFileOctetStream);
        bots.directory.waitUntilDocumentDoesNotExist(mFileZip);
    }

    @Test
    @DisableFlags({FLAG_USE_SEARCH_V2_READ_ONLY})
    public void testRecentsDoesNotContainEntriesFromAllFilesRootWithSearchV1() throws Exception {
        switchRoot("Recent");

        // When SearchV2 is disabled, the old loaders are used: check that they're not picking up
        // anything from the new "all files" root if it's enabled in MediaProvider. If they were,
        // we could see two copies of each file.
        onView(withId(R.id.dir_list))
                .check(matches(DirectoryListBot.withDisplayedFilenameCount(mFileImagePng, 1)));
    }

    /**
     * When the feature is enabled (see comment on testRecentsContainsAllFileTypes() for detail on
     * when this is true), we should now see a "Rename" option on files in Recents.
     */
    @Test
    @RequiresFlagsEnabled({
        FLAG_USE_ALLFILES_ROOT_FOR_RECENTS,
        FLAG_USE_MATERIAL3,
        FLAG_USE_SEARCH_V2_READ_ONLY
    })
    public void testRecentFilesShowRenameOptions() {
        switchRoot("Recent");
        bots.directory.rightClickDocument(mFileImagePng);
        bots.menu.assertListMenuItemsVisibleAndEnabled(R.string.menu_rename);
    }

    /**
     * When the feature is disabled, files from MediaDocumentsProvider in Recents should not have
     * the "Rename" option (as files from MediaDocumentsProvider's images, video and audio Roots
     * don't support renaming).
     */
    @Test
    @DisableFlags({FLAG_USE_ALLFILES_ROOT_FOR_RECENTS})
    public void testRecentFilesDoNotShowRenameOptions() {
        switchRoot("Recent");
        bots.directory.rightClickDocument(mFileImagePng);
        bots.menu.assertListMenuItemsGone(R.string.menu_rename);
    }

    @Test
    @RequiresFlagsEnabled({FLAG_USE_ALLFILES_ROOT_FOR_RECENTS, FLAG_USE_MATERIAL3,
            FLAG_USE_SEARCH_V2_READ_ONLY})
    public void testSearchInRecents() throws Exception {
        // Create a new, randomly named file so that we can ensure (as much as possible) that
        // search here is really working (as opposed to the test finding the contents of the
        // Recents view _before_ searching) by just finding this file only. This is created in
        // a temporary directory that is cleaned up by TestFilesRule. Use a MIME type that is only
        // found by the new Recents implementation.
        final String testFileName = mTestFilesRule.createRandomFile("application/octet-stream");

        switchRoot("Recent");
        bots.search.doSearch(testFileName);

        bots.directory.waitForDocument(testFileName);
        onView(withId(R.id.dir_list))
                .check(matches(DirectoryListBot.withDisplayedFilenameCount(testFileName, 1)));
    }

    @Test
    @DisableFlags({FLAG_USE_MATERIAL3, FLAG_USE_SEARCH_V2_READ_ONLY})
    public void testSearchInRecentsDoesNotContainEntriesFromAllFilesRootWithSearchV1()
            throws Exception {
        final String testFileNamePrefix = mTestFilesRule.createRandomFile("image/jpeg", "Pictures");
        final String testFileName = testFileNamePrefix.concat(".jpg");

        switchRoot("Recent");

        // Even pre-M3, DocsUI can run in large screen or small layout, and the way to activate
        // Search in Recent view differs between the two.
        if (bots.search.getSearchIcon() != null) {
            bots.search.expand();
        } else {
            onView(allOf(withId(R.id.searchbar_title), isDisplayed())).perform(click());
        }

        bots.search.setInputText(testFileName);
        bots.keyboard.pressImeActionButtonOnEditText();

        // When SearchV2 is disabled, the old loaders are used: check that they're not picking up
        // anything from the new "all files" root if it's enabled in MediaProvider. If they were,
        // we could see two copies of the file.
        bots.directory.waitForDocument(testFileName);
        onView(withId(R.id.dir_list))
                .check(matches(DirectoryListBot.withDisplayedFilenameCount(testFileName, 1)));
    }

    /** When using the new Search stack, files in Recents are deletable. */
    @Test
    @EnableFlags({FLAG_USE_MATERIAL3, FLAG_USE_SEARCH_V2_READ_ONLY})
    public void testDeleteFromRecentsWithSearchV2() throws Exception {
        final String testFileNamePrefix = mTestFilesRule.createRandomFile("image/jpeg", "Pictures");
        final String testFileName = testFileNamePrefix.concat(".jpg");

        // Check: the random test file is visible in Recents.
        switchRoot("Recent");

        // Check: the file can be successfully deleted.
        bots.directory.selectDocument(testFileName, 1);
        device.waitForIdle();
        bots.keyboard.performDeleteAction();
        bots.main.clickDialogOkButton(/* closeSoftKeyboard */ false);
        bots.directory.waitUntilDocumentDoesNotExist(testFileName);
    }

    /** When using the new Search stack, files in Recents are movable. */
    @Test
    @EnableFlags({FLAG_USE_MATERIAL3, FLAG_USE_SEARCH_V2_READ_ONLY})
    @Ignore("b/497608982 - Test is deterministically failing, re-enable once train boarded")
    public void testMoveToInRecentsWithSearchV2() throws Exception {
        final String testFileNamePrefix = mTestFilesRule.createRandomFile("image/jpeg", "Pictures");
        final String testFileName = testFileNamePrefix.concat(".jpg");

        // Check: the random test file is visible in Recents.
        switchRoot("Recent");
        bots.directory.waitForDocument(testFileName);

        // Check: the random test file is not yet in Downloads.
        switchRoot("Downloads");
        bots.directory.waitUntilDocumentDoesNotExist(testFileName);

        // Move the file to Downloads.
        switchRoot("Recent");
        bots.directory.selectDocument(testFileName, 1);
        device.waitForIdle();
        bots.main.doMove(
                () -> {
                    switchRoot("Downloads");
                });

        // Check: the random test file is now in Downloads.
        switchRoot("Downloads");
        bots.directory.waitForDocument(testFileName);
    }

    /**
     * When using the old search stack, files in Recents are not movable, because
     * MultiRootDocumentsLoader applies NotMovableMaskCursor to all queries, which dynamically
     * rewrites the Document flags to remove FLAG_SUPPORTS_DELETE, FLAG_SUPPORTS_REMOVE etc.
     */
    @Test
    @DisableFlags({FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_DESKTOP_UX_PHASE_2_RO})
    public void testMoveToInRecentsWithSearchV1() throws Exception {
        final String testFileNamePrefix = mTestFilesRule.createRandomFile("image/jpeg", "Pictures");
        final String testFileName = testFileNamePrefix.concat(".jpg");

        // Check: the random test file is visible in Recents.
        switchRoot("Recent");
        bots.directory.waitForDocument(testFileName);

        // Check: the "Move to" item is not visible in the context menu.
        switchRoot("Recent");
        bots.directory.selectDocument(testFileName, 1);
        device.waitForIdle();
        bots.main.openOverflowMenu();
        bots.menu.assertListMenuItemsGone(R.string.menu_move);
    }

    private Uri createFileInDownloads(String fileName, String mimeType) throws Exception {
        DocumentsProviderHelper storageHelper = mTestFilesRule.docsHelper;
        RootInfo primaryRoot = storageHelper.getRoot(Providers.ROOT_ID_DEVICE);
        DocumentInfo download = storageHelper.findFile(primaryRoot.documentId, "Download");
        assertNotNull(download);
        return storageHelper.createDocument(download.documentId, mimeType, fileName);
    }

    private void deleteFileByUri(Uri fileUri) {
        if (fileUri != null) {
            mTestFilesRule.docsHelper.deleteDocument(fileUri);
        }
    }

    @Test
    @EnableFlags({FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3})
    public void testPathOfSearchResultInRecents() throws Exception {
        // Create a file with a unique name.
        Uri fileUri = null;
        try {
            String newFileName = "0-aardvark.txt";
            fileUri = createFileInDownloads(newFileName, "text/plain");

            // Move to the Recent view and wait for things to quiet down.
            switchRoot("Recent");

            // Select the newly created file and check the expected path.
            bots.directory.selectDocument(newFileName, 1);

            try {
                // We either have the old behaviro, where the breadcrumb could not get the real path
                // so it showed a path starting with "Recent".
                onView(withId(R.id.breadcrumb_path_holder))
                        .check(bots.breadcrumb.pathStartsWith("Recent"));
            } catch (AssertionFailedError e) {
                // Or we have the new behavior. We use a negative match, because it is hard to
                // predict root title correctly. So we require that we match Download and the
                // newFileName, but the first component must not match "Recent".
                onView(withId(R.id.breadcrumb_path_holder))
                        .check(
                                bots.breadcrumb.pathMatches(
                                        "^(?!Recent$).*", "Download", newFileName));
            }
        } finally {
            deleteFileByUri(fileUri);
        }
    }

    @Test
    @DisableFlags({FLAG_HIDE_NON_SEARCH_CHIPS})
    public void testSearchRecentUsingVideoChips() throws Exception {
        Uri fileUri = null;
        try {
            String fileName = Long.toHexString(System.currentTimeMillis()) + ".mp4";
            fileUri = createFileInDownloads(fileName, "video/mp4");

            // Move to the Recent view and wait for things to quiet down.
            switchRoot("Recent");
            bots.search
                    .clickChip(R.string.chip_title_videos)
                    .perform(new WaitForCheckState(true, 1000L));
            device.waitForIdle();

            // Search debounce delay + extra buffer to let the search settle
            int delayMs = SearchViewManager.SEARCH_DELAY_MS + 250;
            SystemClock.sleep(delayMs);
            // Select the newly created file and check the expected path.
            bots.directory.waitForDocument(fileName);
        } finally {
            deleteFileByUri(fileUri);
        }
    }

    @Test
    @EnableFlags({FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3})
    public void testDirectoryChangeOnRecentsBreadcrumbClick() throws Exception {
        Uri fileUri = null;
        try {
            String fileName = Long.toHexString(System.currentTimeMillis()) + ".zip";
            fileUri = createFileInDownloads(fileName, "application/zip");
            switchRoot("Recent");

            bots.directory.selectFirstDocument();

            // Until MediaStore code is propagated to every test device we can either have
            // the old style path Downloads > fileName, in which case the test ends.
            try {
                bots.breadcrumb.pathEqualsTo("Downloads", fileName);
            } catch (AssertionFailedError e) {
                // Or, we have a new style path DeviceName > Download > fileName, in which case
                // clicking on the breadcrumb changes the directory.
                // Click the "Download" item of the path, which should take us to the directory
                // listing.
                onView(
                                allOf(
                                        withText("Download"),
                                        isDescendantOfA(withId(R.id.breadcrumb_path_holder))))
                        .perform(click());

                // Check that we are in the "Download" directory.
                bots.main.assertWindowTitle("Download");
            }

        } finally {
            deleteFileByUri(fileUri);
        }
    }

    @Test
    @EnableFlags({FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3})
    public void testBreadcrumbV2HiddenWhenChangingRoot() throws Exception {
        // Validates that b/475686340 is fixed.
        switchRoot("Recent");
        bots.directory.selectFirstDocument();
        // The selectFirstDocument posts a long click, which results in 20 selection events.
        // We need to give it some time to clear up.
        device.waitForIdle();

        // Verify that breadcrumb v2 shows the path.
        bots.breadcrumb.waitForBreadcrumbVisibility(R.id.horizontal_breadcrumb, View.GONE);
        bots.breadcrumb.waitForBreadcrumbVisibility(R.id.breadcrumb_view_v2, View.VISIBLE);

        // Change root, and check that breadcrumb v2 is hidden, while breadcrumb v1 is visible.
        switchRoot(ROOT_0_ID);
        bots.breadcrumb.waitForBreadcrumbVisibility(R.id.breadcrumb_view_v2, View.GONE);
        bots.breadcrumb.waitForBreadcrumbVisibility(R.id.horizontal_breadcrumb, View.VISIBLE);
    }

    /**
     * Ensure that Recents shows files from remote (eg. cloud) Roots when the "all files" and
     * "include remote roots in recents" flags are enabled.
     *
     * <p>Note that this feature requires the enable_media_documents_provider_allfiles_root flag to
     * be enabled in MediaProvider. We cannot force that from these tests. Don't force our flag on
     * (as the test will fail if the MediaProvider feature is disabled), but do test the feature if
     * the flag is on (we will ramp the two flags simultaneously).
     *
     * @throws Exception
     */
    @Test
    @RequiresFlagsEnabled({
        FLAG_USE_ALLFILES_ROOT_FOR_RECENTS,
        FLAG_INCLUDE_REMOTE_ROOTS_IN_RECENTS,
        FLAG_USE_MATERIAL3,
        FLAG_USE_SEARCH_V2_READ_ONLY
    })
    public void testRecentsContainsRemoteRootItemsWhenAllFilesIsEnabled() throws Exception {
        createTestCloudProviderFileAndAssertPresenceInRecents(true);
    }

    /**
     * Ensure that Recents shows files from remote (eg. cloud) Roots when the "all files" flag is
     * not enabled, but the "include remote roots in recents" flag is.
     *
     * @throws Exception
     */
    @Test
    @DisableFlags({FLAG_USE_ALLFILES_ROOT_FOR_RECENTS})
    @EnableFlags({
        FLAG_INCLUDE_REMOTE_ROOTS_IN_RECENTS,
        FLAG_USE_MATERIAL3,
        FLAG_USE_SEARCH_V2_READ_ONLY
    })
    public void testRecentsContainsRemoteRootItemsWhenAllFilesIsDisabled() throws Exception {
        createTestCloudProviderFileAndAssertPresenceInRecents(true);
    }

    /**
     * Ensure Recents does not show files from remote (eg. cloud) Roots when its flag is disabled.
     *
     * @throws Exception
     */
    @Test
    @DisableFlags({FLAG_INCLUDE_REMOTE_ROOTS_IN_RECENTS})
    @EnableFlags({FLAG_USE_MATERIAL3, FLAG_USE_SEARCH_V2_READ_ONLY})
    public void testRecentsDoesNotContainRemoteRootItemsWhenFlagIsDisabled() throws Exception {
        createTestCloudProviderFileAndAssertPresenceInRecents(false);
    }

    /**
     * Ensure Recents does not show files from remote (eg. cloud) Roots when Searchv2 is disabled.
     *
     * @throws Exception
     */
    @Test
    @DisableFlags({FLAG_USE_MATERIAL3, FLAG_USE_SEARCH_V2_READ_ONLY})
    public void testRecentsDoesNotContainRemoteRootItemsWhenSearchV2IsDisabled() throws Exception {
        createTestCloudProviderFileAndAssertPresenceInRecents(false);
    }

    private void createTestCloudProviderFileAndAssertPresenceInRecents(boolean shouldBePresent)
            throws Exception {
        // Create a file with a random name in TestCloudProvider so we can ensure we're seeing it.
        final RootInfo cloudRoot = mCloudDocsHelper.getRoot(TestCloudProvider.ROOT_ID);
        final String fileName = Long.toHexString(System.currentTimeMillis()) + ".txt";
        mCloudDocsHelper.createDocument(cloudRoot, "text/plain", fileName);

        // Is the file present in the root of the provider?
        switchRoot("Test Cloud Provider");
        bots.directory.waitForDocument(fileName);

        // Is the file also present in recents?
        switchRoot("Recent");
        if (shouldBePresent) {
            bots.directory.waitForDocument(fileName);
        } else {
            bots.directory.waitUntilDocumentDoesNotExist(fileName);
        }
    }

    @Test
    @EnableFlags({FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3})
    public void testReSelectingRootClosesSearch() throws Exception {
        switchRoot("Recent");
        bots.search.doSearch("query");
        device.waitForIdle();
        // Dropdown options should be visible when search is active.
        bots.search.findDropdownTrigger(R.id.search_location_trigger).check(matches(isDisplayed()));

        // Re-select the Recent view; this should cancel the search.
        // Explicitly clicking the root (i.e. no `switchRoot`) because we want to test the root
        // switch actually cancels the search.
        EspressoBotsKt.openRoot(context, "Recent", getActivityLayoutId());
        device.waitForIdle();
        onView(withId(R.id.search_location_trigger)).check(matches(not(isDisplayed())));
        bots.search.assertSearchIsClosed();
    }

    @Test
    @EnableFlags({FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3})
    public void testSelectionBeRestoredAfterConfigurationChange() throws Exception {
        switchRoot("Recent");
        bots.directory.selectDocument(mFileImagePng, 1);

        // Recreate activity scenario to simulate configuration changes.
        mActivityScenario.recreate();

        // Assert the selection is restored and breadcrumb for the selected file is displayed.
        bots.directory.assertSelection(1);
        bots.breadcrumb.waitForBreadcrumbVisibility(R.id.breadcrumb_view_v2, View.VISIBLE);
        if (bots.main.inDrawerLayout()) {
            onView(withId(R.id.breadcrumb_top_divider)).check(matches(isDisplayed()));
        }
    }

    @Test
    @RequiresFlagsEnabled(FLAG_USE_ALLFILES_ROOT_FOR_RECENTS)
    @EnableFlags({FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3})
    public void testSelectionBeRestoredAfterConfigurationChange_allFilesRoot() throws Exception {
        switchRoot("Recent");
        bots.directory.selectDocument(mFileImagePng, 1);

        // Recreate activity scenario to simulate configuration changes.
        mActivityScenario.recreate();

        // Assert the selection is restored and breadcrumb for the selected file is displayed.
        bots.directory.assertSelection(1);
        bots.breadcrumb.waitForBreadcrumbVisibility(R.id.breadcrumb_view_v2, View.VISIBLE);
        // The breadcrumb full path is only supported when the use_allfiles_root_for_recents flag
        // is ON.
        onView(withId(R.id.breadcrumb_path_holder))
                .check(
                        bots.breadcrumb.pathMatches(
                                // The root path could be either "Device label" or
                                // "Virtual SD Card" (on emulator with SD cards).
                                ".*",
                                ExternalStorageProviderTestFilesRule.TEMPORARY_FILES_DIR_NAME,
                                mFileImagePng));
        if (bots.main.inDrawerLayout()) {
            onView(withId(R.id.breadcrumb_top_divider)).check(matches(isDisplayed()));
        }
    }

    @Test
    @EnableFlags({FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3})
    @RequiresFlagsEnabled(FLAG_USE_ALLFILES_ROOT_FOR_RECENTS)
    public void testNoScrollbarInBreadcrumbV2() throws Exception {
        Uri folder1 = null;
        try {
            DocumentsProviderHelper storageHelper = mTestFilesRule.docsHelper;
            RootInfo primaryRoot = storageHelper.getRoot(Providers.ROOT_ID_DEVICE);
            DocumentInfo download = storageHelper.findFile(primaryRoot.documentId, "Download");
            assertNotNull(download);

            // Create nested folders to trigger a long breadcrumb path. This should stretch beyond
            // the screen on small layouts, e.g. phones.
            folder1 = storageHelper.createFolder(download.derivedUri, "folder1");
            Uri folder2 = storageHelper.createFolder(folder1, "folder2");
            Uri folder3 = storageHelper.createFolder(folder2, "folder3");
            String fileName = "nestedFile.txt";
            storageHelper.createDocument(folder3, "text/plain", fileName);

            // Select the nested file to get a long breadcrumb.
            switchRoot("Recent");
            bots.directory.selectDocument(fileName, 1);
            bots.breadcrumb.waitForBreadcrumbVisibility(R.id.breadcrumb_view_v2, View.VISIBLE);

            // Check that the HorizontalScrollView does not have a visible scroll bar.
            onView(withId(R.id.breadcrumb_horizontal_scroll_view))
                    .check(
                            (view, noViewFoundException) -> {
                                if (noViewFoundException != null) {
                                    throw noViewFoundException;
                                }
                                HorizontalScrollView scrollView = (HorizontalScrollView) view;
                                assertFalse(
                                        "Horizontal scrollbar should be disabled",
                                        scrollView.isHorizontalScrollBarEnabled());
                            });
        } finally {
            deleteFileByUri(folder1);
        }
    }
}

