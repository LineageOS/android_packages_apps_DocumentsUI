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

package com.android.documentsui.files;

import static android.view.KeyEvent.KEYCODE_REFRESH;

import static com.android.documentsui.OperationDialogFragment.DIALOG_TYPE_UNKNOWN;
import static com.android.documentsui.base.SharedMinimal.DEBUG;
import static com.android.documentsui.util.FlagUtils.isUseApprovedDocumentHandlerEnabled;
import static com.android.documentsui.util.FlagUtils.isUseCustomMenuEnabled;
import static com.android.documentsui.util.FlagUtils.isUseMaterial3FlagEnabled;
import static com.android.documentsui.util.FlagUtils.isUsePeekPreviewFlagEnabled;
import static com.android.documentsui.util.FlagUtils.isVisualSignalsFlagEnabled;
import static com.android.documentsui.util.FlagUtils.isZipNgFlagEnabled;
import static com.android.documentsui.util.Material3Config.getRes;

import android.app.ActivityManager.TaskDescription;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.KeyEvent;
import android.view.KeyboardShortcutGroup;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.CallSuper;
import androidx.annotation.RequiresApi;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.LifecycleOwnerKt;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.selection.Selection;

import com.android.documentsui.AbstractActionHandler;
import com.android.documentsui.ActionModeController;
import com.android.documentsui.BaseActivity;
import com.android.documentsui.DocsSelectionHelper;
import com.android.documentsui.DocumentsApplication;
import com.android.documentsui.FocusManager;
import com.android.documentsui.Injector;
import com.android.documentsui.JobPanelController;
import com.android.documentsui.JobPanelViewModel;
import com.android.documentsui.MenuManager.DirectoryDetails;
import com.android.documentsui.ModelId;
import com.android.documentsui.OperationDialogFragment;
import com.android.documentsui.OperationDialogFragment.DialogType;
import com.android.documentsui.ProfileTabsAddons;
import com.android.documentsui.ProfileTabsController;
import com.android.documentsui.ProviderExecutor;
import com.android.documentsui.R;
import com.android.documentsui.SelectionBarController;
import com.android.documentsui.SharedInputHandler;
import com.android.documentsui.ShortcutsUpdater;
import com.android.documentsui.StubProfileTabsAddons;
import com.android.documentsui.UserManagerProvider;
import com.android.documentsui.approveddochandlers.ApprovedDocHandlers;
import com.android.documentsui.approveddochandlers.ApprovedDocMenuController;
import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.base.Features;
import com.android.documentsui.base.RootInfo;
import com.android.documentsui.base.State;
import com.android.documentsui.base.UserId;
import com.android.documentsui.clipping.DocumentClipper;
import com.android.documentsui.dirlist.AnimationView.AnimationType;
import com.android.documentsui.dirlist.AppsRowManager;
import com.android.documentsui.dirlist.DirectoryFragment;
import com.android.documentsui.dirlist.SummaryProviderManager;
import com.android.documentsui.dirlist.SummaryProviderState;
import com.android.documentsui.services.FileOperationService;
import com.android.documentsui.sidebar.RootsFragment;
import com.android.documentsui.ui.DialogController;
import com.android.documentsui.ui.MessageBuilder;
import com.android.documentsui.util.VersionUtils;

import kotlinx.coroutines.Dispatchers;

import java.util.ArrayList;
import java.util.List;

/**
 * Standalone file management activity.
 */
public class FilesActivity extends BaseActivity implements AbstractActionHandler.CommonAddons {

    private static final String TAG = "FilesActivity";
    static final String PREFERENCES_SCOPE = "files";

    private Injector<ActionHandler<FilesActivity>> mInjector;
    private ActivityInputHandler mActivityInputHandler;
    private SharedInputHandler mSharedInputHandler;
    private final ProfileTabsAddons mProfileTabsAddonsStub = new StubProfileTabsAddons();

    public FilesActivity() {
        super(getRes(R.layout.files_activity), TAG);
    }

    // make these methods visible in this package to work around compiler bug http://b/62218600
    @Override
    protected boolean focusSidebar() {
        return super.focusSidebar();
    }

    @Override
    protected boolean popDir() {
        return super.popDir();
    }

    @Override
    public void onCreate(Bundle icicle) {
        setTheme(getRes(R.style.DocumentsTheme));

        MessageBuilder messages = new MessageBuilder(this);
        Features features = Features.create(this);

        mInjector = new Injector<>(
                features,
                new Config(),
                messages,
                DialogController.create(features, this),
                DocumentsApplication.getFileTypeLookup(this),
                new ShortcutsUpdater(this)::update,
                new UserManagerProvider() {
                    @Override
                    @RequiresApi(Build.VERSION_CODES.S)
                    public List<UserId> getUserIds(Context context) {
                        return DocumentsApplication.getUserManagerState(context).getUserIds();
                    }
                });
        initInjector();
        super.onCreate(icicle);

        final SummaryProviderManager summaryProviderManager = mInjector.getSummaryProviderManager();
        if (summaryProviderManager != null) {
            summaryProviderManager
                    .getStateLiveData()
                    .observe(
                            this,
                            new Observer<SummaryProviderState>() {
                                @Override
                                public void onChanged(SummaryProviderState state) {
                                    if (state instanceof SummaryProviderState.Initializing) {
                                        return;
                                    }
                                    if (isDestroyed() || isFinishing()) {
                                        return;
                                    }
                                    summaryProviderManager.getStateLiveData().removeObserver(this);
                                    FragmentManager fm = getSupportFragmentManager();
                                    if (summaryProviderManager.shouldShowStartupConsent(fm)) {
                                        summaryProviderManager.showStartupConsent(fm);
                                    }
                                }
                            });
        }

        DocumentClipper clipper = DocumentsApplication.getDocumentClipper(this);
        mInjector.selectionMgr = DocsSelectionHelper.create();

        ApprovedDocHandlers approvedDocHandlers = null;
        ApprovedDocMenuController approvedDocMenuController = null;
        if (isUseApprovedDocumentHandlerEnabled()) {
            approvedDocHandlers =
                    new ViewModelProvider(
                            this,
                            new ViewModelProvider.Factory() {
                                @Override
                                public <T extends ViewModel> T create(Class<T> modelClass) {
                                    return (T)
                                            new ApprovedDocHandlers(
                                                    FilesActivity.this.getApplicationContext(),
                                                    mInjector,
                                                    Dispatchers.getIO());
                                }
                            })
                    .get(ApprovedDocHandlers.class);

            approvedDocMenuController =
                    new ApprovedDocMenuController(
                            LifecycleOwnerKt.getLifecycleScope(this),
                            approvedDocHandlers,
                            mInjector,
                            this,
                            Dispatchers.getMain().getImmediate());
        }

        mInjector.focusManager =
                new FocusManager(
                        mInjector.features,
                        mInjector.selectionMgr,
                        mDrawer,
                        this::focusSidebar,
                        getColor(getRes(R.color.primary)));

        MenuManager menuManager =
                new MenuManager(
                        mInjector.features,
                        mSearchManager,
                        mState,
                        new DirectoryDetails(this) {
                            @Override
                            public boolean hasItemsToPaste() {
                                return clipper.hasItemsToPaste();
                            }
                        },
                        // When use_custom_menu is ON, we need the activity context to make sure
                        // M3 theme attributes used in the custom menu can be correctly resolved.
                        isUseCustomMenuEnabled() ? this : getApplicationContext(),
                        mInjector.selectionMgr,
                        mProviders,
                        mInjector.getModel()::getItemUri,
                        mInjector.getModel()::getItemCount,
                        mInjector,
                        approvedDocMenuController);
        mInjector.menuManager = menuManager;

        if (isUseMaterial3FlagEnabled()) {
            mInjector.selectionBarController =
                    new SelectionBarController(
                            findViewById(getRes(R.id.toolbar)),
                            findViewById(getRes(R.id.selection_bar)),
                            mInjector.focusManager,
                            mInjector.menuManager,
                            mInjector.selectionMgr);
        } else {
            mInjector.actionModeController =
                    new ActionModeController(
                            this,
                            mInjector.selectionMgr,
                            mNavigator,
                            mInjector.menuManager,
                            mInjector.messages);
        }

        Runnable closeSelectionBarRunnable =
                (isUseMaterial3FlagEnabled()
                        ? mInjector.selectionBarController::closeSelectionBar
                        : () -> {});

        mInjector.actions =
                new ActionHandler<>(
                        this,
                        mState,
                        mProviders,
                        mDocs,
                        mSearchManager,
                        ProviderExecutor::forAuthority,
                        mInjector.actionModeController,
                        closeSelectionBarRunnable,
                        clipper,
                        DocumentsApplication.getClipStore(this),
                        DocumentsApplication.getDragAndDropManager(this),
                        mPeekController,
                        mInjector);

        if (isVisualSignalsFlagEnabled()) {
            JobPanelController jobPanelController = new JobPanelController(this,
                    mInjector.actions,
                    new ViewModelProvider(this).get(JobPanelViewModel.class));
            getLifecycle().addObserver(jobPanelController);
            menuManager.setJobPanelController(jobPanelController);
        }

        mInjector.searchManager = mSearchManager;

        // No profile tabs will be shown on FilesActivity. Use a stub to avoid unnecessary
        // operations.
        mInjector.profileTabsController = new ProfileTabsController(
                mInjector.selectionMgr,
                mProfileTabsAddonsStub);

        mAppsRowManager = getAppsRowManager();
        mInjector.appsRowManager = mAppsRowManager;

        mActivityInputHandler =
                new ActivityInputHandler(
                        mInjector.actions::runDeleteOrTrashHandler,
                        mInjector.actions::showDeleteDialog,
                        this::finish);
        mSharedInputHandler =
                new SharedInputHandler(
                        this,
                        DocumentsApplication.getDragAndDropManager(this),
                        mInjector.focusManager,
                        mInjector.selectionMgr,
                        mInjector.searchManager::cancelSearch,
                        this::popDir,
                        mInjector.features,
                        mDrawer,
                        this::onSearchKeyboardShortcut);

        RootsFragment.show(getSupportFragmentManager(), /* includeApps= */ false,
                /* intent= */ null);
        if (isUseMaterial3FlagEnabled()) {
            View navRailRoots = findViewById(getRes(R.id.nav_rail_container_roots));
            if (navRailRoots != null) {
                // Medium layout, populate navigation rail layout.
                RootsFragment.showNavRail(getSupportFragmentManager(), /* includeApps= */ false,
                        /* intent= */ null);
            }
        }

        final Intent intent = getIntent();

        mInjector.actions.initLocation(intent);

        // Allow the activity to masquerade as another, so we can look both like
        // Downloads and Files, but with only a single underlying activity.
        if (intent.hasExtra(LauncherActivity.TASK_LABEL_RES)
                && intent.hasExtra(LauncherActivity.TASK_ICON_RES)) {
            updateTaskDescription(intent);
        }

        // When the use_material3 flag is on, the file path bar is at the bottom of the layout and
        // hence the edge to edge nav bar is no longer required.
        if (!isUseMaterial3FlagEnabled()) {
            // Set save container background to transparent for edge to edge nav bar.
            View saveContainer = findViewById(getRes(R.id.container_save));
            saveContainer.setBackgroundColor(Color.TRANSPARENT);
        }

        presentFileErrors(icicle, intent);
    }

    private AppsRowManager getAppsRowManager() {
        boolean shouldShowByDefault =
                !isUseMaterial3FlagEnabled()
                        || getResources().getBoolean(R.bool.show_apps_row);
        return mConfigStore.isPrivateSpaceInDocsUIEnabled()
                ? new AppsRowManager(
                mInjector.actions,
                mState.supportsCrossProfile(),
                mUserManagerState,
                mConfigStore,
                shouldShowByDefault)
                : new AppsRowManager(
                        mInjector.actions,
                        mState.supportsCrossProfile(),
                        mUserIdManager,
                        mConfigStore,
                        shouldShowByDefault);
    }

    // This is called in the intent contains label and icon resources.
    // When that is true, the launcher activity has supplied them so we
    // can adapt our presentation to how we were launched.
    // Without this code, overlaying launcher_icon and launcher_label
    // resources won't create a complete illusion of the activity being renamed.
    // E.g. if we re-brand Files to Downloads by overlaying label and icon
    // when the user tapped recents they'd see not "Downloads", but the
    // underlying Activity description...Files.
    // Alternate if we rename this activity, when launching other ways
    // like when browsing files on a removable disk, the app would be
    // called Downloads, which is also not the desired behavior.
    private void updateTaskDescription(final Intent intent) {
        int labelRes = intent.getIntExtra(LauncherActivity.TASK_LABEL_RES, -1);
        assert (labelRes > -1);
        String label = getResources().getString(labelRes);

        int iconRes = intent.getIntExtra(LauncherActivity.TASK_ICON_RES, -1);
        assert (iconRes > -1);

        setTaskDescription(new TaskDescription(label, iconRes));
    }

    private void presentFileErrors(Bundle icicle, final Intent intent) {
        final @DialogType int dialogType = intent.getIntExtra(
                FileOperationService.EXTRA_DIALOG_TYPE, DIALOG_TYPE_UNKNOWN);
        // DialogFragment takes care of restoring the dialog on configuration change.
        // Only show it manually for the first time (icicle is null).
        if (icicle == null && dialogType != DIALOG_TYPE_UNKNOWN) {
            final int opType = intent.getIntExtra(
                    FileOperationService.EXTRA_OPERATION_TYPE,
                    FileOperationService.OPERATION_COPY);
            final ArrayList<DocumentInfo> failedDocs = intent.getParcelableArrayListExtra(
                    FileOperationService.EXTRA_FAILED_DOCS, DocumentInfo.class);
            final ArrayList<Uri> failedUris = intent.getParcelableArrayListExtra(
                    FileOperationService.EXTRA_FAILED_URIS, Uri.class);
            final ArrayList<String> failedPaths = intent.getStringArrayListExtra(
                    FileOperationService.EXTRA_FAILED_PATHS);
            OperationDialogFragment.show(
                    getSupportFragmentManager(),
                    dialogType,
                    failedDocs,
                    failedUris,
                    failedPaths,
                    mState.stack,
                    opType);
        }
    }

    @Override
    public void includeState(State state) {
        final Intent intent = getIntent();

        // This is a remnant of old logic where we used to initialize accept MIME types in
        // BaseActivity. ProvidersAccess still rely on this being correctly initialized, so we
        // still have to initialize it in FilesActivity.
        state.initAcceptMimes(intent, "*/*");
        state.action = State.ACTION_BROWSE;
        state.allowMultiple = true;

        // Options specific to the DocumentsActivity.
        assert (!intent.hasExtra(Intent.EXTRA_LOCAL_ONLY));
    }

    @Override
    protected void onPostCreate(Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        // This check avoids a flicker from "Recents" to "Home".
        // Only update action bar at this point if there is an active
        // search. Why? Because this avoid an early (undesired) load of
        // the recents root...which is the default root in other activities.
        // In Files app "Home" is the default, but it is loaded async.
        // update will be called once Home root is loaded.
        // Except while searching we need this call to ensure the
        // search bits get laid out correctly.
        if (mSearchManager.isSearching()) {
            mNavigator.update();
        }
    }

    @Override
    public void onResume() {
        super.onResume();

        final RootInfo root = getCurrentRoot();

        // If we're browsing a specific root, and that root went away, then we
        // have no reason to hang around.
        // TODO: Rather than just disappearing, maybe we should inform
        // the user what has happened, let them close us. Less surprising.
        if (mProviders.getRootBlocking(root.userId, root.authority, root.rootId) == null) {
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
    }

    @Override
    public String getDrawerTitle() {
        Intent intent = getIntent();
        return (intent != null && intent.hasExtra(Intent.EXTRA_TITLE))
                ? intent.getStringExtra(Intent.EXTRA_TITLE)
                : getString(getRes(R.string.app_label));
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        super.onPrepareOptionsMenu(menu);
        mInjector.menuManager.updateOptionMenu(menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        final int id = item.getItemId();
        if (id == getRes(R.id.option_menu_create_dir)) {
            assert (canCreateDirectory());
            mInjector.actions.showCreateDirectoryDialog();
        } else if (id == getRes(R.id.option_menu_new_window)) {
            mInjector.actions.openInNewWindow(mState.stack, mState.shortcut);
        } else if (id == getRes(R.id.option_menu_settings)
                || id == getRes(R.id.option_menu_manage_device)) {
            mInjector.actions.openSettings(getCurrentRoot());
        } else if (id == getRes(R.id.option_menu_extract_all)) {
            if (!isZipNgFlagEnabled()) return false;
            final DirectoryFragment dir = getDirectoryFragment();
            if (dir == null) return false;
            mInjector.actions.selectAllFiles();
            return dir.onContextItemSelected(item);
        } else if (id == R.id.option_menu_add_shortcut) {
            assert(canCreateDirectory());
            mInjector.actions.showAddShortcutDialog(getCurrentDirectory());
        } else {
            final boolean ok = super.onOptionsItemSelected(item);
            if (DEBUG && !ok) {
                Log.d(TAG, "Unhandled option item " + id);
            }
            return ok;
        }
        return true;
    }

    @Override
    public void onProvideKeyboardShortcuts(
            List<KeyboardShortcutGroup> data, Menu menu, int deviceId) {
        mInjector.menuManager.updateKeyboardShortcutsMenu(data, this::getString);
    }

    @Override
    public void refreshDirectory(@AnimationType int anim) {
        final FragmentManager fm = getSupportFragmentManager();
        final RootInfo root = getCurrentRoot();
        final DocumentInfo cwd = getCurrentDirectory();

        setInitialStack(mState.stack);

        assert (!mSearchManager.isSearching());

        if (mState.stack.isRecents()) {
            DirectoryFragment.showRecentsOpen(fm, anim);
        } else {
            // Normal boring directory
            DirectoryFragment.showDirectory(fm, root, cwd, anim);
        }
    }

    @Override
    public void onDocumentsPicked(List<DocumentInfo> docs) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void onDocumentPicked(DocumentInfo doc) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void onDirectoryCreated(DocumentInfo doc) {
        assert (doc.isDirectory());
        // We need to pass Model ID instead of Document ID to focusDocument() below, that's because
        // FocusManager use Model ID (from adapter.getStableIds()) to identify which document in the
        // list should be focused.
        final String idToFocus =
                isUseMaterial3FlagEnabled()
                        ? ModelId.build(doc.userId, doc.authority, doc.documentId)
                        : doc.documentId;
        mInjector.focusManager.focusDocument(idToFocus);
    }

    @CallSuper
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (DEBUG) Log.d(TAG, "onKeyDown: " + keyCode + ", " + event);

        if (isUseMaterial3FlagEnabled() && keyCode == KEYCODE_REFRESH && event.hasNoModifiers()) {
            final DirectoryFragment dir = getDirectoryFragment();
            if (dir != null) dir.onRefresh();
            return true;
        }

        if (isUsePeekPreviewFlagEnabled()) {
            if (mPeekController != null && mPeekController.isPeekActive()) {
                if (mPeekController.onKeyDown(
                        keyCode,
                        event,
                        mInjector.getModel(),
                        mInjector.selectionMgr,
                        mInjector.focusManager)) {
                    return true;
                }
            }
        }

        return mActivityInputHandler.onKeyDown(keyCode, event)
                || mSharedInputHandler.onKeyDown(keyCode, event)
                || super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyShortcut(int keyCode, KeyEvent event) {
        if (DEBUG) Log.d(TAG, "onKeyShortcut: " + keyCode + ", " + event);

        // TODO: All key events should be statically bound using alphabeticShortcut.
        // But not working.
        //
        // For example, see b/112946565.
        // Note: the shortcut key definition here need to be consistent with the menu resource XML
        // files.

        if (event.hasModifiers(KeyEvent.META_CTRL_ON)) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_SPACE:
                    // Disable ctrl+space shortcut on Android S and earlier.
                    // The OS does not deliver the key event.
                    if (!isUseMaterial3FlagEnabled() || !VersionUtils.isGreaterThanS()) {
                        break;
                    }
                    mInjector.actions.toggleFocusedItemSelection();
                    return true;
                case KeyEvent.KEYCODE_A:
                    mInjector.actions.selectAllFiles();
                    return true;
                case KeyEvent.KEYCODE_X:
                    mInjector.actions.cutToClipboard();
                    return true;
                case KeyEvent.KEYCODE_C:
                    mInjector.actions.copyToClipboard();
                    return true;
                case KeyEvent.KEYCODE_R:
                    {
                        if (!isUseMaterial3FlagEnabled()) break;
                        final DirectoryFragment dir = getDirectoryFragment();
                        if (dir != null) dir.onRefresh();
                    }
                    return true;
                case KeyEvent.KEYCODE_V:
                    {
                        final DirectoryFragment dir = getDirectoryFragment();
                        if (dir != null) dir.pasteFromClipboard();
                    }
                    return true;
                case KeyEvent.KEYCODE_ENTER:
                    {
                        if (!isUseMaterial3FlagEnabled()) break;
                        final Selection<String> selected = mInjector.actions.getSelectedOrFocused();
                        if (selected.size() != 1) return true;
                        final DirectoryFragment dir = getDirectoryFragment();
                        if (dir == null) return true;
                        dir.renameDocuments(selected);
                    }
                    return true;
            }

        } else if (event.hasModifiers(KeyEvent.META_SHIFT_ON | KeyEvent.META_CTRL_ON)) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_N:
                    if (!isUseMaterial3FlagEnabled()) break;
                    DirectoryDetails details = new DirectoryDetails(this);
                    if (details.canCreateDirectory()) {
                        mInjector.actions.showCreateDirectoryDialog();
                    }
                    return true;
            }
        } else if (event.hasModifiers(KeyEvent.META_SHIFT_ON)) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_F10:
                    if (!isUseMaterial3FlagEnabled()) break;
                    final DirectoryFragment dir = getDirectoryFragment();
                    if (dir == null) break;
                    return dir.showContextMenuForView(null);
            }
        }

        return super.onKeyShortcut(keyCode, event);
    }

    @Override
    public Injector<ActionHandler<FilesActivity>> getInjector() {
        return mInjector;
    }
}
