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

import static android.content.ContentResolver.wrap;
import static android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
import static android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
import static android.content.pm.PackageManager.DONT_KILL_APP;

import static com.android.documentsui.base.Shared.LAUNCHER_TARGET_CLASS;
import static com.android.documentsui.base.Shared.isLauncherEnabled;
import static com.android.documentsui.base.SharedMinimal.DEBUG;
import static com.android.documentsui.util.FlagUtils.isDesktopFileHandlingFlagEnabled;
import static com.android.documentsui.util.FlagUtils.isDocumentsProviderAsyncSequenceNumberEnabled;
import static com.android.documentsui.util.FlagUtils.isGetInfoDialogEnabled;
import static com.android.documentsui.util.FlagUtils.isHomeScreenFilesFlagEnabled;
import static com.android.documentsui.util.FlagUtils.isMovingContentIntoPrivateSpaceEnabled;
import static com.android.documentsui.util.FlagUtils.isPickerFilterShowsGrayedOutEnabled;
import static com.android.documentsui.util.FlagUtils.isSearchV2Enabled;
import static com.android.documentsui.util.FlagUtils.isTrashFlowEnabled;
import static com.android.documentsui.util.FlagUtils.isUseMaterial3FlagEnabled;
import static com.android.documentsui.util.FlagUtils.isUsePeekPreviewFlagEnabled;
import static com.android.documentsui.util.FlagUtils.isZipNgFlagEnabled;

import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.ContentProviderClient;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutManager;
import android.database.Cursor;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Bundle;
import android.os.FileUtils;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.provider.DocumentsContract;
import android.text.TextUtils;
import android.util.Log;
import android.util.Pair;
import android.view.DragEvent;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.LifecycleOwner;
import androidx.loader.app.LoaderManager.LoaderCallbacks;
import androidx.loader.content.Loader;
import androidx.recyclerview.selection.ItemDetailsLookup.ItemDetails;
import androidx.recyclerview.selection.MutableSelection;
import androidx.recyclerview.selection.Selection;
import androidx.recyclerview.selection.SelectionTracker;

import com.android.documentsui.AbstractActionHandler.CommonAddons;
import com.android.documentsui.LoadDocStackTask.LoadDocStackCallback;
import com.android.documentsui.OperationDialogFragment.DialogType;
import com.android.documentsui.base.BooleanConsumer;
import com.android.documentsui.base.DebugFlags;
import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.base.DocumentStack;
import com.android.documentsui.base.LoadingHandler;
import com.android.documentsui.base.LoadingHandlerImpl;
import com.android.documentsui.base.Lookup;
import com.android.documentsui.base.MimeTypes;
import com.android.documentsui.base.Providers;
import com.android.documentsui.base.RootInfo;
import com.android.documentsui.base.Shared;
import com.android.documentsui.base.ShortcutInfo;
import com.android.documentsui.base.SidebarEntryItemInfo;
import com.android.documentsui.base.State;
import com.android.documentsui.base.UserId;
import com.android.documentsui.clipping.ClipStore;
import com.android.documentsui.clipping.UrisSupplier;
import com.android.documentsui.dirlist.AnimationView;
import com.android.documentsui.dirlist.AnimationView.AnimationType;
import com.android.documentsui.dirlist.FocusHandler;
import com.android.documentsui.dirlist.SummariesViewModel;
import com.android.documentsui.dirlist.SummaryProviderManager;
import com.android.documentsui.files.DeleteDocumentFragment;
import com.android.documentsui.files.FilesActivity;
import com.android.documentsui.files.LauncherActivity;
import com.android.documentsui.files.QuickViewIntentBuilder;
import com.android.documentsui.files.getinfo.GetInfoDialogFragment;
import com.android.documentsui.inspector.InspectorActivity;
import com.android.documentsui.loaders.ContinuousSearchLoader;
import com.android.documentsui.loaders.FolderLoader;
import com.android.documentsui.loaders.LoaderIds;
import com.android.documentsui.loaders.QueryOptions;
import com.android.documentsui.loaders.SearchLoader;
import com.android.documentsui.loaders.SingleProviderSearchLoader;
import com.android.documentsui.loaders.TrashFileLoader;
import com.android.documentsui.peek.PeekController;
import com.android.documentsui.queries.SearchViewManager;
import com.android.documentsui.queries.SearchableLocation;
import com.android.documentsui.roots.GetDocumentTask;
import com.android.documentsui.roots.LoadFirstRootTask;
import com.android.documentsui.roots.LoadRootTask;
import com.android.documentsui.roots.LoadShortcutTask;
import com.android.documentsui.roots.ProvidersAccess;
import com.android.documentsui.services.FileOperation;
import com.android.documentsui.services.FileOperationService;
import com.android.documentsui.services.FileOperationService.OpType;
import com.android.documentsui.services.FileOperations;
import com.android.documentsui.services.JobProgress;
import com.android.documentsui.sidebar.EjectRootTask;
import com.android.documentsui.sorting.SortListFragment;
import com.android.documentsui.ui.DialogController;
import com.android.documentsui.ui.Snackbars;
import com.android.documentsui.util.FlagUtils;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.function.Consumer;

import javax.annotation.Nullable;

/**
 * Provides support for specializing the actions (openDocument etc.) to the host activity.
 */
public abstract class AbstractActionHandler<T extends FragmentActivity & CommonAddons>
        implements ActionHandler {

    @VisibleForTesting
    public static final int CODE_AUTHENTICATION = 43;

    private static final String TAG = "AbstractActionHandler";
    private static final int REFRESH_SPINNER_TIMEOUT = 500;
    private static final int LOADING_DELAY = 200;
    private final Semaphore mLoaderSemaphore = new Semaphore(1);
    private final @Nullable LoadingHandler mHandler;
    private final @NonNull Runnable mShowLoadingRunnable;
    private final @Nullable PeekController mPeekController;

    protected final T mActivity;
    protected final State mState;
    protected final ProvidersAccess mProviders;
    protected final DocumentsAccess mDocs;
    protected final FocusHandler mFocusHandler;
    protected final SelectionTracker<String> mSelectionMgr;
    protected final SearchViewManager mSearchMgr;
    protected final Lookup<String, Executor> mExecutors;
    protected final DialogController mDialogs;
    protected final Model mModel;
    protected final Injector<?> mInjector;
    protected @Nullable SummariesViewModel mSummariesViewModel;
    protected final ActionModeAddons mActionModeAddons;
    protected final Runnable mCloseSelectionBar;
    protected final ClipStore mClipStore;

    private final LoaderBindings mBindings;

    private Runnable mDisplayStateChangedListener;

    private ContentLock mContentLock;
    protected Uri mToSelect;

    @Override
    public void registerDisplayStateChangedListener(Runnable l) {
        mDisplayStateChangedListener = l;
    }

    @Override
    public void unregisterDisplayStateChangedListener(Runnable l) {
        if (mDisplayStateChangedListener == l) {
            mDisplayStateChangedListener = null;
        }
    }

    public AbstractActionHandler(
            T activity,
            State state,
            ProvidersAccess providers,
            DocumentsAccess docs,
            SearchViewManager searchMgr,
            Lookup<String, Executor> executors,
            Injector<?> injector,
            @Nullable PeekController peekController,
            @Nullable ActionModeAddons actionModeAddons,
            Runnable closeSelectionBar,
            ClipStore clipStore) {
        this(
                activity,
                state,
                providers,
                docs,
                searchMgr,
                executors,
                injector,
                peekController,
                actionModeAddons,
                closeSelectionBar,
                clipStore,
                new LoadingHandlerImpl(new Handler(Looper.getMainLooper())));
    }

    protected AbstractActionHandler(
            T activity,
            State state,
            ProvidersAccess providers,
            DocumentsAccess docs,
            SearchViewManager searchMgr,
            Lookup<String, Executor> executors,
            Injector<?> injector,
            @Nullable PeekController peekController,
            @Nullable ActionModeAddons actionModeAddons,
            Runnable closeSelectionBar,
            ClipStore clipStore,
            LoadingHandler handler) {
        this(
                activity,
                state,
                providers,
                docs,
                searchMgr,
                executors,
                injector,
                peekController,
                actionModeAddons,
                closeSelectionBar,
                clipStore,
                handler,
                injector.focusManager,
                injector.selectionMgr);
    }

    @VisibleForTesting
    protected AbstractActionHandler(
            T activity,
            State state,
            ProvidersAccess providers,
            DocumentsAccess docs,
            SearchViewManager searchMgr,
            Lookup<String, Executor> executors,
            Injector<?> injector,
            @Nullable PeekController peekController,
            @Nullable ActionModeAddons actionModeAddons,
            Runnable closeSelectionBar,
            ClipStore clipStore,
            LoadingHandler handler,
            FocusHandler focusHandler,
            SelectionTracker<String> selectionMgr) {

        assert (activity != null);
        assert (state != null);
        assert (providers != null);
        assert (searchMgr != null);
        assert (docs != null);
        assert (injector != null);

        mActivity = activity;
        mState = state;
        mProviders = providers;
        mDocs = docs;
        mFocusHandler = focusHandler;
        mSelectionMgr = selectionMgr;
        mSearchMgr = searchMgr;
        mExecutors = executors;
        mDialogs = injector.dialogs;
        mModel = injector.getModel();
        mInjector = injector;
        mPeekController = peekController;
        mActionModeAddons = actionModeAddons;
        mCloseSelectionBar = closeSelectionBar;
        mClipStore = clipStore;
        mHandler = handler;

        mBindings = new LoaderBindings();
        mShowLoadingRunnable = () -> mModel.setLoading(true);
    }

    @Override
    public void bindSummariesViewModel(
            LifecycleOwner owner, SummariesViewModel summariesViewModel) {
        mSummariesViewModel = summariesViewModel;
        mSummariesViewModel.getSummariesLiveData().observe(owner, this::onSummariesLoaded);
    }

    @Override
    public void ejectRoot(RootInfo root, BooleanConsumer listener) {
        new EjectRootTask(
                mActivity.getContentResolver(),
                root.authority,
                root.rootId,
                listener).executeOnExecutor(ProviderExecutor.forAuthority(root.authority));
    }

    @Override
    public UserId getSelectedUser() {
        return mActivity.getSelectedUser();
    }

    @Override
    public void startAuthentication(PendingIntent intent) {
        try {
            mActivity.startIntentSenderForResult(intent.getIntentSender(), CODE_AUTHENTICATION,
                    null, 0, 0, 0);
        } catch (IntentSender.SendIntentException cancelled) {
            if (DEBUG) {
                Log.d(TAG, "Authentication Pending Intent either canceled or ignored.");
            }
        }
    }

    @Override
    public void requestQuietModeDisabled(RootInfo info, UserId userId) {
        new RequestQuietModeDisabledTask(mActivity, userId).execute();
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        switch (requestCode) {
            case CODE_AUTHENTICATION:
                onAuthenticationResult(resultCode);
                break;
        }
    }

    private void onAuthenticationResult(int resultCode) {
        if (resultCode == FragmentActivity.RESULT_OK) {
            Log.v(TAG, "Authentication was successful. Refreshing directory now.");
            mActivity.refreshCurrentRootAndDirectory(AnimationView.ANIM_NONE);
        }
    }

    @Override
    public void getDocument(String authority, String documentId, UserId userId, int timeout,
            Consumer<DocumentInfo> callback) {
        GetDocumentTask task = new GetDocumentTask(
                authority,
                documentId,
                userId,
                mActivity,
                timeout,
                mDocs,
                callback);

        task.executeOnExecutor(mExecutors.lookup(authority));
    }

    @Override
    public void refreshDocument(DocumentInfo doc, BooleanConsumer callback) {
        RefreshTask task = new RefreshTask(
                mInjector.features,
                mState,
                doc,
                REFRESH_SPINNER_TIMEOUT,
                mActivity.getApplicationContext(),
                mActivity::isDestroyed,
                callback);
        task.executeOnExecutor(mExecutors.lookup(doc == null ? null : doc.authority));
    }

    @Override
    public void openSelectedInNewWindow() {
        throw new UnsupportedOperationException("Can't open in new window.");
    }

    @Override
    public void openInNewWindow(DocumentStack path, ShortcutInfo shortcut) {
        Metrics.logUserAction(MetricConsts.USER_ACTION_NEW_WINDOW);

        Intent intent = LauncherActivity.createLaunchIntent(mActivity);
        intent.putExtra(Shared.EXTRA_STACK, (Parcelable) path);
        if (isHomeScreenFilesFlagEnabled()) {
            intent.putExtra(Shared.EXTRA_SELECTED_SHORTCUT, (Parcelable) shortcut);
        }

        // Multi-window necessitates we pick how we are launched.
        // By default we'd be launched in-place above the existing app.
        // By setting launch-to-side ActivityManager will open us to side.
        if (mActivity.isInMultiWindowMode()) {
            intent.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT);
        }

        mActivity.startActivity(intent);
    }

    @Override
    public boolean openItem(ItemDetails<String> doc, @ViewType int type, @ViewType int fallback) {
        throw new UnsupportedOperationException("Can't open document.");
    }

    @Override
    public boolean openMultipleItems(
            Iterable<String> docs, @ViewType int type, @ViewType int fallback) {
        throw new UnsupportedOperationException("Can't open documents.");
    }

    @Override
    public void openDocumentViewOnly(DocumentInfo doc) {
        throw new UnsupportedOperationException("Open doc not supported!");
    }

    /** Shows a dialog with the metadata of the selected document. */
    private void showGetInfoDialog(DocumentInfo doc) {
        String summary = null;
        if (mSummariesViewModel != null) {
            SummaryProviderManager summaryProviderManager = mInjector.getSummaryProviderManager();
            if (summaryProviderManager != null && summaryProviderManager.isEnabled()) {
                String modelId = ModelId.build(doc.userId, doc.authority, doc.documentId);
                summary = mSummariesViewModel.getSummaries().getValue().get(modelId);
            }
        }

        GetInfoDialogFragment.show(
                mActivity.getSupportFragmentManager(),
                doc,
                mInjector.features.isDebugSupportEnabled()
                        && (DEBUG || DebugFlags.getDocumentDetailsEnabled()),
                summary);
    }

    private void showInspector(DocumentInfo doc) {
        Metrics.logUserAction(MetricConsts.USER_ACTION_INSPECTOR);
        Intent intent = InspectorActivity.createIntent(mActivity, doc.derivedUri, doc.userId);

        // permit the display of debug info about the file.
        intent.putExtra(
                Shared.EXTRA_SHOW_DEBUG,
                mInjector.features.isDebugSupportEnabled()
                        && (DEBUG || DebugFlags.getDocumentDetailsEnabled()));

        // The "root document" (top level folder in a root) don't usually have a
        // human friendly display name. That's because we've never shown the root
        // folder's name to anyone.
        // For that reason when the doc being inspected is the root folder,
        // we override the displayName of the doc w/ the Root's name instead.
        // The Root's name is shown to the user in the sidebar.
        if (doc.isDirectory() && mState.stack.size() == 1 && mState.stack.get(0).equals(doc)) {
            RootInfo root = mActivity.getCurrentRoot();
            // Recents root title isn't defined, but inspector is disabled for recents root folder.
            assert !TextUtils.isEmpty(root.title);
            intent.putExtra(Intent.EXTRA_TITLE, root.title);
        }
        mActivity.startActivity(intent);
    }

    private void showPeek(DocumentInfo doc) {
        if (mPeekController == null) {
            Log.e(TAG, "Attempting to show Peek when PeekController is not defined");
            return;
        }
        mPeekController.peekDocument(doc);
    }

    @Override
    public void showPreview(DocumentInfo doc) {
        if (isUsePeekPreviewFlagEnabled()) {
            showPeek(doc);
        } else if (isGetInfoDialogEnabled()) {
            showGetInfoDialog(doc);
        } else {
            showInspector(doc);
        }
    }

    @Override
    public void springOpenDirectory(DocumentInfo doc) {
        throw new UnsupportedOperationException("Can't spring open directories.");
    }

    @Override
    public void jumpToDirectory(DocumentStack stack) {
        if (isHomeScreenFilesFlagEnabled() && stack.getRoot() != null) {
            // If we copy-pasted/moved to a shortcut destination, we need to build the entire stack
            // starting from the root to show the correct breadcrumb and window title.
            loadDocument(
                    stack.peek().derivedUri,
                    stack.getRoot().userId,
                    (completeStack) -> {
                        if (completeStack != null) {
                            mState.stack.reset(completeStack);
                        } else {
                            // This can happen if the provider does not support findDocumentPath. In
                            // this case, we fall back to the original stack which might be
                            // incomplete (e.g. missing parents) but at least we can still navigate
                            // to the destination.
                            Log.w(
                                    TAG,
                                    "Failed to rebuild document stack (likely provider doesn't"
                                            + " support findDocumentPath). Falling back to original"
                                            + " stack.");
                            mState.stack.reset(new DocumentStack(stack));
                        }
                        mState.shortcut = null;
                        mActivity.refreshCurrentRootAndDirectory(AnimationView.ANIM_NONE);
                    });
        } else {
            // reset() takes ownership of the passed in stack's document list, so we need to make a
            // copy first.
            mState.stack.reset(new DocumentStack(stack));
            mActivity.refreshCurrentRootAndDirectory(AnimationView.ANIM_NONE);
        }
    }

    @Override
    public void openSettings(RootInfo root) {
        throw new UnsupportedOperationException("Can't open settings.");
    }

    @Override
    public void openRoot(ResolveInfo app, UserId userId) {
        throw new UnsupportedOperationException("Can't open an app.");
    }

    @Override
    public void openShortcut(ShortcutInfo shortcut) {
        throw new UnsupportedOperationException("Can't open shortcut.");
    }

    @Override
    public void showAppDetails(ResolveInfo info, UserId userId) {
        throw new UnsupportedOperationException("Can't show app details.");
    }

    @Override
    public boolean dropOn(DragEvent event, RootInfo root) {
        throw new UnsupportedOperationException("Can't open an app.");
    }

    @Override
    public boolean dropOn(DragEvent event, ShortcutInfo shortcut) {
        throw new UnsupportedOperationException("Can't drop on a shortcut");
    }

    @Override
    public void pasteIntoFolder(SidebarEntryItemInfo itemInfo) {
        throw new UnsupportedOperationException("Can't paste into folder.");
    }

    @Override
    public void viewInOwner() {
        throw new UnsupportedOperationException("Can't view in application.");
    }

    @Override
    public void selectAllFiles() {
        Metrics.logUserAction(MetricConsts.USER_ACTION_SELECT_ALL);
        Model model = mInjector.getModel();

        // Exclude disabled files
        List<String> enabled = new ArrayList<>();
        for (String id : model.getModelIds()) {
            Cursor cursor = model.getItem(id);
            if (cursor == null) {
                Log.w(TAG, "Skipping selection. Can't obtain cursor for modeId: " + id);
                continue;
            }
            if (mInjector.config.isDocumentEnabled(
                    DocumentInfo.fromDirectoryCursor(cursor),
                    mState,
                    mInjector.networkMonitor.isOnline())) {
                enabled.add(id);
            }
        }

        // Only select things currently visible in the adapter.
        boolean changed = mSelectionMgr.setItemsSelected(enabled, true);
        if (changed && mDisplayStateChangedListener != null) {
            mDisplayStateChangedListener.run();
        }
    }

    @Override
    public void deselectAllFiles() {
        mSelectionMgr.clearSelection();
    }

    @Override
    public void toggleFocusedItemSelection() {
        final String id = mFocusHandler.getFocusModelId();
        if (id != null) {
            if (mSelectionMgr.isSelected(id)) {
                mSelectionMgr.deselect(id);
            } else {
                mSelectionMgr.select(id);
            }
        }
    }

    @Override
    public void showCreateDirectoryDialog() {
        Metrics.logUserAction(MetricConsts.USER_ACTION_CREATE_DIR);

        CreateDirectoryFragment.show(mActivity.getSupportFragmentManager());
    }

    @Override
    public void showFileOperationDetailsDialog(
            @DialogType int dialogType, JobProgress jobProgress) {
        OperationDialogFragment.show(
                mActivity.getSupportFragmentManager(), dialogType, jobProgress);
    }

    @Override
    public void showFilesSkipped(@OpType int opType, int count) {
        mDialogs.showFilesSkipped(opType, count);
    }

    @Override
    public void showSortDialog() {
        SortListFragment.show(mActivity.getSupportFragmentManager(), mState.sortModel);
    }

    @Override
    public @Nullable DocumentInfo renameDocument(String name, DocumentInfo document) {
        if (isHomeScreenFilesFlagEnabled()
                && blockOperationForShortcuts(List.of(document.derivedUri), document.userId)) {
            // This should have been blocked earlier before the popup appears, but leave here
            // just in case.
            Log.e(TAG, "Failed to rename because a protected folder is selected.");
            return null;
        }

        ContentResolver resolver = document.userId.getContentResolver(mActivity);
        ContentProviderClient client = null;

        try {
            client =
                    DocumentsApplication.acquireUnstableProviderOrThrow(
                            resolver, document.derivedUri.getAuthority());
            Uri newUri = DocumentsContract.renameDocument(wrap(client), document.derivedUri, name);
            return DocumentInfo.fromUri(resolver, newUri, document.userId);
        } catch (Exception e) {
            Log.w(TAG, "Failed to rename file", e);
            return null;
        } finally {
            FileUtils.closeQuietly(client);
        }
    }

    @Override
    public void showChooserForDoc(DocumentInfo doc) {
        throw new UnsupportedOperationException("Show chooser for doc not supported!");
    }

    @Override
    public void openRootDocument(@Nullable DocumentInfo rootDoc) {
        if (rootDoc == null) {
            // There are 2 cases where rootDoc is null -- 1) loading recents; 2) failed to load root
            // document. Either case we should call refreshCurrentRootAndDirectory() to let
            // DirectoryFragment update UI.
            mActivity.refreshCurrentRootAndDirectory(AnimationView.ANIM_NONE);
        } else {
            openContainerDocument(rootDoc);
        }
    }

    @Override
    public void openContainerDocument(DocumentInfo doc) {
        assert (doc.isContainer());

        if (mSearchMgr.isSearching()) {
            loadDocument(
                    doc.derivedUri,
                    doc.userId,
                    (@Nullable DocumentStack stack) -> openFolderInSearchResult(stack, doc));
        } else {
            openChildContainer(doc);
        }
    }

    @Override
    public void showEmptyTrashConfirmationDialog() {
        throw new UnsupportedOperationException("Empty trash not supported!");
    }

    @Override
    public void permanentlyDeleteTrashDocuments() {
        throw new UnsupportedOperationException("Empty trash not supported!");
    }

    // TODO: Make this private and make tests call interface method instead.

    /**
     * Behavior when a document is opened.
     */
    @VisibleForTesting
    public void onDocumentOpened(DocumentInfo doc, @ViewType int type, @ViewType int fallback,
            boolean fromPicker) {
        // In picker mode, don't access archive container to avoid pick file in archive files.
        if (doc.isContainer() && !fromPicker) {
            openContainerDocument(doc);
            return;
        }

        if (manageDocument(doc)) {
            return;
        }

        // For APKs, even if the type is preview, we send an ACTION_VIEW intent to allow
        // PackageManager to install it.  This allows users to install APKs from any root.
        // The Downloads special case is handled above in #manageDocument.
        if (MimeTypes.isApkType(doc.mimeType)) {
            viewDocument(doc);
            return;
        }

        switch (type) {
            case VIEW_TYPE_REGULAR:
                if (viewDocument(doc)) {
                    return;
                }
                break;

            case VIEW_TYPE_PREVIEW:
                if (previewDocument(doc, fromPicker)) {
                    return;
                }
                break;

            default:
                throw new IllegalArgumentException("Illegal view type.");
        }

        switch (fallback) {
            case VIEW_TYPE_REGULAR:
                if (viewDocument(doc)) {
                    return;
                }
                break;

            case VIEW_TYPE_PREVIEW:
                if (previewDocument(doc, fromPicker)) {
                    return;
                }
                break;

            case VIEW_TYPE_NONE:
                break;

            default:
                throw new IllegalArgumentException("Illegal fallback view type.");
        }

        // Failed to view including fallback, and it's in an archive.
        if (type != VIEW_TYPE_NONE && fallback != VIEW_TYPE_NONE && doc.isInArchive()) {
            mDialogs.showViewInArchivesUnsupported();
        }
    }

    private boolean viewDocument(DocumentInfo doc) {
        if (doc.isPartial()) {
            Log.w(TAG, "Cannot view partial file");
            return false;
        }

        if (!isZipNgFlagEnabled() && doc.isInArchive()) {
            Log.w(TAG, "Cannot view file in archive");
            return false;
        }

        if (doc.isDirectory()) {
            Log.w(TAG, "Cannot view directory");
            return true;
        }

        Intent intent = buildViewIntent(doc);
        if (DEBUG && intent.getClipData() != null) {
            Log.d(TAG, "Starting intent w/ clip data: " + intent.getClipData());
        }

        try {
            doc.userId.startActivityAsUser(mActivity, intent);
            return true;
        } catch (ActivityNotFoundException e) {
            if (isDesktopFileHandlingFlagEnabled()) {
                mDialogs.showNoApplicationFoundDialog(mActivity.getSupportFragmentManager(), doc);
            } else {
                mDialogs.showNoApplicationFoundToast();
            }
        }
        return false;
    }

    private boolean previewDocument(DocumentInfo doc, boolean fromPicker) {
        if (doc.isPartial()) {
            Log.w(TAG, "Can't view partial file.");
            return false;
        }

        Intent intent = new QuickViewIntentBuilder(
                mActivity,
                mActivity.getResources(),
                doc,
                mModel,
                fromPicker).build();

        if (intent != null) {
            // TODO: un-work around issue b/24963914. Should be fixed soon.
            try {
                doc.userId.startActivityAsUser(mActivity, intent);
                return true;
            } catch (SecurityException e) {
                // Carry on to regular view mode.
                Log.e(TAG, "Caught security error: " + e.getLocalizedMessage());
            }
        }

        return false;
    }


    protected boolean manageDocument(DocumentInfo doc) {
        if (isManagedDownload(doc)) {
            // First try managing the document; we expect manager to filter
            // based on authority, so we don't grant.
            Intent manage = new Intent(DocumentsContract.ACTION_MANAGE_DOCUMENT);
            manage.setData(doc.getDocumentUri());
            try {
                doc.userId.startActivityAsUser(mActivity, manage);
                return true;
            } catch (ActivityNotFoundException ex) {
                // Fall back to regular handling.
            }
        }

        return false;
    }

    private boolean isManagedDownload(DocumentInfo doc) {
        // Anything on downloads goes through the back through downloads manager
        // (that's the MANAGE_DOCUMENT bit).
        // This is done for two reasons:
        // 1) The file in question might be a failed/queued or otherwise have some
        //    specialized download handling.
        // 2) For APKs, the download manager will add on some important security stuff
        //    like origin URL.
        // 3) For partial files, the download manager will offer to restart/retry downloads.

        // All other files not on downloads, event APKs, would get no benefit from this
        // treatment, thusly the "isDownloads" check.

        // Launch MANAGE_DOCUMENTS only for the root level files, so it's not called for
        // files in archives or in child folders. Also, if the activity is already browsing
        // a ZIP from downloads, then skip MANAGE_DOCUMENTS.
        if (Intent.ACTION_VIEW.equals(mActivity.getIntent().getAction())
                && mState.stack.size() > 1) {
            // viewing the contents of an archive.
            return false;
        }

        // management is only supported in Downloads root or downloaded files show in Recent root.
        if (Providers.AUTHORITY_DOWNLOADS.equals(doc.authority)) {
            // only on APKs or partial files.
            return MimeTypes.isApkType(doc.mimeType) || doc.isPartial();
        }

        return false;
    }

    protected Intent buildViewIntent(DocumentInfo doc) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(doc.getDocumentUri(), doc.mimeType);

        // Downloads has traditionally added the WRITE permission
        // in the TrampolineActivity. Since this behavior is long
        // established, we set the same permission for non-managed files
        // This ensures consistent behavior between the Downloads root
        // and other roots.
        int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_SINGLE_TOP;
        if (doc.isWriteSupported()) {
            flags |= Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        }
        // On desktop users expect files to open in a new window.
        if (isDesktopFileHandlingFlagEnabled()) {
            // The combination of NEW_DOCUMENT and MULTIPLE_TASK allows multiple instances of the
            // same activity to open in separate windows.
            flags |= Intent.FLAG_ACTIVITY_NEW_DOCUMENT | Intent.FLAG_ACTIVITY_MULTIPLE_TASK;
            // If the activity has documentLaunchMode="never", NEW_TASK forces the activity to still
            // open in a new window.
            flags |= Intent.FLAG_ACTIVITY_NEW_TASK;
        }
        intent.setFlags(flags);

        return intent;
    }

    @Override
    public boolean previewItem(ItemDetails<String> doc) {
        throw new UnsupportedOperationException("Can't handle preview.");
    }

    private void openFolderInSearchResult(@Nullable DocumentStack stack, DocumentInfo doc) {
        if (stack == null) {
            mState.stack.popToRootDocument();

            // Update navigator to give horizontal breadcrumb a chance to update documents. It
            // doesn't update its content if the size of document stack doesn't change.
            // TODO: update breadcrumb to take range update.
            mActivity.updateNavigator();

            mState.stack.push(doc);
        } else {
            if (!Objects.equals(mState.stack.getRoot(), stack.getRoot())) {
                // It is now possible when opening cross-profile folder.
                Log.w(TAG, "Provider returns " + stack.getRoot() + " rather than expected "
                        + mState.stack.getRoot());
            }

            final DocumentInfo top = stack.peek();
            if (top.isArchive()) {
                // Swap the zip file in original provider and the one provided by ArchiveProvider.
                stack.pop();
                stack.push(mDocs.getArchiveDocument(top.derivedUri, top.userId));
            }

            mState.stack.reset();
            // Update navigator to give horizontal breadcrumb a chance to update documents. It
            // doesn't update its content if the size of document stack doesn't change.
            // TODO: update breadcrumb to take range update.
            mActivity.updateNavigator();

            mState.stack.reset(stack);
        }

        // Show an opening animation only if pressing "back" would get us back to the
        // previous directory. Especially after opening a root document, pressing
        // back, wouldn't go to the previous root, but close the activity.
        final int anim = (mState.stack.hasLocationChanged() && mState.stack.size() > 1)
                ? AnimationView.ANIM_ENTER : AnimationView.ANIM_NONE;
        mActivity.refreshCurrentRootAndDirectory(anim);
    }

    private void openChildContainer(DocumentInfo doc) {
        DocumentInfo currentDoc = null;

        if (doc.isDirectory()) {
            // Regular directory.
            currentDoc = doc;
        } else if (doc.isArchive()) {
            // Archive.
            currentDoc = mDocs.getArchiveDocument(doc.derivedUri, doc.userId);
        }

        assert currentDoc != null;

        if (isUseMaterial3FlagEnabled()) {
            if (mState.stack.popTo(currentDoc.derivedUri)) {
                currentDoc = mState.stack.peek();
            } else {
                mState.stack.push(currentDoc);
            }
            mActivity.notifyDirectoryNavigated(currentDoc.derivedUri);
        } else {
            if (currentDoc.equals(mState.stack.peek())) {
                Log.w(TAG, "This DocumentInfo is already in current DocumentsStack");
                return;
            }

            mActivity.notifyDirectoryNavigated(currentDoc.derivedUri);
            mState.stack.push(currentDoc);
        }

        // Show an opening animation only if pressing "back" would get us back to the
        // previous directory. Especially after opening a root document, pressing
        // back, wouldn't go to the previous root, but close the activity.
        final int anim = (mState.stack.hasLocationChanged() && mState.stack.size() > 1)
                ? AnimationView.ANIM_ENTER : AnimationView.ANIM_NONE;
        mActivity.refreshCurrentRootAndDirectory(anim);
    }

    @Override
    public void setDebugMode(boolean enabled) {
        if (!mInjector.features.isDebugSupportEnabled()) {
            return;
        }

        mState.debugMode = enabled;
        mInjector.features.forceFeature(R.bool.feature_command_interceptor, enabled);
        mInjector.features.forceFeature(R.bool.feature_inspector, enabled);
        mActivity.invalidateOptionsMenu();

        if (enabled) {
            showDebugMessage();
        } else {
            mActivity.getWindow().setStatusBarColor(
                    mActivity.getResources().getColor(R.color.app_background_color));
        }
    }

    @Override
    public void showDebugMessage() {
        assert (mInjector.features.isDebugSupportEnabled());

        int[] colors = mInjector.debugHelper.getNextColors();
        Pair<String, Integer> messagePair = mInjector.debugHelper.getNextMessage();

        Snackbars.showCustomTextWithImage(mActivity, messagePair.first, messagePair.second);

        mActivity.getWindow().setStatusBarColor(colors[1]);
    }

    @Override
    public void switchLauncherIcon() {
        PackageManager pm = mActivity.getPackageManager();
        if (pm != null) {
            pm.setComponentEnabledSetting(
                    new ComponentName(mActivity.getPackageName(), LAUNCHER_TARGET_CLASS),
                    isLauncherEnabled(mActivity)
                            ? COMPONENT_ENABLED_STATE_DISABLED
                            : COMPONENT_ENABLED_STATE_ENABLED,
                    DONT_KILL_APP);
        }
    }

    @Override
    public void showAddShortcutDialog(DocumentInfo document) {
        Intent intent = new Intent(mActivity, FilesActivity.class);
        intent.setAction(Intent.ACTION_MAIN);
        intent.putExtra("DOCUMENT_URI", document.getDocumentUri().toString());
        intent.putExtra("DOCUMENT_MIME", document.mimeType);
        intent.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NEW_TASK);
        Icon launcherIcon =
                Icon.createWithResource(mActivity, IconUtils.getIconResId(document.mimeType));
        String title = document.displayName;
        android.content.pm.ShortcutInfo shortcutInfo =
                new android.content.pm.ShortcutInfo.Builder(mActivity, title)
                        .setShortLabel(title)
                        .setIcon(launcherIcon)
                        .setIntent(intent)
                        .build();
        mActivity.getSystemService(ShortcutManager.class).requestPinShortcut(shortcutInfo, null);
    }

    @Override
    public void cutToClipboard() {
        throw new UnsupportedOperationException("Cut not supported!");
    }

    @Override
    public void copyToClipboard() {
        throw new UnsupportedOperationException("Copy not supported!");
    }

    @Override
    public Intent createApprovedHandlerIntent(ComponentName handler) {
        throw new UnsupportedOperationException("createApprovedHandlerIntent not supported!");
    }

    public Selection<String> getSelectedOrFocused() {
        final MutableSelection<String> selection = this.getStableSelection();

        // When use_material3 is ON, the selected state and the focused state are consistent for
        // most of the navigation scenarios, for clarity we only respond to the selected states
        // for keyboard shortcuts.
        if (isUseMaterial3FlagEnabled()) {
            return selection;
        }

        if (selection.isEmpty()) {
            String focusModelId = mFocusHandler.getFocusModelId();
            if (focusModelId != null) {
                selection.add(focusModelId);
            }
        }

        return selection;
    }

    @Override
    public void showDeleteDialog() {
        Selection selection = getSelectedOrFocused();
        if (selection.isEmpty()) {
            return;
        }

        // The DocumentInfo of the parent of the document(s) to be deleted is used to send the URI
        // of that parent to FileOperationService for the DeleteJob. If specified, DeleteJob will
        // try to remove the document from the parent rather than deleting the document, this
        // distinction is important if the DocumentProvider supports the document appearing under
        // multiple parents.
        //
        // When viewing the "Recent" root, it is considered the parent, however it's a synthetic
        // root and not the actual parent of the documents. Its URI, when passed to
        // FileOperationService, is meaningless and causes DeleteJob to unnecessarily fail for
        // documents in Recents.
        //
        // If the user is in the "Recent" view, pass a null DocumentInfo as parent, causing a null
        // parentUri to be specified for DeleteJob.
        DocumentInfo parentDocumentInfo = mState.stack.peek();
        if (isSearchV2Enabled() && mState.stack.isRecents()) {
            parentDocumentInfo = null;
        }

        // The document in trash folder can not be removed from the parent, since it will be
        // permanently deleted. Pass a null parent so that DeleteJob can do a permanent delete.
        if (isTrashFlowEnabled() && mState.stack.isTrashTopLevel()) {
            parentDocumentInfo = null;
        }

        // For non-local roots or Recents, we show a non-committal delete message because
        // we don't know if the file will be deleted forever or moved to trash.
        boolean showNonCommittalDeleteMessage =
                !mState.stack.isLocalOnlyRoot() || mState.stack.isRecents();

        DeleteDocumentFragment.show(
                mActivity.getSupportFragmentManager(),
                mModel.getDocuments(selection),
                parentDocumentInfo,
                mState.stack.isTrashRoot(),
                showNonCommittalDeleteMessage);
    }

    @Override
    public void deleteSelectedDocuments(List<DocumentInfo> docs, @Nullable DocumentInfo srcParent) {
        if (docs == null || docs.isEmpty()) {
            return;
        }

        if (isUseMaterial3FlagEnabled()) {
            mCloseSelectionBar.run();
        } else {
            mActionModeAddons.finishActionMode();
        }

        List<Uri> uris = new ArrayList<>(docs.size());
        for (DocumentInfo doc : docs) {
            uris.add(doc.derivedUri);
        }

        if (isHomeScreenFilesFlagEnabled()
                && blockOperationForShortcuts(uris, mActivity.getSelectedUser())) {
            Log.e(TAG, "Failed to delete because a protected folder is selected.");
            return;
        }

        UrisSupplier srcs;
        try {
            srcs = UrisSupplier.create(uris, mClipStore);
        } catch (Exception e) {
            Log.e(TAG, "Failed to delete a file because we were unable to get item URIs.", e);
            mDialogs.showFileOperationStatus(
                    FileOperations.Callback.STATUS_FAILED,
                    FileOperationService.OPERATION_DELETE,
                    uris.size());
            return;
        }

        // srcParent can be null, such as when the user is viewing the "Recent" root.
        FileOperation operation =
                new FileOperation.Builder()
                        .withOpType(FileOperationService.OPERATION_DELETE)
                        .withDestination(mState.stack)
                        .withSrcs(srcs)
                        .withSrcParent(srcParent == null ? null : srcParent.derivedUri)
                        .build();

        FileOperations.start(
                mActivity,
                operation,
                mDialogs::showFileOperationStatus,
                FileOperations.createJobId());
    }

    @Override
    public void shareSelectedDocuments() {
        throw new UnsupportedOperationException("Share not supported!");
    }

    @Override
    public boolean blockOperationForShortcuts(Collection<Uri> uris, UserId userId) {
        Collection<ShortcutInfo> shortcuts = mProviders.getShortcutsForUser(userId);
        if (shortcuts == null) {
            return false;
        }
        for (ShortcutInfo shortcut : shortcuts) {
            // Prevent special folders (i.e. system-defined shortcuts) from getting deleted.
            for (Uri uri : uris) {
                if (uri.equals(shortcut.getUri())) {
                    mDialogs.showOperationNotAllowedForShortcuts();
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public void trashSelectedDocuments() {
        throw new UnsupportedOperationException("Trash document not supported!");
    }

    @Override
    public void restoreSelectedDocumentsFromTrash(List<DocumentInfo> docs) {
        throw new UnsupportedOperationException("Restore document not supported!");
    }

    @Override
    public final void loadDocument(Uri uri, UserId userId, LoadDocStackCallback callback) {
        new LoadDocStackTask(
                mActivity,
                mProviders,
                mDocs,
                userId,
                callback
        ).executeOnExecutor(mExecutors.lookup(uri.getAuthority()), uri);
    }

    @Override
    public final void loadRoot(Uri uri, UserId userId) {
        if (Providers.isRecentsRootUri(uri)) {
            loadRecent();
            return;
        }
        if (DocumentsContract.isDocumentUri(mActivity, uri)) {
            launchToDocument(uri);
            return;
        }
        new LoadRootTask<>(mActivity, mProviders, uri, userId, this::onRootLoaded)
                .executeOnExecutor(mExecutors.lookup(uri.getAuthority()));
    }

    @Override
    public final void loadShortcut(Uri uri, UserId userId) {
        new LoadShortcutTask<>(mActivity, mProviders, uri, userId, this::onShortcutLoaded)
                .executeOnExecutor(mExecutors.lookup(uri.getAuthority()));
    }

    @Override
    public final void loadCrossProfileRoot(RootInfo info, UserId selectedUser) {
        if (info.isRecents()) {
            openRoot(mProviders.getRecentsRoot(selectedUser));
            return;
        }
        new LoadRootTask<>(mActivity, mProviders, info.getUri(), selectedUser,
                new LoadCrossProfileRootCallback(info, selectedUser))
                .executeOnExecutor(mExecutors.lookup(info.getUri().getAuthority()));
    }

    private class LoadCrossProfileRootCallback implements LoadRootTask.LoadRootCallback {
        private final RootInfo mOriginalRoot;
        private final UserId mSelectedUserId;

        LoadCrossProfileRootCallback(RootInfo rootInfo, UserId selectedUser) {
            mOriginalRoot = rootInfo;
            mSelectedUserId = selectedUser;
        }

        @Override
        public void onRootLoaded(@Nullable RootInfo root) {
            if (root == null) {
                // There is no such root in the other profile. Maybe the provider is missing on
                // the other profile. Create a placeholder root and open it to show error message.
                root = RootInfo.copyRootInfo(mOriginalRoot);
                root.userId = mSelectedUserId;
            }
            openRoot(root);
        }
    }

    @Override
    public final void loadFirstRoot(Uri uri) {
        new LoadFirstRootTask<>(mActivity, mProviders, uri, this::onRootLoaded)
                .executeOnExecutor(mExecutors.lookup(uri.getAuthority()));
    }

    @Override
    public void loadDocumentsForCurrentStack() {
        // mState.stack may be empty when we cannot load the root document.
        // However, we still want to restart loader because we may need to perform search in a
        // cross-profile scenario.
        // For RecentsLoader and GlobalSearchLoader, they do not require rootDoc so it is no-op.
        // For DirectoryLoader, the loader needs to handle the case when stack.peek() returns null.
        if (isSearchV2Enabled()) {
            mHandler.removeCallbacks(mShowLoadingRunnable);
            mHandler.postDelayed(mShowLoadingRunnable, LOADING_DELAY);
            mActivity.getSupportLoaderManager().restartLoader(LoaderIds.MAIN, null, mBindings);
        } else {
            // Only allow restartLoader when the previous loader is finished or reset. Allowing
            // multiple consecutive calls to restartLoader() / onCreateLoader() will probably create
            // multiple active loaders, because restartLoader() does not interrupt previous loaders'
            // loading, therefore may block the UI thread and cause ANR.
            if (mLoaderSemaphore.tryAcquire()) {
                mActivity.getSupportLoaderManager().restartLoader(LoaderIds.MAIN, null, mBindings);
            }
        }
    }

    protected final boolean launchToDocument(Uri uri) {
        if (DEBUG) {
            Log.d(TAG, "launchToDocument() uri=" + uri);
        }

        // We don't support launching to a document in an archive.
        if (Providers.isArchiveUri(uri)) {
            return false;
        }

        loadDocument(uri, UserId.DEFAULT_USER, this::onStackToLaunchToLoaded);
        return true;
    }

    /**
     * Invoked <b>only</b> once, when the initial stack (that is the stack we are going to
     * "launch to") is loaded.
     *
     * @see #launchToDocument(Uri)
     */
    private void onStackToLaunchToLoaded(@Nullable DocumentStack stack) {
        if (DEBUG) {
            Log.d(TAG, "onLaunchStackLoaded() stack=" + stack);
        }

        if (stack == null) {
            Log.w(TAG, "Failed to launch into the given uri. Launch to default location.");
            launchToDefaultLocation();

            Metrics.logLaunchAtLocation(mState, null);
            return;
        }

        // Make sure the document at the top of the stack is a directory (if it isn't - just pop
        // one off).
        if (!stack.peek().isDirectory()) {
            stack.pop();
        }

        mState.stack.reset(stack);
        mActivity.refreshCurrentRootAndDirectory(AnimationView.ANIM_NONE);

        Metrics.logLaunchAtLocation(mState, stack.getRoot().getUri());
    }

    private void onRootLoaded(@Nullable RootInfo root) {
        boolean invalidRootForAction =
                (root != null
                        && !root.supportsChildren()
                        && mState.action == State.ACTION_OPEN_TREE);

        if (invalidRootForAction) {
            loadDeviceRoot();
        } else if (root != null) {
            mActivity.onRootPicked(root);
        } else {
            launchToDefaultLocation();
        }
    }

    private void onShortcutLoaded(@Nullable ShortcutInfo shortcut) {
        if (shortcut != null) {
            mActivity.onShortcutPicked(shortcut);
        } else {
            launchToDefaultLocation();
        }
    }

    /**
     * Creates a new {@link TrashFileLoader} for a specific user.
     *
     * <p>The returned loader is configured with a {@link LockingContentObserver} to automatically
     * reload the document list when the underlying content changes.
     *
     * @param context The {@link Context} to use.
     * @param userId User whose trashed documents to load.
     * @return A new instance of {@link TrashFileLoader}.
     */
    private TrashFileLoader createTrashFileLoader(Context context, UserId userId) {
        final LockingContentObserver observer = new LockingContentObserver(
                mContentLock, AbstractActionHandler.this::loadDocumentsForCurrentStack);
        TrashFileLoader loader = new TrashFileLoader(
                context,
                mProviders,
                mState,
                mExecutors,
                mInjector.fileTypeLookup,
                userId);
        observer.setTag("TrashFileLoader-" + loader.getMyInstance());
        loader.setObserver(observer);
        return loader;
    }


    protected abstract void launchToDefaultLocation();

    protected void restoreRootAndDirectory() {
        if (!mState.stack.getRoot().isRecents() && mState.stack.isEmpty()) {
            mActivity.onRootPicked(mState.stack.getRoot());
        } else {
            mActivity.restoreRootAndDirectory();
        }
    }

    protected final void loadDeviceRoot() {
        loadRoot(DocumentsContract.buildRootUri(Providers.AUTHORITY_STORAGE,
                Providers.ROOT_ID_DEVICE), UserId.DEFAULT_USER);
    }

    protected final void loadHomeDir() {
        Uri defaultUri = getDefaultRootUri(mState.action);
        loadRoot(defaultUri, UserId.DEFAULT_USER);
    }

    /**
     * Returns the default directory to be presented after starting the activity. It will attempt to
     * use the default root uri from the resources first and will return a fallback URI based on the
     * activity type if the default root uri is unsuccessful.
     */
    @VisibleForTesting
    public Uri getDefaultRootUri(@State.ActionType int action) {
        Uri defaultUri = Uri.parse(mActivity.getResources().getString(R.string.default_root_uri));
        // These pick actions require the root to allow creation, but Recents doesn't support it.
        boolean requiresCreate =
                action == State.ACTION_CREATE || action == State.ACTION_PICK_COPY_DESTINATION;
        if (FlagUtils.isHomeScreenFilesFlagEnabled()
                && FlagUtils.isUseAllfilesRootForRecentsEnabled()
                && Providers.isRecentsRootUri(defaultUri)
                && !requiresCreate) {
            return defaultUri;
        }

        if (!DocumentsContract.isRootUri(mActivity, defaultUri)) {
            defaultUri = getDefaultFallbackUri();
        }
        return defaultUri;
    }

    protected abstract Uri getDefaultFallbackUri();

    protected final void loadRecent() {
        mState.stack.changeRoot(mProviders.getRecentsRoot(UserId.DEFAULT_USER));
        mActivity.refreshCurrentRootAndDirectory(AnimationView.ANIM_NONE);
    }

    protected MutableSelection<String> getStableSelection() {
        MutableSelection<String> selection = new MutableSelection<>();
        mSelectionMgr.copySelection(selection);
        return selection;
    }

    @Override
    public ActionHandler reset(ContentLock reloadLock) {
        mContentLock = reloadLock;
        if (isSearchV2Enabled()) {
            mHandler.removeCallbacks(mShowLoadingRunnable);
        }
        mActivity.getLoaderManager().destroyLoader(LoaderIds.MAIN);
        return this;
    }

    private final class LoaderBindings implements LoaderCallbacks<DirectoryResult> {

        private ExecutorService mExecutorService = null;
        private static final long MAX_SEARCH_TIME_MS = 500;
        private static final int MAX_RESULTS = 500;

        @NonNull
        @Override
        public Loader<DirectoryResult> onCreateLoader(int id, Bundle args) {
            // If document stack is not initialized, i.e. if the root is null, create "Recents" root
            // with the selected user.
            if (!mState.stack.isInitialized()) {
                mState.stack.changeRoot(mActivity.getCurrentRoot());
            }

            if (isSearchV2Enabled()) {
                return onCreateLoaderV2(id, args);
            }
            return onCreateLoaderV1(id, args);
        }

        private Loader<DirectoryResult> onCreateLoaderV1(int id, Bundle args) {
            Context context = mActivity;
            UserId initialUser = mState.stack.getRoot().userId;

            if (isMovingContentIntoPrivateSpaceEnabled()) {
                List<UserId> allowedUsers = UserId.nonExcludedUsers(mState,
                        mInjector.userManagerProvider.getUserIds(mActivity));

                if (initialUser.isExcluded(mState) && !Objects.isNull(allowedUsers)
                        && !allowedUsers.isEmpty()) {
                    // start with the next available user. This could be any user.
                    initialUser = allowedUsers.get(0);

                    RootInfo newRoot = RootInfo.copyRootInfo(mState.stack.getRoot());
                    newRoot.userId = initialUser;
                    mState.stack.changeRoot(newRoot);
                }
            }

            if (mState.stack.isTrashTopLevel()) {
                return createTrashFileLoader(context, initialUser);
            }

            if (mState.stack.isRecents()) {
                final LockingContentObserver observer = new LockingContentObserver(
                        mContentLock, AbstractActionHandler.this::loadDocumentsForCurrentStack);
                observer.setTag("MultiRootDocumentsLoader-" + id);
                MultiRootDocumentsLoader loader;

                if (mSearchMgr.isSearching()) {
                    if (DEBUG) {
                        Log.d(TAG, "Creating new GlobalSearchLoader.");
                    }
                    loader = new GlobalSearchLoader(
                            context,
                            mProviders,
                            mState,
                            mExecutors,
                            mInjector.fileTypeLookup,
                            mSearchMgr.buildQueryArgs(),
                            initialUser);
                } else {
                    if (DEBUG) {
                        Log.d(TAG, "Creating new loader recents.");
                    }
                    loader = new RecentsLoader(
                            context,
                            mProviders,
                            mState,
                            mExecutors,
                            mInjector.fileTypeLookup,
                            initialUser);
                }
                loader.setObserver(observer);
                return loader;
            } else {
                // There maybe no root docInfo
                DocumentInfo rootDoc = mState.stack.peek();

                String authority = rootDoc == null
                        ? mState.stack.getRoot().authority
                        : rootDoc.authority;
                String documentId = rootDoc == null
                        ? mState.stack.getRoot().documentId
                        : rootDoc.documentId;

                Uri contentsUri = mSearchMgr.isSearching()
                        ? DocumentsContract.buildSearchDocumentsUri(
                        mState.stack.getRoot().authority,
                        mState.stack.getRoot().rootId,
                        mSearchMgr.getCurrentSearch())
                        : DocumentsContract.buildChildDocumentsUri(
                                authority,
                                documentId);

                final Bundle queryArgs = mSearchMgr.isSearching()
                        ? mSearchMgr.buildQueryArgs()
                        : null;

                if (mInjector.config.managedModeEnabled(mState.stack)) {
                    contentsUri = DocumentsContract.setManageMode(contentsUri);
                }

                if (DEBUG) {
                    Log.d(TAG,
                            "Creating new directory loader for: "
                                    + DocumentInfo.debugString(mState.stack.peek()));
                }

                return new DirectoryLoader(
                        mInjector.features,
                        context,
                        mState,
                        contentsUri,
                        mInjector.fileTypeLookup,
                        mContentLock,
                        queryArgs);
            }
        }

        /**
         * If mState.acceptMimes do not limit file types, returns null, otherwise returns the
         * acceptable MIME types. This is done to prevent acceptMimes to override the choices of
         * files specified by dropdowns or chips.
         *
         * @return Acceptable MIME types or null, if any type is acceptable.
         */
        private String[] getAcceptMimesFilter() {
            for (String type : mState.acceptMimes) {
                if ("*/*".equals(type)) {
                    return null;
                }
            }
            return mState.acceptMimes;
        }

        private Loader<DirectoryResult> onCreateLoaderV2(int id, Bundle args) {
            if (mExecutorService == null) {
                // TODO(b:388130971): Fine tune the size of the thread pool.
                mExecutorService = Executors.newFixedThreadPool(
                        GlobalSearchLoader.MAX_OUTSTANDING_TASK);
            }

            DocumentStack stack = mState.stack;

            RootInfo root = stack.getRoot();

            UserId initialUser = root.userId;

            if (isMovingContentIntoPrivateSpaceEnabled()) {
                List<UserId> allowedUsers = UserId.nonExcludedUsers(mState,
                        mInjector.userManagerProvider.getUserIds(mActivity));

                // If the current root's user is excluded and there are other users available
                if (root.userId.isExcluded(mState) && !allowedUsers.isEmpty()) {
                    initialUser = allowedUsers.get(0);

                    RootInfo newRoot = RootInfo.copyRootInfo(root);
                    newRoot.userId = initialUser;

                    stack.changeRoot(newRoot);

                    root = newRoot;
                }
            }

            // SearchV2 needs to know the root, as it fine-tunes it behavior based on where
            // search is performed. Thus before creating a loader we update the search view
            // manager with the current root. Search view manager then is ready to act
            // appropriately, once it gets notified about search starting.
            mSearchMgr.setCurrentRoot(stack);

            if (mState.stack.isTrashTopLevel()) {
                return createTrashFileLoader(mActivity, initialUser);
            }

            // Only apply the default Recents 45-day time limit when not searching. This allows
            // user-selected search time filters (e.g., "Any time") to correctly override the
            // default limit and show older files.
            Duration lastModifiedDelta =
                    (stack.isRecents() && !mSearchMgr.isSearching())
                            ? Duration.ofMillis(RecentsLoader.REJECT_OLDER_THAN)
                            : null;
            int maxResults = (root == null || root.isRecents())
                    ? RecentsLoader.MAX_DOCS_FROM_ROOT : MAX_RESULTS;
            // acceptMimes, if not null, represents restrictions on types of files loader should
            // return. However, when listing directories, we must include the directory MIME type
            // itself, as otherwise directories containing only directories appear empty.
            String[] acceptMimes = null;
            if (mSearchMgr.isSearching()) {
                acceptMimes = getAcceptMimesFilter();
            } else if (isPickerFilterShowsGrayedOutEnabled()
                    && (mState.action != State.ACTION_BROWSE)) {
                // No-op. For the picker (not ACTION_BROWSE), leave acceptMimes as empty and we
                // will show-but-disable, instead of hide, filtered-out items.
            } else if (stack.isRecents()) {
                acceptMimes = getAcceptMimesFilter();
            } else if (mState.isPhotoPicking()) {
                acceptMimes =
                        new String[] {
                            DocumentsContract.Document.MIME_TYPE_DIR, MimeTypes.IMAGE_MIME,
                        };
            } else if (mState.acceptMimes != null) {
                acceptMimes = getAcceptMimesFilter();
                if (acceptMimes != null) {
                    // Add folders, so that we show something in folders that contain only folders.
                    String[] expanded = Arrays.copyOf(acceptMimes, acceptMimes.length + 1);
                    expanded[acceptMimes.length] = DocumentsContract.Document.MIME_TYPE_DIR;
                    acceptMimes = expanded;
                }
            }
            QueryOptions options =
                    new QueryOptions(
                            maxResults,
                            maxResults,
                            lastModifiedDelta,
                            Duration.ofMillis(MAX_SEARCH_TIME_MS),
                            mState.shouldShowHiddenFiles(),
                            acceptMimes,
                            mSearchMgr.buildQueryArgs());

            if (stack.isRecents() || mSearchMgr.isSearching()) {
                Collection<RootInfo> roots = mProviders.getMatchingRootsBlocking(mState);
                Collection<SearchableLocation> searchableLocations =
                        mSearchMgr.getSearchLocations(roots, stack);

                RootInfo localSearchRoot = null;
                for (RootInfo rootInfo : roots) {
                    if (rootInfo.isLocalSearch(mActivity)) {
                        localSearchRoot = rootInfo;
                        break;
                    }
                }

                String query = mSearchMgr.getCurrentSearch();
                if (isDocumentsProviderAsyncSequenceNumberEnabled()
                        && searchableLocations.size() == 1) {
                    if (DEBUG) {
                        Log.d(
                                TAG,
                                "Creating SingleProviderSearchLoader for async single-root search");
                    }
                    // Use the specialized synchronous loader that correctly handles async
                    // re-queries.
                    return new SingleProviderSearchLoader(
                            mActivity,
                            searchableLocations.iterator().next(),
                            localSearchRoot,
                            query,
                            options,
                            mState.sortModel,
                            mInjector.fileTypeLookup,
                            mContentLock);
                }

                if (FlagUtils.isContinuousSearchEnabled()) {
                    // We use ContinuousSearchLoader only if it is enabled to be the only loader
                    // or we are searching with a non-empty query multiple roots.
                    if (FlagUtils.isContinuousSearchOnlyEnabled()
                            || (searchableLocations.size() > 1 && !TextUtils.isEmpty(query))) {
                        if (DEBUG) {
                            Log.d(TAG, "Creating continuous search loader");
                        }
                        return new ContinuousSearchLoader(
                                mActivity,
                                searchableLocations,
                                localSearchRoot,
                                mInjector.fileTypeLookup,
                                mContentLock,
                                query,
                                options,
                                mState.sortModel);
                    }
                }

                if (DEBUG) {
                    Log.d(TAG, "Creating search loader V2");
                }
                // For search and recent we create an observer that restart the loader every time
                // one of the searched content providers reports a change.
                final LockingContentObserver observer = new LockingContentObserver(
                        mContentLock, AbstractActionHandler.this::loadDocumentsForCurrentStack);
                final SearchLoader loader =
                        new SearchLoader(
                                mActivity,
                                searchableLocations,
                                localSearchRoot,
                                mInjector.fileTypeLookup,
                                observer,
                                query,
                                options,
                                mState.sortModel,
                                mExecutorService);
                observer.setTag("SearchLoader-" + loader.getMyInstance());
                return loader;
            }
            if (DEBUG) {
                Log.d(TAG, "Creating folder loader V2");
            }
            // For folder scan we pass the content lock to the loader so that it can register
            // an a callback to its internal method that forces a reload of the folder, every
            // time the content provider reports a change.
            return new FolderLoader(
                    mActivity,
                    mInjector.fileTypeLookup,
                    mContentLock,
                    root,
                    stack.peek(),
                    options,
                    mState);
        }

        @Override
        public void onLoadFinished(Loader<DirectoryResult> loader, DirectoryResult result) {
            if (isSearchV2Enabled()) {
                final Cursor cursor = result != null ? result.getCursor() : null;
                final Bundle extras = cursor != null ? cursor.getExtras() : null;
                final boolean isLoading =
                        extras != null && extras.getBoolean(DocumentsContract.EXTRA_LOADING, false);

                if (isDocumentsProviderAsyncSequenceNumberEnabled()) {
                    if (!isLoading) {
                        mHandler.removeCallbacks(mShowLoadingRunnable);
                    } else if (cursor != null && cursor.getCount() == 0) {
                        // Drop empty intermediate cursors to prevent visual UI bouncing.
                        // The 200ms loading runnable handles the spinner if this takes too long.
                        return;
                    }
                } else {
                    mHandler.removeCallbacks(mShowLoadingRunnable);
                }
            }
            if (DEBUG) {
                Log.d(
                        TAG,
                        "Loader has finished for: "
                                + DocumentInfo.debugString(mState.stack.peek()));
            }
            assert (result != null);
            // First: Update the  file list with the new results.
            mInjector.getModel().update(result);
            if (isHomeScreenFilesFlagEnabled()) {
                selectDocument();
            }
            if (!isSearchV2Enabled()) {
                mLoaderSemaphore.release();
            }

            // Second: Fetch the summary for the result.
            startLoadingSummaries(result);
        }

        /**
         * Selects a document within the directory based on the URI stored in `mToSelect`.
         * `mToSelect` is set in {@link
         * com.android.documentsui.files.ActionHandler#launchToDocument(Intent)} if the intent
         * provided is of application/zip mimetype and the intent originates from the launcher home
         * screen.
         */
        private void selectDocument() {
            if (mToSelect == null) {
                return;
            }
            for (String modelId : mModel.getModelIds()) {
                if (mToSelect.equals(mModel.getItemUri(modelId))) {
                    mSelectionMgr.select(modelId);
                    mToSelect = null;
                    return;
                }
            }
        }

        @Override
        public void onLoaderReset(Loader<DirectoryResult> loader) {
            if (!isSearchV2Enabled()) {
                mLoaderSemaphore.release();
            }
        }

        private void startLoadingSummaries(DirectoryResult result) {
            if (!FlagUtils.isUseFileSummaryEnabled() || mSummariesViewModel == null) {
                return;
            }
            final SummaryProviderManager summaryProviderManager =
                    mInjector.getSummaryProviderManager();
            if (summaryProviderManager == null || !summaryProviderManager.isEnabled()) {
                return;
            }

            final DocumentInfo documentInfo = mState.stack.peek();
            final RootInfo root = mState.stack.getRoot();

            // We only fetch summaries for local files.
            if (!(root != null && (root.isLocalProvider() || root.isRecents()))) {
                return;
            }

            // We only fetch summaries for files that are not archives.
            if (documentInfo == null || documentInfo.isInArchive()) {
                return;
            }

            String[] modelIds = result.getModelIds();
            if (modelIds == null) {
                return;
            }

            List<String> documentIds = Arrays.asList(modelIds);

            final Uri summaryProviderAuthority = summaryProviderManager.getAuthorityUri();
            if (summaryProviderAuthority == null || Uri.EMPTY.equals(summaryProviderAuthority)) {
                Log.e(TAG, "SummaryProvider Authority URI invalid: " + summaryProviderAuthority);
                return;
            }

            mSummariesViewModel.update(
                    summaryProviderAuthority,
                    documentInfo,
                    documentIds,
                    result.getQueryOptions(),
                    result.getQuery());
        }
    }

    protected void onSummariesLoaded(@NonNull Map<String, String> summaries) {
        mModel.updateSummaries(summaries);
    }

    /**
     * A class primarily for the support of isolating our tests
     * from our concrete activity implementations.
     */
    public interface CommonAddons {
        void restoreRootAndDirectory();

        void refreshCurrentRootAndDirectory(@AnimationType int anim);

        void onRootPicked(RootInfo root);

        /**
         * Handles the actions required when a shortcut entry is picked on the sidebar.
         * This includes ensuring that the folder exists, and rebuilding to the correct
         * document stack.
         */
        void onShortcutPicked(ShortcutInfo shortcut);


        // TODO: Move this to PickAddons as multi-document picking is exclusive to that activity.
        void onDocumentsPicked(List<DocumentInfo> docs);

        void onDocumentPicked(DocumentInfo doc);

        RootInfo getCurrentRoot();

        DocumentInfo getCurrentDirectory();

        UserId getSelectedUser();

        /**
         * Check whether current directory is root of recent.
         */
        boolean isInRecents();

        void setRootsDrawerOpen(boolean open);

        /**
         * Set the locked status of the DrawerController.
         */
        void setRootsDrawerLocked(boolean locked);

        // TODO: Let navigator listens to State
        void updateNavigator();

        @VisibleForTesting
        void notifyDirectoryNavigated(Uri docUri);
    }
}
