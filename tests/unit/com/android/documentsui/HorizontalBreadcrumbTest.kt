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

import android.content.Context
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.RootInfo
import com.android.documentsui.base.State
import com.android.documentsui.util.Material3Config.Companion.getRes
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SmallTest
class HorizontalBreadcrumbTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
    }

    @Test
    fun testBreadcrumbHolder_updateTooltip_truncated() {
        val width = 100
        val textView =
            TextView(context).apply {
                ellipsize = TextUtils.TruncateAt.END
                setSingleLine(true)
                layoutParams = ViewGroup.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT)
                id = getRes(R.id.breadcrumb_text)
            }
        val longText = "This is a very long text that should definitely be truncated"
        textView.text = longText
        val itemView = LinearLayout(context).apply { addView(textView) }
        val holder = BreadcrumbHolder(itemView)
        // Force layout
        textView.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST),
        )
        textView.layout(0, 0, width, textView.measuredHeight)
        holder.updateTooltipInternal()
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).waitForIdle()
        assertThat(textView.tooltipText?.toString()).isEqualTo(longText)
    }

    @Test
    fun testBreadcrumbHolder_updateTooltip_notTruncated() {
        val width = 2000
        val textView =
            TextView(context).apply {
                ellipsize = TextUtils.TruncateAt.END
                setSingleLine(true)
                layoutParams = ViewGroup.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT)
                id = getRes(R.id.breadcrumb_text)
            }
        val shortText = "Short"
        textView.text = shortText
        val itemView = LinearLayout(context).apply { addView(textView) }
        val holder = BreadcrumbHolder(itemView)
        // Force layout
        textView.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST),
        )
        textView.layout(0, 0, width, textView.measuredHeight)
        holder.updateTooltipInternal()
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).waitForIdle()
        assertThat(textView.tooltipText).isNull()
    }

    @Test
    fun testShow_rapidToggle_doesNotCrash() {
        val state = State()
        val env =
            object : NavigationViewManager.Environment {
                @Deprecated("Deprecated in Java")
                override fun getCurrentRoot(): RootInfo = RootInfo().apply { title = "Root" }

                override fun getDrawerTitle(): String = "Title"

                @Deprecated("Deprecated in Java")
                override fun refreshCurrentRootAndDirectory(animation: Int) {}

                override fun isSearchExpanded(): Boolean = false
            }

        val breadcrumb = HorizontalBreadcrumb(context)
        breadcrumb.setup(env, state) {}

        val doc1 = DocumentInfo().apply { displayName = "Folder 1" }
        val doc2 = DocumentInfo().apply { displayName = "Folder 2" }
        state.stack.push(doc1)

        // Perform rapid toggle of show(true) / show(false) with layout passes and stack changes
        for (i in 0..50) {
            breadcrumb.show(true)
            breadcrumb.measure(
                View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY),
            )
            breadcrumb.layout(0, 0, 1000, 100)
            breadcrumb.show(false)

            state.stack.push(doc2)
            breadcrumb.show(true)
            breadcrumb.show(false)
            state.stack.pop()
        }

        breadcrumb.show(true)
        assertThat(breadcrumb.visibility).isEqualTo(View.VISIBLE)
    }
}
