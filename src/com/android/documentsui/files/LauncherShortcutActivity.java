/*
 * Copyright (C) 2026 The LineageOS Project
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

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public class LauncherShortcutActivity extends Activity {

    private static final String TAG = "LauncherShortcutActivity";

    public static final String EXTRA_DOCUMENT_URI = "DOCUMENT_URI";
    public static final String EXTRA_DOCUMENT_MIME = "DOCUMENT_MIME";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        startDocument(createViewIntent(getIntent()));

        finishAndRemoveTask();
    }

    static @Nullable Intent createLegacyViewIntent(
            @Nullable Intent launchIntent, @Nullable String launchedFromPackage,
            @NonNull String packageName) {
        if (launchedFromPackage == null || !launchedFromPackage.equals(packageName)) {
            if (launchIntent != null && launchIntent.hasExtra(EXTRA_DOCUMENT_URI)) {
                Log.w(TAG, "Ignoring document extras from untrusted package: "
                        + launchedFromPackage);
            }
            return null;
        }
        return createViewIntent(launchIntent);
    }

    private static @Nullable Intent createViewIntent(@Nullable Intent shortcutIntent) {
        if (shortcutIntent == null) {
            return null;
        }

        final String uriString = shortcutIntent.getStringExtra(EXTRA_DOCUMENT_URI);
        final String mimeType = shortcutIntent.getStringExtra(EXTRA_DOCUMENT_MIME);
        if (uriString == null || mimeType == null) {
            return null;
        }

        final Uri uri = Uri.parse(uriString);
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
            Log.w(TAG, "Ignoring shortcut for non-content URI: " + uri);
            return null;
        }

        final Intent viewIntent = new Intent(Intent.ACTION_VIEW);
        viewIntent.setDataAndType(uri, mimeType);
        viewIntent.setFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                        | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return viewIntent;
    }

    private void startDocument(@Nullable Intent viewIntent) {
        if (viewIntent == null) {
            return;
        }
        try {
            startActivity(viewIntent);
        } catch (ActivityNotFoundException e) {
            Log.w(TAG, "No activity found to handle " + viewIntent.getType()
                    + " for " + viewIntent.getData(), e);
        }
    }
}
