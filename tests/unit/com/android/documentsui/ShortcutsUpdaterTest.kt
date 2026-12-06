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
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.provider.DocumentsContract.Root
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.base.Providers
import com.android.documentsui.base.RootInfo
import com.android.documentsui.base.Shared.LAUNCHER_TARGET_CLASS
import com.android.documentsui.flags.Flags
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.testing.TestProvidersAccess
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.anyList
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

@RunWith(AndroidJUnit4::class)
@SmallTest
class ShortcutsUpdaterTest {

    @get:Rule val overrideFlagsRule = OverrideFlagsRule()

    private lateinit var context: Context
    private lateinit var shortcutManager: ShortcutManager
    private lateinit var packageManager: PackageManager
    private lateinit var updater: ShortcutsUpdater

    @Before
    fun setUp() {
        val realContext = InstrumentationRegistry.getInstrumentation().targetContext
        shortcutManager = mock(ShortcutManager::class.java)
        packageManager = mock(PackageManager::class.java)

        context =
            object : ContextWrapper(realContext) {
                override fun getSystemService(name: String): Any? {
                    return if (SHORTCUT_SERVICE == name) {
                        shortcutManager
                    } else {
                        super.getSystemService(name)
                    }
                }

                override fun getPackageManager(): PackageManager =
                    this@ShortcutsUpdaterTest.packageManager

                override fun getPackageName(): String = "com.android.documentsui"
            }

        updater = ShortcutsUpdater(context)
    }

    @Test
    fun doesNothingWithLauncherDisabled() {
        `when`(
                packageManager.getComponentEnabledSetting(
                    ComponentName(context, LAUNCHER_TARGET_CLASS)
                )
            )
            .thenReturn(PackageManager.COMPONENT_ENABLED_STATE_DISABLED)

        updater.update(listOf(TestProvidersAccess.DOWNLOADS))

        verify(shortcutManager, never()).setDynamicShortcuts(anyList())
    }

    @Test
    @EnableFlags(Flags.FLAG_USE_MATERIAL3)
    fun clearsShortcutsWithMaterial3() {
        `when`(
                packageManager.getComponentEnabledSetting(
                    ComponentName(context, LAUNCHER_TARGET_CLASS)
                )
            )
            .thenReturn(PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        `when`(shortcutManager.maxShortcutCountPerActivity).thenReturn(10)
        `when`(shortcutManager.manifestShortcuts).thenReturn(listOf())
        `when`(shortcutManager.dynamicShortcuts).thenReturn(listOf())

        updater.update(listOf(TestProvidersAccess.DOWNLOADS))

        verify(shortcutManager).setDynamicShortcuts(listOf())
    }

    @Test
    @DisableFlags(Flags.FLAG_USE_MATERIAL3)
    fun addsShortcutsWithoutMaterial3() {
        `when`(
                packageManager.getComponentEnabledSetting(
                    ComponentName(context, LAUNCHER_TARGET_CLASS)
                )
            )
            .thenReturn(PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        `when`(shortcutManager.maxShortcutCountPerActivity).thenReturn(10)
        `when`(shortcutManager.manifestShortcuts).thenReturn(listOf())
        `when`(shortcutManager.dynamicShortcuts).thenReturn(listOf())

        val root =
            RootInfo().apply {
                authority = Providers.AUTHORITY_STORAGE
                rootId = "root"
                title = "Internal Storage"
                flags = Root.FLAG_ADVANCED
            }

        updater.update(listOf(root))

        @Suppress("UNCHECKED_CAST")
        val captor = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<ShortcutInfo>>
        verify(shortcutManager).setDynamicShortcuts(captor.capture())
        val shortcuts = captor.value
        assertThat(shortcuts).hasSize(1)
        assertThat(shortcuts[0].shortLabel.toString()).isEqualTo("Internal Storage")
    }
}
