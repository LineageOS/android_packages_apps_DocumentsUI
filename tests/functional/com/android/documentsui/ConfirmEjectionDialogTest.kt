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

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.lifecycle.ViewModelProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.base.DocumentStack
import com.android.documentsui.base.RootInfo
import com.android.documentsui.files.FilesActivity
import com.android.documentsui.flags.Flags.FLAG_ENABLE_EJECT_CONFIRMATION
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.services.FileOperationService
import com.android.documentsui.services.Job
import com.android.documentsui.testing.MutableJobProgress
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@LargeTest
@EnableFlags(FLAG_USE_MATERIAL3)
class ConfirmEjectionDialogTest : ActivityTestJunit4<FilesActivity>() {

    @get:Rule val mOverrideFlagsRule = OverrideFlagsRule()

    private lateinit var ejectableRoot: RootInfo

    @Before
    fun setUpConfirmEjectionTest() {
        // Ensure provider is in a clean state
        context!!.contentResolver.call(StubProvider.DEFAULT_AUTHORITY, "clear", null, null)
        device!!.waitForIdle()

        // Wait for the sidebar to reload and the target root to be visible.
        // This prevents state pollution where a root ejected in a previous test is still missing.
        bots.roots!!.openDrawer()
        onView(withText(StubProvider.ROOT_EJECTABLE_ID)).check(matches(isDisplayed()))

        ejectableRoot = mDocsHelper!!.getRoot(StubProvider.ROOT_EJECTABLE_ID)
        // StubProvider uses rootId as title
        ejectableRoot.title = StubProvider.ROOT_EJECTABLE_ID
    }

    @Test
    @EnableFlags(FLAG_ENABLE_EJECT_CONFIRMATION)
    fun testEjectBusyRoot_ShowsConfirmationDialog() {
        makeRootBusy(ejectableRoot)

        bots.roots!!.triggerEject(StubProvider.ROOT_EJECTABLE_ID)

        onView(withText(context!!.getString(R.string.confirm_eject_title)))
            .check(matches(isDisplayed()))
        onView(withText(context!!.getString(R.string.confirm_eject_body)))
            .check(matches(isDisplayed()))
        onView(withText(context!!.getString(R.string.menu_eject_root)))
            .check(matches(isDisplayed()))
    }

    @Test
    @EnableFlags(FLAG_ENABLE_EJECT_CONFIRMATION)
    fun testEjectBusyRoot_Cancel_DismissesDialog() {
        makeRootBusy(ejectableRoot)

        bots.roots!!.triggerEject(StubProvider.ROOT_EJECTABLE_ID)

        onView(withText(android.R.string.cancel)).perform(click())
        bots.roots!!.assertRootsPresent(StubProvider.ROOT_EJECTABLE_ID)
    }

    @Test
    @EnableFlags(FLAG_ENABLE_EJECT_CONFIRMATION)
    fun testEjectIdleRoot_DoesNotShowDialog() {
        bots.roots!!.triggerEject(StubProvider.ROOT_EJECTABLE_ID)

        // Verify: The confirmation dialog is NOT displayed as the root is not busy
        val title = context!!.getString(R.string.confirm_eject_title)
        onView(withText(title)).check(doesNotExist())

        // Verify: Root is ejected immediately (since we didn't confirm anything)
        bots.roots!!.assertRootsAbsent(StubProvider.ROOT_EJECTABLE_ID)
    }

    @Test
    @DisableFlags(FLAG_ENABLE_EJECT_CONFIRMATION)
    fun testEjectBusyRoot_FlagOff_EjectsImmediately() {
        makeRootBusy(ejectableRoot)

        bots.roots!!.triggerEject(StubProvider.ROOT_EJECTABLE_ID)

        // 1. Verify: Confirmation dialog does NOT appear
        onView(withText(context!!.getString(R.string.confirm_eject_title))).check(doesNotExist())

        // 2. Verify: Root is removed immediately
        bots.roots!!.assertRootsAbsent(StubProvider.ROOT_EJECTABLE_ID)
    }

    private fun makeRootBusy(root: RootInfo) {
        makeRootsBusy(
            listOf(
                MutableJobProgress(
                    id = "test-job",
                    operationType = FileOperationService.OPERATION_COPY,
                    state = Job.STATE_STARTED,
                    numFiles = 1,
                    hasFailures = false,
                    destination = DocumentStack(root),
                )
            )
        )
    }

    private fun makeRootsBusy(progresses: List<MutableJobProgress>) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            mActivityScenario!!.onActivity { activity ->
                ViewModelProvider(activity!!)
                    .get(JobPanelViewModel::class.java)
                    .updateProgress(progresses.map { it.toJobProgress() })
            }
        }
    }
}
