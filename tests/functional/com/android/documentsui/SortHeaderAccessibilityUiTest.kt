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

import android.app.UiAutomation
import android.view.accessibility.AccessibilityEvent
import androidx.test.filters.LargeTest
import androidx.test.uiautomator.By
import com.android.documentsui.files.FilesActivity
import com.android.documentsui.sorting.SortDimension
import com.android.documentsui.sorting.SortModel
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Functional UI test to verify accessibility and TalkBack announcements for the sort table header
 * cells.
 */
@LargeTest
class SortHeaderAccessibilityUiTest : ActivityTestJunit4<FilesActivity>() {

    @Before
    fun setUpTest() {
        bots.roots.closeDrawer()
    }

    @Test
    fun testHeaderCellAccessibility_onFirstToggle() {
        bots.main.switchToListMode()

        // Assume table header layout is present on the screen.
        val targetPkg = context!!.packageName
        val tableHeader = device!!.findObject(By.res("$targetPkg:id/table_header"))
        assumeTrue(
            "Skipping test: Table header is not visible on this device/screen configuration.",
            tableHeader != null,
        )

        // Remove sorting state from Size.
        // This ensures sorting is toggled on Size for the first time.
        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_TITLE, SortDimension.SORT_DIRECTION_ASCENDING)

        runAccessibilityToggleTest(
            expectAnnouncement = true,
            sortDirection = SortDimension.SORT_DIRECTION_ASCENDING,
            expectedText = context!!.getString(R.string.sort_direction_ascending).lowercase(),
        )
    }

    @Test
    fun testHeaderCellAccessibility_onSubsequentToggle() {
        bots.main.switchToListMode()

        // Assume table header layout is present on the screen.
        val targetPkg = context!!.packageName
        val tableHeader = device!!.findObject(By.res("$targetPkg:id/table_header"))
        assumeTrue(
            "Skipping test: Table header is not visible on this device/screen configuration.",
            tableHeader != null,
        )

        // Ensure the file list is already sorted by size before test commences.
        bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_SIZE, SortDimension.SORT_DIRECTION_ASCENDING)

        runAccessibilityToggleTest(
            expectAnnouncement = false,
            sortDirection = SortDimension.SORT_DIRECTION_DESCENDING,
            expectedText = context!!.getString(R.string.sort_direction_descending).lowercase(),
        )
    }

    // We must suppress the deprecation warning for TYPE_ANNOUNCEMENT here.
    // Although the Android framework has deprecated this specific event type,
    // we still need to explicitly listen for it to verify that our
    // `announceForAccessibility` workaround behaves correctly.
    @Suppress("DEPRECATION")
    private fun runAccessibilityToggleTest(
        expectAnnouncement: Boolean,
        sortDirection: Int,
        expectedText: String,
    ) {
        val capturedAnnouncements = CopyOnWriteArrayList<String>()

        automation!!.setOnAccessibilityEventListener(
            object : UiAutomation.OnAccessibilityEventListener {
                override fun onAccessibilityEvent(event: AccessibilityEvent) {
                    if (event.eventType == AccessibilityEvent.TYPE_ANNOUNCEMENT) {
                        for (text in event.text) {
                            capturedAnnouncements.add(text.toString())
                        }
                    }
                }
            }
        )

        try {
            bots.sort.sortBy(SortModel.SORT_DIMENSION_ID_SIZE, sortDirection)

            var foundTargetAnnouncement = false
            for (announcement in capturedAnnouncements) {
                if (announcement.lowercase().contains(expectedText)) {
                    foundTargetAnnouncement = true
                    break
                }
            }

            if (expectAnnouncement) {
                assertTrue(
                    "Expected to receive an accessibility announcement for '$expectedText'",
                    foundTargetAnnouncement,
                )
            } else {
                assertFalse(
                    "Expected NOT to receive an explicit TYPE_ANNOUNCEMENT for '$expectedText'",
                    foundTargetAnnouncement,
                )
            }

            // Verify the contentDescription is set on the arrow child
            val targetPkg = context!!.packageName
            val sizeHeader = device!!.findObject(By.res("$targetPkg:id/size"))
            assertNotNull("Size header cell should be present", sizeHeader)

            val sortArrow = sizeHeader.findObject(By.res("$targetPkg:id/sort_arrow"))
            assertNotNull("Sort arrow should be visible inside Size cell after sorting", sortArrow)

            val contentDescription = sortArrow.contentDescription
            assertTrue(
                "Content description of sort_arrow should contain '$expectedText'",
                contentDescription != null && contentDescription.lowercase().contains(expectedText),
            )
        } finally {
            // clear listener
            automation!!.setOnAccessibilityEventListener(null)
        }
    }
}
