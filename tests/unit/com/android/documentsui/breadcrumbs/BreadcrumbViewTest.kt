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
package com.android.documentsui.breadcrumbs

import android.annotation.SuppressLint
import android.platform.test.annotations.EnableFlags
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.R
import com.android.documentsui.flags.Flags.FLAG_USE_SEARCH_V2_READ_ONLY
import com.android.documentsui.util.Material3Config.Companion.getRes
import com.google.common.truth.Truth.assertThat
import java.util.function.IntConsumer
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private class TestOnClickConsumer : IntConsumer {

    var acceptedValue = -1

    override fun accept(value: Int) {
        acceptedValue = value
    }
}

@EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY)
@RunWith(AndroidJUnit4::class)
@SmallTest
class BreadcrumbViewTest {

    private lateinit var view: BreadcrumbView

    @SuppressLint("InflateParams")
    @Before
    fun setUpTest() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        view = BreadcrumbView(context)
    }

    @Test
    fun testSetPath() {
        view.visibility = View.VISIBLE
        view.setPath(arrayOf("Root", "Folder01", "Folder02"))
        val testOnClickConsumer = TestOnClickConsumer()
        view.setClickConsumer(testOnClickConsumer)

        assertThat(view.performPathItemClick(0)).isTrue()
        assertThat(testOnClickConsumer.acceptedValue).isEqualTo(0)
        assertThat(view.performPathItemClick(1)).isTrue()
        assertThat(testOnClickConsumer.acceptedValue).isEqualTo(1)
        assertThat(view.performPathItemClick(2)).isTrue()
        assertThat(testOnClickConsumer.acceptedValue).isEqualTo(2)

        view.setPath(arrayOf("NewRoot"))
        assertThat(view.performPathItemClick(0)).isTrue()
        assertThat(testOnClickConsumer.acceptedValue).isEqualTo(0)
        assertThat(view.performPathItemClick(1)).isFalse()

        view.setPath(arrayOf())
        assertThat(view.performPathItemClick(0)).isFalse()
    }

    @Test
    fun testClear() {
        view.visibility = View.VISIBLE
        view.setPath(arrayOf("Root", "Folder01", "Folder02"))
        view.clear()
        assertThat(view.performPathItemClick(0)).isFalse()
    }

    @Test
    fun testUpdateTooltip_truncated() {
        view.visibility = View.VISIBLE
        // Set a narrow width to force truncation
        val width = 100
        view.layoutParams = FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.WRAP_CONTENT)
        // Use an extremely long text to ensure it exceeds any reasonable maxWidth
        val longText = "This is a very long text that should definitely be truncated".repeat(10)
        view.setPath(arrayOf(longText))
        // Force layout
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST),
        )
        view.layout(0, 0, width, view.measuredHeight)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        val pathContainer = view.findViewById<LinearLayout>(getRes(R.id.breadcrumb_path_holder))
        val textView = pathContainer.getChildAt(0) as TextView

        // Force a very small maxWidth to guarantee truncation regardless of device density
        textView.maxWidth = 10
        // Re-measure and layout after changing maxWidth
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST),
        )
        view.layout(0, 0, width, view.measuredHeight)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()

        assertThat(textView.tooltipText?.toString()).isEqualTo(longText)
    }

    @Test
    fun testUpdateTooltip_notTruncated() {
        view.visibility = View.VISIBLE
        // Set a wide width to avoid truncation
        val width = 2000
        view.layoutParams = FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.WRAP_CONTENT)
        val shortText = "Short"
        view.setPath(arrayOf(shortText))
        // Force layout
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST),
        )
        view.layout(0, 0, width, view.measuredHeight)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        val pathContainer = view.findViewById<LinearLayout>(getRes(R.id.breadcrumb_path_holder))
        val textView = pathContainer.getChildAt(0) as TextView
        assertThat(textView.tooltipText).isNull()
    }
}
