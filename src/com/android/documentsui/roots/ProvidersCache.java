/*
 * Copyright (C) 2013 The Android Open Source Project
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

package com.android.documentsui.roots;

import static android.provider.DocumentsContract.QUERY_ARG_MIME_TYPES;

import static androidx.core.util.Preconditions.checkNotNull;

import static com.android.documentsui.base.Providers.TRASH_ROOT_ID;
import static com.android.documentsui.base.SharedMinimal.DEBUG;
import static com.android.documentsui.base.SharedMinimal.VERBOSE;
import static com.android.documentsui.util.FlagUtils.isHomeScreenFilesFlagEnabled;
import static com.android.documentsui.util.FlagUtils.isTrashFlowEnabled;
import static com.android.documentsui.util.Material3Config.getRes;

import android.content.BroadcastReceiver.PendingResult;
import android.content.ContentProviderClient;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.os.FileUtils;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Root;
import android.util.Log;

import androidx.annotation.GuardedBy;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import com.android.documentsui.DocumentsApplication;
import com.android.documentsui.R;
import com.android.documentsui.UserPackage;
import com.android.documentsui.archives.ArchivesProvider;
import com.android.documentsui.base.LookupApplicationName;
import com.android.documentsui.base.Providers;
import com.android.documentsui.base.RootInfo;
import com.android.documentsui.base.ShortcutInfo;
import com.android.documentsui.base.State;
import com.android.documentsui.base.UserId;
import com.android.modules.utils.build.SdkLevel;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.Multimap;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * Cache of known storage backends and their roots.
 */
public class ProvidersCache implements ProvidersAccess, LookupApplicationName {
    private static final String TAG = "ProvidersCache";

    // Not all providers are equally well written. If a provider returns
    // empty results we don't cache them...unless they're in this magical list
    // of beloved providers.
    private static final List<String> PERMIT_EMPTY_CACHE = List.of(
            // MTP provider commonly returns no roots (if no devices are attached).
            Providers.AUTHORITY_MTP,
            // ArchivesProvider doesn't support any roots.
            ArchivesProvider.AUTHORITY);
    private static final int FIRST_LOAD_TIMEOUT_MS = 5000;
    // Only send one Trash update per this time window per authority.
    private static final long TRASH_UPDATE_THROTTLE_MS = 1000;
    private static final int NUM_THREADS = 10;
    private static final ExecutorService ASYNC_TASKS_THREAD_POOL =
            Executors.newFixedThreadPool(NUM_THREADS);

    private final Context mContext;

    @GuardedBy("mRootsChangedObservers")
    private final Map<UserId, RootsChangedObserver> mRootsChangedObservers = new HashMap<>();

    @GuardedBy("mRecentsRoots")
    private final Map<UserId, RootInfo> mRecentsRoots = new HashMap<>();

    @GuardedBy("mTrashRoots")
    private final Map<UserId, RootInfo> mTrashRoots = new HashMap<>();

    private final Object mLock = new Object();
    private final CountDownLatch mFirstLoad = new CountDownLatch(1);

    @GuardedBy("mLock")
    private boolean mFirstLoadDone;
    @GuardedBy("mLock")
    private PendingResult mBootCompletedResult;

    @GuardedBy("mLock")
    private Multimap<UserAuthority, RootInfo> mRoots = ArrayListMultimap.create();
    @GuardedBy("mLock")
    private Multimap<UserId, ShortcutInfo> mShortcuts = ArrayListMultimap.create();
    @GuardedBy("mLock")
    private HashSet<UserAuthority> mStoppedAuthorities = new HashSet<>();

    @GuardedBy("mLock")
    private List<ShortcutResourceValues> mShortcutResources = new ArrayList<>();

    @GuardedBy("mLock")
    private boolean mShortcutResourcesFirstLoadDone = false;
    private final Semaphore mMultiProviderUpdateTaskSemaphore = new Semaphore(1);

    @GuardedBy("mObservedAuthoritiesDetails")
    private final Map<UserAuthority, PackageDetails> mObservedAuthoritiesDetails = new HashMap<>();

    public ProvidersCache(Context context) {
        mContext = context;
    }

    /**
     * Used for testing - sets the mRoots to unit test other methods.
     * @param roots - the document provider roots.
     */
    @VisibleForTesting
    public void setRoots(List<RootInfo> roots) {
        synchronized (mLock) {
            mRoots.clear();
            for (RootInfo root : roots) {
                UserAuthority userAuthority = new UserAuthority(root.userId, root.authority);
                mRoots.put(userAuthority, root);
            }
        }
    }

    /**
     * Used for testing - sets the mRoots and mShortcutResources to unit test other methods.
     *
     * @param shortcutResources - the shortcut resources.
     */
    @VisibleForTesting
    public void setShortcutResources(List<ShortcutResourceValues> shortcutResources) {
        synchronized (mLock) {
            mShortcutResources = shortcutResources;
        }
    }

    /**
     * Generates recent root for the provided user id
     */
    private RootInfo generateRecentsRoot(UserId rootUserId) {
        return new RootInfo() {
            {
                // Special root for recents
                userId = rootUserId;
                derivedIcon = getRes(R.drawable.ic_root_recent);
                derivedType = RootInfo.TYPE_RECENTS;
                flags =
                        Root.FLAG_LOCAL_ONLY
                                | Root.FLAG_SUPPORTS_IS_CHILD
                                | Root.FLAG_SUPPORTS_SEARCH;
                queryArgs = QUERY_ARG_MIME_TYPES;
                title = mContext.getString(getRes(R.string.root_recent));
                availableBytes = -1;
            }
        };
    }

    /**
     * Generates {@link RootInfo} for the trash root for a given user.
     *
     * @param rootUserId The {@link UserId} for which to generate the trash root info.
     * @return A {@link RootInfo} object representing the trash root.
     */
    private @Nullable RootInfo generateTrashRoot(UserId rootUserId) {
        if (!isTrashFlowEnabled()) {
            return null;
        }
        return new RootInfo() {
            {
                // Special root for trash
                userId = rootUserId;
                derivedIcon = getRes(R.drawable.ic_root_trash);
                derivedType = RootInfo.TYPE_TRASH;
                rootId = TRASH_ROOT_ID;
                flags = Root.FLAG_SUPPORTS_IS_CHILD;
                title = mContext.getString(getRes(R.string.root_trash));
                availableBytes = -1;
            }
        };
    }

    private RootInfo createOrGetRecentsRoot(UserId userId) {
        return createOrGetByUserId(mRecentsRoots, userId, user -> generateRecentsRoot(user));
    }

    private @Nullable RootInfo createOrGetTrashRoot(UserId userId) {
        synchronized (mTrashRoots) {
            return createOrGetByUserId(mTrashRoots, userId, this::generateTrashRoot);
        }
    }

    private RootsChangedObserver createOrGetRootsChangedObserver(UserId userId) {
        return createOrGetByUserId(mRootsChangedObservers, userId,
                user -> new RootsChangedObserver(user));
    }

    @VisibleForTesting
    ContentObserver createOrGetRootsChangedObserver(UserId userId, Handler handler) {
        return createOrGetByUserId(
                mRootsChangedObservers, userId, user -> new RootsChangedObserver(user, handler));
    }

    private static <T> T createOrGetByUserId(Map<UserId, T> map, UserId userId,
            Function<UserId, T> supplier) {
        synchronized (map) {
            if (!map.containsKey(userId)) {
                map.put(userId, supplier.apply(userId));
            }
        }
        return map.get(userId);
    }

    private class RootsChangedObserver extends ContentObserver {

        private final UserId mUserId;
        private final Handler mHandler;
        // Rate-limit trash updates per authority.
        private final HashSet<String> mPendingTrashUpdates = new HashSet<>();

        RootsChangedObserver(UserId userId) {
            this(userId, new Handler(Looper.getMainLooper()));
        }

        RootsChangedObserver(UserId userId, Handler handler) {
            super(handler);
            mUserId = userId;
            mHandler = handler;
        }

        @Override
        public void onChange(boolean selfChange, Uri uri) {
            if (uri == null) {
                Log.w(TAG, "Received onChange event for null uri. Skipping.");
                return;
            }
            if (DEBUG) {
                Log.i(TAG, "Updating roots due to change on user " + mUserId + "at " + uri);
            }
            if (!isTrashFlowEnabled()) {
                updateAuthorityAsync(mUserId, uri.getAuthority());
                return;
            }
            final String authority = uri.getAuthority();
            if (authority == null) {
                return;
            }
            if (!isThrottledUri(uri)) {
                updateAuthorityAsync(mUserId, authority);
                return;
            }
            if (mPendingTrashUpdates.add(authority)) {
                mHandler.postDelayed(
                        () -> {
                            mPendingTrashUpdates.remove(authority);
                            updateAuthorityAsync(mUserId, authority);
                        },
                        TRASH_UPDATE_THROTTLE_MS);
            }
        }

        private static boolean isThrottledUri(Uri uri) {
            // A lightweight check: we already know it's a DocumentsProvider
            // URI, so not necessary to call DocumentsContract.isX functions
            // all of which do a blocking call to package manager.
            final List<String> paths = uri.getPathSegments();
            boolean isTrash =
                    paths.size() == 3
                            && "root".equals(paths.get(0))
                            && "trash".equals(paths.get(2));
            boolean isMediaDocumentsProviderRoot =
                    uri.getAuthority().equals(Providers.AUTHORITY_MEDIA)
                            && paths.size() == 1
                            && "root".equals(paths.get(0));
            return isTrash || isMediaDocumentsProviderRoot;
        }
    }

    @Override
    public String getApplicationName(UserId userId, String authority) {
        return mObservedAuthoritiesDetails.get(
                new UserAuthority(userId, authority)).applicationName;
    }

    @Override
    public String getPackageName(UserId userId, String authority) {
        return mObservedAuthoritiesDetails.get(new UserAuthority(userId, authority)).packageName;
    }

    public void updateAsync(boolean forceRefreshAll, @Nullable Runnable callback) {
        createOrUpdateRecentsRoot();
        if (isHomeScreenFilesFlagEnabled()) {
            try {
                synchronized (mLock) {
                    // Resources don't change, so only compute this the first time.
                    if (!mShortcutResourcesFirstLoadDone) {
                        mShortcutResources = getShortcutResources(getContextAfterLocaleChange());
                        mShortcutResourcesFirstLoadDone = true;
                    }
                }
            } catch (Exception e) {
                // There should be no errors from trying to read the resources,
                // but catch just in case.
                Log.w(TAG, "Unable to properly get the resource values. " + e);
            }
        }

        new MultiProviderUpdateTask(forceRefreshAll, null, callback).executeOnExecutor(
                AsyncTask.THREAD_POOL_EXECUTOR);
    }

    public void updatePackageAsync(UserId userId, String packageName) {
        new MultiProviderUpdateTask(
                /* forceRefreshAll= */ false,
                new UserPackage(userId, packageName),
                /* callback= */ null)
                .executeOnExecutor(AsyncTask.THREAD_POOL_EXECUTOR);
    }

    public void updateAuthorityAsync(UserId userId, String authority) {
        final ProviderInfo info = userId.getPackageManager(mContext).resolveContentProvider(
                authority, 0);
        if (info != null) {
            updatePackageAsync(userId, info.packageName);
        }
    }

    /**
     * Creates or updates the recents root for every user. This method will also be called when the
     * locale or language of the device is changed.
     */
    public void createOrUpdateRecentsRoot() {
        final String title = mContext.getString(getRes(R.string.root_recent));
        List<UserId> userIds = new ArrayList<>(getUserIds());
        for (UserId userId : userIds) {
            RootInfo recentRoot = createOrGetRecentsRoot(userId);
            recentRoot.title = title;
            // Nothing else about the root should ever change.
            assert (recentRoot.authority == null);
            assert (recentRoot.rootId == null);
            assert (recentRoot.derivedIcon == getRes(R.drawable.ic_root_recent));
            assert (recentRoot.derivedType == RootInfo.TYPE_RECENTS);
            assert (recentRoot.flags == (Root.FLAG_LOCAL_ONLY | Root.FLAG_SUPPORTS_IS_CHILD));
            assert (recentRoot.availableBytes == -1);
        }
    }

    /**
     * If the locale has changed, then we want to ensure that the next set of shortcut resources
     * fetch the new localised strings.
     */
    private Context getContextAfterLocaleChange() {
        final Configuration conf = mContext.getResources().getConfiguration();
        conf.setLocale(Locale.getDefault());
        mContext.getResources().updateConfiguration(conf, null);
        return mContext.createConfigurationContext(conf);
    }

    /** Retrieves all the available shortcut resource values. */
    @VisibleForTesting
    public List<ShortcutResourceValues> getShortcutResources(Context context) {
        List<ShortcutResourceValues> shortcutResources = new ArrayList<>();
        // Get values from the RRO.
        List<String> authorities = List.of(
                context.getResources().getStringArray(R.array.shortcut_authorities));
        List<String> rootIds = List.of(
                context.getResources().getStringArray(R.array.shortcut_root_ids));
        List<String> parentDocIds = List.of(
                context.getResources().getStringArray(R.array.shortcut_parent_doc_ids));
        List<String> folderTitles = List.of(
                context.getResources().getStringArray(R.array.shortcut_titles));
        List<String> localizedTitles =
                List.of(context.getResources().getStringArray(R.array.shortcut_folder_names));
        TypedArray shortcutIcons =
                context.getResources().obtainTypedArray(R.array.shortcut_icons);

        int shortcutArraySize = authorities.size();
        if (shortcutArraySize != rootIds.size()
                || shortcutArraySize != parentDocIds.size()
                || shortcutArraySize != folderTitles.size()
                || shortcutArraySize != localizedTitles.size()
                || shortcutArraySize != shortcutIcons.length()) {
            // Early return an empty list if there is a mismatch in size.
            return shortcutResources;
        }

        for (int i = 0; i < shortcutArraySize; i++) {
            ShortcutResourceValues shortcutResource =
                    new ShortcutResourceValues(
                            authorities.get(i),
                            rootIds.get(i),
                            parentDocIds.get(i),
                            folderTitles.get(i),
                            localizedTitles.get(i),
                            shortcutIcons.getResourceId(
                                    i, ShortcutResourceValues.INVALID_ICON_REF));
            shortcutResources.add(shortcutResource);
        }
        return shortcutResources;
    }

    /**
     * Resets the mShortcutResourcesFirstLoadDone value to false to force a reload of the shortcut
     * resources the next time we call updateAsync().
     */
    public void resetShortcutResourcesFirstLoadDone() {
        synchronized (mLock) {
            mShortcutResourcesFirstLoadDone = false;
        }
    }

    void setBootCompletedResult(PendingResult result) {
        synchronized (mLock) {
            // Quickly check if we've already finished loading, otherwise hang
            // out until first pass is finished.
            if (mFirstLoadDone) {
                result.finish();
            } else {
                mBootCompletedResult = result;
            }
        }
    }

    /**
     * Block until the first {@link MultiProviderUpdateTask} pass has finished.
     *
     * @return {@code true} if cached roots is ready to roll, otherwise
     * {@code false} if we timed out while waiting.
     */
    private boolean waitForFirstLoad() {
        boolean success = false;
        try {
            success = mFirstLoad.await(FIRST_LOAD_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
        }
        if (!success) {
            Log.w(TAG, "Timeout waiting for first update");
        }
        return success;
    }

    /**
     * Load roots from authorities that are in stopped state. Normal
     * {@link MultiProviderUpdateTask} passes ignore stopped applications.
     */
    private void loadStoppedAuthorities() {
        synchronized (mLock) {
            for (UserAuthority userAuthority : mStoppedAuthorities) {
                mRoots.replaceValues(userAuthority, loadRootsForAuthority(userAuthority, true));
            }
            mStoppedAuthorities.clear();
        }
    }

    /**
     * Load roots from a stopped authority. Normal {@link MultiProviderUpdateTask} passes
     * ignore stopped applications.
     */
    private void loadStoppedAuthority(UserAuthority userAuthority) {
        synchronized (mLock) {
            if (!mStoppedAuthorities.contains(userAuthority)) {
                return;
            }
            if (DEBUG) {
                Log.d(TAG, "Loading stopped authority " + userAuthority);
            }
            mRoots.replaceValues(userAuthority, loadRootsForAuthority(userAuthority, true));
            mStoppedAuthorities.remove(userAuthority);
        }
    }

    /**
     * Bring up requested provider and query for all active roots. Will consult cached
     * roots if not forceRefresh. Will query when cached roots is empty (which should never happen).
     */
    private Collection<RootInfo> loadRootsForAuthority(UserAuthority userAuthority,
            boolean forceRefresh) {
        UserId userId = userAuthority.userId;
        String authority = userAuthority.authority;
        if (VERBOSE) Log.v(TAG, "Loading roots on user " + userId + " for " + authority);

        ContentResolver resolver = userId.getContentResolver(mContext);
        final ArrayList<RootInfo> roots = new ArrayList<>();
        final PackageManager pm = userId.getPackageManager(mContext);
        ProviderInfo provider = pm.resolveContentProvider(
                authority, PackageManager.GET_META_DATA);
        if (provider == null) {
            Log.w(TAG, "Failed to get provider info for " + authority);
            return roots;
        }
        if (!provider.exported) {
            Log.w(TAG, "Provider is not exported. Failed to load roots for " + authority);
            return roots;
        }
        if (!provider.grantUriPermissions) {
            Log.w(TAG, "Provider doesn't grantUriPermissions. Failed to load roots for "
                    + authority);
            return roots;
        }
        if (!android.Manifest.permission.MANAGE_DOCUMENTS.equals(provider.readPermission)
                || !android.Manifest.permission.MANAGE_DOCUMENTS.equals(provider.writePermission)) {
            Log.w(TAG, "Provider is not protected by MANAGE_DOCUMENTS. Failed to load roots for "
                    + authority);
            return roots;
        }

        synchronized (mObservedAuthoritiesDetails) {
            if (!mObservedAuthoritiesDetails.containsKey(userAuthority)) {
                CharSequence appName = pm.getApplicationLabel(provider.applicationInfo);
                String packageName = provider.applicationInfo.packageName;

                mObservedAuthoritiesDetails.put(
                        userAuthority, new PackageDetails(appName.toString(), packageName));

                // Watch for any future updates
                final Uri rootsUri = DocumentsContract.buildRootsUri(authority);
                resolver.registerContentObserver(rootsUri, true,
                        createOrGetRootsChangedObserver(userId));
            }
        }

        final Uri rootsUri = DocumentsContract.buildRootsUri(authority);
        if (!forceRefresh) {
            // Look for roots data that we might have cached for ourselves in the
            // long-lived system process.
            final Bundle systemCache = resolver.getCache(rootsUri);
            if (systemCache != null) {
                ArrayList<RootInfo> cachedRoots = systemCache.getParcelableArrayList(TAG);
                assert (cachedRoots != null);
                if (!cachedRoots.isEmpty() || PERMIT_EMPTY_CACHE.contains(authority)) {
                    if (VERBOSE) Log.v(TAG, "System cache hit for " + authority);
                    return cachedRoots;
                } else {
                    Log.w(TAG, "Ignoring empty system cache hit for " + authority);
                }
            }
        }

        ContentProviderClient client = null;
        Cursor cursor = null;
        try {
            client = DocumentsApplication.acquireUnstableProviderOrThrow(resolver, authority);
            cursor = client.query(rootsUri, null, null, null, null);
            while (cursor.moveToNext()) {
                final RootInfo root = RootInfo.fromRootsCursor(userId, authority, cursor);
                roots.add(root);
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to load some roots from " + authority, e);
            // We didn't load every root from the provider. Don't put it to
            // system cache so that we'll try loading them again next time even
            // if forceRefresh is false.
            return roots;
        } finally {
            FileUtils.closeQuietly(cursor);
            FileUtils.closeQuietly(client);
        }

        // Cache these freshly parsed roots over in the long-lived system
        // process, in case our process goes away. The system takes care of
        // invalidating the cache if the package or Uri changes.
        final Bundle systemCache = new Bundle();
        if (roots.isEmpty() && !PERMIT_EMPTY_CACHE.contains(authority)) {
            Log.i(TAG, "Provider returned no roots. Possibly naughty: " + authority);
        } else {
            systemCache.putParcelableArrayList(TAG, roots);
            resolver.putCache(rootsUri, systemCache);
        }

        return roots;
    }

    @Override
    public RootInfo getRootOneshot(UserId userId, String authority, String rootId) {
        return getRootOneshot(userId, authority, rootId, false);
    }

    public RootInfo getRootOneshot(UserId userId, String authority, String rootId,
            boolean forceRefresh) {
        synchronized (mLock) {
            UserAuthority userAuthority = new UserAuthority(userId, authority);
            RootInfo root = forceRefresh ? null : getRootLocked(userAuthority, rootId);
            if (root == null) {
                mRoots.replaceValues(userAuthority,
                        loadRootsForAuthority(userAuthority, forceRefresh));
                root = getRootLocked(userAuthority, rootId);
            }
            return root;
        }
    }

    public RootInfo getRootBlocking(UserId userId, String authority, String rootId) {
        waitForFirstLoad();
        loadStoppedAuthorities();
        synchronized (mLock) {
            return getRootLocked(new UserAuthority(userId, authority), rootId);
        }
    }

    private RootInfo getRootLocked(UserAuthority userAuthority, String rootId) {
        for (RootInfo root : mRoots.get(userAuthority)) {
            if (Objects.equals(root.rootId, rootId)) {
                return root;
            }
        }
        return null;
    }

    @Override
    public RootInfo getRecentsRoot(UserId userId) {
        return createOrGetRecentsRoot(userId);
    }

    @Override
    public @Nullable RootInfo getTrashRoot(@NonNull UserId userId) {
        return createOrGetTrashRoot(userId);
    }

    public boolean isRecentsRoot(RootInfo root) {
        return mRecentsRoots.containsValue(root);
    }

    @Override
    public Collection<RootInfo> getRootsBlocking() {
        waitForFirstLoad();
        loadStoppedAuthorities();
        synchronized (mLock) {
            return new HashSet<>(mRoots.values());
        }
    }

    @Override
    public Collection<RootInfo> getMatchingRootsBlocking(State state) {
        waitForFirstLoad();
        loadStoppedAuthorities();
        synchronized (mLock) {
            return ProvidersAccess.getMatchingRoots(mRoots.values(), state);
        }
    }

    @Override
    public Collection<RootInfo> getRootsForAuthorityBlocking(UserId userId, String authority) {
        waitForFirstLoad();
        UserAuthority userAuthority = new UserAuthority(userId, authority);
        loadStoppedAuthority(userAuthority);
        synchronized (mLock) {
            final Collection<RootInfo> roots = mRoots.get(userAuthority);
            return roots != null ? roots : Collections.<RootInfo>emptyList();
        }
    }

    @Override
    public RootInfo getDefaultRootBlocking(State state) {
        RootInfo root = ProvidersAccess.getDefaultRoot(getRootsBlocking(), state);
        return root != null ? root : createOrGetRecentsRoot(UserId.CURRENT_USER);
    }

    /**
     * Loads all the shortcuts that were provided by the RRO.
     * @return a list of all the shortcuts
     */
    public Collection<ShortcutInfo> loadShortcutsForUser(UserId userId) {
        synchronized (mLock) {
            Collection<ShortcutInfo> shortcuts = new ArrayList<>();
            for (ShortcutResourceValues shortcutRes : mShortcutResources) {
                final ShortcutInfo shortcut = generateShortcut(userId, shortcutRes);
                if (shortcut != null) {
                    shortcuts.add(shortcut);
                }
            }
            mShortcuts.replaceValues(userId, shortcuts);
            return shortcuts;
        }
    }

    @Override
    public Collection<ShortcutInfo> getShortcutsForUser(UserId userId) {
        synchronized (mLock) {
            return mShortcuts.get(userId);
        }
    }

    @Override
    public @Nullable ProviderInfo getProviderInfo(UserId userId, String authority) {
        return userId.getPackageManager(mContext)
                .resolveContentProvider(authority, PackageManager.GET_META_DATA);
    }

    @GuardedBy("mLock")
    private @Nullable ShortcutInfo generateShortcut(
            UserId userId, ShortcutResourceValues shortcutRes) {
        UserAuthority userAuthority = new UserAuthority(userId, shortcutRes.getAuthority());
        // Get the documents provider root of the parent to verify the shortcut can be created.
        RootInfo parentRoot = mRoots.get(userAuthority)
                .stream()
                .filter(root -> Objects.equals(root.rootId, shortcutRes.getRootId()))
                .findFirst()
                .orElse(null);
        if (parentRoot == null) {
            Log.w(
                    TAG,
                    "Cannot create shortcut root folder "
                            + shortcutRes.getFolderTitle()
                            + ". The parent DocumentsProvider root not found.");
            return null;
        }

        // Creates the shortcut info instance. Leave out the URI and the document ID for now.
        // These will be set later.
        return new ShortcutInfo(
                parentRoot,
                shortcutRes.getParentDocumentId(),
                shortcutRes.getFolderTitle(),
                shortcutRes.getLocalizedDisplayTitle(),
                shortcutRes.getIconReference() != ShortcutResourceValues.INVALID_ICON_REF
                        ? shortcutRes.getIconReference()
                        : parentRoot.derivedIcon);
    }

    public void logCache() {
        StringBuilder output = new StringBuilder();

        for (UserAuthority userAuthority : mObservedAuthoritiesDetails.keySet()) {
            List<String> roots = new ArrayList<>();
            Uri rootsUri = DocumentsContract.buildRootsUri(userAuthority.authority);
            Bundle systemCache = userAuthority.userId.getContentResolver(mContext).getCache(
                    rootsUri);
            if (systemCache != null) {
                ArrayList<RootInfo> cachedRoots = systemCache.getParcelableArrayList(TAG);
                for (RootInfo root : cachedRoots) {
                    roots.add(root.toDebugString());
                }
            }

            output.append((output.length() == 0) ? "System cache: " : ", ");
            output.append(userAuthority).append("=").append(roots);
        }

        Log.i(TAG, output.toString());
    }

    private class MultiProviderUpdateTask extends AsyncTask<Void, Void, Void> {
        private final boolean mForceRefreshAll;
        @Nullable
        private final UserPackage mForceRefreshUserPackage;
        @Nullable
        private final Runnable mCallback;

        @GuardedBy("mLock")
        private Multimap<UserAuthority, RootInfo> mLocalRoots = ArrayListMultimap.create();
        @GuardedBy("mLock")
        private HashSet<UserAuthority> mLocalStoppedAuthorities = new HashSet<>();

        /**
         * Create task to update roots cache.
         *
         * @param forceRefreshAll         when true, all previously cached values for
         *                                all packages should be ignored.
         * @param forceRefreshUserPackage when non-null, all previously cached
         *                                values for this specific user package should be ignored.
         * @param callback                when non-null, it will be invoked after the task is
         *                                executed.
         */
        MultiProviderUpdateTask(
                boolean forceRefreshAll,
                @Nullable UserPackage forceRefreshUserPackage,
                @Nullable Runnable callback) {
            mForceRefreshAll = forceRefreshAll;
            mForceRefreshUserPackage = forceRefreshUserPackage;
            mCallback = callback;
        }

        @Override
        protected Void doInBackground(Void... params) {
            if (!mMultiProviderUpdateTaskSemaphore.tryAcquire()) {
                // Abort, since previous update task is still running.
                return null;
            }

            int previousPriority = Thread.currentThread().getPriority();
            Thread.currentThread().setPriority(Thread.MAX_PRIORITY);

            final long start = SystemClock.elapsedRealtime();

            List<UserId> userIds = new ArrayList<>(getUserIds());
            for (UserId userId : userIds) {
                final RootInfo recents = createOrGetRecentsRoot(userId);
                synchronized (mLock) {
                    mLocalRoots.put(new UserAuthority(recents.userId, recents.authority), recents);
                }
                if (isTrashFlowEnabled()) {
                    final RootInfo trashRoot = createOrGetTrashRoot(userId);
                    synchronized (mLock) {
                        mLocalRoots.put(new UserAuthority(trashRoot.userId, trashRoot.authority),
                                trashRoot);
                    }
                }
            }

            List<SingleProviderUpdateTaskInfo> taskInfos = new ArrayList<>();
            for (UserId userId : userIds) {
                final PackageManager pm = userId.getPackageManager(mContext);
                // Pick up provider with action string
                final Intent intent = new Intent(DocumentsContract.PROVIDER_INTERFACE);
                final List<ResolveInfo> providers = pm.queryIntentContentProviders(intent, 0);
                for (ResolveInfo info : providers) {
                    ProviderInfo providerInfo = info.providerInfo;
                    if (providerInfo.authority != null) {
                        taskInfos.add(new SingleProviderUpdateTaskInfo(providerInfo, userId));
                    }
                }
            }

            if (!taskInfos.isEmpty()) {
                CountDownLatch updateTaskInternalCountDown = new CountDownLatch(taskInfos.size());
                ExecutorService executor = ASYNC_TASKS_THREAD_POOL;
                for (SingleProviderUpdateTaskInfo taskInfo : taskInfos) {
                    executor.submit(() ->
                            startSingleProviderUpdateTask(
                                    taskInfo.providerInfo,
                                    taskInfo.userId,
                                    updateTaskInternalCountDown));
                }

                // Block until all SingleProviderUpdateTask threads finish executing.
                // Use a shorter timeout for first load since it could block picker UI.
                long timeoutMs = mFirstLoadDone ? 15000 : FIRST_LOAD_TIMEOUT_MS;
                boolean success = false;
                try {
                    success = updateTaskInternalCountDown.await(timeoutMs, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                }
                if (!success) {
                    Log.w(TAG, "Timeout executing update task!");
                }
            }

            final long delta = SystemClock.elapsedRealtime() - start;
            synchronized (mLock) {
                mFirstLoadDone = true;
                if (mBootCompletedResult != null) {
                    mBootCompletedResult.finish();
                    mBootCompletedResult = null;
                }
                mRoots = mLocalRoots;
                mStoppedAuthorities = mLocalStoppedAuthorities;
            }
            if (VERBOSE) {
                Log.v(TAG, "Update found " + mLocalRoots.size() + " roots in " + delta + "ms");
            }

            mFirstLoad.countDown();
            LocalBroadcastManager.getInstance(mContext).sendBroadcast(new Intent(BROADCAST_ACTION));
            mMultiProviderUpdateTaskSemaphore.release();

            Thread.currentThread().setPriority(previousPriority);
            return null;
        }

        @Override
        protected void onPostExecute(Void aVoid) {
            if (mCallback != null) {
                mCallback.run();
            }
        }

        private void startSingleProviderUpdateTask(
                ProviderInfo providerInfo,
                UserId userId,
                CountDownLatch updateCountDown) {
            int previousPriority = Thread.currentThread().getPriority();
            Thread.currentThread().setPriority(Thread.MAX_PRIORITY);
            handleDocumentsProvider(providerInfo, userId);
            updateCountDown.countDown();
            Thread.currentThread().setPriority(previousPriority);
        }

        private void handleDocumentsProvider(ProviderInfo info, UserId userId) {
            UserAuthority userAuthority = new UserAuthority(userId, info.authority);
            // Ignore stopped packages for now; we might query them
            // later during UI interaction.
            if ((info.applicationInfo.flags & ApplicationInfo.FLAG_STOPPED) != 0) {
                if (VERBOSE) {
                    Log.v(TAG, "Ignoring stopped authority " + info.authority + ", user " + userId);
                }
                synchronized (mLock) {
                    mLocalStoppedAuthorities.add(userAuthority);
                }
                return;
            }

            final boolean forceRefresh = mForceRefreshAll
                    || Objects.equals(
                    new UserPackage(userId, info.packageName), mForceRefreshUserPackage);
            synchronized (mLock) {
                mLocalRoots.putAll(userAuthority,
                        loadRootsForAuthority(userAuthority, forceRefresh));
            }
        }
    }

    private static class UserAuthority {
        private final UserId userId;
        @Nullable
        private final String authority;

        private UserAuthority(UserId userId, @Nullable String authority) {
            this.userId = checkNotNull(userId);
            this.authority = authority;
        }

        @Override
        public boolean equals(Object o) {
            if (o == null) {
                return false;
            }

            if (this == o) {
                return true;
            }

            if (o instanceof UserAuthority) {
                UserAuthority other = (UserAuthority) o;
                return Objects.equals(userId, other.userId)
                        && Objects.equals(authority, other.authority);
            }

            return false;
        }


        @Override
        public int hashCode() {
            return Objects.hash(userId, authority);
        }
    }

    private static class SingleProviderUpdateTaskInfo {
        private final ProviderInfo providerInfo;
        private final UserId userId;

        SingleProviderUpdateTaskInfo(ProviderInfo providerInfo, UserId userId) {
            this.providerInfo = providerInfo;
            this.userId = userId;
        }
    }

    private static class PackageDetails {
        private String applicationName;
        private String packageName;

        public PackageDetails(String appName, String pckgName) {
            applicationName = appName;
            packageName = pckgName;
        }
    }

    private List<UserId> getUserIds() {
        if (DocumentsApplication.getConfigStore().isPrivateSpaceInDocsUIEnabled()
                && SdkLevel.isAtLeastS()) {
            return DocumentsApplication.getUserManagerState(mContext).getUserIds();
        }
        return DocumentsApplication.getUserIdManager(mContext).getUserIds();
    }
}
