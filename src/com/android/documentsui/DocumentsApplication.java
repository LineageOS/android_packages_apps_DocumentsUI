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

package com.android.documentsui;

import static android.os.Process.isIsolated;

import static com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3;
import static com.android.documentsui.flags.Flags.useMaterial3;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ContentProviderClient;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.om.OverlayManager;
import android.content.pm.PackageItemInfo;
import android.net.Uri;
import android.os.RemoteException;
import android.os.UserHandle;
import android.text.format.DateUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import com.android.documentsui.base.Lookup;
import com.android.documentsui.base.UserId;
import com.android.documentsui.clipping.ClipStorage;
import com.android.documentsui.clipping.ClipStore;
import com.android.documentsui.clipping.DocumentClipper;
import com.android.documentsui.queries.SearchHistoryManager;
import com.android.documentsui.roots.ProvidersCache;
import com.android.documentsui.theme.ThemeOverlayManager;
import com.android.documentsui.util.FlagUtils;
import com.android.modules.utils.build.SdkLevel;

import com.google.common.collect.Lists;

import java.util.List;
import java.util.concurrent.Executors;

import javax.annotation.concurrent.GuardedBy;

public class DocumentsApplication extends Application {
    private static final String TAG = "DocumentsApplication";
    private static final long PROVIDER_ANR_TIMEOUT = 20 * DateUtils.SECOND_IN_MILLIS;
    private static final long PROVIDER_ANR_CANCEL_TIMEOUT = 3 * DateUtils.SECOND_IN_MILLIS;

    private static final List<String> PACKAGE_FILTER_ACTIONS = Lists.newArrayList(
            Intent.ACTION_PACKAGE_ADDED,
            Intent.ACTION_PACKAGE_CHANGED,
            Intent.ACTION_PACKAGE_REMOVED,
            Intent.ACTION_PACKAGE_DATA_CLEARED
    );

    private static final List<String> PROFILE_FILTER_ACTIONS = Lists.newArrayList(
            Intent.ACTION_MANAGED_PROFILE_ADDED,
            Intent.ACTION_MANAGED_PROFILE_REMOVED,
            Intent.ACTION_MANAGED_PROFILE_UNLOCKED,
            Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE
    );

    @GuardedBy("DocumentsApplication.class")
    @Nullable
    private static volatile ConfigStore sConfigStore;

    private ProvidersCache mProviders;
    private ThumbnailCache mThumbnailCache;
    private ClipStorage mClipStore;
    private DocumentClipper mClipper;
    private DragAndDropManager mDragAndDropManager;
    private UserIdManager mUserIdManager;
    private UserManagerState mUserManagerState;
    private Lookup<String, String> mFileTypeLookup;

    public static ProvidersCache getProvidersCache(Context context) {
        return ((DocumentsApplication) context.getApplicationContext()).mProviders;
    }

    public static ThumbnailCache getThumbnailCache(Context context) {
        final DocumentsApplication app = (DocumentsApplication) context.getApplicationContext();
        return app.mThumbnailCache;
    }

    /** Gets a ContentProviderClient pre-configured with a timeout on its operations. */
    public static @NonNull ContentProviderClient acquireUnstableProviderOrThrow(
            ContentResolver resolver, String authority) throws RemoteException {
        final ContentProviderClient client = resolver.acquireUnstableContentProviderClient(
                authority);
        if (client == null) {
            throw new RemoteException("Failed to acquire provider for " + authority);
        }
        client.setDetectNotResponding(PROVIDER_ANR_TIMEOUT);
        return client;
    }

    /**
     * Gets a ContentProviderClient pre-configured with a cancellation timeout on its operations.
     */
    public static @NonNull ContentProviderClient acquireUnstableProviderForFileOpenOrThrow(
            ContentResolver resolver, String authority) throws RemoteException {
        final ContentProviderClient client =
                resolver.acquireUnstableContentProviderClient(authority);
        if (client == null) {
            throw new RemoteException("Failed to acquire provider for " + authority);
        }
        client.setDetectNotRespondingOnCancel(PROVIDER_ANR_TIMEOUT, PROVIDER_ANR_CANCEL_TIMEOUT);
        return client;
    }

    public static DocumentClipper getDocumentClipper(Context context) {
        return ((DocumentsApplication) context.getApplicationContext()).mClipper;
    }

    public static ClipStore getClipStore(Context context) {
        return ((DocumentsApplication) context.getApplicationContext()).mClipStore;
    }

    public static UserIdManager getUserIdManager(Context context) {
        UserIdManager userIdManager =
                ((DocumentsApplication) context.getApplicationContext()).mUserIdManager;
        if (userIdManager == null) {
            userIdManager = UserIdManager.create(context);
            ((DocumentsApplication) context.getApplicationContext()).mUserIdManager = userIdManager;
        }
        return userIdManager;
    }

    /**
     * UserManagerState class is used to maintain the list of userIds and other details like
     * cross profile access, label and badge associated with these userIds.
     */
    public static UserManagerState getUserManagerState(Context context) {
        UserManagerState userManagerState =
                ((DocumentsApplication) context.getApplicationContext()).mUserManagerState;
        if (userManagerState == null && getConfigStore().isPrivateSpaceInDocsUIEnabled()
                && SdkLevel.isAtLeastS()) {
            userManagerState = UserManagerState.create(context);
            ((DocumentsApplication) context.getApplicationContext()).mUserManagerState =
                    userManagerState;
        }
        return userManagerState;
    }

    public static DragAndDropManager getDragAndDropManager(Context context) {
        return ((DocumentsApplication) context.getApplicationContext()).mDragAndDropManager;
    }

    public static Lookup<String, String> getFileTypeLookup(Context context) {
        Context appContext = context.getApplicationContext();
        if (appContext instanceof DocumentsApplication) {
            return ((DocumentsApplication) appContext).mFileTypeLookup;
        }
        return new FileTypeMap(context);
    }

    /**
     * Retrieve {@link ConfigStore} instance to access feature flags in production code.
     */
    public static synchronized ConfigStore getConfigStore() {
        if (sConfigStore == null) {
            sConfigStore = new ConfigStore.ConfigStoreImpl();
        }
        return sConfigStore;
    }

    /**
     * Set {@link #mUserManagerState} as null onDestroy of BaseActivity so that new session uses new
     * instance of {@link #mUserManagerState}
     */
    public static void invalidateUserManagerState(Context context) {
        ((DocumentsApplication) context.getApplicationContext()).mUserManagerState = null;
    }

    private void onApplyOverlayFinish(boolean result) {
        Log.d(TAG, "OverlayManager.setEnabled() result: " + result);
    }

    /**
     * Override the material 3 flag based on config values.
     * This has to be very very early in the application's life for everything to see the correct
     * value of material3 flag.
     */
    private void setMaterial3Flag() {
        // Material3 flag is special, since it has resources behind the flag, we can never enable
        // it when it was disabled at build time (i.e. at build time the assets were stripped).
        if (useMaterial3()) {
            boolean forceMaterial3 = getResources().getBoolean(R.bool.force_material3);
            FlagUtils.getInstance().setOverride(FLAG_USE_MATERIAL3, forceMaterial3);
        }
    }

    @SuppressLint("NewApi") // OverlayManager.class is @hide
    @Override
    public void onCreate() {
        setMaterial3Flag();
        super.onCreate();

        if (FlagUtils.isUseMaterial3FlagEnabled()) {
            Metrics.setTrackedProviderAuthority(
                    getString(R.string.config_tracked_provider_authority));
        }

        synchronized (DocumentsApplication.class) {
            if (sConfigStore == null) {
                sConfigStore = new ConfigStore.ConfigStoreImpl();
            }
        }

        // Force all the loadLabel() invocations to sanitize the package labels when loading them
        // instead of sanitizing at every callsite.
        PackageItemInfo.forceSafeLabels();

        final ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        final OverlayManager om = getSystemService(OverlayManager.class);
        final int memoryClassBytes = am.getMemoryClass() * 1024 * 1024;

        if (om != null) {
            new ThemeOverlayManager(om, getPackageName()).applyOverlays(this, true,
                    this::onApplyOverlayFinish);
        } else {
            Log.w(TAG, "Can't obtain OverlayManager from System Service!");
        }

        if (FlagUtils.isUsePeekPreviewFlagEnabled() && isIsolated()) {
            // Isolated processes (e.g., PDF rendering for Peek) lack permissions to access
            // the app's directories, local disk, preferences, etc. So bypass initialisation
            // to avoid security exceptions.
            mUserManagerState = null;
            mUserIdManager = null;
            mProviders = null;
            mThumbnailCache = null;
            mClipStore = null;
            mClipper = null;
            mDragAndDropManager = null;
            mFileTypeLookup = null;
        } else {
            if (getConfigStore().isPrivateSpaceInDocsUIEnabled()) {
                mUserManagerState = UserManagerState.create(this);
                mUserIdManager = null;
            } else {
                mUserManagerState = null;
                mUserIdManager = UserIdManager.create(this);
            }
            mProviders = new ProvidersCache(this);

            mProviders.updateAsync(/* forceRefreshAll= */ false, /* callback= */ null);

            mThumbnailCache = new ThumbnailCache(memoryClassBytes / 4);

            mClipStore =
                    new ClipStorage(
                            ClipStorage.prepareStorage(getCacheDir()),
                            getSharedPreferences(ClipStorage.PREF_NAME, 0));
            mClipper =
                    DocumentClipper.create(
                            this, mClipStore, Executors.newCachedThreadPool(), getMainExecutor());

            mDragAndDropManager = DragAndDropManager.create(this, mClipper, mProviders);

            mFileTypeLookup = new FileTypeMap(this);

            final IntentFilter packageFilter = new IntentFilter();
            for (String packageAction : PACKAGE_FILTER_ACTIONS) {
                packageFilter.addAction(packageAction);
            }
            packageFilter.addDataScheme("package");
            registerReceiver(mCacheReceiver, packageFilter);

            final IntentFilter localeFilter = new IntentFilter();
            localeFilter.addAction(Intent.ACTION_LOCALE_CHANGED);
            registerReceiver(mCacheReceiver, localeFilter);

            if (SdkLevel.isAtLeastV()) {
                PROFILE_FILTER_ACTIONS.addAll(
                        Lists.newArrayList(
                                Intent.ACTION_PROFILE_ADDED,
                                Intent.ACTION_PROFILE_REMOVED,
                                Intent.ACTION_PROFILE_AVAILABLE,
                                Intent.ACTION_PROFILE_UNAVAILABLE));
            }
            final IntentFilter profileFilter = new IntentFilter();
            for (String profileAction : PROFILE_FILTER_ACTIONS) {
                profileFilter.addAction(profileAction);
            }
            registerReceiver(mCacheReceiver, profileFilter);

            SearchHistoryManager.getInstance(getApplicationContext());
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);

        mThumbnailCache.onTrimMemory(level);
    }

    private BroadcastReceiver mCacheReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            final Uri data = intent.getData();
            final String action = intent.getAction();
            if (PACKAGE_FILTER_ACTIONS.contains(action) && data != null) {
                final String packageName = data.getSchemeSpecificPart();
                mProviders.updatePackageAsync(UserId.DEFAULT_USER, packageName);
            } else if (PROFILE_FILTER_ACTIONS.contains(action)) {
                // Make the changes to UserManagerState object before calling providers updateAsync
                // so that providers for all the users are loaded
                if (getConfigStore().isPrivateSpaceInDocsUIEnabled() && SdkLevel.isAtLeastV()) {
                    UserHandle userHandle = intent.getParcelableExtra(Intent.EXTRA_USER);
                    UserId userId = UserId.of(userHandle);
                    getUserManagerState(context).onProfileActionStatusChange(action, userId);
                }
                // After we have reloaded roots. Resend the broadcast locally so the other
                // components can reload properly after roots are updated.
                mProviders.updateAsync(/* forceRefreshAll= */ true,
                        () -> LocalBroadcastManager.getInstance(context).sendBroadcast(intent));
            } else {
                mProviders.updateAsync(/* forceRefreshAll= */ true, /* callback= */ null);
            }
        }
    };
}
