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

import android.content.Context
import android.content.Intent
import android.platform.test.annotations.EnableFlags
import android.view.MenuItem
import android.view.View
import android.widget.ActionMenuView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.base.DocumentStack
import com.android.documentsui.flags.Flags.FLAG_HOMESCREEN_FILE_OPERATIONS_CONTENTPROVIDER
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.flags.Flags.FLAG_VISUAL_SIGNALS_RO
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.services.FileOperationService
import com.android.documentsui.services.FileOperationService.ACTION_PROGRESS
import com.android.documentsui.services.FileOperationService.EXTRA_PROGRESS
import com.android.documentsui.services.Job
import com.android.documentsui.services.JobProgress
import com.android.documentsui.testing.MutableJobProgress
import com.android.documentsui.testing.TestActionHandler
import com.android.documentsui.util.Material3Config.Companion.getRes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

@SmallTest
@EnableFlags(FLAG_USE_MATERIAL3, FLAG_VISUAL_SIGNALS_RO)
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class JobPanelControllerTest {
    @get:Rule val setFlags = OverrideFlagsRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private lateinit var progressBar: ProgressBar
    private lateinit var badge: ImageView
    private lateinit var menuItem: MenuItem

    private lateinit var progressBar2: ProgressBar
    private lateinit var badge2: ImageView
    private lateinit var menuItem2: MenuItem

    private lateinit var viewModel: JobPanelViewModel
    private lateinit var controller: JobPanelController
    private var lastId = 0L

    private fun sendProgress(progress: ArrayList<JobProgress>, id: Long = lastId++) {
        var intent =
            Intent(ACTION_PROGRESS).apply {
                `package` = context.packageName
                putExtra("id", id)
                putParcelableArrayListExtra(EXTRA_PROGRESS, progress)
            }
        controller.onReceive(context, intent)
    }

    @Before
    fun setUp() {
        // The default progress bar only has an indeterminate state, so we need to style it to allow
        // determinate progress.
        progressBar =
            ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                id = getRes(R.id.job_progress_toolbar_indicator)
            }
        badge = ImageView(context).apply { id = getRes(R.id.job_progress_toolbar_badge) }
        val announcer =
            View(context).apply { id = getRes(R.id.job_progress_accessibility_announcer) }
        menuItem =
            ActionMenuView(context).menu.add("job_panel").apply {
                actionView =
                    FrameLayout(context).apply {
                        id = getRes(R.id.job_progress_toolbar_container)
                        addView(progressBar)
                        addView(badge)
                        addView(announcer)
                    }
            }

        progressBar2 =
            ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                id = getRes(R.id.job_progress_toolbar_indicator)
            }
        badge2 = ImageView(context).apply { id = getRes(R.id.job_progress_toolbar_badge) }
        val announcer2 =
            View(context).apply { id = getRes(R.id.job_progress_accessibility_announcer) }
        menuItem2 =
            ActionMenuView(context).menu.add("job_panel").apply {
                actionView =
                    FrameLayout(context).apply {
                        id = getRes(R.id.job_progress_toolbar_container)
                        addView(progressBar2)
                        addView(badge2)
                        addView(announcer2)
                    }
            }

        viewModel = JobPanelViewModel()
        controller = JobPanelController(context, TestActionHandler(), viewModel)
        controller.disableAnimation = true
        TestScope().launch(UnconfinedTestDispatcher()) { controller.observeViewModel() }
        controller.setOptionsMenuItem(menuItem)
        controller.setActionMenuItem(menuItem2)
    }

    @Test
    fun testSingleJob() {
        assertFalse(menuItem.isVisible())
        assertFalse(menuItem.isEnabled())

        val progress =
            MutableJobProgress(
                id = "jobId1",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_STARTED,
                numFiles = 1,
                hasFailures = false,
                currentBytes = 0,
                requiredBytes = 10,
                msRemaining = -1,
            )
        sendProgress(arrayListOf(progress.toJobProgress()))

        assertTrue(menuItem.isVisible())
        assertTrue(menuItem.isEnabled())
        assertEquals(0, progressBar.progress)

        progress.apply {
            state = Job.STATE_SET_UP
            currentBytes = 4
        }
        sendProgress(arrayListOf(progress.toJobProgress()))

        assertTrue(menuItem.isVisible())
        assertTrue(menuItem.isEnabled())
        assertEquals(40, progressBar.progress)

        progress.apply {
            state = Job.STATE_COMPLETED
            currentBytes = 10
        }
        sendProgress(arrayListOf(progress.toJobProgress()))

        assertTrue(menuItem.isVisible())
        assertTrue(menuItem.isEnabled())
        assertEquals(100, progressBar.progress)
    }

    @Test
    fun testMultipleJobs() {
        assertFalse(menuItem.isVisible())
        assertFalse(menuItem.isEnabled())

        val progress1 =
            MutableJobProgress(
                id = "jobId1",
                operationType = FileOperationService.OPERATION_MOVE,
                state = Job.STATE_STARTED,
                numFiles = 1,
                hasFailures = false,
                currentBytes = 0,
                requiredBytes = 10,
                msRemaining = -1,
            )
        val progress2 =
            MutableJobProgress(
                id = "jobId2",
                operationType = FileOperationService.OPERATION_DELETE,
                state = Job.STATE_STARTED,
                numFiles = 1,
                hasFailures = false,
                currentBytes = 0,
                requiredBytes = 50,
                msRemaining = -1,
            )
        sendProgress(arrayListOf(progress1.toJobProgress(), progress2.toJobProgress()))

        assertTrue(menuItem.isVisible())
        assertTrue(menuItem.isEnabled())
        assertEquals(0, progressBar.progress)

        progress1.apply {
            state = Job.STATE_SET_UP
            currentBytes = 4
        }
        sendProgress(arrayListOf(progress1.toJobProgress(), progress2.toJobProgress()))

        assertTrue(menuItem.isVisible())
        assertTrue(menuItem.isEnabled())
        assertEquals(20, progressBar.progress)

        progress1.apply {
            state = Job.STATE_COMPLETED
            currentBytes = 10
        }
        sendProgress(arrayListOf(progress1.toJobProgress(), progress2.toJobProgress()))

        assertTrue(menuItem.isVisible())
        assertTrue(menuItem.isEnabled())
        assertEquals(50, progressBar.progress)

        progress2.apply {
            state = Job.STATE_SET_UP
            currentBytes = 30
        }
        sendProgress(arrayListOf(progress1.toJobProgress(), progress2.toJobProgress()))

        assertTrue(menuItem.isVisible())
        assertTrue(menuItem.isEnabled())
        assertEquals(80, progressBar.progress)

        progress2.apply {
            state = Job.STATE_COMPLETED
            currentBytes = 40
        }
        sendProgress(arrayListOf(progress1.toJobProgress(), progress2.toJobProgress()))

        assertTrue(menuItem.isVisible())
        assertTrue(menuItem.isEnabled())
        assertEquals(100, progressBar.progress)
    }

    @Test
    fun testIndeterminateJobs() {
        val indeterminate =
            MutableJobProgress(
                id = "indeterminate",
                operationType = FileOperationService.OPERATION_MOVE,
                state = Job.STATE_SET_UP,
                numFiles = 1,
                hasFailures = false,
                currentBytes = -1,
                requiredBytes = -1,
                msRemaining = -1,
            )
        val determinate =
            MutableJobProgress(
                id = "determinate",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_SET_UP,
                numFiles = 1,
                hasFailures = false,
                currentBytes = 40,
                requiredBytes = 100,
                msRemaining = -1,
            )
        sendProgress(arrayListOf(indeterminate.toJobProgress()))

        assertTrue(menuItem.isVisible())
        assertTrue(progressBar.isIndeterminate)

        indeterminate.currentBytes = 0
        indeterminate.requiredBytes = 100
        sendProgress(arrayListOf(indeterminate.toJobProgress()))

        assertTrue(menuItem.isVisible())
        assertTrue(progressBar.isIndeterminate)

        sendProgress(arrayListOf(indeterminate.toJobProgress(), determinate.toJobProgress()))

        assertTrue(menuItem.isVisible())
        assertFalse(progressBar.isIndeterminate)
        assertEquals(20, progressBar.progress)
    }

    @Test
    fun onDestroy_unregistersReceiver() {
        // Create a mock context to verify interactions.
        val mockContext = mock<Context>()
        // The controller registers itself as a receiver in the init block.
        val controller = JobPanelController(mockContext, TestActionHandler(), JobPanelViewModel())
        // Call onDestroy, which should unregister the receiver.
        controller.onDestroy(mock())
        // Verify that unregisterReceiver was called on the context.
        verify(mockContext).unregisterReceiver(controller)
    }

    @Test
    fun testActionMenuItem() {
        val progress =
            MutableJobProgress(
                id = "jobId1",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_SET_UP,
                numFiles = 1,
                hasFailures = false,
                currentBytes = 4,
                requiredBytes = 10,
                msRemaining = -1,
            )
        sendProgress(arrayListOf(progress.toJobProgress()))

        assertTrue(menuItem.isVisible())
        assertTrue(menuItem.isEnabled())
        assertEquals(40, progressBar.progress)
        assertTrue(menuItem2.isVisible())
        assertTrue(menuItem2.isEnabled())
        assertEquals(40, progressBar2.progress)

        progress.apply {
            state = Job.STATE_COMPLETED
            currentBytes = 10
        }
        sendProgress(arrayListOf(progress.toJobProgress()))

        assertTrue(menuItem.isVisible())
        assertTrue(menuItem.isEnabled())
        assertEquals(100, progressBar.progress)
        assertTrue(menuItem2.isVisible())
        assertTrue(menuItem2.isEnabled())
        assertEquals(100, progressBar2.progress)
    }

    @Test
    @EnableFlags(FLAG_HOMESCREEN_FILE_OPERATIONS_CONTENTPROVIDER)
    fun testSkippedFiles_triggersAction() {
        val mockActionHandler = mock<ActionHandler>()
        val testController = JobPanelController(context, mockActionHandler, JobPanelViewModel())

        val progress =
            MutableJobProgress(
                id = "jobIdSkipped",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_COMPLETED,
                numFiles = 2,
                hasFailures = false,
                currentBytes = 10,
                requiredBytes = 10,
                msRemaining = -1,
            )
        val jobProgress = progress.toJobProgress()
        jobProgress.skippedFilesCount = 2

        var intent =
            Intent(ACTION_PROGRESS).apply {
                `package` = context.packageName
                putExtra("id", 100L)
                putParcelableArrayListExtra(EXTRA_PROGRESS, arrayListOf(jobProgress))
            }
        testController.onReceive(context, intent)

        verify(mockActionHandler).showFilesSkipped(FileOperationService.OPERATION_COPY, 2)
    }

    @Test
    @EnableFlags(FLAG_HOMESCREEN_FILE_OPERATIONS_CONTENTPROVIDER)
    fun testSkippedFiles_homescreenOperation_doesNotTriggerAction() {
        val mockActionHandler = mock<ActionHandler>()
        val testController = JobPanelController(context, mockActionHandler, JobPanelViewModel())

        val mockDocumentStack = mock<DocumentStack>()
        val progress =
            MutableJobProgress(
                id = "jobIdSkippedHomescreen",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_COMPLETED,
                numFiles = 2,
                hasFailures = false,
                currentBytes = 10,
                requiredBytes = 10,
                msRemaining = -1,
                homescreenDestination = mockDocumentStack,
            )
        val jobProgress = progress.toJobProgress()
        jobProgress.skippedFilesCount = 2

        var intent =
            Intent(ACTION_PROGRESS).apply {
                `package` = context.packageName
                putExtra("id", 101L)
                putParcelableArrayListExtra(EXTRA_PROGRESS, arrayListOf(jobProgress))
            }
        testController.onReceive(context, intent)

        verify(mockActionHandler, never()).showFilesSkipped(any(), any())
    }

    @Test
    fun testJobCompleted_setsAccessibilityAnnouncementOnAnnouncer() {
        val announcer =
            menuItem.actionView!!.findViewById<View>(
                getRes(R.id.job_progress_accessibility_announcer)
            )
        val progress =
            MutableJobProgress(
                id = "jobId1",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_COMPLETED,
                numFiles = 1,
                hasFailures = false,
                currentBytes = 10,
                requiredBytes = 10,
                msRemaining = -1,
            )
        sendProgress(arrayListOf(progress.toJobProgress()))

        val expectedStatus = context.getString(getRes(R.string.pasted_announcement))
        assertEquals(expectedStatus, announcer.contentDescription)
    }

    @Test
    fun testJobCompletedWithFailure_setsFailedAccessibilityAnnouncementOnAnnouncer() {
        val announcer =
            menuItem.actionView!!.findViewById<View>(
                getRes(R.id.job_progress_accessibility_announcer)
            )
        val progress =
            MutableJobProgress(
                id = "jobIdFailed",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_COMPLETED,
                numFiles = 1,
                hasFailures = true,
                currentBytes = 5,
                requiredBytes = 10,
                msRemaining = -1,
            )
        sendProgress(arrayListOf(progress.toJobProgress()))

        val expectedStatus = context.getString(getRes(R.string.paste_failed_announcement))
        assertEquals(expectedStatus, announcer.contentDescription)
    }

    @Test
    fun testJobDismissed_clearsFromCompletedJobIds() {
        val announcer =
            menuItem.actionView!!.findViewById<View>(
                getRes(R.id.job_progress_accessibility_announcer)
            )
        val progress =
            MutableJobProgress(
                id = "jobId1",
                operationType = FileOperationService.OPERATION_COPY,
                state = Job.STATE_COMPLETED,
                numFiles = 1,
                hasFailures = false,
                currentBytes = 10,
                requiredBytes = 10,
                msRemaining = -1,
            )
        sendProgress(arrayListOf(progress.toJobProgress()))
        assertEquals(
            context.getString(getRes(R.string.pasted_announcement)),
            announcer.contentDescription,
        )

        viewModel.dismissCompleted()
        announcer.contentDescription = null
        sendProgress(arrayListOf(progress.toJobProgress()))
        assertEquals(
            context.getString(getRes(R.string.pasted_announcement)),
            announcer.contentDescription,
        )
    }
}
