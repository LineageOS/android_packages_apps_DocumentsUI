/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.documentsui

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import com.android.documentsui.base.SharedMinimal.DEBUG
import com.android.documentsui.util.FlagUtils

/**
 * Receiver that listens to [Intent.ACTION_PRE_BOOT_COMPLETED] and
 * [Intent.ACTION_MY_PACKAGE_REPLACED] to dynamically enable or disable [ViewTrashActivity] based on
 * the trash flow feature flag.
 */
class PackageReplacedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null) {
            return
        }

        val pm =
            context.packageManager
                ?: run {
                    Log.w(TAG, "Can't obtain PackageManager from System Service!")
                    return
                }

        val packageName = context.packageName
        val trashComponent = ComponentName(packageName, TRASH_TARGET_CLASS)
        val trashEnabled = FlagUtils.isTrashFlowEnabled()
        if (DEBUG) {
            Log.i(TAG, "isTrashFlowEnabled: $trashEnabled")
        }
        pm.setComponentEnabledSetting(
            trashComponent,
            if (trashEnabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            },
            PackageManager.DONT_KILL_APP,
        )
    }

    companion object {
        private const val TAG = "PackageReplacedReceiver"
        private const val TRASH_TARGET_CLASS = "com.android.documentsui.ViewTrashActivity"
    }
}
