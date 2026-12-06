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

package com.android.documentsui.picker;

import static com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3;
import static com.android.documentsui.util.FlagUtils.isUsePeekPreviewFlagEnabled;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import android.app.Activity;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.AsyncTask;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Path;

import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.test.filters.MediumTest;
import androidx.test.filters.SdkSuppress;

import com.android.documentsui.ActionModeAddons;
import com.android.documentsui.DocumentsAccess;
import com.android.documentsui.Injector;
import com.android.documentsui.MetricConsts;
import com.android.documentsui.R;
import com.android.documentsui.TestActionModeAddons;
import com.android.documentsui.TestConfigStore;
import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.base.DocumentStack;
import com.android.documentsui.base.Lookup;
import com.android.documentsui.base.Providers;
import com.android.documentsui.base.RootInfo;
import com.android.documentsui.base.Shared;
import com.android.documentsui.base.State;
import com.android.documentsui.base.State.ActionType;
import com.android.documentsui.clipping.ClipStore;
import com.android.documentsui.flags.Flags;
import com.android.documentsui.peek.PeekController;
import com.android.documentsui.picker.ActionHandler.Addons;
import com.android.documentsui.queries.SearchViewManager;
import com.android.documentsui.roots.ProvidersAccess;
import com.android.documentsui.rules.OverrideFlagsRule;
import com.android.documentsui.testing.DocumentStackAsserts;
import com.android.documentsui.testing.TestEnv;
import com.android.documentsui.testing.TestLastAccessedStorage;
import com.android.documentsui.testing.TestPeekViewManager;
import com.android.documentsui.testing.TestProvidersAccess;
import com.android.documentsui.testing.TestResolveInfo;
import com.android.documentsui.util.VersionUtils;
import com.android.modules.utils.build.SdkLevel;

import com.google.common.collect.Lists;

import org.junit.AfterClass;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameter;
import org.junit.runners.Parameterized.Parameters;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;

@RunWith(Parameterized.class)
@MediumTest
public class ActionHandlerTest {

    private static final String EXTRA_INTENT = "EXTRA_INTENT";
    private static final String EXTRA_USER = "EXTRA_USER";

    private final TestConfigStore mTestConfigStore = new TestConfigStore();

    private TestEnv mEnv;
    private TestActivity mActivity;
    private TestableActionHandler<TestActivity> mHandler;
    private TestLastAccessedStorage mLastAccessed;
    private PickCountRecordStorage mPickCountRecord;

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

    @Rule
    public final OverrideFlagsRule mOverrideFlagsRule = new OverrideFlagsRule();

    @Before
    public void setUp() {
        mEnv = TestEnv.create();
        mActivity = TestActivity.create(mEnv);
        mEnv.providers.configurePm(mActivity.packageMgr);
        mEnv.injector.pickResult = new PickResult();
        mLastAccessed = new TestLastAccessedStorage();
        mPickCountRecord = mock(PickCountRecordStorage.class);
        mEnv.state.configStore = mTestConfigStore;

        isPrivateSpaceEnabled = SdkLevel.isAtLeastS() && isPrivateSpaceEnabled;
        if (isPrivateSpaceEnabled) {
            mTestConfigStore.enablePrivateSpaceInPhotoPicker();
            mEnv.state.canForwardToProfileIdMap.put(TestProvidersAccess.USER_ID, true);
        }

        mHandler =
                new TestableActionHandler<>(
                        mActivity,
                        mEnv.state,
                        mEnv.providers,
                        mEnv.docs,
                        mEnv.searchViewManager,
                        mEnv::lookupExecutor,
                        mEnv.injector,
                        mLastAccessed,
                        mPickCountRecord,
                        isUsePeekPreviewFlagEnabled() ? new TestPeekViewManager() : null,
                        new TestActionModeAddons(),
                        mock(Runnable.class),
                        null);

        mEnv.selectionMgr.select("1");

        AsyncTask.setDefaultExecutor(mEnv.mExecutor);
    }

    private static class TestableActionHandler<T extends FragmentActivity & Addons>
            extends ActionHandler {

        private UpdatePickResultTask mTask;

        TestableActionHandler(
                T activity,
                State state,
                ProvidersAccess providers,
                DocumentsAccess docs,
                SearchViewManager searchMgr,
                Lookup<String, Executor> executors,
                Injector injector,
                LastAccessedStorage lastAccessed,
                PickCountRecordStorage pickCountRecordStorage,
                @Nullable PeekController peekController,
                @Nullable ActionModeAddons actionModeAddons,
                Runnable closeSelectionBar,
                ClipStore clipStore) {
            super(
                    activity,
                    state,
                    providers,
                    docs,
                    searchMgr,
                    executors,
                    injector,
                    lastAccessed,
                    peekController,
                    actionModeAddons,
                    closeSelectionBar,
                    clipStore);
            mTask =
                    new UpdatePickResultTask(
                            mActivity, mInjector.pickResult, pickCountRecordStorage);
        }

        @Override
        public UpdatePickResultTask getUpdatePickResultTask() {
            return mTask;
        }
    }

    @AfterClass
    public static void tearDownOnce() {
        AsyncTask.setDefaultExecutor(AsyncTask.THREAD_POOL_EXECUTOR);
    }

    @Test
    public void testInitLocation_RestoresIfStackIsLoaded() throws Exception {
        mEnv.state.stack.changeRoot(TestProvidersAccess.DOWNLOADS);
        mEnv.state.stack.push(TestEnv.FOLDER_0);

        mHandler.initLocation(mActivity.getIntent());
        mActivity.restoreRootAndDirectory.assertCalled();
    }

    @Test
    public void testInitLocation_LoadsRootDocIfStackOnlyHasRoot() throws Exception {
        mEnv.state.stack.changeRoot(TestProvidersAccess.HAMMY);

        mHandler.initLocation(mActivity.getIntent());
        assertRootPicked(TestProvidersAccess.HAMMY.getUri());
    }

    @Test
    public void testInitLocation_CopyDestination_DefaultsToDownloads() throws Exception {
        Intent intent = mActivity.getIntent();
        intent.setAction(Shared.ACTION_PICK_COPY_DESTINATION);
        mHandler.initLocation(mActivity.getIntent());
        assertRootPicked(TestProvidersAccess.DOWNLOADS.getUri());
    }

    @Test
    // TODO(b/236963677) Test is broken pre-S by ag/16425947. The change introduces usage
    // of PackageManager, which is mocked by the test and results in NPE.
    @SdkSuppress(minSdkVersion = 31, codeName = "S")
    public void testInitLocation_LaunchToDocuments() throws Exception {
        if (!mEnv.features.isLaunchToDocumentEnabled()) {
            return;
        }

        mEnv.docs.nextIsDocumentsUri = true;
        mEnv.docs.nextPath = new Path(
                TestProvidersAccess.HOME.rootId,
                Arrays.asList(
                        TestEnv.FOLDER_0.documentId,
                        TestEnv.FOLDER_1.documentId,
                        TestEnv.FILE_GIF.documentId));
        mEnv.docs.nextDocuments =
                Arrays.asList(TestEnv.FOLDER_0, TestEnv.FOLDER_1, TestEnv.FILE_GIF);

        mActivity.refreshCurrentRootAndDirectory.assertNotCalled();
        Intent intent = mActivity.getIntent();
        intent.setAction(Intent.ACTION_GET_CONTENT);
        intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, TestEnv.FILE_GIF.derivedUri);
        mHandler.initLocation(intent);

        mEnv.beforeAsserts();

        DocumentStackAsserts.assertEqualsTo(mEnv.state.stack, TestProvidersAccess.HOME,
                Arrays.asList(TestEnv.FOLDER_0, TestEnv.FOLDER_1));
        mActivity.refreshCurrentRootAndDirectory.assertCalled();
    }

    @Test
    public void testInitLocation_RestoresLastAccessedStack() throws Exception {
        if (!SdkLevel.isAtLeastS()) return;
        final DocumentStack stack =
                new DocumentStack(TestProvidersAccess.HAMMY, TestEnv.FOLDER_0, TestEnv.FOLDER_1);
        mLastAccessed.setLastAccessed(mActivity, stack);

        mHandler.initLocation(mActivity.getIntent());

        mEnv.beforeAsserts();
        assertEquals(stack, mEnv.state.stack);
        mActivity.refreshCurrentRootAndDirectory.assertCalled();
    }

    @Test
    public void testInitLocation_DefaultToRecents_ActionGetContent() throws Exception {
        testInitLocationDefaultToRecentsOnAction(State.ACTION_GET_CONTENT);
    }

    @Test
    public void testInitLocation_DefaultToRecents_ActionOpen() throws Exception {
        testInitLocationDefaultToRecentsOnAction(State.ACTION_OPEN);
    }

    @Test
    public void testInitLocation_DefaultsToDownloads_ActionCreate() throws Exception {
        testInitLocationDefaultToDownloadsOnAction(State.ACTION_CREATE);
    }

    @Test
    public void testInitLocation_DefaultToDeviceRoot_ActionOpenTree() throws Exception {
        mEnv.state.action = State.ACTION_OPEN_TREE;

        mHandler.initLocation(mActivity.getIntent());

        assertRootPicked(TestProvidersAccess.EXTERNALSTORAGE.getUri());
    }

    @Test
    // TODO(b/236963677) Test is broken pre-S by ag/16425947. The change introduces usage
    // of PackageManager, which is mocked by the test and results in NPE.
    @SdkSuppress(minSdkVersion = 31, codeName = "S")
    public void testInitLocation_DefaultToDeviceRoot_ActionOpenTree_RootDoesNotSupportChildren()
            throws Exception {
        mEnv.state.action = State.ACTION_OPEN_TREE;

        String authority = TestProvidersAccess.NO_TREE_ROOT.authority;
        String rootId = TestProvidersAccess.NO_TREE_ROOT.rootId;
        Uri hintUri = DocumentsContract.buildRootUri(authority, rootId);

        mActivity.getIntent().putExtra(DocumentsContract.EXTRA_INITIAL_URI, hintUri);
        mHandler.initLocation(mActivity.getIntent());

        assertRootPicked(TestProvidersAccess.EXTERNALSTORAGE.getUri());
    }

    @Test
    @EnableFlags({
        Flags.FLAG_USE_MATERIAL3,
        Flags.FLAG_HOME_SCREEN_FILES_RO,
        Flags.FLAG_USE_SEARCH_V2_READ_ONLY,
        Flags.FLAG_USE_ALLFILES_ROOT_FOR_RECENTS
    })
    public void testGetDefaultRootUriWithFallback() {
        mActivity.resources.strings.put(R.string.default_root_uri, "not a uri");
        assertEquals(
                DocumentsContract.buildRootUri(
                        Providers.AUTHORITY_STORAGE, Providers.ROOT_ID_DEVICE),
                mHandler.getDefaultRootUri(State.ACTION_CREATE));
    }

    @Test
    @EnableFlags({
        Flags.FLAG_USE_MATERIAL3,
        Flags.FLAG_USE_SEARCH_V2_READ_ONLY,
        Flags.FLAG_USE_ALLFILES_ROOT_FOR_RECENTS
    })
    @DisableFlags({Flags.FLAG_HOME_SCREEN_FILES_RO})
    public void testGetDefaultRootUriWithFallbackHomescreenFlagDisabled() {
        mActivity.resources.strings.put(R.string.default_root_uri, "not a uri");
        assertEquals(
                DocumentsContract.buildRootUri(
                        Providers.AUTHORITY_DOWNLOADS, Providers.ROOT_ID_DOWNLOADS),
                mHandler.getDefaultRootUri(State.ACTION_CREATE));
    }

    @Test
    @EnableFlags({
        Flags.FLAG_USE_MATERIAL3,
        Flags.FLAG_HOME_SCREEN_FILES_RO,
        Flags.FLAG_USE_SEARCH_V2_READ_ONLY,
        Flags.FLAG_USE_ALLFILES_ROOT_FOR_RECENTS
    })
    public void testGetDefaultRootUriWithoutFallback() {
        Uri expected = TestProvidersAccess.DOWNLOADS.getUri();
        mActivity.resources.strings.put(R.string.default_root_uri, expected.toString());

        assertEquals(expected, mHandler.getDefaultRootUri(State.ACTION_BROWSE));
    }

    @Test
    @EnableFlags({
        Flags.FLAG_USE_MATERIAL3,
        Flags.FLAG_USE_SEARCH_V2_READ_ONLY,
        Flags.FLAG_USE_ALLFILES_ROOT_FOR_RECENTS
    })
    @DisableFlags({Flags.FLAG_HOME_SCREEN_FILES_RO})
    public void testGetDefaultRootUriWithoutFallbackHomescreenFlagDisabled() {
        Uri expected = TestProvidersAccess.DOWNLOADS.getUri();
        mActivity.resources.strings.put(R.string.default_root_uri, expected.toString());

        assertEquals(expected, mHandler.getDefaultRootUri(State.ACTION_BROWSE));
    }

    @Test
    public void testOpenContainerDocument() {
        mHandler.openContainerDocument(TestEnv.FOLDER_0);

        assertEquals(TestEnv.FOLDER_0, mEnv.state.stack.peek());

        mActivity.refreshCurrentRootAndDirectory.assertCalled();
    }

    @Test
    public void testOpenContainerDocument_sameDocumentInfo() {
        mHandler.openContainerDocument(TestEnv.FOLDER_0);
        assertEquals(1, mEnv.state.stack.size());
        mHandler.openContainerDocument(TestEnv.FOLDER_0);
        assertEquals(1, mEnv.state.stack.size());
        mHandler.openContainerDocument(TestEnv.FOLDER_1);
        assertEquals(2, mEnv.state.stack.size());
        mHandler.openContainerDocument(TestEnv.FOLDER_1);
        assertEquals(2, mEnv.state.stack.size());
        mHandler.openContainerDocument(TestEnv.FOLDER_2);
        assertEquals(3, mEnv.state.stack.size());
        mHandler.openContainerDocument(TestEnv.FOLDER_2);
        assertEquals(3, mEnv.state.stack.size());
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testOpenContainerDocument_trimStack() {
        mHandler.openContainerDocument(TestEnv.FOLDER_0);
        mHandler.openContainerDocument(TestEnv.FOLDER_1);
        mHandler.openContainerDocument(TestEnv.FOLDER_2);
        assertEquals(3, mEnv.state.stack.size());
        mHandler.openContainerDocument(TestEnv.FOLDER_0);
        assertEquals(1, mEnv.state.stack.size());
    }

    @Test
    @DisableFlags(FLAG_USE_MATERIAL3)
    public void testOpenContainerDocument_doNotTrimStack() {
        mHandler.openContainerDocument(TestEnv.FOLDER_0);
        mHandler.openContainerDocument(TestEnv.FOLDER_1);
        mHandler.openContainerDocument(TestEnv.FOLDER_2);
        assertEquals(3, mEnv.state.stack.size());
        mHandler.openContainerDocument(TestEnv.FOLDER_0);
        assertEquals(4, mEnv.state.stack.size());
    }

    @Test
    public void testIncreasePickCountRecordCalled() throws Exception {
        mEnv.state.action = State.ACTION_GET_CONTENT;
        mEnv.state.stack.changeRoot(TestProvidersAccess.HOME);
        mEnv.state.stack.push(TestEnv.FOLDER_1);

        mActivity.finishedHandler.assertNotCalled();
        mHandler.finishPicking(TestEnv.FILE_JPG, TestEnv.FILE_JPG.derivedUri);

        mEnv.beforeAsserts();

        verify(mPickCountRecord).increasePickCountRecord(
                mActivity.getApplicationContext(), TestEnv.FILE_JPG.derivedUri);

        mActivity.finishedHandler.assertCalled();
    }

    @Test
    public void testPickDocument_SetsCorrectResultAndFinishes_ActionPickCopyDestination()
            throws Exception {

        mEnv.state.action = State.ACTION_PICK_COPY_DESTINATION;
        mEnv.state.stack.changeRoot(TestProvidersAccess.HOME);
        mEnv.state.stack.push(TestEnv.FOLDER_1);
        mEnv.state.stack.push(TestEnv.FOLDER_2);

        mActivity.finishedHandler.assertNotCalled();

        mHandler.pickDocument(null, TestEnv.FOLDER_2);

        mEnv.beforeAsserts();

        assertLastAccessedStackUpdated();

        assertEquals(Activity.RESULT_OK, (long) mActivity.setResult.getLastValue().first);
        final Intent result = mActivity.setResult.getLastValue().second;
        assertPermission(result, Intent.FLAG_GRANT_READ_URI_PERMISSION, false);
        assertPermission(result, Intent.FLAG_GRANT_WRITE_URI_PERMISSION, false);
        assertPermission(result, Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION, false);
        assertPermission(result, Intent.FLAG_GRANT_PREFIX_URI_PERMISSION, false);
        assertContent(result, TestEnv.FOLDER_2.derivedUri);

        mActivity.finishedHandler.assertCalled();
    }

    @Test
    public void testPickDocument_SetsCorrectResultAndFinishes_ActionOpenTree() throws Exception {
        mEnv.state.action = State.ACTION_OPEN_TREE;
        mEnv.state.stack.changeRoot(TestProvidersAccess.HOME);
        mEnv.state.stack.push(TestEnv.FOLDER_1);
        mEnv.state.stack.push(TestEnv.FOLDER_2);

        mActivity.finishedHandler.assertNotCalled();

        Uri uri = DocumentsContract.buildTreeDocumentUri(
                TestEnv.FOLDER_2.authority, TestEnv.FOLDER_2.documentId);
        mHandler.finishPicking(TestEnv.FOLDER_2, uri);

        mEnv.beforeAsserts();

        assertLastAccessedStackUpdated();

        assertEquals(Activity.RESULT_OK, (long) mActivity.setResult.getLastValue().first);
        final Intent result = mActivity.setResult.getLastValue().second;
        assertPermission(result, Intent.FLAG_GRANT_READ_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_WRITE_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_PREFIX_URI_PERMISSION, true);
        assertContent(result, DocumentsContract.buildTreeDocumentUri(
                TestProvidersAccess.HOME.authority, TestEnv.FOLDER_2.documentId));

        mActivity.finishedHandler.assertCalled();
    }

    @Test
    public void testSaveDocument_SetsCorrectResultAndFinishes() throws Exception {
        mEnv.state.action = State.ACTION_CREATE;
        mEnv.state.stack.changeRoot(TestProvidersAccess.HOME);
        mEnv.state.stack.push(TestEnv.FOLDER_1);

        final String mimeType = "audio/aac";
        final String displayName = "foobar.m4a";

        mHandler.saveDocument(mimeType, displayName, (boolean inProgress) -> {
        });

        mEnv.beforeAsserts();

        mEnv.docs.assertCreatedDocument(TestEnv.FOLDER_1, mimeType, displayName);
        final Uri docUri = mEnv.docs.getLastCreatedDocumentUri();

        assertLastAccessedStackUpdated();

        assertEquals(Activity.RESULT_OK, (long) mActivity.setResult.getLastValue().first);
        final Intent result = mActivity.setResult.getLastValue().second;
        assertPermission(result, Intent.FLAG_GRANT_READ_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_WRITE_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_PREFIX_URI_PERMISSION, false);
        assertContent(result, docUri);

        mActivity.finishedHandler.assertCalled();
    }

    @Test
    public void testSaveDocument_ConfirmsOverwrite() {
        if (!mEnv.features.isOverwriteConfirmationEnabled()) {
            return;
        }

        mEnv.state.action = State.ACTION_CREATE;
        mEnv.state.stack.changeRoot(TestProvidersAccess.HOME);
        mEnv.state.stack.push(TestEnv.FOLDER_1);

        mHandler.saveDocument(null, TestEnv.FILE_JPG);

        mEnv.dialogs.assertOverwriteConfirmed(TestEnv.FILE_JPG);
    }

    @Test
    public void testPickDocument_ConfirmsOpenTree() {
        mEnv.state.action = State.ACTION_OPEN_TREE;
        mEnv.state.stack.changeRoot(TestProvidersAccess.HOME);

        mHandler.pickDocument(null, TestEnv.FOLDER_1);

        mEnv.dialogs.assertDocumentTreeConfirmed(TestEnv.FOLDER_1);
    }

    @Test
    @EnableFlags({Flags.FLAG_USE_MATERIAL3})
    public void testPickSelected_SingleDocuments() throws Exception {
        mEnv.state.action = State.ACTION_OPEN;

        mEnv.selectDocument(TestEnv.FILE_JPG);
        mHandler.pickSelected();

        mEnv.beforeAsserts();

        mActivity.documentPicked.assertCalled();
        DocumentInfo doc = mActivity.documentPicked.getLastValue();
        assertNotNull(doc);
        assertEquals(TestEnv.FILE_JPG, doc);
    }

    @Test
    @EnableFlags({Flags.FLAG_USE_MATERIAL3})
    public void testPickSelected_MultiDocuments() throws Exception {
        mEnv.state.action = State.ACTION_GET_CONTENT;

        mEnv.selectDocument(TestEnv.FILE_JPG);
        mEnv.selectDocument(TestEnv.FILE_GIF);
        mHandler.pickSelected();

        mEnv.beforeAsserts();

        mActivity.documentsPicked.assertCalled();
        List<DocumentInfo> docs = mActivity.documentsPicked.getLastValue();
        assertNotNull(docs);
        assertEquals(Arrays.asList(TestEnv.FILE_JPG, TestEnv.FILE_GIF), docs);
    }

    @Test
    public void testFinishPicking_SetsCorrectResultAndFinishes_ActionGetContent() throws Exception {
        mEnv.state.action = State.ACTION_GET_CONTENT;
        mEnv.state.stack.changeRoot(TestProvidersAccess.HOME);
        mEnv.state.stack.push(TestEnv.FOLDER_1);

        mActivity.finishedHandler.assertNotCalled();

        mHandler.finishPicking(TestEnv.FILE_JPG, TestEnv.FILE_JPG.derivedUri);

        mEnv.beforeAsserts();

        assertLastAccessedStackUpdated();

        assertEquals(Activity.RESULT_OK, (long) mActivity.setResult.getLastValue().first);
        final Intent result = mActivity.setResult.getLastValue().second;
        assertPermission(result, Intent.FLAG_GRANT_READ_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_WRITE_URI_PERMISSION, false);
        assertPermission(result, Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION, false);
        assertPermission(result, Intent.FLAG_GRANT_PREFIX_URI_PERMISSION, false);
        assertContent(result, TestEnv.FILE_JPG.derivedUri);

        mActivity.finishedHandler.assertCalled();
    }

    @Test
    public void testFinishPicking_SetsCorrectResultAndFinishes_ActionGetContent_MultipleSelection()
            throws Exception {
        mEnv.state.action = State.ACTION_GET_CONTENT;
        mEnv.state.stack.changeRoot(TestProvidersAccess.HOME);
        mEnv.state.stack.push(TestEnv.FOLDER_1);
        mEnv.state.acceptMimes = new String[]{"image/*"};

        mActivity.finishedHandler.assertNotCalled();

        mHandler.finishPicking(null, TestEnv.FILE_JPG.derivedUri, TestEnv.FILE_GIF.derivedUri);

        mEnv.beforeAsserts();

        assertLastAccessedStackUpdated();

        assertEquals(Activity.RESULT_OK, (long) mActivity.setResult.getLastValue().first);
        final Intent result = mActivity.setResult.getLastValue().second;
        assertPermission(result, Intent.FLAG_GRANT_READ_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_WRITE_URI_PERMISSION, false);
        assertPermission(result, Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION, false);
        assertPermission(result, Intent.FLAG_GRANT_PREFIX_URI_PERMISSION, false);
        assertContent(result, TestEnv.FILE_JPG.derivedUri, TestEnv.FILE_GIF.derivedUri);

        mActivity.finishedHandler.assertCalled();
    }

    @Test
    public void testFinishPicking_SetsCorrectResultAndFinishes_ActionOpen() throws Exception {
        mEnv.state.action = State.ACTION_OPEN;
        mEnv.state.stack.changeRoot(TestProvidersAccess.HOME);
        mEnv.state.stack.push(TestEnv.FOLDER_1);

        mActivity.finishedHandler.assertNotCalled();

        mHandler.finishPicking(TestEnv.FILE_JPG, TestEnv.FILE_JPG.derivedUri);

        mEnv.beforeAsserts();

        assertLastAccessedStackUpdated();

        assertEquals(Activity.RESULT_OK, (long) mActivity.setResult.getLastValue().first);
        final Intent result = mActivity.setResult.getLastValue().second;
        assertPermission(result, Intent.FLAG_GRANT_READ_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_WRITE_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_PREFIX_URI_PERMISSION, false);
        assertContent(result, TestEnv.FILE_JPG.derivedUri);

        mActivity.finishedHandler.assertCalled();
    }

    @Test
    public void testFinishPicking_BlocksAuthorityMismatch() throws Exception {
        mEnv.state.action = State.ACTION_OPEN;
        // Stack points to HOME authority
        mEnv.state.stack.changeRoot(TestProvidersAccess.HOME);
        mEnv.state.stack.push(TestEnv.FOLDER_1);

        mActivity.finishedHandler.assertNotCalled();

        // Try to pick a URI from DOWNLOADS authority while in HOME
        Uri mismatchedUri =
                DocumentsContract.buildDocumentUri(Providers.AUTHORITY_DOWNLOADS, "some_doc_id");

        mHandler.finishPicking(null, mismatchedUri);

        mEnv.beforeAsserts();

        // setResult should have been called with RESULT_CANCELED due to authority mismatch
        assertThat(mActivity.setResult.getLastValue().first).isEqualTo(Activity.RESULT_CANCELED);
        mActivity.finishedHandler.assertCalled();
    }

    @Test
    public void testFinishPicking_AllowsMixedAuthorities_InRecents() throws Exception {
        mEnv.state.action = State.ACTION_OPEN;
        mEnv.state.acceptMimes = new String[] {"*/*"};
        mEnv.state.stack.changeRoot(TestProvidersAccess.RECENTS);
        assertThat(mEnv.state.stack.peek()).isNotNull();

        mActivity.finishedHandler.assertNotCalled();

        Uri uri1 = DocumentsContract.buildDocumentUri(Providers.AUTHORITY_STORAGE, "doc1");
        Uri uri2 = DocumentsContract.buildDocumentUri(Providers.AUTHORITY_DOWNLOADS, "doc2");

        mHandler.finishPicking(null, uri1, uri2);

        // THREAD_POOL_EXECUTOR is used in Recents, so we must wait for the result.
        verify(mActivity, timeout(1000)).setResult(eq(Activity.RESULT_OK), any(), anyInt());

        mEnv.beforeAsserts();

        // Mixed authorities are allowed in Recents
        assertThat(mActivity.setResult.getLastValue().first).isEqualTo(Activity.RESULT_OK);
        mActivity.finishedHandler.assertCalled();
    }

    @Test
    public void testFinishPicking_SetsCorrectResultAndFinishes_ActionOpen_MultipleSelection()
            throws Exception {
        mEnv.state.action = State.ACTION_OPEN;
        mEnv.state.stack.changeRoot(TestProvidersAccess.HOME);
        mEnv.state.stack.push(TestEnv.FOLDER_1);
        mEnv.state.acceptMimes = new String[]{"image/*"};

        mActivity.finishedHandler.assertNotCalled();

        mHandler.finishPicking(null, TestEnv.FILE_JPG.derivedUri, TestEnv.FILE_GIF.derivedUri);

        mEnv.beforeAsserts();

        assertLastAccessedStackUpdated();

        assertEquals(Activity.RESULT_OK, (long) mActivity.setResult.getLastValue().first);
        final Intent result = mActivity.setResult.getLastValue().second;
        assertPermission(result, Intent.FLAG_GRANT_READ_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_WRITE_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_PREFIX_URI_PERMISSION, false);
        assertContent(result, TestEnv.FILE_JPG.derivedUri, TestEnv.FILE_GIF.derivedUri);

        mActivity.finishedHandler.assertCalled();
    }

    @Test
    public void testFinishPicking_SetsCorrectResultAndFinishes_ActionCreate() throws Exception {
        mEnv.state.action = State.ACTION_CREATE;
        mEnv.state.stack.changeRoot(TestProvidersAccess.HOME);
        mEnv.state.stack.push(TestEnv.FOLDER_1);

        mActivity.finishedHandler.assertNotCalled();

        mHandler.finishPicking(TestEnv.FILE_JPG, TestEnv.FILE_JPG.derivedUri);

        mEnv.beforeAsserts();

        assertLastAccessedStackUpdated();

        assertEquals(Activity.RESULT_OK, (long) mActivity.setResult.getLastValue().first);
        final Intent result = mActivity.setResult.getLastValue().second;
        assertPermission(result, Intent.FLAG_GRANT_READ_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_WRITE_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION, true);
        assertPermission(result, Intent.FLAG_GRANT_PREFIX_URI_PERMISSION, false);
        assertContent(result, TestEnv.FILE_JPG.derivedUri);

        mActivity.finishedHandler.assertCalled();
    }

    @Test
    @EnableFlags({Flags.FLAG_USE_MATERIAL3})
    public void testFinishPicking_SetsResultTypeWhileSearching_NotSearching() throws Exception {
        mEnv.state.action = State.ACTION_GET_CONTENT;
        mEnv.state.stack.changeRoot(TestProvidersAccess.HOME);
        mEnv.state.stack.push(TestEnv.FOLDER_1);

        mHandler.finishPicking(TestEnv.FILE_JPG, TestEnv.FILE_JPG.derivedUri);

        mEnv.beforeAsserts();

        assertEquals(
                MetricConsts.RESULT_TYPE_NOT_SEARCHING,
                mEnv.injector.pickResult.getSearchResultType());
    }

    @Test
    @EnableFlags({Flags.FLAG_USE_MATERIAL3})
    public void testFinishPicking_SetsResultTypeWhileSearching_Keyword() throws Exception {
        mEnv.state.action = State.ACTION_GET_CONTENT;
        mEnv.state.stack.changeRoot(TestProvidersAccess.HOME);
        mEnv.state.stack.push(TestEnv.FOLDER_1);
        mEnv.searchViewManager.setCurrentSearch(TestEnv.FILE_JPG.displayName);

        mHandler.finishPicking(TestEnv.FILE_JPG, TestEnv.FILE_JPG.derivedUri);

        mEnv.beforeAsserts();

        assertEquals(
                MetricConsts.RESULT_TYPE_KEYWORD, mEnv.injector.pickResult.getSearchResultType());
    }

    @Test
    @EnableFlags({Flags.FLAG_USE_MATERIAL3})
    public void testFinishPicking_SetsResultTypeWhileSearching_KeywordCase() throws Exception {
        mEnv.state.action = State.ACTION_GET_CONTENT;
        mEnv.state.stack.changeRoot(TestProvidersAccess.HOME);
        mEnv.state.stack.push(TestEnv.FOLDER_1);
        mEnv.searchViewManager.setCurrentSearch(
                TestEnv.FILE_JPG.displayName.toUpperCase(Locale.getDefault()));

        mHandler.finishPicking(TestEnv.FILE_JPG, TestEnv.FILE_JPG.derivedUri);

        mEnv.beforeAsserts();

        assertEquals(
                MetricConsts.RESULT_TYPE_KEYWORD, mEnv.injector.pickResult.getSearchResultType());
    }

    @Test
    @EnableFlags({Flags.FLAG_USE_MATERIAL3, Flags.FLAG_USE_LOCAL_SEARCH_PROVIDER})
    public void testFinishPicking_SetsResultTypeWhileSearching_Semantic() throws Exception {
        mEnv.state.action = State.ACTION_GET_CONTENT;
        mEnv.state.stack.changeRoot(TestProvidersAccess.HOME);
        mEnv.state.stack.push(TestEnv.FOLDER_1);
        mEnv.searchViewManager.setCurrentSearch("semantic search keyword");

        mHandler.finishPicking(TestEnv.FILE_JPG, TestEnv.FILE_JPG.derivedUri);

        mEnv.beforeAsserts();

        assertEquals(
                MetricConsts.RESULT_TYPE_SEMANTIC, mEnv.injector.pickResult.getSearchResultType());
    }

    @Test
    public void testOpenAppRoot() throws Exception {
        mHandler.openRoot(TestResolveInfo.create(), TestProvidersAccess.USER_ID);
        assertNotNull(mActivity.startActivity.getLastValue());
    }

    @Test
    public void testOpenAppRoot_otherUser() throws Exception {
        ResolveInfo info = TestResolveInfo.create();
        if (isPrivateSpaceEnabled) {
            mEnv.state.canForwardToProfileIdMap.put(TestProvidersAccess.OtherUser.USER_ID, true);
        } else {
            mEnv.state.canShareAcrossProfile = true;
        }
        mHandler.openRoot(info, TestProvidersAccess.OtherUser.USER_ID);
        assertThat(mActivity.startActivityAsUser.getLastValue().first.getComponent()).isEqualTo(
                new ComponentName(info.activityInfo.applicationInfo.packageName,
                        info.activityInfo.name));
        assertThat(mActivity.startActivityAsUser.getLastValue().second)
                .isEqualTo(TestProvidersAccess.OtherUser.USER_HANDLE);

        int flags = mActivity.startActivityAsUser.getLastValue().first.getFlags();
        assertEquals(0, flags & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        assertEquals(0, flags & Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        assertEquals(0, flags & Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        assertEquals(0, flags & Intent.FLAG_GRANT_READ_URI_PERMISSION);
        assertEquals(Intent.FLAG_ACTIVITY_FORWARD_RESULT,
                flags & Intent.FLAG_ACTIVITY_FORWARD_RESULT);
        assertEquals(Intent.FLAG_ACTIVITY_PREVIOUS_IS_TOP,
                flags & Intent.FLAG_ACTIVITY_PREVIOUS_IS_TOP);
    }

    @Test
    public void testOpenAppRoot_removeFlagsAddForwardResult() throws Exception {
        ResolveInfo info = TestResolveInfo.create();
        mActivity.intent.setFlags(Intent.FLAG_ACTIVITY_FORWARD_RESULT
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        mHandler.openRoot(info, TestProvidersAccess.USER_ID);
        assertThat(mActivity.startActivity.getLastValue().getComponent()).isEqualTo(
                new ComponentName(info.activityInfo.applicationInfo.packageName,
                        info.activityInfo.name));

        int flags = mActivity.startActivity.getLastValue().getFlags();
        assertEquals(0, flags & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        assertEquals(0, flags & Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        assertEquals(0, flags & Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        assertEquals(0, flags & Intent.FLAG_GRANT_READ_URI_PERMISSION);
        assertEquals(Intent.FLAG_ACTIVITY_FORWARD_RESULT,
                flags & Intent.FLAG_ACTIVITY_FORWARD_RESULT);
        assertEquals(Intent.FLAG_ACTIVITY_PREVIOUS_IS_TOP,
                flags & Intent.FLAG_ACTIVITY_PREVIOUS_IS_TOP);
    }

    @Test
    public void testOpenAppRootWithQueryContent_matchedContent() throws Exception {
        final String queryContent = "query";
        mActivity.intent.putExtra(Intent.EXTRA_CONTENT_QUERY, queryContent);
        mHandler.openRoot(TestResolveInfo.create(), TestProvidersAccess.USER_ID);
        assertEquals(queryContent,
                mActivity.startActivity.getLastValue().getStringExtra(
                        Intent.EXTRA_CONTENT_QUERY));
    }

    @Test
    public void testOpenAppRoot_doesNotHappen_differentUser() throws Exception {
        final String queryContent = "query";
        mActivity.intent.putExtra(Intent.EXTRA_CONTENT_QUERY, queryContent);
        mHandler.openRoot(TestResolveInfo.create(), TestProvidersAccess.OtherUser.USER_ID);
        assertThat(mActivity.startActivityForResult.getLastValue()).isNull();
        mEnv.dialogs.assertActionNotAllowedShown();
    }

    @Test
    public void testPreviewItem() throws Exception {
        mActivity.resources.setQuickViewerPackage("corptropolis.viewer");
        mActivity.currentRoot = TestProvidersAccess.HOME;

        mHandler.onDocumentOpened(TestEnv.FILE_GIF, ActionHandler.VIEW_TYPE_PREVIEW,
                ActionHandler.VIEW_TYPE_REGULAR, true);
        mActivity.assertActivityStarted(Intent.ACTION_QUICK_VIEW);
    }

    @Test
    public void testPreviewItem_onOtherUser() throws Exception {
        if (VersionUtils.isAtLeastR()) {
            mActivity.resources.setQuickViewerPackage("corptropolis.viewer");
            mActivity.currentRoot = TestProvidersAccess.OtherUser.DOWNLOADS;
            mEnv.model.reset();
            DocumentInfo otherUserDoc = mEnv.model.createDocumentForUser("a.png",
                    "image/png", /* flags= */ 0, System.currentTimeMillis(),
                    TestProvidersAccess.OtherUser.USER_ID);
            mEnv.model.update();

            mHandler.onDocumentOpened(otherUserDoc, ActionHandler.VIEW_TYPE_PREVIEW,
                    ActionHandler.VIEW_TYPE_REGULAR, true);
            mActivity.assertActivityAsUserStarted(Intent.ACTION_QUICK_VIEW,
                    TestProvidersAccess.OtherUser.USER_HANDLE);
        }
    }

    @Test
    public void testPreviewItem_archives() throws Exception {
        mActivity.resources.setQuickViewerPackage("corptropolis.viewer");
        mActivity.currentRoot = TestProvidersAccess.HOME;

        mHandler.onDocumentOpened(TestEnv.FILE_ARCHIVE, ActionHandler.VIEW_TYPE_PREVIEW,
                ActionHandler.VIEW_TYPE_REGULAR, true);
        mActivity.assertActivityStarted(Intent.ACTION_QUICK_VIEW);
    }

    @Test
    public void testPreviewItem_noQuickViewer() throws Exception {
        mActivity.currentRoot = TestProvidersAccess.HOME;

        mHandler.onDocumentOpened(TestEnv.FILE_GIF, ActionHandler.VIEW_TYPE_PREVIEW,
                ActionHandler.VIEW_TYPE_REGULAR, true);
        mActivity.assertActivityStarted(Intent.ACTION_VIEW);
    }

    private void testInitLocationDefaultToRecentsOnAction(@ActionType int action)
            throws Exception {
        mEnv.state.action = action;

        mActivity.refreshCurrentRootAndDirectory.assertNotCalled();

        mHandler.initLocation(mActivity.getIntent());

        mEnv.beforeAsserts();
        assertEquals(TestProvidersAccess.RECENTS, mEnv.state.stack.getRoot());
        mActivity.refreshCurrentRootAndDirectory.assertCalled();
    }

    private void testInitLocationDefaultToDownloadsOnAction(@ActionType int action)
            throws Exception {
        mEnv.state.action = action;
        mActivity.resources.strings.put(R.string.default_root_uri,
                TestProvidersAccess.DOWNLOADS.getUri().toString());

        mActivity.refreshCurrentRootAndDirectory.assertNotCalled();

        mHandler.initLocation(mActivity.getIntent());

        assertRootPicked(TestProvidersAccess.DOWNLOADS.getUri());
    }

    private void assertRootPicked(Uri expectedUri) throws Exception {
        mEnv.beforeAsserts();

        mActivity.rootPicked.assertCalled();
        RootInfo root = mActivity.rootPicked.getLastValue();
        assertNotNull(root);
        assertEquals(expectedUri, root.getUri());
    }

    private void assertLastAccessedStackUpdated() {
        assertEquals(mEnv.state.stack, mLastAccessed.getLastAccessed(
                mActivity, mEnv.providers, mEnv.state));
    }

    private void assertPermission(Intent intent, int permission, boolean granted) {
        int flags = intent.getFlags();

        if (granted) {
            assertEquals(permission, flags & permission);
        } else {
            assertEquals(0, flags & permission);
        }
    }

    private void assertContent(Intent intent, Uri... contents) {
        if (contents.length == 1) {
            assertEquals(contents[0], intent.getData());
        } else {
            ClipData clipData = intent.getClipData();

            assertNotNull(clipData);
            for (int i = 0; i < mEnv.state.acceptMimes.length; ++i) {
                assertEquals(mEnv.state.acceptMimes[i], clipData.getDescription().getMimeType(i));
            }
            for (int i = 0; i < contents.length; ++i) {
                assertEquals(contents[i], clipData.getItemAt(i).getUri());
            }
        }
    }
}