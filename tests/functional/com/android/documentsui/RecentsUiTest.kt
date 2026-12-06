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

import android.os.Bundle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.filters.LargeTest
import com.android.documentsui.files.FilesActivity
import com.android.documentsui.flags.Flags.FLAG_CONTINUOUS_SEARCH
import com.android.documentsui.flags.Flags.FLAG_INCLUDE_REMOTE_ROOTS_IN_RECENTS
import com.android.documentsui.flags.Flags.FLAG_IN_MEMORY_SORTING
import com.android.documentsui.flags.Flags.FLAG_OBSERVE_URI
import com.android.documentsui.flags.Flags.FLAG_USE_CONTINUOUS_SEARCH_ONLY
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.flags.Flags.FLAG_USE_SEARCH_V2_READ_ONLY
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.rules.TestFilesRule
import org.junit.After
import org.junit.Rule
import org.junit.Test

@LargeTest
class RecentsUiTest : ActivityTestJunit4<FilesActivity>() {

    @get:Rule val overrideFlagsRule = OverrideFlagsRule()
    @get:Rule val testFilesRule = TestFilesRule(skipCreation = true)

    @After
    fun customTearDown() {
        val bundle = Bundle()
        bundle.putBoolean(StubProvider.EXTRA_SIMULATE_SLOW_IPC, false)
        bundle.putBoolean(StubProvider.EXTRA_SIMULATE_STUCK_IPC, false)
        testFilesRule.docsHelper.configure(null, bundle)
    }

    private fun doTestRecents_SlowIpcProvider_doesNotHangUi() {
        val bundle = Bundle()
        bundle.putBoolean(StubProvider.EXTRA_SIMULATE_SLOW_IPC, true)
        testFilesRule.docsHelper.configure(null, bundle)

        val root0 = testFilesRule.docsHelper.getRoot(StubProvider.ROOT_0_ID)
        testFilesRule.docsHelper.createDocument(root0, "text/plain", "recent_with_ipc_issues")

        switchRoot("Recent")

        bots.directory.waitForDocument("recent_with_ipc_issues")
    }

    private fun doTestRecents_StuckIpcProvider_doesNotHangUi() {
        val bundle = Bundle()
        bundle.putBoolean(StubProvider.EXTRA_SIMULATE_STUCK_IPC, true)
        bundle.putInt(StubProvider.EXTRA_SIMULATE_STUCK_IPC_CALL_COUNT, 2)
        testFilesRule.docsHelper.configure(null, bundle)

        val root0 = testFilesRule.docsHelper.getRoot(StubProvider.ROOT_0_ID)
        testFilesRule.docsHelper.createDocument(root0, "text/plain", "recent_with_ipc_issues")

        switchRoot("Recent")

        bots.directory.waitForDocument("recent_with_ipc_issues")
    }

    @Test
    @EnableFlags(
        FLAG_USE_MATERIAL3,
        FLAG_USE_SEARCH_V2_READ_ONLY,
        FLAG_CONTINUOUS_SEARCH,
        FLAG_USE_CONTINUOUS_SEARCH_ONLY,
        FLAG_IN_MEMORY_SORTING,
        FLAG_OBSERVE_URI,
        FLAG_INCLUDE_REMOTE_ROOTS_IN_RECENTS,
    )
    fun testRecents_SlowIpcProvider_doesNotHangUi() {
        doTestRecents_SlowIpcProvider_doesNotHangUi()
    }

    @Test
    @EnableFlags(
        FLAG_USE_MATERIAL3,
        FLAG_USE_SEARCH_V2_READ_ONLY,
        FLAG_CONTINUOUS_SEARCH,
        FLAG_USE_CONTINUOUS_SEARCH_ONLY,
        FLAG_IN_MEMORY_SORTING,
        FLAG_OBSERVE_URI,
        FLAG_INCLUDE_REMOTE_ROOTS_IN_RECENTS,
    )
    fun testRecents_StuckIpcProvider_doesNotHangUi() {
        doTestRecents_StuckIpcProvider_doesNotHangUi()
    }

    @Test
    @EnableFlags(
        FLAG_USE_MATERIAL3,
        FLAG_USE_SEARCH_V2_READ_ONLY,
        FLAG_IN_MEMORY_SORTING,
        FLAG_INCLUDE_REMOTE_ROOTS_IN_RECENTS,
    )
    @DisableFlags(FLAG_CONTINUOUS_SEARCH, FLAG_USE_CONTINUOUS_SEARCH_ONLY, FLAG_OBSERVE_URI)
    fun testRecents_SlowIpcProvider_doesNotHangUi_ContinuousDisabled() {
        doTestRecents_SlowIpcProvider_doesNotHangUi()
    }

    @Test
    @EnableFlags(
        FLAG_USE_MATERIAL3,
        FLAG_USE_SEARCH_V2_READ_ONLY,
        FLAG_IN_MEMORY_SORTING,
        FLAG_INCLUDE_REMOTE_ROOTS_IN_RECENTS,
    )
    @DisableFlags(FLAG_CONTINUOUS_SEARCH, FLAG_USE_CONTINUOUS_SEARCH_ONLY, FLAG_OBSERVE_URI)
    fun testRecents_StuckIpcProvider_doesNotHangUi_ContinuousDisabled() {
        doTestRecents_StuckIpcProvider_doesNotHangUi()
    }
}
