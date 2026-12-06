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

import static java.util.Objects.requireNonNull;

import android.app.Activity;
import android.app.UiAutomation;
import android.app.UiModeManager;
import android.content.ContentProviderClient;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.RemoteException;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.Settings;
import android.test.ActivityInstrumentationTestCase2;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;

import androidx.test.uiautomator.By;
import androidx.test.uiautomator.Configurator;
import androidx.test.uiautomator.StaleObjectException;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;

import com.android.documentsui.base.Features;
import com.android.documentsui.base.RootInfo;
import com.android.documentsui.base.UserId;
import com.android.documentsui.bots.Bots;
import com.android.documentsui.files.FilesActivity;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

/**
 * Provides basic test environment for UI tests:
 * - Launches activity
 * - Creates and gives access to test root directories and test files
 * - Cleans up the test environment
 */
public abstract class ActivityTest<T extends Activity> extends ActivityInstrumentationTestCase2<T> {

    static final long TIMEOUT = 5000L;
    static final int NIGHT_MODE_CHANGE_WAIT_TIME = 1000;

    private static final Set<String> CORE_SYSTEM_PACKAGES =
            new HashSet<>(
                    Arrays.asList("com.android.systemui", "com.android.launcher3", "android"));

    // Testing files. For custom ones, override initTestFiles().
    public static final String dirName1 = "Dir1";
    public static final String childDir1 = "ChildDir1";
    public static final String fileName1 = "file1.log";
    public static final String fileName2 = "file12.png";
    public static final String fileName3 = "anotherFile0.log";
    public static final String fileName4 = "poodles.text";
    public static final String fileNameNoRename = "NO_RENAMEfile.txt";

    public Bots bots;
    public UiDevice device;
    public Context context;
    public UserId userId;
    public UiAutomation automation;

    public Features features;
    public RootInfo rootDir0;
    public RootInfo rootDir1;
    protected ContentResolver mResolver;
    protected DocumentsProviderHelper mDocsHelper;
    protected ContentProviderClient mClient;
    protected UiModeManager mUiModeManager;

    private static final String TAG = "ActivityTest";

    private String initialScreenOffTimeoutValue = null;
    private String initialSleepTimeoutValue = null;

    public ActivityTest(Class<T> activityClass) {
        super(activityClass);
    }

    /*
     * Returns the root that will be opened within the activity.
     * By default tests are started with one of the test roots.
     * Override the method if you want to open different root on start.
     * @return Root that will be opened. Return null if you want to open activity's default root.
     */
    protected @Nullable RootInfo getInitialRoot() {
        return rootDir0;
    }

    /**
     * Returns the authority of the testing provider begin used.
     * By default it's StubProvider's authority.
     * @return Authority of the provider.
     */
    protected String getTestingProviderAuthority() {
        return StubProvider.DEFAULT_AUTHORITY;
    }

    /**
     * Resolves testing roots.
     */
    protected void setupTestingRoots() throws RemoteException {
        rootDir0 = mDocsHelper.getRoot(StubProvider.ROOT_0_ID);
        rootDir1 = mDocsHelper.getRoot(StubProvider.ROOT_1_ID);
    }

    /**
     * Cleans up the device by going Home, stopping other apps, and closing overlays. This clears
     * all windows, including DocsUI, so ensure you start it again after clearing.
     */
    public static void clearObscuringWindows(
            Context context, String testPackageName, UiDevice device) {

        Log.i(
                TAG,
                "App not in foreground (current: "
                        + device.getCurrentPackageName()
                        + "). Starting cleanup.");

        // Press Home to clear temporary UI like menus or dialogs and start fresh.
        device.pressHome();

        // List packages that must stay running to avoid crashing the system or the test.
        Set<String> exemptPackages = getExemptPackages(context, testPackageName);

        // Find all visible apps and filter out the essential ones without using Streams.
        Set<String> packagesToClose = new HashSet<>();
        List<UiObject2> allViews = device.findObjects(By.pkg(Pattern.compile(".*")));

        for (UiObject2 view : allViews) {
            try {
                // Get the package name, catching errors if the screen changes while we look.
                String pkg = view.getApplicationPackage();
                if (pkg != null && !exemptPackages.contains(pkg)) {
                    packagesToClose.add(pkg);
                }
            } catch (StaleObjectException e) {
                // Ignore stale objects.
            }
        }

        // Only log when we actually force-stop an app.
        if (!packagesToClose.isEmpty()) {
            Log.i(TAG, "Force-stopping obscuring packages: " + packagesToClose);
            for (String pkg : packagesToClose) {
                forceStopPackage(device, pkg);
            }
        }

        // Press Back to close stuck system overlays like the Assistant or search bars.
        device.pressBack();

        // Wait for animations and rendering to finish.
        device.waitForIdle();
    }

    /** Returns packages that must stay running to keep the device and test working. */
    private static Set<String> getExemptPackages(Context context, String testPackageName) {
        Set<String> exempt = new HashSet<>(CORE_SYSTEM_PACKAGES);

        // Protect the test app and test runner.
        exempt.add(context.getPackageName());
        exempt.add(testPackageName);

        // Protect the launcher so the device stays usable.
        exempt.add(getLauncherPackage(context));

        // Protect the keyboard to avoid typing issues later.
        exempt.add(getActiveImePackage(context));

        return exempt;
    }

    /** Force-stops an app via shell command. */
    private static void forceStopPackage(UiDevice device, String pkg) {
        try {
            device.executeShellCommand("am force-stop " + pkg);
        } catch (IOException e) {
            Log.w(TAG, "Failed to force-stop package: " + pkg, e);
        }
    }

    /** Gets the package name of the home screen launcher. */
    private static String getLauncherPackage(Context context) {
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo res = context.getPackageManager().resolveActivity(intent, 0);
        return (res != null && res.activityInfo != null) ? res.activityInfo.packageName : null;
    }

    /** Gets the package name of the active keyboard. */
    private static String getActiveImePackage(Context context) {
        // The setting returns a component name (e.g. "com.android.inputmethod.latin/.LatinIME").
        // We split by "/" to extract only the package name for the exemption list.
        String ime =
                Settings.Secure.getString(
                        context.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        return (ime != null && ime.contains("/")) ? ime.split("/")[0] : null;
    }

    @Override
    public void setUp() throws Exception {
        device = UiDevice.getInstance(getInstrumentation());
        // NOTE: Must be the "target" context, else security checks in content provider will fail.
        context = getInstrumentation().getTargetContext();
        userId = UserId.DEFAULT_USER;
        automation = getInstrumentation().getUiAutomation();
        features = new Features.RuntimeFeatures(context.getResources(), null);

        Configurator.getInstance().setToolType(MotionEvent.TOOL_TYPE_MOUSE);

        mResolver = context.getContentResolver();
        mDocsHelper = new DocumentsProviderHelper(userId, getTestingProviderAuthority(), context,
                getTestingProviderAuthority());

        device.setOrientationNatural();
        device.pressKeyCode(KeyEvent.KEYCODE_WAKEUP);
        device.pressKeyCode(KeyEvent.KEYCODE_MENU);

        disableScreenOffAndSleepTimeouts();

        setupTestingRoots();

        // Optimistically attempt to launch the activity. This avoids expensive UI cleanup
        // and background task scanning in the common case where the launch is successful.
        launchActivity();
        if (!device.wait(Until.hasObject(By.pkg(context.getPackageName())), TIMEOUT)) {
            // If the app failed to reach the foreground, something is obscuring the UI.
            // Perform a robust cleanup (Home, force-stop apps, Back) and retry the launch.
            clearObscuringWindows(
                    context, getInstrumentation().getContext().getPackageName(), device);
            launchActivity();
        }

        bots =
                new Bots(
                        device,
                        automation,
                        context,
                        TIMEOUT,
                        ((BaseActivity) getActivity()).getLayoutId());

        resetStorage();

        // Since at the launch of activity, ROOT_0 and ROOT_1 have no files, drawer will
        // automatically open for phone devices. Espresso register click() as (x, y) MotionEvents,
        // so if a drawer is on top of a file we want to select, it will actually click the drawer.
        // Thus to start a clean state, we always try to close first.
        bots.roots.closeDrawer();

        // Configure the provider back to default.
        mDocsHelper.configure(null, Bundle.EMPTY);
    }

    @Override
    public void tearDown() throws Exception {
        device.unfreezeRotation();
        mDocsHelper.cleanUp();
        restoreScreenOffAndSleepTimeouts();
        super.tearDown();
    }

    protected void launchActivity() {
        final Intent intent = new Intent(context, FilesActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK);
        if (getInitialRoot() != null) {
            intent.setAction(Intent.ACTION_VIEW);
            intent.setDataAndType(getInitialRoot().getUri(), DocumentsContract.Root.MIME_TYPE_ITEM);
        }
        setActivityIntent(intent);
        getActivity();  // Launch the activity.
    }

    protected void resetStorage() throws RemoteException {
        mDocsHelper.clear(null, null);
        device.waitForIdle();
    }

    protected void initTestFiles() throws IOException, RemoteException {
        mDocsHelper.createFolder(rootDir0, dirName1);
        mDocsHelper.createDocument(rootDir0, "text/plain", fileName1);
        mDocsHelper.createDocument(rootDir0, "image/png", fileName2);
        mDocsHelper.createDocumentWithFlags(rootDir0.documentId, "text/plain", fileNameNoRename,
                Document.FLAG_SUPPORTS_WRITE);

        mDocsHelper.createDocument(rootDir1, "text/plain", fileName3);
        mDocsHelper.createDocument(rootDir1, "text/plain", fileName4);
    }

    /**
     * Setup test Activity UI Mode YES or not(AUTO/YES/NO) before start to testing
     * @param uiModeNight Constant for {@link #setNightMode(int)}
     *      0 - MODE_NIGHT_AUTO
     *      1 - MODE_NIGHT_NO
     *      2 - MODE_NIGHT_YES
     */
    protected void setSystemUiModeNight(int uiModeNight) {
        int systemUiMode = getActivity().getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        if(uiModeNight != systemUiMode) {
            /* TODO since ag/4947691 enable config_lockDayNightMode to block app setNightMode()
               create b/115315612 to handle the UiModeManager permission deny problem */
            mUiModeManager = (UiModeManager) getActivity()
                    .getSystemService(Context.UI_MODE_SERVICE);
            mUiModeManager.setNightMode(uiModeNight);
            device.waitForIdle(NIGHT_MODE_CHANGE_WAIT_TIME);
        }
    }

    private void disableScreenOffAndSleepTimeouts() throws IOException {
        initialScreenOffTimeoutValue = device.executeShellCommand(
                "settings get system screen_off_timeout");
        initialSleepTimeoutValue = device.executeShellCommand(
                "settings get secure sleep_timeout");
        device.executeShellCommand("settings put system screen_off_timeout -1");
        device.executeShellCommand("settings put secure sleep_timeout -1");
    }

    private void restoreScreenOffAndSleepTimeouts() throws IOException {
        requireNonNull(initialScreenOffTimeoutValue);
        requireNonNull(initialSleepTimeoutValue);
        try {
            device.executeShellCommand(
                    "settings put system screen_off_timeout " + initialScreenOffTimeoutValue);
            device.executeShellCommand(
                    "settings put secure sleep_timeout " + initialSleepTimeoutValue);
        } finally {
            initialScreenOffTimeoutValue = null;
            initialSleepTimeoutValue = null;
        }
    }
}
