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

import static com.google.common.truth.Truth.assertThat;

import static junit.framework.Assert.assertEquals;
import static junit.framework.Assert.assertTrue;

import android.content.Context;
import android.database.Cursor;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import androidx.test.filters.MediumTest;

import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.base.RootInfo;
import com.android.documentsui.base.State;
import com.android.documentsui.sorting.SortDimension;
import com.android.documentsui.sorting.SortModel;
import com.android.documentsui.testing.ActivityManagers;
import com.android.documentsui.testing.TestEnv;
import com.android.documentsui.testing.TestFileTypeLookup;
import com.android.documentsui.testing.TestImmediateExecutor;
import com.android.documentsui.testing.TestProvidersAccess;
import com.android.modules.utils.build.SdkLevel;

import com.google.common.collect.Lists;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameter;
import org.junit.runners.Parameterized.Parameters;

@RunWith(Parameterized.class)
@MediumTest
public class GlobalSearchLoaderTest {

    private static final String SEARCH_STRING = "freddy";
    private static int FILE_FLAG = Document.FLAG_SUPPORTS_MOVE | Document.FLAG_SUPPORTS_DELETE
            | Document.FLAG_SUPPORTS_REMOVE;

    private TestEnv mEnv;
    private TestActivity mActivity;
    private GlobalSearchLoader mLoader;
    private TestConfigStore mTestConfigStore;
    private Bundle mQueryArgs = new Bundle();

    @Parameter(0)
    public boolean isPrivateSpaceEnabled;

    /**
     * Parametrize values for {@code isPrivateSpaceEnabled} to run all the tests twice once with
     * private space flag enabled and once with it disabled.
     */
    @Parameters(name = "privateSpaceEnabled={0}")
    public static Iterable<?> data() {
        return Lists.newArrayList(true, false);
    }

    @Before
    public void setUp() {
        mEnv = TestEnv.create();
        mActivity = TestActivity.create(mEnv);
        mActivity.activityManager = ActivityManagers.create(false);
        mTestConfigStore = new TestConfigStore();
        mEnv.state.configStore = mTestConfigStore;

        isPrivateSpaceEnabled &= SdkLevel.isAtLeastS();
        if (isPrivateSpaceEnabled) {
            mTestConfigStore.enablePrivateSpaceInPhotoPicker();
            mEnv.state.canForwardToProfileIdMap.put(TestProvidersAccess.USER_ID, true);
        }

        mEnv.state.action = State.ACTION_BROWSE;
        mEnv.state.acceptMimes = new String[]{"*/*"};

        mQueryArgs.putString(DocumentsContract.QUERY_ARG_DISPLAY_NAME, SEARCH_STRING);
        mLoader = new GlobalSearchLoader(mActivity, mEnv.providers, mEnv.state,
                TestImmediateExecutor.createLookup(), new TestFileTypeLookup(), mQueryArgs,
                TestProvidersAccess.USER_ID);

        final DocumentInfo doc = mEnv.model.createFile(SEARCH_STRING + ".jpg", FILE_FLAG);
        doc.lastModified = System.currentTimeMillis();
        mEnv.mockProviders.get(TestProvidersAccess.DOWNLOADS.authority)
                .setNextChildDocumentsReturns(doc);

        TestProvidersAccess.DOWNLOADS.flags |= DocumentsContract.Root.FLAG_SUPPORTS_SEARCH;
    }

    @After
    public void tearDown() {
        TestProvidersAccess.DOWNLOADS.flags &= ~DocumentsContract.Root.FLAG_SUPPORTS_SEARCH;
    }

    @Test
    public void testNotSearchableRoot_beIgnored() {
        TestProvidersAccess.PICKLES.flags |= DocumentsContract.Root.FLAG_LOCAL_ONLY;
        try {
            assertTrue(mLoader.shouldIgnoreRoot(TestProvidersAccess.PICKLES));
        } finally {
            TestProvidersAccess.PICKLES.flags &= ~DocumentsContract.Root.FLAG_LOCAL_ONLY;
        }
    }

    @Test
    public void testNotLocalOnlyRoot_beIgnored() {
        if (isPrivateSpaceEnabled) return;
        TestProvidersAccess.PICKLES.flags |= DocumentsContract.Root.FLAG_SUPPORTS_SEARCH;
        try {
            assertTrue(mLoader.shouldIgnoreRoot(TestProvidersAccess.PICKLES));
        } finally {
            TestProvidersAccess.PICKLES.flags &= ~DocumentsContract.Root.FLAG_SUPPORTS_SEARCH;
        }
    }

    @Test
    public void testShowAdvance_storageRoot_beIgnored() {
        TestProvidersAccess.HOME.flags |= DocumentsContract.Root.FLAG_SUPPORTS_SEARCH;
        try {
            assertTrue(mLoader.shouldIgnoreRoot(TestProvidersAccess.HOME));
        } finally {
            TestProvidersAccess.HOME.flags &= ~(DocumentsContract.Root.FLAG_SUPPORTS_SEARCH);
        }
    }

    @Test
    public void testLocalSearchRoot_isIgnored() {
        // This test verifies that roots supporting local search are ignored by this loader,
        // as local search is a V2 feature and GlobalSearchLoader is for V1 search.

        // Create a mock RootInfo that is considered a local search root by overriding
        // isLocalSearch to return true.
        final RootInfo localSearchRoot = new RootInfo() {
            @Override
            public boolean isLocalSearch(Context context) {
                return true;
            }
        };

        // Set flags so it's not ignored by other preliminary checks in shouldIgnoreRoot.
        // It must be a local-only root that supports search.
        localSearchRoot.flags = DocumentsContract.Root.FLAG_LOCAL_ONLY
                | DocumentsContract.Root.FLAG_SUPPORTS_SEARCH;

        // Verify that the loader ignores this root.
        assertTrue(mLoader.shouldIgnoreRoot(localSearchRoot));
    }

    @Test
    public void testCrossProfileRoot_notInTextSearch_beIgnored() {
        TestProvidersAccess.DOWNLOADS.userId = TestProvidersAccess.OtherUser.USER_ID;
        try {
            mEnv.state.supportsCrossProfile = true;
            mQueryArgs.remove(DocumentsContract.QUERY_ARG_DISPLAY_NAME);

            assertThat(mLoader.shouldIgnoreRoot(TestProvidersAccess.DOWNLOADS)).isTrue();
        } finally {
            TestProvidersAccess.DOWNLOADS.userId = TestProvidersAccess.USER_ID;
        }
    }

    @Test
    public void testCrossProfileRoot_inTextSearch_beIncluded() {
        mEnv.state.supportsCrossProfile = true;
        TestProvidersAccess.DOWNLOADS.userId = TestProvidersAccess.OtherUser.USER_ID;
        try {
            assertThat(mLoader.shouldIgnoreRoot(TestProvidersAccess.DOWNLOADS)).isFalse();
        } finally {
            TestProvidersAccess.DOWNLOADS.userId = TestProvidersAccess.USER_ID;
        }
    }

    @Test
    public void testSearchResult_includeDirectory() {
        final DocumentInfo doc = mEnv.model.createFolder(SEARCH_STRING);
        doc.lastModified = System.currentTimeMillis();

        mEnv.mockProviders.get(TestProvidersAccess.DOWNLOADS.authority)
                .setNextChildDocumentsReturns(doc);

        final DirectoryResult result = mLoader.loadInBackground();

        final Cursor c = result.getCursor();
        assertEquals(1, c.getCount());

        assertTrue(c.moveToFirst());
        final String mimeType = c.getString(c.getColumnIndex(Document.COLUMN_MIME_TYPE));
        assertEquals(Document.MIME_TYPE_DIR, mimeType);
    }

    @Test
    public void testShowOrHideHiddenFiles() {
        final DocumentInfo doc1 = mEnv.model.createFile(".test" + SEARCH_STRING);
        final DocumentInfo doc2 = mEnv.model.createFile("test" + SEARCH_STRING);
        doc1.documentId = ".test";
        doc2.documentId = "parent_folder/.hidden_folder/test";
        mEnv.mockProviders.get(TestProvidersAccess.DOWNLOADS.authority)
                .setNextChildDocumentsReturns(doc1, doc2);

        assertEquals(false, mLoader.mState.shouldShowHiddenFiles());
        DirectoryResult result = mLoader.loadInBackground();
        assertEquals(0, result.getCursor().getCount());

        mLoader.mState.setIsShowHiddenFiles(true);
        result = mLoader.loadInBackground();
        assertEquals(2, result.getCursor().getCount());
    }

    @Test
    public void testSearchResult_isNotMovable() {
        final DirectoryResult result = mLoader.loadInBackground();

        final Cursor c = result.getCursor();
        assertEquals(1, c.getCount());

        assertTrue(c.moveToFirst());
        final int flags = c.getInt(c.getColumnIndex(Document.COLUMN_FLAGS));
        assertEquals(0, flags & Document.FLAG_SUPPORTS_DELETE);
        assertEquals(0, flags & Document.FLAG_SUPPORTS_REMOVE);
        assertEquals(0, flags & Document.FLAG_SUPPORTS_MOVE);
    }

    @Test
    public void testSearchResult_includeDirectory_excludedOtherUsers() {
        TestProvidersAccess.DOWNLOADS.userId = TestProvidersAccess.USER_ID;
        TestProvidersAccess.PICKLES.userId = TestProvidersAccess.OtherUser.USER_ID;
        TestProvidersAccess.PICKLES.flags |= (DocumentsContract.Root.FLAG_SUPPORTS_SEARCH
                | DocumentsContract.Root.FLAG_LOCAL_ONLY);

        try {
            mEnv.state.canShareAcrossProfile = false;

            final DocumentInfo currentUserDoc =
                    mEnv.model.createFile(SEARCH_STRING + "_currentUser.pdf");
            currentUserDoc.lastModified = System.currentTimeMillis();
            mEnv.mockProviders
                    .get(TestProvidersAccess.DOWNLOADS.authority)
                    .setNextChildDocumentsReturns(currentUserDoc);

            final DocumentInfo otherUserDoc =
                    mEnv.model.createFile(SEARCH_STRING + "_otherUser.png");
            otherUserDoc.lastModified = System.currentTimeMillis();
            mEnv.mockProviders
                    .get(TestProvidersAccess.PICKLES.authority)
                    .setNextChildDocumentsReturns(otherUserDoc);

            final DirectoryResult result = mLoader.loadInBackground();
            final Cursor c = result.getCursor();

            assertThat(c.getCount()).isEqualTo(1);
            assertTrue(c.moveToFirst());
            final String docName = c.getString(c.getColumnIndex(Document.COLUMN_DISPLAY_NAME));
            assertThat(docName).contains("currentUser");
        } finally {
            TestProvidersAccess.DOWNLOADS.userId = TestProvidersAccess.USER_ID;
            TestProvidersAccess.PICKLES.userId = TestProvidersAccess.USER_ID;
            TestProvidersAccess.PICKLES.flags &=
                    ~(DocumentsContract.Root.FLAG_SUPPORTS_SEARCH
                            | DocumentsContract.Root.FLAG_LOCAL_ONLY);
        }
    }

    @Test
    public void testSearchResult_includeSearchString() {
        final DocumentInfo pdfDoc = mEnv.model.createFile(SEARCH_STRING + ".pdf");
        pdfDoc.lastModified = System.currentTimeMillis();

        final DocumentInfo apkDoc = mEnv.model.createFile(SEARCH_STRING + ".apk");
        apkDoc.lastModified = System.currentTimeMillis();

        final DocumentInfo testApkDoc = mEnv.model.createFile("test.apk");
        testApkDoc.lastModified = System.currentTimeMillis();

        mEnv.mockProviders.get(TestProvidersAccess.DOWNLOADS.authority)
                .setNextChildDocumentsReturns(pdfDoc, apkDoc, testApkDoc);

        mEnv.state.sortModel.sortByUser(
                SortModel.SORT_DIMENSION_ID_TITLE, SortDimension.SORT_DIRECTION_ASCENDING);

        final DirectoryResult result = mLoader.loadInBackground();
        final Cursor c = result.getCursor();

        assertEquals(2, c.getCount());

        assertTrue(c.moveToFirst());
        String displayName = c.getString(c.getColumnIndex(Document.COLUMN_DISPLAY_NAME));
        assertEquals(displayName, SEARCH_STRING + ".apk");

        assertTrue(c.moveToNext());
        displayName = c.getString(c.getColumnIndex(Document.COLUMN_DISPLAY_NAME));
        assertEquals(displayName, SEARCH_STRING + ".pdf");
    }

    @Test
    public void testSearchResult_includeDifferentRoot() {
        TestProvidersAccess.PICKLES.flags |=
                (DocumentsContract.Root.FLAG_SUPPORTS_SEARCH
                        | DocumentsContract.Root.FLAG_LOCAL_ONLY);

        try {
            final DocumentInfo pdfDoc = mEnv.model.createFile(SEARCH_STRING + ".pdf");
            pdfDoc.lastModified = System.currentTimeMillis();

            final DocumentInfo apkDoc = mEnv.model.createFile(SEARCH_STRING + ".apk");
            apkDoc.lastModified = System.currentTimeMillis();

            final DocumentInfo testApkDoc = mEnv.model.createFile("test.apk");
            testApkDoc.lastModified = System.currentTimeMillis();

            mEnv.mockProviders
                    .get(TestProvidersAccess.PICKLES.authority)
                    .setNextChildDocumentsReturns(pdfDoc, apkDoc, testApkDoc);

            mEnv.state.sortModel.sortByUser(
                    SortModel.SORT_DIMENSION_ID_TITLE, SortDimension.SORT_DIRECTION_ASCENDING);

            final DirectoryResult result = mLoader.loadInBackground();
            final Cursor c = result.getCursor();

            assertEquals(3, c.getCount());
        } finally {
            TestProvidersAccess.PICKLES.flags &=
                    ~(DocumentsContract.Root.FLAG_SUPPORTS_SEARCH
                            | DocumentsContract.Root.FLAG_LOCAL_ONLY);
        }
    }

    @Test
    public void testSearchResult_includeCurrentUserRootOnly() {
        TestProvidersAccess.PICKLES.userId = TestProvidersAccess.OtherUser.USER_ID;

        TestProvidersAccess.PICKLES.flags |= (DocumentsContract.Root.FLAG_SUPPORTS_SEARCH
                | DocumentsContract.Root.FLAG_LOCAL_ONLY);
        try {
            mEnv.state.canShareAcrossProfile = false;
            mEnv.state.supportsCrossProfile = true;

            final DocumentInfo pdfDoc = mEnv.model.createFile(SEARCH_STRING + ".pdf");
            pdfDoc.lastModified = System.currentTimeMillis();

            final DocumentInfo apkDoc = mEnv.model.createFile(SEARCH_STRING + ".apk");
            apkDoc.lastModified = System.currentTimeMillis();

            final DocumentInfo testApkDoc = mEnv.model.createFile("test.apk");
            testApkDoc.lastModified = System.currentTimeMillis();

            mEnv.mockProviders
                    .get(TestProvidersAccess.PICKLES.authority)
                    .setNextChildDocumentsReturns(pdfDoc, apkDoc, testApkDoc);
            mEnv.state.sortModel.sortByUser(
                    SortModel.SORT_DIMENSION_ID_TITLE, SortDimension.SORT_DIRECTION_ASCENDING);

            final DirectoryResult result = mLoader.loadInBackground();
            final Cursor c = result.getCursor();

            assertEquals(1, c.getCount());
        } finally {
            TestProvidersAccess.PICKLES.userId = TestProvidersAccess.USER_ID;
            TestProvidersAccess.PICKLES.flags &=
                    ~(DocumentsContract.Root.FLAG_SUPPORTS_SEARCH
                            | DocumentsContract.Root.FLAG_LOCAL_ONLY);
        }
    }


    @Test
    public void testSearchResult_includeBothUsersRoots() {
        if (isPrivateSpaceEnabled) {
            mEnv.state.canForwardToProfileIdMap.put(TestProvidersAccess.OtherUser.USER_ID, true);
        } else {
            mEnv.state.canShareAcrossProfile = true;
        }
        mEnv.state.supportsCrossProfile = true;

        final DocumentInfo pdfDoc = mEnv.model.createFile(SEARCH_STRING + ".pdf");
        pdfDoc.lastModified = System.currentTimeMillis();

        final DocumentInfo apkDoc = mEnv.model.createFile(SEARCH_STRING + ".apk");
        apkDoc.lastModified = System.currentTimeMillis();

        final DocumentInfo testApkDoc = mEnv.model.createFile("test.apk");
        testApkDoc.lastModified = System.currentTimeMillis();

        mEnv.mockProviders.get(TestProvidersAccess.PICKLES.authority)
                .setNextChildDocumentsReturns(pdfDoc, apkDoc, testApkDoc);
        TestProvidersAccess.PICKLES.userId = TestProvidersAccess.OtherUser.USER_ID;

        TestProvidersAccess.PICKLES.flags |= (DocumentsContract.Root.FLAG_SUPPORTS_SEARCH
                | DocumentsContract.Root.FLAG_LOCAL_ONLY);
        mEnv.state.sortModel.sortByUser(
                SortModel.SORT_DIMENSION_ID_TITLE, SortDimension.SORT_DIRECTION_ASCENDING);

        try {
            final DirectoryResult result = mLoader.loadInBackground();
            final Cursor c = result.getCursor();

            assertEquals(3, c.getCount());
        } finally {
            TestProvidersAccess.PICKLES.userId = TestProvidersAccess.USER_ID;
            TestProvidersAccess.PICKLES.flags &=
                    ~(DocumentsContract.Root.FLAG_SUPPORTS_SEARCH
                            | DocumentsContract.Root.FLAG_LOCAL_ONLY);
        }
    }


    @Test
    public void testSearchResult_emptyCurrentUsersRoot() {
        TestProvidersAccess.DOWNLOADS.userId = TestProvidersAccess.OtherUser.USER_ID;
        TestProvidersAccess.PICKLES.userId = TestProvidersAccess.OtherUser.USER_ID;
        TestProvidersAccess.PICKLES.flags |= (DocumentsContract.Root.FLAG_SUPPORTS_SEARCH
                | DocumentsContract.Root.FLAG_LOCAL_ONLY);

        try {
            mEnv.state.canShareAcrossProfile = false;
            mEnv.state.supportsCrossProfile = true;

            final DocumentInfo pdfDoc = mEnv.model.createFile(SEARCH_STRING + ".pdf");
            pdfDoc.lastModified = System.currentTimeMillis();

            mEnv.mockProviders
                    .get(TestProvidersAccess.PICKLES.authority)
                    .setNextChildDocumentsReturns(pdfDoc);

            mEnv.state.sortModel.sortByUser(
                    SortModel.SORT_DIMENSION_ID_TITLE, SortDimension.SORT_DIRECTION_ASCENDING);

            final DirectoryResult result = mLoader.loadInBackground();
            assertThat(result.getCursor().getCount()).isEqualTo(0);
            // We don't expect exception even if all roots are from other users.
            assertThat(result.exception).isNull();
        } finally {
            TestProvidersAccess.DOWNLOADS.userId = TestProvidersAccess.USER_ID;
            TestProvidersAccess.PICKLES.userId = TestProvidersAccess.USER_ID;
            TestProvidersAccess.PICKLES.flags &=
                    ~(DocumentsContract.Root.FLAG_SUPPORTS_SEARCH
                            | DocumentsContract.Root.FLAG_LOCAL_ONLY);
        }
    }
}
