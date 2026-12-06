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

package com.android.documentsui.ui.menu

import android.content.Context
import android.os.Build
import android.view.MenuItem
import android.view.View
import androidx.annotation.IdRes
import androidx.appcompat.widget.ActionMenuView
import androidx.appcompat.widget.Toolbar
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.R
import com.android.documentsui.testing.TestMenu
import com.android.documentsui.util.Material3Config.Companion.getRes
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.kotlin.spy

@RunWith(AndroidJUnit4::class)
@SmallTest
class PopupMenuControllerTest {

    private lateinit var context: Context
    private lateinit var controller: PopupMenuController
    private lateinit var listener: MenuItem.OnMenuItemClickListener

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.setTheme(getRes(R.style.DocumentsTheme))
        context.getTheme().applyStyle(getRes(R.style.DocumentsDefaultTheme), false)

        controller = PopupMenuController(context)
        listener = mock(MenuItem.OnMenuItemClickListener::class.java)
    }

    @Test
    fun testInjectOverflowMenuToToolbar_bindClickListener() {
        val toolbar = mock(Toolbar::class.java)
        val actionMenuView = mock(ActionMenuView::class.java)
        val overflowButton = mock(View::class.java)

        val overflowDesc =
            context.getString(androidx.appcompat.R.string.abc_action_menu_overflow_description)
        `when`(overflowButton.getContentDescription()).thenReturn(overflowDesc)

        `when`(toolbar.getChildCount()).thenReturn(1)
        `when`(toolbar.getChildAt(0)).thenReturn(actionMenuView)
        `when`(actionMenuView.getChildCount()).thenReturn(1)
        `when`(actionMenuView.getChildAt(0)).thenReturn(overflowButton)

        controller.injectOverflowMenuToToolbar(toolbar, listener) { true }

        // Assert the custom click listener is injected.
        verify(overflowButton).setOnClickListener(any())
    }

    @Test
    // on Android S, `spy(Toolbar(context))` below throws an error for missing
    // "android/window/OnBackInvokedCallback".
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    fun testFindsExcludedIds() {
        // Use a real Toolbar here because we call `addView` below, there's no way to mock the
        // getParent() call.
        val toolbar = spy(Toolbar(context))
        val anchor = View(context)
        // Use generated view IDs instead of plain number to make sure we can use the IDs to call
        // findViewBy() below (type checking).
        @IdRes val item1Id = View.generateViewId()
        @IdRes val item2Id = View.generateViewId()
        @IdRes val item3Id = View.generateViewId()
        @IdRes val item4Id = View.generateViewId()
        val menu = TestMenu.create(item1Id, item2Id, item3Id, item4Id)
        `when`(toolbar.menu).thenReturn(menu)

        // Item 1: On bar via findViewById - should be excluded.
        val itemView1 = View(context)
        itemView1.id = item1Id
        toolbar.addView(itemView1)

        // Item 2: On bar via actionView (in ActionMenuView) - should be excluded.
        val item2 = menu.findItem(item2Id)
        val actionView2 = View(context)
        item2.setActionView(actionView2)
        val actionViewWrapper = ActionMenuView(context)
        actionViewWrapper.addView(actionView2)
        toolbar.addView(actionViewWrapper)

        // Item 3: On bar via actionView (direct child) - should be excluded.
        val item3 = menu.findItem(item3Id)
        val actionView3 = View(context)
        item3.setActionView(actionView3)
        toolbar.addView(actionView3)

        // Item 4: Not on bar - should not be excluded.

        val excludeIds = controller.findMenuItemsIdsOnToolbar(toolbar, anchor)
        // Items 1,2,3 are on bar, so they should be excluded from the popup.
        assertThat(excludeIds).containsExactly(item1Id, item2Id, item3Id)
    }
}
