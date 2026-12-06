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

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.provider.Flags.FLAG_ENABLE_DOCUMENTS_TRASH_API
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import androidx.test.runner.AndroidJUnit4
import com.android.documentsui.flags.Flags
import com.android.documentsui.rules.OverrideFlagsRule
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

@SmallTest
@RunWith(AndroidJUnit4::class)
class PackageReplacedReceiverTest {
    private val PACKAGE_NAME = "com.android.documentsui"
    private val TRASH_TARGET_CLASS = "com.android.documentsui.ViewTrashActivity"
    private val TRASH_COMPONENT = ComponentName(PACKAGE_NAME, TRASH_TARGET_CLASS)

    @get:Rule val mCheckFlags: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @get:Rule val mOverrideFlagsRule = OverrideFlagsRule()

    private lateinit var mContext: Context
    private lateinit var mPackageManager: PackageManager
    private lateinit var mReceiver: PackageReplacedReceiver

    @Before
    fun setUp() {
        mContext = mock(Context::class.java)
        mPackageManager = mock(PackageManager::class.java)
        mReceiver = PackageReplacedReceiver()

        `when`(mContext.packageManager).thenReturn(mPackageManager)
        `when`(mContext.packageName).thenReturn(PACKAGE_NAME)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
    @RequiresFlagsEnabled(FLAG_ENABLE_DOCUMENTS_TRASH_API)
    @EnableFlags(Flags.FLAG_USE_MATERIAL3, Flags.FLAG_ENABLE_TRASH_FLOW_RO)
    fun testOnReceive_myPackageReplaced_trashFlowEnabled_enablesComponent() {
        mReceiver.onReceive(mContext, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))

        verify(mPackageManager)
            .setComponentEnabledSetting(
                eq(TRASH_COMPONENT),
                eq(PackageManager.COMPONENT_ENABLED_STATE_ENABLED),
                eq(PackageManager.DONT_KILL_APP),
            )
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
    @RequiresFlagsEnabled(FLAG_ENABLE_DOCUMENTS_TRASH_API)
    @DisableFlags(Flags.FLAG_ENABLE_TRASH_FLOW_RO)
    fun testOnReceive_myPackageReplaced_trashFlowDisabled_disablesComponent() {
        mReceiver.onReceive(mContext, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))

        verify(mPackageManager)
            .setComponentEnabledSetting(
                eq(TRASH_COMPONENT),
                eq(PackageManager.COMPONENT_ENABLED_STATE_DISABLED),
                eq(PackageManager.DONT_KILL_APP),
            )
    }
}
