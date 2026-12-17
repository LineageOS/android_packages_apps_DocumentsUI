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

import static com.android.documentsui.base.Shared.EXTRA_BENCHMARK;
import static com.android.documentsui.base.SharedMinimal.DEBUG;
import static com.android.documentsui.base.State.MODE_GRID;
import static com.android.documentsui.base.State.MODE_LIST;
import static com.android.documentsui.dirlist.SummaryProviderManagerKt.displaySummaryForRoot;
import static com.android.documentsui.flags.Flags.usePeekPreviewRo;
import static com.android.documentsui.util.FlagUtils.isDesktopUxPhase2FlagEnabled;
import static com.android.documentsui.util.FlagUtils.isGetInfoDialogEnabled;
import static com.android.documentsui.util.FlagUtils.isHomeScreenFilesFlagEnabled;
import static com.android.documentsui.util.FlagUtils.isLaunchSearchFromIntentEnabled;
import static com.android.documentsui.util.FlagUtils.isSearchV2Enabled;
import static com.android.documentsui.util.FlagUtils.isUseCustomMenuEnabled;
import static com.android.documentsui.util.FlagUtils.isUseFileSummaryEnabled;
import static com.android.documentsui.util.FlagUtils.isUseMaterial3FlagEnabled;
import static com.android.documentsui.util.FlagUtils.isUsePeekPreviewFlagEnabled;
import static com.android.documentsui.util.Material3Config.getRes;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.MessageQueue.IdleHandler;
import android.preference.PreferenceManager;
import android.provider.DocumentsContract;
import android.text.TextUtils;
import android.util.Log;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Checkable;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.CallSuper;
import androidx.annotation.LayoutRes;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.ActionMenuView;
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.MenuCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LifecycleOwnerKt;
import androidx.lifecycle.ViewModelProvider;

import com.android.documentsui.AbstractActionHandler.CommonAddons;
import com.android.documentsui.Injector.Injected;
import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.base.DocumentStack;
import com.android.documentsui.base.EventHandler;
import com.android.documentsui.base.NetworkMonitor;
import com.android.documentsui.base.RootInfo;
import com.android.documentsui.base.Shared;
import com.android.documentsui.base.ShortcutInfo;
import com.android.documentsui.base.State;
import com.android.documentsui.base.State.ViewMode;
import com.android.documentsui.base.UserId;
import com.android.documentsui.breadcrumbs.BreadcrumbController;
import com.android.documentsui.breadcrumbs.BreadcrumbModel;
import com.android.documentsui.breadcrumbs.BreadcrumbView;
import com.android.documentsui.dirlist.AnimationView;
import com.android.documentsui.dirlist.AppsRowManager;
import com.android.documentsui.dirlist.DirectoryFragment;
import com.android.documentsui.dirlist.SummaryProviderManager;
import com.android.documentsui.peek.PeekController;
import com.android.documentsui.peek.PeekViewManager;
import com.android.documentsui.prefs.LocalPreferences;
import com.android.documentsui.prefs.PreferencesMonitor;
import com.android.documentsui.queries.CommandInterceptor;
import com.android.documentsui.queries.SearchChipData;
import com.android.documentsui.queries.SearchFragment;
import com.android.documentsui.queries.SearchViewManager;
import com.android.documentsui.queries.SearchViewManager.SearchManagerListener;
import com.android.documentsui.roots.ProvidersAccess;
import com.android.documentsui.roots.ProvidersCache;
import com.android.documentsui.sidebar.RootsFragment;
import com.android.documentsui.sorting.SortController;
import com.android.documentsui.sorting.SortModel;
import com.android.modules.utils.build.SdkLevel;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.DynamicColors;

import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import javax.annotation.Nullable;

public abstract class BaseActivity
        extends AppCompatActivity implements CommonAddons, NavigationViewManager.Environment {

    private static final String BENCHMARK_TESTING_PACKAGE = "com.android.documentsui.appperftests";
    private static final String TAG = "BaseActivity";

    protected SearchViewManager mSearchManager;
    protected AppsRowManager mAppsRowManager;
    protected UserIdManager mUserIdManager;
    protected UserManagerState mUserManagerState;
    protected State mState;

    @Injected
    protected Injector<?> mInjector;

    protected ProvidersCache mProviders;
    protected DocumentsAccess mDocs;
    protected DrawerController mDrawer;

    protected NavigationViewManager mNavigator;
    protected SortController mSortController;
    protected ConfigStore mConfigStore;
    protected @Nullable PeekController mPeekController;

    private final List<EventListener> mEventListeners = new ArrayList<>();
    private final String mTag;

    @LayoutRes private int mLayoutId;

    private RootsMonitor<BaseActivity> mRootsMonitor;

    private long mStartTime;
    private boolean mHasQueryContentFromIntent;

    private PreferencesMonitor mPreferencesMonitor;

    private NetworkMonitor mNetworkMonitor;

    private final DocumentStack mInitialStack = new DocumentStack();
    private UserId mLastSelectedUser = null;
    private Locale mCurrentLocale;

    // Supplies the inline sync tick icon visibility duration.
    private Supplier<Integer> mTestTickDurationSupplier = null;

    protected void setInitialStack(DocumentStack stack) {
        if (mInitialStack.isInitialized()) {
            if (DEBUG) {
                Log.d(TAG, "Initial stack already initialised. " + mInitialStack.isInitialized());
            }
            return;
        }
        mInitialStack.reset(stack);
    }

    public DocumentStack getInitialStack() {
        return mInitialStack;
    }

    public UserId getLastSelectedUser() {
        return mLastSelectedUser;
    }

    public BaseActivity(@LayoutRes int layoutId, String tag) {
        mLayoutId = layoutId;
        mTag = tag;
    }

    protected abstract void refreshDirectory(int anim);

    /** Allows sub-classes to include information in a newly created State instance. */
    protected abstract void includeState(State initialState);

    protected abstract void onDirectoryCreated(DocumentInfo doc);

    public abstract Injector<?> getInjector();

    @VisibleForTesting
    public @LayoutRes int getLayoutId() {
        return mLayoutId;
    }

    @VisibleForTesting
    protected void initConfigStore() {
        mConfigStore = DocumentsApplication.getConfigStore();
    }

    @VisibleForTesting
    public void setConfigStore(ConfigStore configStore) {
        mConfigStore = configStore;
    }

    /** Used by tests to set the inline sync tick icon visibility duration. */
    @VisibleForTesting
    public void setTickDurationSupplierForTest(Supplier<Integer> testTickVisibleDurationSupplier) {
        mTestTickDurationSupplier = testTickVisibleDurationSupplier;
    }

    /** Provides the inline sync tick icon visibility duration when set in tests. */
    public Supplier<Integer> getTickDurationSupplierForTest() {
        return mTestTickDurationSupplier;
    }

    /** Used by tests to set the drag spring timeout (in milliseconds). */
    @VisibleForTesting
    public void setDragSpringTimeoutForTest(int testDragSpringTimeout) {
        // Set the drag spring timeout for the drag-hover on the directory.
        final DirectoryFragment dir = getDirectoryFragment();
        if (dir != null) {
            dir.setDragSpringTimeoutForTest(testDragSpringTimeout);
        }

        // Set the drag spring timeout for the drag-hover on the sidebar roots.
        final RootsFragment roots = getRootsFragment();
        if (roots != null) {
            roots.setDragSpringTimeoutForTest(testDragSpringTimeout);
        }
        // Set the drag spring timeout for the drag-hover on the nav rail roots.
        final RootsFragment navRailRoots = getNavRailRootsFragment();
        if (navRailRoots != null) {
            navRailRoots.setDragSpringTimeoutForTest(testDragSpringTimeout);
        }
    }

    /**
     * Initialization for the injector that is common between Files and Pick activity. Important:
     * This is called before the BaseActivity.onCreate(), so it can't rely on things initiated
     * there.
     */
    protected void initInjector() {
        mInjector = getInjector();
        if (isUseFileSummaryEnabled()) {
            mInjector.setSummaryProviderManager(
                    new SummaryProviderManager(
                            this,
                            LifecycleOwnerKt.getLifecycleScope(this),
                            Uri.parse(getString(R.string.local_summary_provider))));
        }
    }

    /**
     * Sets the local summary provider and initializes a new SummaryProviderManager.
     *
     * @param uri The URI of the local summary provider, the one emulated from the resources.
     */
    @VisibleForTesting
    public void setLocalSummaryProvider(Uri uri) {
        if (mInjector.getSummaryProviderManager() != null) {
            mInjector.getSummaryProviderManager().stop();
        }
        mInjector.setSummaryProviderManager(
                new SummaryProviderManager(this, LifecycleOwnerKt.getLifecycleScope(this), uri));
    }

    @CallSuper
    @Override
    public void onCreate(Bundle savedInstanceState) {
        // Handle shortcut intents
        Intent launchIntent = getIntent();
        if (launchIntent != null) {
            String uriString = launchIntent.getStringExtra("DOCUMENT_URI");
            String mimeType = launchIntent.getStringExtra("DOCUMENT_MIME");
            if (uriString != null && mimeType != null) {
                Uri uri = Uri.parse(uriString);
                Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setDataAndType(uri, mimeType);
                intent.setFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK |
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(intent);
                finishAndRemoveTask();
            }
        }

        // Record the time when onCreate is invoked for metric.
        mStartTime = new Date().getTime();

        if (SdkLevel.isAtLeastS()) {
            getWindow().setHideOverlayWindows(true);
        }

        // ToDo Create tool to check resource version before applyStyle for the theme
        // If version code is not match, we should reset overlay package to default,
        // in case Activity continuously encounter resource not found exception.
        getTheme().applyStyle(getRes(R.style.DocumentsDefaultTheme), false);

        if (isUseMaterial3FlagEnabled() && SdkLevel.isAtLeastS()) {
            DynamicColors.applyToActivityIfAvailable(this);
        }

        super.onCreate(savedInstanceState);

        final Intent intent = getIntent();

        if (isUseMaterial3FlagEnabled()) {
            addFolderLoadMetricListener();
        }
        addListenerForLaunchCompletion();

        setContentView(mLayoutId);

        setContainer();

        handleA11yInitialFocusInDrawerLayout();

        initConfigStore();

        mState = getState(savedInstanceState);
        mDrawer = DrawerController.create(this, mInjector.config);
        Metrics.logActivityLaunch(mState, intent);

        if (isUseMaterial3FlagEnabled()) {
            View navRailRoots = findViewById(getRes(R.id.nav_rail_container_roots));
            if (navRailRoots != null) {
                // Bind event listener for the burger menu on nav rail.
                MaterialButton burgerMenu = findViewById(getRes(R.id.nav_rail_burger_menu));
                burgerMenu.setOnClickListener(v -> mDrawer.setOpen(true));
                FocusManager.setButtonFocusStyle(burgerMenu);
            }
        }

        mProviders = DocumentsApplication.getProvidersCache(this);
        mDocs = DocumentsAccess.create(this, mState);

        Toolbar toolbar = (Toolbar) findViewById(getRes(R.id.toolbar));
        setSupportActionBar(toolbar);

        HorizontalBreadcrumb navBreadcrumb = findViewById(getRes(R.id.horizontal_breadcrumb));
        assert (navBreadcrumb != null);
        BreadcrumbView searchBreadcrumb =
                isSearchV2Enabled() ? findViewById(getRes(R.id.breadcrumb_view_v2)) : null;
        View breadcrumbDivider =
                isUseMaterial3FlagEnabled()
                        ? findViewById(getRes(R.id.breadcrumb_top_divider))
                        : null;
        View profileTabsContainer = findViewById(getRes(R.id.tabs_container));
        assert (profileTabsContainer != null);

        BreadcrumbModel model =
                isSearchV2Enabled() ? new ViewModelProvider(this).get(BreadcrumbModel.class) : null;
        BreadcrumbController breadcrumbController =
                new BreadcrumbController(
                        this, model, navBreadcrumb, searchBreadcrumb, breadcrumbDivider);
        if (isSearchV2Enabled()) {
            mInjector.setBreadcrumbController(breadcrumbController);
        }
        mNavigator = getNavigationViewManager(breadcrumbController, profileTabsContainer);

        AppBarLayout appBarLayout = findViewById(getRes(R.id.app_bar));
        if (appBarLayout != null) {
            appBarLayout.addOnOffsetChangedListener(mNavigator);
        }

        SearchManagerListener searchListener =
                new SearchManagerListener() {
                    /**
                     * Called when search results changed. Refreshes the content of the directory.
                     * It doesn't refresh elements on the action bar. e.g. The current directory
                     * name displayed on the action bar won't get updated.
                     */
                    @Override
                    public void onSearchChanged(@Nullable String query) {
                        if (mSearchManager.isSearching()) {
                            Metrics.logSearchMode(query != null, mSearchManager.hasCheckedChip());
                            if (mInjector.pickResult != null) {
                                mInjector.pickResult.increaseActionCount();
                            }
                        }

                        mInjector.actions.loadDocumentsForCurrentStack();

                        expandAppBar();
                        DirectoryFragment dir = getDirectoryFragment();
                        if (dir != null) {
                            dir.scrollToTop();
                        }
                        if (isSearchV2Enabled() && isSearchDocked()) {
                            updateNavigator();
                        }
                    }

                    @Override
                    public void onSearchStarting() {
                        if (isSearchV2Enabled()) {
                            mInjector.getModel().setLoading(true);
                        }
                    }

                    @Override
                    public void onSearchFinished() {
                        // Always try to hide the breadcrumb view v2, which is to be active only
                        // when search or recent results are selected. It is possible for the user
                        // to exit search results without deselecting a file, for example, via
                        // breadcrumb folder click.
                        if (isSearchV2Enabled()) {
                            BreadcrumbController controller = mInjector.getBreadcrumbController();
                            if (controller != null) {
                                controller.setSearchBreadcrumbVisible(false);
                            }
                        }
                        // Invalidating the options menu will affect both tab navigation and the
                        // job progress popup panel as it tries to re-render all the option menu
                        // buttons, so just re-update it instead to set icon visibility.
                        if (isUseMaterial3FlagEnabled()) {
                            mInjector.menuManager.updateOptionMenu();
                            return;
                        }
                        // Restores menu icons state
                        invalidateOptionsMenu();
                    }

                    @Override
                    public void onSearchViewChanged(boolean opened) {
                        mNavigator.update();
                        // We also need to update AppsRowManager because we may want to show/hide
                        // the appsRow in cross-profile search according to the searching
                        // conditions.
                        mAppsRowManager.updateView(BaseActivity.this);
                    }

                    @Override
                    public void onSearchChipStateChanged(View v) {
                        final Checkable chip = (Checkable) v;
                        if (chip.isChecked()) {
                            final SearchChipData item = (SearchChipData) v.getTag();
                            Metrics.logUserAction(MetricConsts.USER_ACTION_SEARCH_CHIP);
                            Metrics.logSearchType(item.getChipType());
                        }
                        // We also need to update AppsRowManager because we may want to show/hide
                        // the appsRow in cross-profile search according to the searching
                        // conditions.
                        mAppsRowManager.updateView(BaseActivity.this);

                        if (isUseMaterial3FlagEnabled()) {
                            // Whenever a search chip is clicked, close the navigation bar.
                            mInjector.selectionBarController.closeSelectionBar();
                        }
                        if (isSearchV2Enabled() && isSearchDocked()) {
                            updateNavigator();
                        }
                    }

                    @Override
                    public void onSearchViewFocusChanged(boolean hasFocus) {
                        final boolean isInitialSearch =
                                !TextUtils.isEmpty(mSearchManager.getCurrentSearch())
                                        && TextUtils.isEmpty(mSearchManager.getSearchViewText());
                        if (hasFocus) {
                            if (!isInitialSearch) {
                                SearchFragment.showFragment(
                                        getSupportFragmentManager(),
                                        mSearchManager.getSearchViewText());
                            }
                        } else {
                            SearchFragment.dismissFragment(getSupportFragmentManager());
                        }
                    }

                    @Override
                    public void onSearchViewClearClicked() {
                        if (SearchFragment.get(getSupportFragmentManager()) == null) {
                            SearchFragment.showFragment(
                                    getSupportFragmentManager(),
                                    mSearchManager.getSearchViewText());
                        }
                    }
                };

        // "Commands" are meta input for controlling system behavior.
        // We piggy back on search input as it is the only text input
        // area in the app. But the functionality is independent
        // of "regular" search query processing.
        final CommandInterceptor cmdInterceptor = new CommandInterceptor(mInjector.features);
        cmdInterceptor.add(new CommandInterceptor.DumpRootsCacheHandler(this));

        // A tiny decorator that adds support for enabling CommandInterceptor
        // based on query input. It's sorta like CommandInterceptor, but its metaaahhh.
        EventHandler<String> queryInterceptor =
                CommandInterceptor.createDebugModeFlipper(
                        mInjector.features,
                        mInjector.debugHelper::toggleDebugMode,
                        cmdInterceptor);

        ViewGroup chipGroup = findViewById(getRes(R.id.search_chip_group));
        View searchOptionsView = null;
        if (isUseMaterial3FlagEnabled()) {
            searchOptionsView = findViewById(getRes(R.id.search_options_row));
        }

        mUserIdManager = DocumentsApplication.getUserIdManager(this);
        mUserManagerState = DocumentsApplication.getUserManagerState(this);
        // If private space feature flag is enabled, we should store the intent that launched docsUi
        // so that we can use this intent to get CrossProfileResolveInfo when ever we want to,
        // for example when ACTION_PROFILE_AVAILABLE intent is received
        if (mUserManagerState != null && SdkLevel.isAtLeastS()) {
            mUserManagerState.setCurrentStateIntent(intent);
        }
        mSearchManager = new SearchViewManager(searchListener, queryInterceptor,
                chipGroup, searchOptionsView, savedInstanceState);
        // initialize the chip sets by accept mime types
        mSearchManager.initChipSets(mState.acceptMimes);
        // update the chip items by the mime types of the root
        mSearchManager.updateChips(getCurrentRoot().derivedMimeTypes);
        // parse the query content from intent when launch the
        // activity at the first time
        if (savedInstanceState == null) {
            mHasQueryContentFromIntent = mSearchManager.parseQueryContentFromIntent(getIntent(),
                    mState.action);
        }

        mNavigator.setSearchBarClickListener(v -> {
            mSearchManager.onSearchBarClicked();
            mNavigator.update();
        });

        mNavigator.setProfileTabsListener(
                userId -> {
                    // There are several possible cases that may trigger this callback.
                    // 1. A user click on tab layout.
                    // 2. A user click on tab layout, when filter is checked. (searching = true)
                    // 3. A user click on a open a dir of a different user in search (stack size >
                    // 1)
                    // 4. After tab layout is initialized.

                    if (!mState.stack.isInitialized()) {
                        return;
                    }

                    // Reload the roots when the selected user is changed.
                    // After reloading, we have visually same roots in the drawer. But they are
                    // different by holding different userId. Next time when user select a root, it
                    // can bring the user to correct root doc.
                    final RootsFragment roots = getRootsFragment();
                    if (roots != null) {
                        roots.onSelectedUserChanged();
                    }
                    final RootsFragment navRailRoots = getNavRailRootsFragment();
                    if (navRailRoots != null) {
                        navRailRoots.onSelectedUserChanged();
                    }

                    if (mState.stack.size() <= 1) {
                        // We do not load cross-profile root if the stack contains two documents.
                        // The stack may contain >1 docs when the user select a folder of the other
                        // user in search. In that case, we don't want to reload the root. The whole
                        // stack and the root will be updated in openFolderInSearchResult.

                        // When a user filters files by search chips on the root doc, we will be in
                        // searching mode and with stack size 1 (0 if rootDoc cannot be loaded).
                        // The activity will clear search on root picked. If we don't clear the
                        // search, user may see the search result screen show up briefly and then
                        // get cleared.
                        mSearchManager.cancelSearch();
                        // When a profile with user property SHOW_IN_QUIET_MODE_HIDDEN is currently
                        // selected, and it becomes unavailable, we reset the roots to recents.
                        // We do not reset it to recents when pick activity is due to
                        // ACTION_CREATE_DOCUMENT
                        mInjector.actions.loadCrossProfileRoot(getCurrentRoot(), userId);
                    }
                });

        mSortController = SortController.create(this, mState.derivedMode, mState.sortModel);
        if (isUseMaterial3FlagEnabled()) {
            View previewIconPlaceholder = findViewById(getRes(R.id.preview_icon_placeholder));
            if (previewIconPlaceholder != null) {
                boolean showPreview =
                        mState.shouldShowPreview(
                                !isDesktopUxPhase2FlagEnabled()
                                        || getResources().getBoolean(R.bool.show_preview_icon));
                previewIconPlaceholder.setVisibility(showPreview ? View.VISIBLE : View.GONE);
            }
        }

        mPreferencesMonitor = new PreferencesMonitor(
                getApplicationContext().getPackageName(),
                PreferenceManager.getDefaultSharedPreferences(this),
                this::onPreferenceChanged);
        mPreferencesMonitor.start();

        mNetworkMonitor = NetworkMonitor.create(getApplicationContext());
        mInjector.networkMonitor = mNetworkMonitor;

        // Directly use the generated method `usePeekPreviewRo` to optimize out Peek when the flag
        // isn't enabled. The optimization is not happening with the FlagUtils's
        // `isUsePeekPreviewFlagEnabled`.
        if (usePeekPreviewRo()) {
            if (isUsePeekPreviewFlagEnabled()) {
                mPeekController = new PeekViewManager(getSupportFragmentManager());
            }
        }

        // Base classes must update result in their onCreate.
        setResult(AppCompatActivity.RESULT_CANCELED);
        updateRecentsSetting();

        mCurrentLocale = getResources().getConfiguration().getLocales().get(0);
    }

    public @Nullable PeekController getPeekController() {
        return mPeekController;
    }

    private NavigationViewManager getNavigationViewManager(
            BreadcrumbController breadcrumbController, View profileTabsContainer) {
        if (mConfigStore.isPrivateSpaceInDocsUIEnabled()) {
            return new NavigationViewManager(
                    this,
                    mDrawer,
                    mState,
                    this,
                    breadcrumbController,
                    profileTabsContainer,
                    DocumentsApplication.getUserManagerState(this),
                    mConfigStore);
        }
        return new NavigationViewManager(
                this,
                mDrawer,
                mState,
                this,
                breadcrumbController,
                profileTabsContainer,
                DocumentsApplication.getUserIdManager(this),
                mConfigStore);
    }

    public void onPreferenceChanged(String pref) {
        // For now, we only work with prefs that we backup. This
        // just limits the scope of what we expect to come flowing
        // through here until we know we want more and fancier options.
        assert (LocalPreferences.shouldBackup(pref));
    }

    @Override
    protected void onPostCreate(Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);

        Runnable finishActionMode =
                (isUseMaterial3FlagEnabled())
                        ? mInjector.selectionBarController::closeSelectionBar
                        : mInjector.actionModeController::finishActionMode;

        mRootsMonitor =
                new RootsMonitor<>(
                        this,
                        mInjector.actions,
                        mProviders,
                        mDocs,
                        mState,
                        mSearchManager,
                        finishActionMode);

        mRootsMonitor.start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        mLastSelectedUser = getSelectedUser();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // The activity is removed from the window manager, do defensive check here to avoid the
        // WindowManager$BadTokenException.
        if (!isUseMaterial3FlagEnabled()) {
            Toolbar toolbar = findViewById(R.id.toolbar);
            if (toolbar != null) {
                // This will cancel the OpenOverflowRunnable runnable (which is responsible to show
                // the overflow popup menu) to prevent the popup menu from showing in an invalid
                // window.
                toolbar.hideOverflowMenu();
            }
        }
    }

    /**
     * @return Whether or not the search view is docked in the toolbar.
     */
    public boolean isSearchDocked() {
        return getResources().getBoolean(getRes(R.bool.show_docked_search));
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        boolean showMenu = super.onCreateOptionsMenu(menu);

        getMenuInflater().inflate(getRes(R.menu.activity), menu);
        if (isUseMaterial3FlagEnabled()) {
            MenuCompat.setGroupDividerEnabled(menu, true);
        }
        mNavigator.update();
        boolean fullBarSearch = getResources().getBoolean(getRes(R.bool.full_bar_search_view));
        boolean showSearchBar = isUseMaterial3FlagEnabled() ? false : getResources().getBoolean(
                R.bool.show_search_bar);
        mSearchManager.install(menu, fullBarSearch, showSearchBar, isSearchDocked());

        // Remove the subMenu when material3 is launched b/379776735.
        final ActionMenuView subMenuView = findViewById(getRes(R.id.sub_menu));
        // If size is 0, it means the menu has not inflated and it should only do once.
        if (subMenuView != null && subMenuView.getMenu().size() == 0) {
            subMenuView.setOnMenuItemClickListener(this::onOptionsItemSelected);
            getMenuInflater().inflate(getRes(R.menu.sub_menu), subMenuView.getMenu());
        }

        // Use custom menu window for the option menu. onPrepareOptionsMenu() is called every time
        // before the 3-dot menu is shown, setupCustomOverflowMenu() could be called multiple times,
        // we are doing this to make sure the custom menu is injected for edge scenarios like
        // window size change.
        if (isUseCustomMenuEnabled() && (mInjector.menuManager.getPopupMenuController() != null)) {
            final Toolbar toolbar = findViewById(getRes(R.id.toolbar));
            // `toolbar.post()` is not sufficient here. For example, when the search is open in the
            // compact layout, there's no 3-dot menu shown, when we change the screen size to the
            // medium layout, we couldn't find it and bind our own click listener, the bind needs to
            // happen after the search is closed, hence onGlobalLayout is needed.
            toolbar.getViewTreeObserver()
                    .addOnGlobalLayoutListener(
                            () -> {
                                mInjector
                                        .menuManager
                                        .getPopupMenuController()
                                        .injectOverflowMenuToToolbar(
                                                toolbar,
                                                this::onOptionsItemSelected,
                                                () -> onPrepareOptionsMenu(menu));
                            });
        }

        return showMenu;
    }

    @Override
    @CallSuper
    public boolean onPrepareOptionsMenu(Menu menu) {
        super.onPrepareOptionsMenu(menu);
        mSearchManager.showMenu(mState.stack);

        // Remove the subMenu when material3 is launched b/379776735.
        if (isUseMaterial3FlagEnabled()) {
            mInjector.menuManager.updateSubMenu(null);
        } else {
            final ActionMenuView subMenuView = findViewById(getRes(R.id.sub_menu));
            mInjector.menuManager.updateSubMenu(subMenuView.getMenu());
        }

        return true;
    }

    @Override
    protected void onDestroy() {
        if (mRootsMonitor != null) {
            mRootsMonitor.stop();
        }
        mPreferencesMonitor.stop();
        if (mInjector.getSummaryProviderManager() != null) {
            mInjector.getSummaryProviderManager().stop();
            mInjector.setSummaryProviderManager(null);
        }
        mSortController.destroy();
        mNetworkMonitor.teardown();
        // To prevent potential popup window leaking.
        if (isUseCustomMenuEnabled() && mInjector.menuManager.getPopupMenuController() != null) {
            mInjector.menuManager.getPopupMenuController().dismissActivePopupMenu();
        }
        DocumentsApplication.invalidateUserManagerState(this);
        super.onDestroy();
    }

    private State getState(@Nullable Bundle savedInstanceState) {
        if (savedInstanceState != null) {
            State state = savedInstanceState.<State>getParcelable(Shared.EXTRA_STATE);
            if (DEBUG) {
                Log.d(mTag, "Recovered existing state object: " + state);
            }
            return state;
        }

        State state = new State();

        final Intent intent = getIntent();

        state.sortModel = SortModel.createModel();
        state.localOnly = intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false);
        state.excludedAuthorities = getExcludedAuthorities();
        state.restrictScopeStorage = Shared.shouldRestrictStorageAccessFramework(this);
        boolean showHiddenFiles =
                LocalPreferences.getShowHiddenFiles(
                        getApplicationContext(),
                        getApplicationContext()
                                .getResources()
                                .getBoolean(R.bool.show_hidden_files_by_default));
        state.setIsShowHiddenFiles(showHiddenFiles);
        state.configStore = mConfigStore;

        includeState(state);

        if (DEBUG) {
            Log.d(mTag, "Created new state object: " + state);
        }

        return state;
    }

    /**
     * We don't handle the bottom padding in the XML layout file because the bottom padding needs to
     * be merged into Gesture navigation area (it's transparent) when Gesture navigation is used in
     * the bottom navigation bar. Check {@link #setContainer} for more details.
     */
    protected int getBottomPadding() {
        if (isUseMaterial3FlagEnabled()) {
            return getResources().getDimensionPixelSize(R.dimen.layout_padding_bottom);
        }
        return 0;
    }

    protected void setContainer() {
        View root = findViewById(getRes(R.id.coordinator_layout));
        if (Shared.isTelevision(this) && root != null) {
            // Do not let the root CoordinatorLayout act as an invisible focus sink on TV,
            // where D-pad navigation relies on real interactive views holding focus.
            root.setFocusable(false);
            if (root instanceof ViewGroup) {
                ((ViewGroup) root).setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            }
        }
        // Picker saver container always shows even when it's not in picker/saver mode (in which
        // case it just shows as an empty container), so it's safe to rely on this container to add
        // bottom padding for the right section of the layout.
        View pickerSaverContainer = findViewById(getRes(R.id.container_save));
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);

        if (isUseMaterial3FlagEnabled()) {
            final int drawerPaddingBottom =
                    getResources().getDimensionPixelSize(getRes(R.dimen.drawer_padding_bottom));
            WindowCompat.enableEdgeToEdge(getWindow());
            ViewCompat.setOnApplyWindowInsetsListener(
                    root,
                    (v, insets) -> {
                        Insets navBarInsets =
                                insets.getInsets(WindowInsetsCompat.Type.navigationBars());
                        Insets tappableInsets =
                                insets.getInsets(WindowInsetsCompat.Type.tappableElement());
                        final boolean isGestureNav =
                                navBarInsets.bottom > 0
                                        && tappableInsets.bottom < navBarInsets.bottom;

                        // System bars includes both status bar (top) and navigation bar (bottom)
                        // and also others, and display cutout is for the front camera cutout, and
                        // the ime is for the soft keyboard, these insets will only have non-zero
                        // values when the app might be overlapped with these areas (i.e. in
                        // fullscreen mode), otherwise (i.e. in window mode) they will all be 0.
                        Insets systemInsets =
                                insets.getInsets(
                                        WindowInsetsCompat.Type.systemBars()
                                                | WindowInsetsCompat.Type.displayCutout()
                                                | WindowInsetsCompat.Type.ime());
                        // Bottom padding for the root container is always 0, because we want
                        // different bottom paddings for the left section (navigation tree area) and
                        // the right section (picker saver container).
                        v.setPadding(systemInsets.left, systemInsets.top, systemInsets.right, 0);
                        // When Gesture navigation is used, we use its height (i.e.
                        // systemInsets.bottom) as the bottom padding for the picker saver
                        // without adding additional "getBottomPadding()" to avoid the total bottom
                        // padding looks too big (because gesture navigation area is transparent).
                        pickerSaverContainer.setPadding(
                                0,
                                0,
                                0,
                                isGestureNav
                                        ? systemInsets.bottom
                                        : (systemInsets.bottom + getBottomPadding()));
                        // When Gesture navigation is used, we use its height (i.e.
                        // systemInsets.bottom) as the bottom padding for the navigation tree
                        // roots (both in drawer and nav rail) without adding additional
                        // "drawerPaddingBottom" to avoid the total bottom padding looks too big
                        // (because gesture navigation area is transparent). Note: the padding must
                        // be added to the "roots_list" (the recycler view) because the bottom
                        // padding must be part of the scrollable area.
                        View drawerRootsList =
                                findViewById(getRes(R.id.container_roots))
                                        .findViewById(getRes(R.id.roots_list));
                        int rootListBottomPadding =
                                isGestureNav
                                        ? systemInsets.bottom
                                        : (systemInsets.bottom + drawerPaddingBottom);
                        drawerRootsList.setPadding(
                                drawerRootsList.getPaddingLeft(),
                                drawerRootsList.getPaddingTop(),
                                drawerRootsList.getPaddingRight(),
                                rootListBottomPadding);
                        View navRailContainer = findViewById(getRes(R.id.nav_rail_container_roots));
                        if (navRailContainer != null) {
                            View navRailRootsList =
                                    navRailContainer.findViewById(getRes(R.id.roots_list));
                            navRailRootsList.setPadding(
                                    navRailRootsList.getPaddingLeft(),
                                    navRailRootsList.getPaddingTop(),
                                    navRailRootsList.getPaddingRight(),
                                    rootListBottomPadding);
                        }
                        return WindowInsetsCompat.CONSUMED;
                    });
        } else {
            root.setOnApplyWindowInsetsListener(
                    (v, insets) -> {
                        root.setPadding(
                                insets.getSystemWindowInsetLeft(),
                                insets.getSystemWindowInsetTop(),
                                insets.getSystemWindowInsetRight(),
                                0);

                        boolean isNavBarVisible =
                                insets.isVisible(WindowInsetsCompat.Type.navigationBars());
                        if (isNavBarVisible) {
                            View saveContainer = findViewById(getRes(R.id.container_save));
                            saveContainer.setPadding(0, 0, 0, insets.getSystemWindowInsetBottom());

                            View rootsContainer = findViewById(getRes(R.id.container_roots));
                            rootsContainer.setPadding(0, 0, 0, insets.getSystemWindowInsetBottom());

                            View navRailContainer = findViewById(R.id.nav_rail_container_roots);
                            if (navRailContainer != null) {
                                navRailContainer.setPadding(
                                        0, 0, 0, insets.getSystemWindowInsetBottom());
                            }
                        }

                        return insets.consumeSystemWindowInsets();
                    });
        }

        getWindow().setNavigationBarDividerColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarContrastEnforced(true);
    }

    /**
     * The default initial a11y focus (e.g. Talkback) is not correct due to the XML structure of
     * CollapsingToolbarLayout in the drawer layout, a special handling is needed to make sure the
     * initial a11y focus goes to the burger menu in the toolbar.
     */
    private void handleA11yInitialFocusInDrawerLayout() {
        if (!isUseMaterial3FlagEnabled()) {
            return;
        }
        // Early return if not in the drawer layout (collapsing_content only exists in drawer
        // layout).
        final View collaspingContentView = findViewById(getRes(R.id.collapsing_content));
        if (collaspingContentView == null) {
            return;
        }
        // <CollapsingToolbarLayout> (in directory_app_bar_m3.xml) requires the collapsing content
        // to be the first child and then the actual toolbar, this makes the content appears on the
        // top of the a11y tree than the toolbar. In a result, Talkback will try to focus
        // the content first, which is not what we want, because visually the toolbar appear on
        // the top of the view. To fix it, we mark the collapsing content view as not important for
        // a11y first so that Talkback will not try to focus it, and restore it later.
        collaspingContentView.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        final View toolbarView = findViewById(getRes(R.id.toolbar));
        // Set a custom AccessibilityDelegate for the toolbar so we can intercept its a11y events.
        // When Talkback tries to focus any of its descents, onRequestSendAccessibilityEvent() is
        // triggered, so we can restore the collasping content's importantForAccessibility property
        // if the view to be focused is the burger menu.
        ViewCompat.setAccessibilityDelegate(
                toolbarView,
                new AccessibilityDelegateCompat() {
                    @Override
                    public boolean onRequestSendAccessibilityEvent(
                            @NonNull ViewGroup host,
                            @NonNull View child,
                            @NonNull AccessibilityEvent event) {
                        final boolean isBurgerMenu = child instanceof ImageButton;
                        final boolean isFocusEvent =
                                event.getEventType()
                                        == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED;
                        if (collaspingContentView.getImportantForAccessibility()
                                        == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                                && isBurgerMenu
                                && isFocusEvent) {
                            collaspingContentView.setImportantForAccessibility(
                                    View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                        }
                        return super.onRequestSendAccessibilityEvent(host, child, event);
                    }
                });
    }

    @Override
    public void setRootsDrawerOpen(boolean open) {
        mNavigator.revealRootsDrawer(open);
    }

    public boolean isRootsDrawerOpen() {
        return mDrawer != null && mDrawer.isPresent() && mDrawer.isOpen();
    }

    @Override
    public void setRootsDrawerLocked(boolean locked) {
        mDrawer.setLocked(locked);
        mNavigator.update();
    }

    @Override
    public void onRootPicked(RootInfo root) {
        final boolean skipRootRefresh =
                root.equals(getCurrentRoot())
                        && getCurrentShortcut() == null
                        && mState.stack.size() <= 1;
        if (isSearchV2Enabled()) {
            // If search V2 is enabled, first change the stack, before cancelling search, as that
            // triggers folder loading, which must know the correct stack content.
            if (!skipRootRefresh) {
                mState.stack.changeRoot(root);
            }
            // Always hide the V2 of the breadcrumb when changing roots, unless we are going into
            // the Recents view.
            DirectoryFragment dir = getDirectoryFragment();
            if (dir != null) {
                BreadcrumbController controller = mInjector.getBreadcrumbController();
                if (controller != null) {
                    dir.setSearchResultBreadcrumbHidden(controller);
                }
            }
        }

        // Clicking on the current root removes search
        mSearchManager.cancelSearch();

        // If we are skipping root refresh, exit immediately.
        if (skipRootRefresh) {
            // Update search UI state when skipping full refresh.
            mSearchManager.update(mState.stack);
            return;
        }

        mState.shortcut = null;

        if (isUseMaterial3FlagEnabled()) {
            mInjector.selectionBarController.closeSelectionBar();
        } else {
            mInjector.actionModeController.finishActionMode();
        }
        mSortController.onViewModeChanged(mState.derivedMode, shouldHideTableHeader());

        if (!isSearchV2Enabled()) {
            // Clear entire backstack and start in new root
            mState.stack.changeRoot(root);
        }

        // Recents is always in memory, so we just load it directly.
        // Otherwise we delegate loading data from disk to a task
        // to ensure a responsive ui.
        if (mProviders.isRecentsRoot(root)) {
            refreshCurrentRootAndDirectory(AnimationView.ANIM_NONE);
        } else {
            mInjector.actions.getDocument(
                    root.authority,
                    root.documentId,
                    root.userId,
                    TimeoutTask.DEFAULT_TIMEOUT,
                    doc -> {
                        if (isGetInfoDialogEnabled() && doc != null) {
                            // The document info for ESP root documents does not have the correct
                            // title so use the root title to overwrite this information.
                            doc.displayName = root.title;
                        }
                        mInjector.actions.openRootDocument(doc);
                    });
        }

        expandAppBar();
        updateHeaderTitle();
    }


    @Override
    public void onShortcutPicked(ShortcutInfo shortcut) {
        // Clicking on the current root removes search
        mSearchManager.cancelSearch();

        // Skip refreshing if root nor directory didn't change
        if (shortcut.equals(getCurrentShortcut()) && mState.stack.size() <= 1) {
            return;
        }

        if (isUseMaterial3FlagEnabled()) {
            mInjector.selectionBarController.closeSelectionBar();
        } else {
            mInjector.actionModeController.finishActionMode();
        }
        mSortController.onViewModeChanged(mState.derivedMode, shouldHideTableHeader());

        updateColumnHeaders(shortcut.getRoot());

        // Build the entire stack so that it starts from the root of the DP rather than just the
        // shortcut.
        buildStackToParentShortcutFolder(
                shortcut,
                (@Nullable DocumentStack stack) -> {
                    if (stack != null) {
                        mInjector.actions.getDocument(
                                shortcut.getRoot().authority,
                                shortcut.getDocumentId(),
                                shortcut.getRoot().userId,
                                TimeoutTask.DEFAULT_TIMEOUT,
                                doc -> {
                                    // Reset the stack and store the shortcut reference.
                                    mState.stack.reset(stack);
                                    mState.shortcut = shortcut;
                                    mInjector.actions.openRootDocument(doc);
                                });
                    }
                });

        expandAppBar();
        updateHeaderTitle();
    }

    protected void updateColumnHeaders(@Nullable RootInfo root) {
        boolean showSummary =
                displaySummaryForRoot(
                        mInjector.getSummaryProviderManager(), root, mState.stack.peek());
        mState.sortModel.setDimensionVisibility(
                SortModel.SORT_DIMENSION_ID_SUMMARY, showSummary ? View.VISIBLE : View.GONE);
    }

    public void buildStackToParentShortcutFolder(ShortcutInfo shortcut,
            LoadDocStackTask.LoadDocStackCallback callback) {
        mInjector.actions.loadDocument(
                shortcut.getParentDirectoryUri(), shortcut.getRoot().userId, callback);
    }

    protected ProfileTabsAddons getProfileTabsAddon() {
        return mNavigator.getProfileTabsAddons();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {

        final int id = item.getItemId();
        if (id == android.R.id.home) {
            onBackPressed();
            return true;
        } else if (id == getRes(R.id.option_menu_create_dir)) {
            getInjector().actions.showCreateDirectoryDialog();
            return true;
        } else if (id == getRes(R.id.option_menu_search)) {
            // SearchViewManager listens for this directly.
            return false;
        } else if (id == getRes(R.id.option_menu_select_all)) {
            getInjector().actions.selectAllFiles();
            return true;
        } else if (id == getRes(R.id.option_menu_debug)) {
            getInjector().actions.showDebugMessage();
            return true;
        } else if (id == getRes(R.id.option_menu_sort)) {
            getInjector().actions.showSortDialog();
            return true;
        } else if (id == getRes(R.id.option_menu_launcher)) {
            getInjector().actions.switchLauncherIcon();
            return true;
        } else if (id == getRes(R.id.option_menu_show_hidden_files)) {
            onClickedShowHiddenFiles();
            return true;
        } else if (id == R.id.option_show_summary) {
            if (mInjector.getSummaryProviderManager() != null) {
                mInjector
                        .getSummaryProviderManager()
                        .onShowSummaryMenuClicked(this.getSupportFragmentManager());
                return true;
            }
        } else if (id == getRes(R.id.sub_menu_grid)) {
            setViewMode(MODE_GRID);
            return true;
        } else if (id == getRes(R.id.sub_menu_list)) {
            setViewMode(MODE_LIST);
            return true;
        } else if (id == getRes(R.id.option_menu_inspect)) {
            mInjector.actions.showPreview(getCurrentDirectory());
            return true;
        }
        final boolean showCopyToMoveTo =
                getResources().getBoolean(R.bool.show_copy_to_move_to_menus);
        if (isDesktopUxPhase2FlagEnabled() && !showCopyToMoveTo) {
            if (id == getRes(R.id.option_menu_paste_from_clipboard)) {
                DirectoryFragment dir = getDirectoryFragment();
                if (dir != null) {
                    dir.pasteFromClipboard();
                }
                return true;
            }
        }
        return super.onOptionsItemSelected(item);
    }

    protected final @Nullable DirectoryFragment getDirectoryFragment() {
        return DirectoryFragment.get(getSupportFragmentManager());
    }

    private @Nullable RootsFragment getRootsFragment() {
        return RootsFragment.get(getSupportFragmentManager());
    }

    private @Nullable RootsFragment getNavRailRootsFragment() {
        if (isUseMaterial3FlagEnabled()) {
            return RootsFragment.getNavRail(getSupportFragmentManager());
        }
        return null;
    }

    /**
     * Returns true if a directory can be created in the current location.
     */
    protected boolean canCreateDirectory() {
        final RootInfo root = getCurrentRoot();
        final DocumentInfo cwd = getCurrentDirectory();
        return cwd != null
                && cwd.isCreateSupported()
                && !mSearchManager.isSearching()
                && !root.isRecents();
    }

    /**
     * Returns true if a directory can be inspected.
     */
    protected boolean canInspectDirectory() {
        return getCurrentDirectory() != null && mInjector.getModel().doc != null;
    }

    // TODO: make navigator listen to state
    @Override
    public final void updateNavigator() {
        mNavigator.update();
    }

    public final NavigationViewManager getNavigator() {
        return mNavigator;
    }

    @Override
    public void restoreRootAndDirectory() {
        // We're trying to restore stuff in document stack from saved instance. If we didn't have a
        // chance to spawn a fragment before we need to do it now. However if we spawned a fragment
        // already, system will automatically restore the fragment for us so we don't need to do
        // that manually this time.
        if (DirectoryFragment.get(getSupportFragmentManager()) == null) {
            refreshCurrentRootAndDirectory(AnimationView.ANIM_NONE);
        }
    }

    /**
     * Refreshes the current window including the root and the directory along with the menu/action
     * bar. The current directory name and selection will get updated.
     */
    @Override
    public final void refreshCurrentRootAndDirectory(int anim) {
        mSearchManager.cancelSearch();

        // only set the query content in the first launch
        if (mHasQueryContentFromIntent) {
            mHasQueryContentFromIntent = false;
            if (isLaunchSearchFromIntentEnabled()) {
                // Normally setCurrentRoot() is called when the loader starts, which resets the
                // search location and last modified option (via setSearchableLocation()). Given we
                // set these 2 options inside the below initializeSearchFromIntent(), we don't want
                // setCurrentRoot() to override them. Once we set the current root here, when the
                // loader starts and try to set root again, it will be skipped because current root
                // is already set, preventing the search options from being overridden unexpectedly.
                mSearchManager.setCurrentRoot(mState.stack);
                mSearchManager.initializeSearchFromIntent();
            } else {
                mSearchManager.setCurrentSearch(mSearchManager.getQueryContentFromIntent());
            }
        }
        refreshCurrentRootAndDirectoryWithoutSearch(anim);
    }

    /**
     * Refreshes the current window including the current root and directory. The current directory
     * name and selection will get updated.
     */
    public final void refreshCurrentRootAndDirectoryWithoutSearch(int anim) {
        final int fallback = isUseMaterial3FlagEnabled() ? MODE_LIST : MODE_GRID;
        mState.derivedMode = LocalPreferences.getViewMode(this, mState.stack.getRoot(), fallback);

        mNavigator.update();

        refreshDirectory(anim);

        final RootsFragment roots = getRootsFragment();
        if (roots != null) {
            roots.onCurrentRootChanged();
        }
        final RootsFragment navRailRoots = getNavRailRootsFragment();
        if (navRailRoots != null) {
            navRailRoots.onCurrentRootChanged();
        }

        String appName = getString(getRes(R.string.files_label));
        String currentTitle = getTitle() != null ? getTitle().toString() : "";
        if (currentTitle.equals(appName)) {
            // First launch, TalkBack announces app name.
            getWindow().getDecorView().announceForAccessibility(appName);
        }

        String newTitle;
        if (isHomeScreenFilesFlagEnabled()) {
            newTitle = mState.getTitleAtPosition(mState.stack.size() - 1);
        } else {
            newTitle = mState.stack.getTitle();
        }
        if (newTitle != null) {
            // Causes talkback to announce the activity's new title
            setTitle(newTitle);
        }

        invalidateOptionsMenu();
        mSortController.onViewModeChanged(mState.derivedMode, shouldHideTableHeader());
        mSearchManager.updateChips(getCurrentRoot().derivedMimeTypes);
        mAppsRowManager.updateView(this);
    }

    private final List<String> getExcludedAuthorities() {
        List<String> authorities = new ArrayList<>();
        if (getIntent().getBooleanExtra(DocumentsContract.EXTRA_EXCLUDE_SELF, false)) {
            // Exclude roots provided by the calling package.
            String packageName = Shared.getCallingPackageName(this);
            try {
                PackageInfo pkgInfo = getPackageManager().getPackageInfo(packageName,
                        PackageManager.GET_PROVIDERS);
                for (ProviderInfo provider : pkgInfo.providers) {
                    authorities.add(provider.authority);
                }
            } catch (PackageManager.NameNotFoundException e) {
                Log.e(mTag, "Calling package name does not resolve: " + packageName);
            }
        }
        return authorities;
    }

    public static BaseActivity get(Fragment fragment) {
        return (BaseActivity) fragment.getActivity();
    }

    public State getDisplayState() {
        return mState;
    }

    public DocumentsAccess getDocumentsAccess() {
        return mDocs;
    }

    /**
     * Updates hidden files visibility based on user action.
     */
    private void onClickedShowHiddenFiles() {
        boolean showHiddenFiles = !mState.shouldShowHiddenFiles();
        Context context = getApplicationContext();

        Metrics.logUserAction(showHiddenFiles
                ? MetricConsts.USER_ACTION_SHOW_HIDDEN_FILES
                : MetricConsts.USER_ACTION_HIDE_HIDDEN_FILES);
        LocalPreferences.setShowHiddenFiles(context, showHiddenFiles);
        mState.setIsShowHiddenFiles(showHiddenFiles);

        // Calls this to trigger either MultiRootDocumentsLoader or DirectoryLoader reloading.
        mInjector.actions.loadDocumentsForCurrentStack();
    }

    /**
     * Set mode based on explicit user action.
     */
    void setViewMode(@ViewMode int mode) {
        if (mode == MODE_GRID) {
            Metrics.logUserAction(MetricConsts.USER_ACTION_GRID);
        } else if (mode == MODE_LIST) {
            Metrics.logUserAction(MetricConsts.USER_ACTION_LIST);
        }

        LocalPreferences.setViewMode(this, getCurrentRoot(), mode);
        mState.derivedMode = mode;

        // Remove the subMenu when material3 is launched b/379776735.
        if (isUseMaterial3FlagEnabled()) {
            mInjector.menuManager.updateSubMenu(null);
        } else {
            final ActionMenuView subMenuView = findViewById(getRes(R.id.sub_menu));
            mInjector.menuManager.updateSubMenu(subMenuView.getMenu());
        }

        DirectoryFragment dir = getDirectoryFragment();
        if (dir != null) {
            dir.onViewModeChanged();
        }

        mSortController.onViewModeChanged(mode, shouldHideTableHeader());
    }

    /**
     * Reload documents by current stack in certain situation.
     */
    public void reloadDocumentsIfNeeded() {
        if (isInRecents() || mSearchManager.isSearching()) {
            // Both using MultiRootDocumentsLoader which have not ContentObserver.
            mInjector.actions.loadDocumentsForCurrentStack();
        }
    }

    public void expandAppBar() {
        final AppBarLayout appBarLayout = findViewById(getRes(R.id.app_bar));
        if (appBarLayout != null) {
            appBarLayout.setExpanded(true);
        }
    }

    /**
     * Updates headerContainer by setting its visibility
     *
     * @param shouldHideHeader whether to hide header container or not
     */
    public void updateHeader(boolean shouldHideHeader) {
        // Remove headContainer when material3 is launched. b/379776735.
        View headerContainer = findViewById(getRes(R.id.header_container));
        if (headerContainer == null) {
            updateHeaderTitle();
            return;
        }
        if (shouldHideHeader) {
            headerContainer.setVisibility(View.GONE);
        } else {
            headerContainer.setVisibility(View.VISIBLE);
            updateHeaderTitle();
        }
    }

    public void updateHeaderTitle() {
        if (!mState.stack.isInitialized()) {
            //stack has not initialized, the header will update after the stack finishes loading
            return;
        }

        final RootInfo root = mState.stack.getRoot();
        final String rootTitle = root.title;
        String result;

        switch (root.derivedType) {
            case RootInfo.TYPE_RECENTS:
                result = getHeaderRecentTitle();
                break;
            case RootInfo.TYPE_IMAGES:
            case RootInfo.TYPE_VIDEO:
            case RootInfo.TYPE_AUDIO:
                result = rootTitle;
                break;
            case RootInfo.TYPE_DOWNLOADS:
                result = getHeaderDownloadsTitle();
                break;
            case RootInfo.TYPE_LOCAL:
            case RootInfo.TYPE_MTP:
            case RootInfo.TYPE_SD:
            case RootInfo.TYPE_USB:
                result = getHeaderStorageTitle(rootTitle);
                break;
            default:
                final String summary = root.summary;
                result = getHeaderDefaultTitle(rootTitle, summary);
                break;
        }

        // Remove the headerTitle when material3 is launched b/379776735.
        TextView headerTitle = findViewById(getRes(R.id.header_title));
        if (headerTitle != null) {
            headerTitle.setText(result);
        }
    }

    private String getHeaderRecentTitle() {
        // If stack size larger than 1, it means user global search than enter a folder, but search
        // is not expanded on that time.
        boolean isGlobalSearch = mSearchManager.isSearching() || mState.stack.size() > 1;
        if (mState.isPhotoPicking()) {
            final int resId =
                    isGlobalSearch
                            ? getRes(R.string.root_info_header_image_global_search)
                            : getRes(R.string.root_info_header_image_recent);
            return getString(resId);
        } else {
            final int resId =
                    isGlobalSearch
                            ? getRes(R.string.root_info_header_global_search)
                            : getRes(R.string.root_info_header_recent);
            return getString(resId);
        }
    }

    private String getHeaderDownloadsTitle() {
        return getString(
                mState.isPhotoPicking()
                        ? getRes(R.string.root_info_header_image_downloads)
                        : getRes(R.string.root_info_header_downloads));
    }

    private String getHeaderStorageTitle(String rootTitle) {
        if (mState.stack.size() > 1) {
            final int resId =
                    mState.isPhotoPicking()
                            ? getRes(R.string.root_info_header_image_folder)
                            : getRes(R.string.root_info_header_folder);
            return getString(resId, getCurrentTitle());
        } else {
            final int resId =
                    mState.isPhotoPicking()
                            ? getRes(R.string.root_info_header_image_storage)
                            : getRes(R.string.root_info_header_storage);
            return getString(resId, rootTitle);
        }
    }

    private String getHeaderDefaultTitle(String rootTitle, String summary) {
        if (TextUtils.isEmpty(summary)) {
            final int resId =
                    mState.isPhotoPicking()
                            ? getRes(R.string.root_info_header_image_app)
                            : getRes(R.string.root_info_header_app);
            return getString(resId, rootTitle);
        } else {
            final int resId =
                    mState.isPhotoPicking()
                            ? getRes(R.string.root_info_header_image_app_with_summary)
                            : getRes(R.string.root_info_header_app_with_summary);
            return getString(resId, rootTitle, summary);
        }
    }

    /**
     * Get title string equal to the string action bar displayed.
     *
     * @return current directory title name
     */
    public String getCurrentTitle() {
        if (!mState.stack.isInitialized()) {
            return null;
        }

        if (mState.stack.size() > 1) {
            return getCurrentDirectory().displayName;
        } else {
            return getCurrentRoot().title;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putParcelable(Shared.EXTRA_STATE, mState);
        mSearchManager.onSaveInstanceState(state);
    }

    @Override
    public boolean isSearchExpanded() {
        return mSearchManager.isExpanded();
    }

    /**
     * Called when the user hits the KeyEvent.KEYCODE_SEARCH key (or Alt-Space, which is an
     * Android-wide equivalent).
     */
    public void onSearchKeyboardShortcut() {
        if (isUseMaterial3FlagEnabled()) {
            // The selection bar, visible whenever at least one file or folder is selected, hides
            // the search bar (whether docked or regular). Since this keyboard shortcut should
            // focus and/or expand the search bar's text-edit widget, we first clear the selection
            // (which will hide the selection bar if it was showing).
            mInjector.selectionMgr.clearSelection();
        }
        mInjector.searchManager.onSearchKeyboardShortcut();
    }

    @Override
    public UserId getSelectedUser() {
        return mNavigator.getSelectedUser();
    }

    public RootInfo getCurrentRoot() {
        RootInfo root = mState.stack.getRoot();
        if (root != null) {
            return root;
        }
        return mProviders.getRecentsRoot(getSelectedUser());
    }

    /**
     * Returns the currently selected shortcut if available.
     */
    public @Nullable ShortcutInfo getCurrentShortcut() {
        return mState.shortcut;
    }

    @Override
    public DocumentInfo getCurrentDirectory() {
        return mState.stack.peek();
    }

    @Override
    public boolean isInRecents() {
        return mState.stack.isRecents();
    }

    /**
     * Allows others to check if the application is currently searching or just listing directories.
     *
     * @return Whether or not search is currently active.
     */
    public boolean isSearching() {
        return mSearchManager.isSearching();
    }

    /**
     * Allows other views to inspect roots.
     *
     * @return ProvidersAccess for those views that need to access roots of the application.
     */
    // TODO(b/444316005): Remove, once MediaStore.toMediaUri works.
    public ProvidersAccess getProvidersAccess() {
        return mProviders;
    }

    /**
     * @return true if the table header (unit bar) should be hidden for the current root.
     */
    public boolean shouldHideTableHeader() {
        return getCurrentRoot().isTrash() && mInjector.getModel().isEmpty();
    }

    @VisibleForTesting
    public void addEventListener(EventListener listener) {
        mEventListeners.add(listener);
    }

    @VisibleForTesting
    public void removeEventListener(EventListener listener) {
        mEventListeners.remove(listener);
    }

    @VisibleForTesting
    public void notifyDirectoryLoaded(Uri uri) {
        updateColumnHeaders(mState.stack.getRoot());
        mSortController.onViewModeChanged(mState.derivedMode, shouldHideTableHeader());
        // One of the listeners removes itself when called, so we need to iterate over a copy.
        for (EventListener listener : new ArrayList<>(mEventListeners)) {
            listener.onDirectoryLoaded(uri);
        }
    }

    @VisibleForTesting
    @Override
    public void notifyDirectoryNavigated(Uri uri) {
        for (EventListener listener : mEventListeners) {
            listener.onDirectoryNavigated(uri);
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            mInjector.debugHelper.debugCheck(event.getDownTime(), event.getKeyCode());
        }

        DocumentsApplication.getDragAndDropManager(this).onKeyEvent(event);

        if (isUsePeekPreviewFlagEnabled()
                && mPeekController != null
                && mPeekController.dispatchKeyEvent(
                        event,
                        mInjector.getModel(),
                        mInjector.selectionMgr,
                        mInjector.focusManager)) {
                    return true;
                }

        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        mInjector.actions.onActivityResult(requestCode, resultCode, data);
    }

    /**
     * Pops the top entry off the directory stack, and returns the user to the previous directory.
     * If the directory stack only contains one item, this method does nothing.
     *
     * @return Whether the stack was popped.
     */
    protected boolean popDir() {
        if (mState.stack.size() > 1) {
            final DirectoryFragment fragment = getDirectoryFragment();
            if (fragment != null) {
                fragment.stopScroll();
            }

            mState.stack.pop();
            refreshCurrentRootAndDirectory(AnimationView.ANIM_LEAVE);
            return true;
        }
        return false;
    }

    protected boolean focusSidebar() {
        RootsFragment rf = getRootsFragment();
        assert (rf != null);
        return rf.requestFocus();
    }

    /**
     * Closes the activity when it's idle.
     */
    private void addListenerForLaunchCompletion() {
        addEventListener(new EventListener() {
            @Override
            public void onDirectoryNavigated(Uri uri) {
            }

            @Override
            public void onDirectoryLoaded(Uri uri) {
                removeEventListener(this);
                getMainLooper().getQueue().addIdleHandler(new IdleHandler() {
                    @Override
                    public boolean queueIdle() {
                        // If startup benchmark is requested by an allowedlist testing package, then
                        // close the activity once idle, and notify the testing activity.
                        if (getIntent().getBooleanExtra(EXTRA_BENCHMARK, false) &&
                                BENCHMARK_TESTING_PACKAGE.equals(getCallingPackage())) {
                            setResult(RESULT_OK);
                            finish();
                        }

                        Metrics.logStartupMs((int) (new Date().getTime() - mStartTime));

                        // Remove the idle handler.
                        return false;
                    }
                });
            }
        });
    }

    private void addFolderLoadMetricListener() {
        addEventListener(
                new EventListener() {
                    Uri mCurrentUri = null;
                    Long mLoadStartTime;

                    @Override
                    public void onDirectoryNavigated(@Nullable Uri uri) {
                        mCurrentUri = uri;
                        mLoadStartTime = new Date().getTime();
                    }

                    @Override
                    public void onDirectoryLoaded(@Nullable Uri uri) {
                        if (uri != null && mCurrentUri == uri) {
                            Metrics.logFolderLoadEvent(
                                    (int) (new Date().getTime() - mLoadStartTime),
                                    mState.stack.getRoot());
                            mCurrentUri = null;
                        }
                    }
                });
    }

    @VisibleForTesting
    protected interface EventListener {
        /**
         * @param uri Uri navigated to. If recents, then null.
         */
        void onDirectoryNavigated(@Nullable Uri uri);

        /**
         * @param uri Uri of the loaded directory. If recents, then null.
         */
        void onDirectoryLoaded(@Nullable Uri uri);
    }

    /**
     * Updates the Recents preview settings based on presence of hidden profiles. Used not to leak
     * Private profile existence when it was locked after the app was moved to the Recents.
     */
    public void updateRecentsSetting() {
        if (!SdkLevel.isAtLeastV()) {
            return;
        }

        if (mUserManagerState == null) {
            Log.e(TAG, "Can't update Recents screenshot setting: User manager state is null.");
            return;
        }

        if (DEBUG) {
            Log.d(
                    TAG,
                    "Set recents screenshot to "
                            + (!mUserManagerState.areHiddenInQuietModeProfilesPresent() ? "enabled"
                            : "disabled"));
        }
        setRecentsScreenshotEnabled(!mUserManagerState.areHiddenInQuietModeProfilesPresent());
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (isHomeScreenFilesFlagEnabled()) {
            // Force the shortcut resources to be reloaded the next time updateAsync() gets called.
            mProviders.resetShortcutResourcesFirstLoadDone();

            // Do not refresh root and directory when called in place of full activity recreation.
            Locale newLocale = newConfig.getLocales().get(0);
            final boolean refresh = !mCurrentLocale.equals(newLocale);
            mCurrentLocale = newLocale;

            // TODO: (b/465888139) - Find a way to cleanly update the stale shortcut with the new
            //  localised titles in this method.
            mProviders.updateAsync(
                    false,
                    () -> {
                        RootsFragment fragment = getRootsFragment();
                        if (fragment == null) {
                            fragment = getNavRailRootsFragment();
                        }
                        if (fragment != null) {
                            fragment.reloadRootsAndShortcuts(
                                    /* refreshRootAndDirectory= */ refresh);
                        }
                    });
        }
    }
}
