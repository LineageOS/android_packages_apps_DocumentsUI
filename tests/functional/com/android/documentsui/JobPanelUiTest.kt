/*
 * Copyright (C) 2025 The Android Open Source Project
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
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.platform.test.annotations.EnableFlags
import android.provider.DocumentsContract
import android.view.KeyEvent
import android.view.View
import android.widget.ProgressBar
import androidx.test.espresso.Espresso
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.IdlingRegistry
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.idling.CountingIdlingResource
import androidx.test.espresso.matcher.BoundedDiagnosingMatcher
import androidx.test.espresso.matcher.ViewMatchers.hasChildCount
import androidx.test.espresso.matcher.ViewMatchers.hasDescendant
import androidx.test.espresso.matcher.ViewMatchers.hasSibling
import androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withTagValue
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.JobPanelViewModel.ShowInFolderState
import com.android.documentsui.actions.RelaxedClickAction
import com.android.documentsui.actions.WaitUntilDoesNotExist
import com.android.documentsui.actions.WaitUntilExists
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.DocumentStack
import com.android.documentsui.base.RootInfo
import com.android.documentsui.files.FilesActivity
import com.android.documentsui.flags.Flags
import com.android.documentsui.flags.Flags.FLAG_ENABLE_EJECT_CONFIRMATION
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.flags.Flags.FLAG_VISUAL_SIGNALS_RO
import com.android.documentsui.rules.DisableAnimationsRule
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.rules.TestFilesRule
import com.android.documentsui.services.FileOperationService
import com.android.documentsui.services.FileOperationService.ACTION_PROGRESS
import com.android.documentsui.services.FileOperationService.EXTRA_PROGRESS
import com.android.documentsui.services.Job
import com.android.documentsui.services.JobProgress
import com.android.documentsui.testing.MutableJobProgress
import org.hamcrest.Description
import org.hamcrest.Matcher
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.`is`
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private fun withProgress(expectedProgress: Int): Matcher<View> {
    return object : BoundedDiagnosingMatcher<View, ProgressBar>(ProgressBar::class.java) {
        override fun matchesSafely(view: ProgressBar, mismatchDescription: Description): Boolean {
            if (view.progress == expectedProgress) {
                return true
            } else {
                mismatchDescription.appendText("actual progress was ${view.progress}")
                return false
            }
        }

        override fun describeMoreTo(description: Description) {
            description.appendText("with progress: $expectedProgress")
        }
    }
}

// Helper function to match views inside a certain progress item view.
private fun insideItem(progress: MutableJobProgress) =
    hasSibling(withText(containsString(progress.filename)))

private fun withIdInOptionsMenu(id: Int) = allOf(withId(id), isDescendantOfA(withId(R.id.toolbar)))

private fun withIdInActionMenu(id: Int) =
    allOf(withId(id), isDescendantOfA(withId(R.id.selection_bar)))

@LargeTest
@EnableFlags(FLAG_USE_MATERIAL3, FLAG_VISUAL_SIGNALS_RO)
@RunWith(AndroidJUnit4::class)
class JobPanelUiTest : ActivityTestJunit4<FilesActivity>() {
    @get:Rule val setFlags = OverrideFlagsRule()

    @get:Rule val testFiles = TestFilesRule()

    @get:Rule val disableAnimationsRule = DisableAnimationsRule()

    private var lastId = 0L

    private lateinit var jobUpdateIdle: CountingIdlingResource
    private lateinit var receiver: BroadcastReceiver

    private fun sendProgress(progresses: ArrayList<JobProgress>, id: Long = lastId++) {
        jobUpdateIdle.increment()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var intent =
            Intent(ACTION_PROGRESS).apply {
                `package` = context.packageName
                putExtra("id", id)
                putExtra("from_test", true)
                putParcelableArrayListExtra(EXTRA_PROGRESS, progresses)
            }
        context.sendOrderedBroadcast(intent, null)
    }

    private fun openPanel() {
        assertTrue(bots.main.waitForJobProgressToolbarIconToAppear())
        onView(allOf(withId(R.id.job_progress_toolbar_indicator), isDisplayed())).perform(click())
        onView(withId(R.id.job_progress_panel_title)).check(matches(isDisplayed()))
    }

    @Before
    fun setUpJobPanelViewModelIdlingResource() {
        jobUpdateIdle = CountingIdlingResource("job")
        receiver =
            object : BroadcastReceiver() {
                // Only decrement resource if broadcast was sent from a test
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.getBooleanExtra("from_test", false)) {
                        jobUpdateIdle.decrement()
                    }
                }
            }
        val filter = IntentFilter(ACTION_PROGRESS)
        // Ensure this receiver gets called after the UI updates.
        filter.priority = -1
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        IdlingRegistry.getInstance().register(jobUpdateIdle)
    }

    @After
    fun resetJobPanelViewModelIdlingResource() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        if (this::receiver.isInitialized) {
            context.unregisterReceiver(receiver)
        }
        if (this::jobUpdateIdle.isInitialized) {
            IdlingRegistry.getInstance().unregister(jobUpdateIdle)
        }
    }

    @Test
    fun testInProgressItems() {
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator)).check(doesNotExist())
        onView(withId(R.id.job_progress_panel_title)).check(doesNotExist())

        val progress =
            MutableJobProgress(
                id = "jobId1",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_SET_UP,
                filename = "file.txt",
                numFiles = 1,
                hasFailures = false,
                currentBytes = 4,
                requiredBytes = 10,
                msRemaining = 10000,
            )
        sendProgress(arrayListOf(progress.toJobProgress()))

        assertTrue(bots.main.waitForJobProgressToolbarIconToAppear())
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator))
            .check(matches(withProgress(40)))

        openPanel()

        val expectedPrimaryStatus = "4 B of 10 B"
        val expectedSecondaryStatus = "10 seconds left"

        onView(withId(R.id.job_progress_item_title))
            .check(matches(withText(containsString(progress.filename))))
        onView(withId(R.id.job_progress_item_progress)).check(matches(withProgress(40)))
        onView(allOf(withText(expectedPrimaryStatus), isDisplayed())).check(doesNotExist())
        onView(allOf(withText(expectedSecondaryStatus), isDisplayed())).check(doesNotExist())
        onView(withId(R.id.job_progress_item_cancel)).check(matches(not(isDisplayed())))

        onView(withId(R.id.job_progress_item_expand)).perform(click())
        onView(withText(expectedPrimaryStatus)).check(matches(isDisplayed()))
        onView(withText(expectedSecondaryStatus)).check(matches(isDisplayed()))
        onView(withId(R.id.job_progress_item_cancel)).check(matches(isDisplayed()))

        onView(withId(R.id.job_progress_item_expand)).perform(click())
        onView(allOf(withText(expectedPrimaryStatus), isDisplayed())).check(doesNotExist())
        onView(allOf(withText(expectedSecondaryStatus), isDisplayed())).check(doesNotExist())
        onView(withId(R.id.job_progress_item_cancel)).check(matches(not(isDisplayed())))
    }

    @Test
    fun testCompletedItems() {
        val progress1 =
            MutableJobProgress(
                id = "jobId1",
                operationType = FileOperationService.OPERATION_EXTRACT,
                state = Job.STATE_COMPLETED,
                filename = "job1.zip",
                numFiles = 1,
                hasFailures = false,
            )
        val progress2 =
            MutableJobProgress(
                id = "jobId2",
                operationType = FileOperationService.OPERATION_MOVE,
                state = Job.STATE_COMPLETED,
                filename = "job2.txt",
                numFiles = 1,
                hasFailures = true,
            )
        sendProgress(arrayListOf(progress1.toJobProgress(), progress2.toJobProgress()))

        openPanel()

        onView(allOf(withText(R.string.job_progress_item_completed), insideItem(progress1)))
            .check(matches(isDisplayed()))
        onView(allOf(withText(R.string.extract_completed), insideItem(progress1)))
            .check(matches(isDisplayed()))
        onView(allOf(withText(R.string.move_failed), insideItem(progress2)))
            .check(matches(isDisplayed()))
        onView(
                allOf(
                    withId(R.id.job_progress_item_secondary_status),
                    withText(R.string.job_progress_item_see_details),
                    insideItem(progress2),
                )
            )
            .check(matches(isDisplayed()))

        // Dismiss the first item.
        onView(allOf(withId(R.id.job_progress_item_expand), insideItem(progress1))).perform(click())
        onView(
                allOf(
                    withId(R.id.job_progress_item_see_details),
                    insideItem(progress1),
                    isDisplayed(),
                )
            )
            .check(doesNotExist())
        onView(allOf(withId(R.id.job_progress_item_dismiss), insideItem(progress1)))
            .perform(click())
        onView(withText(containsString(progress1.filename))).check(doesNotExist())

        // Dismiss the second item. The panel should disappear.
        onView(allOf(withId(R.id.job_progress_item_expand), insideItem(progress2))).perform(click())
        onView(
                allOf(
                    withId(R.id.job_progress_item_secondary_status),
                    insideItem(progress2),
                    isDisplayed(),
                )
            )
            .check(doesNotExist())
        onView(allOf(withId(R.id.job_progress_item_see_details), insideItem(progress2)))
            .check(matches(isDisplayed()))
        onView(allOf(withId(R.id.job_progress_item_dismiss), insideItem(progress2)))
            .perform(click())
        onView(isRoot())
            .perform(
                WaitUntilDoesNotExist(
                    allOf(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator), isDisplayed()),
                    timeoutMs = 500L,
                )
            )
        onView(withId(R.id.job_progress_panel_title)).check(doesNotExist())
    }

    @Test
    fun testJobCanceled() {
        val progress1 =
            MutableJobProgress(
                id = "jobId1",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_SET_UP,
                filename = "Job1.txt",
                numFiles = 1,
                hasFailures = false,
                currentBytes = 10,
                requiredBytes = 20,
                msRemaining = 1000,
            )
        val progress2 =
            MutableJobProgress(
                id = "jobId2",
                operationType = FileOperationService.OPERATION_EXTRACT,
                state = Job.STATE_CREATED,
                filename = "Job2.txt",
                numFiles = 1,
                hasFailures = false,
            )
        sendProgress(arrayListOf(progress1.toJobProgress(), progress2.toJobProgress()))

        assertTrue(bots.main.waitForJobProgressToolbarIconToAppear())

        // Overall progress should be 25%.
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator))
            .check(matches(withProgress(25)))

        openPanel()

        // Check both items are displayed.
        onView(withText(containsString(progress1.filename))).check(matches(isDisplayed()))
        onView(withText(containsString(progress2.filename))).check(matches(isDisplayed()))

        // Cancel the first job.
        progress1.state = Job.STATE_CANCELED
        sendProgress(arrayListOf(progress1.toJobProgress(), progress2.toJobProgress()))
        onView(allOf(withText(R.string.job_progress_item_canceled), insideItem(progress1)))
            .check(matches(isDisplayed()))
        onView(withText(containsString(progress2.filename))).check(matches(isDisplayed()))

        // Overall progress should be 50% as the first job is finished. We need to close the popup
        // panel first in order to check the menu item behind.
        Espresso.pressBack()
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator))
            .check(matches(withProgress(50)))
        openPanel()

        // Cancel the second job.
        progress2.state = Job.STATE_CANCELED
        sendProgress(arrayListOf(progress2.toJobProgress()))
        onView(allOf(withText(R.string.job_progress_item_canceled), insideItem(progress1)))
            .check(matches(isDisplayed()))
        onView(allOf(withText(R.string.job_progress_item_canceled), insideItem(progress2)))
            .check(matches(isDisplayed()))
        Espresso.pressBack()
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator))
            .check(matches(withProgress(100)))
    }

    @Test
    @EnableFlags(FLAG_ENABLE_EJECT_CONFIRMATION)
    fun testEjectionFailure_ShowsDisconnectedMessage() {
        val progress1 =
            MutableJobProgress(
                id = "jobId1",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_STARTED,
                filename = "file1.txt",
                numFiles = 1,
                hasFailures = false,
                isEjectionFailure = false,
            )
        val progress2 =
            MutableJobProgress(
                id = "jobId2",
                operationType = FileOperationService.OPERATION_MOVE,
                state = Job.STATE_STARTED,
                filename = "file2.txt",
                numFiles = 1,
                hasFailures = false,
            )
        sendProgress(arrayListOf(progress1.toJobProgress(), progress2.toJobProgress()))

        // Ensure the UI sees it as active first
        assertTrue(bots.main.waitForJobProgressToolbarIconToAppear())

        // Transition job 1 to ejection failure
        progress1.apply {
            state = Job.STATE_CANCELED
            hasFailures = true
            isEjectionFailure = true
        }
        sendProgress(arrayListOf(progress1.toJobProgress(), progress2.toJobProgress()))

        openPanel()

        // Verify job 1 primary status is "Failed"
        onView(allOf(withText(R.string.job_progress_item_failed), insideItem(progress1)))
            .check(matches(isDisplayed()))

        // Verify job 1 secondary status is "Storage device disconnected"
        onView(
                allOf(
                    withId(R.id.job_progress_item_secondary_status),
                    withText(R.string.storage_device_disconnected),
                    insideItem(progress1),
                )
            )
            .check(matches(isDisplayed()))

        // Verify job 2 remains active and unaffected
        onView(allOf(withText(R.string.job_progress_item_failed), insideItem(progress2)))
            .check(doesNotExist())
        onView(withText(containsString(progress2.filename))).check(matches(isDisplayed()))
    }

    @Test
    fun testPersistsOnRecreate() {
        val progress =
            MutableJobProgress(
                id = "jobId1",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_SET_UP,
                filename = "job1.png",
                numFiles = 1,
                hasFailures = false,
                currentBytes = 4,
                requiredBytes = 10,
                msRemaining = 10000,
            )
        sendProgress(arrayListOf(progress.toJobProgress()))
        assertTrue(bots.main.waitForJobProgressToolbarIconToAppear())
        mActivityScenario!!.recreate()

        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator))
            .check(matches(withProgress(40)))

        openPanel()
        onView(withId(R.id.job_progress_item_progress)).check(matches(withProgress(40)))

        mActivityScenario!!.recreate()

        val progress2 =
            MutableJobProgress(
                id = "jobId2",
                operationType = FileOperationService.OPERATION_MOVE,
                state = Job.STATE_SET_UP,
                filename = "job2.jpg",
                numFiles = 1,
                hasFailures = false,
                currentBytes = 6,
                requiredBytes = 10,
                msRemaining = 10000,
            )
        sendProgress(arrayListOf(progress.toJobProgress(), progress2.toJobProgress()))

        onView(withId(R.id.job_progress_list)).check(matches(hasChildCount(2)))

        // Close the job panel.
        Espresso.pressBack()
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator))
            .check(matches(withProgress(50)))
    }

    @Test
    fun testShowInFolder() {
        // This test relies on the force_material3 config value being true in the out of process
        // FileOperationService, which we cannot easily force from the test.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.resources.getBoolean(R.bool.force_material3))

        bots.directory.selectDocument(TestFilesRule.FILE_NAME_1, 1)
        bots.keyboard.pressKey(KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_ON)
        bots.directory.clearSelection()

        bots.navigation.openFolder(TestFilesRule.DIR_NAME_1, mActivityScenario)
        bots.keyboard.pressKey(KeyEvent.KEYCODE_V, KeyEvent.META_CTRL_ON)

        bots.directory.waitForDocument(TestFilesRule.FILE_NAME_1)

        openPanel()
        onView(withId(R.id.job_progress_item_title)).perform(click())
        onView(withId(R.id.job_progress_item_show_in_folder)).perform(click())

        // The panel should have been dismissed when we navigate.
        onView(withId(R.id.job_progress_item_title)).check(doesNotExist())
        bots.breadcrumb.waitAndAssertItemsPresent(StubProvider.ROOT_0_ID, TestFilesRule.DIR_NAME_1)

        // Try from a different folder.
        Espresso.pressBack()
        openPanel()
        onView(withId(R.id.job_progress_item_show_in_folder)).perform(click())
        bots.breadcrumb.waitAndAssertItemsPresent(StubProvider.ROOT_0_ID, TestFilesRule.DIR_NAME_1)

        // Try from a different root.
        switchRoot(StubProvider.ROOT_1_ID)
        openPanel()
        onView(withId(R.id.job_progress_item_show_in_folder)).perform(click())
        bots.breadcrumb.waitAndAssertItemsPresent(StubProvider.ROOT_0_ID, TestFilesRule.DIR_NAME_1)
    }

    @Test
    fun testShowInFolderButtonVisibility() {
        val root = testFiles.getRoot(StubProvider.ROOT_0_ID)
        val doc = testFiles.docsHelper.findDocument(root.documentId, TestFilesRule.FILE_NAME_1)

        // Test visible for supported provider (StubProvider supports it)
        val supportedStack = DocumentStack(root, listOf(doc))
        val progressWithSupport =
            MutableJobProgress(
                id = "jobId1",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_COMPLETED,
                filename = "file1.txt",
                numFiles = 1,
                hasFailures = false,
                destination = supportedStack,
            )

        // Test hidden for unsupported provider (using a non-existent authority)
        val unsupportedRoot =
            RootInfo().apply {
                authority = "com.android.documentsui.unsupported"
                flags = 0
            }
        val unsupportedDoc =
            DocumentInfo().apply {
                authority = "com.android.documentsui.unsupported"
                documentId = "unsupported-doc"
                derivedUri = DocumentsContract.buildDocumentUri(authority, documentId)
            }
        val unsupportedStack = DocumentStack(unsupportedRoot, listOf(unsupportedDoc))
        val progressWithoutSupport =
            MutableJobProgress(
                id = "jobId2",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_COMPLETED,
                filename = "file2.txt",
                numFiles = 1,
                hasFailures = false,
                destination = unsupportedStack,
            )

        sendProgress(
            arrayListOf(progressWithSupport.toJobProgress(), progressWithoutSupport.toJobProgress())
        )

        openPanel()

        // Check first item (should show button after check completes)
        onView(allOf(withId(R.id.job_progress_item_expand), insideItem(progressWithSupport)))
            .perform(click())

        // Wait for the asynchronous check to complete and show the button.
        onView(isRoot())
            .perform(
                WaitUntilExists(
                    allOf(
                        withId(R.id.job_progress_item_show_in_folder),
                        insideItem(progressWithSupport),
                        isDisplayed(),
                    ),
                    timeoutMs = 2000L,
                )
            )

        // Check second item (should NOT show button)
        onView(allOf(withId(R.id.job_progress_item_expand), insideItem(progressWithoutSupport)))
            .perform(click())

        // Wait for the asynchronous check to complete and confirm support is NOT available.
        onView(isRoot())
            .perform(
                WaitUntilExists(
                    allOf(
                        hasDescendant(withText(containsString(progressWithoutSupport.filename))),
                        withTagValue(`is`(ShowInFolderState.UNSUPPORTED)),
                    ),
                    timeoutMs = 2000L,
                )
            )

        onView(
                allOf(
                    withId(R.id.job_progress_item_show_in_folder),
                    insideItem(progressWithoutSupport),
                )
            )
            .check(matches(not(isDisplayed())))
    }

    @Test
    fun testFailedItem() {
        val inProgress =
            MutableJobProgress(
                id = "in_progress_job",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_SET_UP,
                filename = "in_progress.txt",
                numFiles = 1,
                hasFailures = false,
                currentBytes = 40,
                requiredBytes = 100,
            )

        val failed =
            MutableJobProgress(
                id = "failed_job",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_COMPLETED,
                filename = "failed.txt",
                numFiles = 1,
                hasFailures = true,
            )

        sendProgress(arrayListOf(inProgress.toJobProgress()))
        assertTrue(bots.main.waitForJobProgressToolbarIconToAppear())
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator))
            .check(matches(withProgress(40)))
        onView(allOf(withIdInOptionsMenu(R.id.job_progress_toolbar_badge), isDisplayed()))
            .check(doesNotExist())

        sendProgress(arrayListOf(inProgress.toJobProgress(), failed.toJobProgress()))
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator))
            .check(matches(withProgress(70)))
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_badge)).check(matches(isDisplayed()))

        mActivityScenario!!.recreate()
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator))
            .check(matches(withProgress(70)))
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_badge)).check(matches(isDisplayed()))

        openPanel()
        onView(withText(R.string.copy_failed)).perform(click())
        onView(allOf(withId(R.id.job_progress_item_dismiss), isDisplayed())).perform(click())
        Espresso.pressBack()
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator))
            .check(matches(withProgress(40)))
        onView(allOf(withIdInOptionsMenu(R.id.job_progress_toolbar_badge), isDisplayed()))
            .check(doesNotExist())

        inProgress.hasFailures = true
        sendProgress(arrayListOf(inProgress.toJobProgress()))
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator))
            .check(matches(withProgress(40)))
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_badge)).check(matches(isDisplayed()))
    }

    @Test
    fun testShowDetailsForFailedItem() {
        val root = testFiles.getRoot(StubProvider.ROOT_0_ID)
        val doc = testFiles.docsHelper.findDocument(root.documentId, TestFilesRule.FILE_NAME_1)
        val uri = testFiles.getUriInRoot(StubProvider.ROOT_0_ID, TestFilesRule.FILE_NAME_2)!!
        val failed =
            MutableJobProgress(
                id = "failed_job",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_COMPLETED,
                filename = "failed.txt",
                numFiles = 1,
                hasFailures = true,
                failedDocs = arrayListOf(doc),
                failedUris = arrayListOf(uri),
                failedPaths = arrayListOf("failed/item.txt"),
            )
        sendProgress(arrayListOf(failed.toJobProgress()))

        // Click the see details button of the failed item.
        openPanel()
        onView(withText(containsString(failed.filename))).perform(click())
        onView(withId(R.id.job_progress_item_see_details)).perform(click())

        // A dialog should pop up with the failed path inside.
        onView(
                withText(
                    allOf(
                        containsString(doc.displayName),
                        containsString(uri.toString()),
                        containsString("item.txt"),
                    )
                )
            )
            .check(matches(isDisplayed()))
    }

    @Test
    fun testDismissAll() {
        val inProgress =
            MutableJobProgress(
                id = "in_progress_job",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_SET_UP,
                filename = "in_progress.txt",
                numFiles = 1,
                hasFailures = false,
                currentBytes = 40,
                requiredBytes = 100,
            )

        val succeeded =
            MutableJobProgress(
                id = "succeeded_job",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_COMPLETED,
                numFiles = 1,
                filename = "success.png",
                hasFailures = false,
            )

        val failed =
            MutableJobProgress(
                id = "failed_job",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_COMPLETED,
                numFiles = 1,
                filename = "failed.png",
                hasFailures = true,
            )
        sendProgress(arrayListOf(inProgress.toJobProgress()))

        // The dismiss all button should not appear if all jobs are in progress.
        openPanel()
        onView(allOf(withId(R.id.job_progress_panel_dismiss_all), isDisplayed()))
            .check(doesNotExist())
        Espresso.pressBack()

        sendProgress(
            arrayListOf(
                inProgress.toJobProgress(),
                succeeded.toJobProgress(),
                failed.toJobProgress(),
            )
        )

        // There are two jobs completed and one job at 40%, so the total progress is 80%.
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator))
            .check(matches(withProgress(80)))
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_badge)).check(matches(isDisplayed()))

        // Click dismiss all. Only the two completed jobs should disappear.
        openPanel()
        onView(withId(R.id.job_progress_panel_dismiss_all)).perform(RelaxedClickAction())
        onView(withText(containsString(succeeded.filename))).check(doesNotExist())
        onView(withText(containsString(failed.filename))).check(doesNotExist())
        onView(withText(containsString(inProgress.filename))).check(matches(isDisplayed()))

        // The button should also disappear afterwards.
        onView(allOf(withId(R.id.job_progress_panel_dismiss_all), isDisplayed()))
            .check(doesNotExist())

        // The total progress should now change to 40% as the two completed jobs are gone.
        Espresso.pressBack()
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator))
            .check(matches(withProgress(40)))
        onView(allOf(withIdInOptionsMenu(R.id.job_progress_toolbar_badge), isDisplayed()))
            .check(doesNotExist())

        // Update the in progress job to be completed.
        inProgress.state = Job.STATE_COMPLETED
        sendProgress(arrayListOf(inProgress.toJobProgress()))

        // When all tracked jobs are completed, dismiss all should also close the panel.
        openPanel()
        onView(withId(R.id.job_progress_panel_dismiss_all)).perform(RelaxedClickAction())
        onView(isRoot())
            .perform(
                WaitUntilDoesNotExist(
                    allOf(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator), isDisplayed()),
                    timeoutMs = 500L,
                )
            )
        onView(withId(R.id.job_progress_panel_title)).check(doesNotExist())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_TRASH_FLOW_RO)
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
    fun testOpenTrash() {
        // This test relies on the force_material3 config value being true in the out of process
        // FileOperationService, which we cannot easily force from the test.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.resources.getBoolean(R.bool.force_material3))

        bots.directory.selectDocument(TestFilesRule.FILE_NAME_1, 1)
        bots.main.clickToolbarItem(R.id.action_menu_move_to_trash)
        device!!.waitForIdle()

        openPanel()
        onView(withId(R.id.job_progress_item_title)).perform(click())
        onView(withId(R.id.job_progress_item_open_trash)).perform(click())

        // The panel should have been dismissed when we navigate.
        onView(withId(R.id.job_progress_item_title)).check(doesNotExist())
        // Verify that we're in the trash page.
        val trashWindowTitle = context.getString(R.string.root_trash)
        bots.main.assertWindowTitle(trashWindowTitle)
        bots.directory.waitForDocument(TestFilesRule.FILE_NAME_1)

        // Verify that filter chips are NOT shown
        onView(withId(R.id.search_chip_group)).check(matches(not(isDisplayed())))

        // Open panel again while in Trash
        openPanel()
        device!!.waitForIdle()
        onView(withId(R.id.job_progress_item_open_trash)).perform(click())

        // Verify we are still in Trash and chips are STILL not shown
        bots.main.assertWindowTitle(trashWindowTitle)
        onView(withId(R.id.search_chip_group)).check(matches(not(isDisplayed())))
    }

    @Test
    fun testActionMenuItem() {
        // Switch to selection mode to bring up the action menu.
        bots.directory.selectDocument(TestFilesRule.FILE_NAME_1, 1)
        onView(withIdInActionMenu(R.id.job_progress_toolbar_indicator)).check(doesNotExist())
        onView(withId(R.id.job_progress_panel_title)).check(doesNotExist())

        val progress =
            MutableJobProgress(
                id = "jobId1",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_SET_UP,
                filename = "file.txt",
                numFiles = 1,
                hasFailures = false,
                currentBytes = 4,
                requiredBytes = 10,
                msRemaining = 10000,
            )
        sendProgress(arrayListOf(progress.toJobProgress()))

        assertTrue(bots.main.waitForJobProgressToolbarIconToAppear())
        onView(withIdInActionMenu(R.id.job_progress_toolbar_indicator))
            .check(matches(withProgress(40)))

        // Make sure the options menu item got updated too.
        bots.directory.clearSelection()
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator))
            .check(matches(withProgress(40)))

        bots.directory.selectDocument(TestFilesRule.FILE_NAME_1, 1)
        progress.currentBytes = 10
        progress.state = Job.STATE_COMPLETED
        sendProgress(arrayListOf(progress.toJobProgress()))

        onView(withIdInActionMenu(R.id.job_progress_toolbar_indicator))
            .check(matches(withProgress(100)))
        openPanel()

        onView(withId(R.id.job_progress_panel_dismiss_all)).perform(RelaxedClickAction())
        onView(isRoot())
            .perform(
                WaitUntilDoesNotExist(
                    allOf(withIdInActionMenu(R.id.job_progress_toolbar_indicator), isDisplayed()),
                    timeoutMs = 500L,
                )
            )
        onView(withId(R.id.job_progress_panel_title)).check(doesNotExist())

        bots.directory.clearSelection()
        onView(withIdInOptionsMenu(R.id.job_progress_toolbar_indicator)).check(doesNotExist())
        onView(withId(R.id.job_progress_panel_title)).check(doesNotExist())
    }
}
