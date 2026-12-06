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
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.R
import com.android.documentsui.testing.TestMenu
import com.android.documentsui.testing.TestMenuItem
import com.android.documentsui.util.Material3Config.Companion.getRes
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.spy
import org.mockito.kotlin.verify

@RunWith(AndroidJUnit4::class)
@SmallTest
class CustomPopupMenuAdapterTest {

    private lateinit var context: Context
    private lateinit var listener: CustomPopupMenuAdapter.OnItemClickListener

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.setTheme(getRes(R.style.DocumentsTheme))
        context.theme.applyStyle(getRes(R.style.DocumentsDefaultTheme), false)

        listener = mock(CustomPopupMenuAdapter.OnItemClickListener::class.java)
    }

    private fun populateItemsAndWait(adapter: CustomPopupMenuAdapter) {
        // Trigger populateMenuItems with a commit callback because the `submitList()` inside the
        // `populateMenuItems()` is asynchronous.
        val latch = CountDownLatch(1)
        adapter.populateMenuItems { latch.countDown() }
        val isCommitted = latch.await(1, TimeUnit.SECONDS)
        assertTrue(isCommitted)
    }

    @Test
    fun testItems() {
        // Create a menu with only 0 item in the default group (Menu.None).
        val menu = TestMenu.create(0)
        menu.findItem(0).title = "Item 0"

        // Construct menu items manually because we need to set the group id.
        val item1 = TestMenuItem.create(/* groupId= */ 11, /* id= */ 1)
        item1.title = "Item 1"
        val item2 = TestMenuItem.create(/* groupId= */ 22, /* id= */ 2)
        item2.title = "Item 2"
        item2.isVisible = false
        val item3 = TestMenuItem.create(/* groupId= */ 33, /* id= */ 3)
        item3.title = "Item 3"
        val item4 = TestMenuItem.create(/* groupId= */ 33, /* id= */ 4)
        item4.title = "Item 4"
        item4.isEnabled = false
        val item5 = TestMenuItem.create(/* groupId= */ 44, /* id= */ 5)
        item5.title = "Item 5"
        val item6 = TestMenuItem.create(/* groupId= */ 44, /* id= */ 6)
        item6.title = ""

        menu.addMenuItem(1, item1)
        menu.addMenuItem(2, item2)
        menu.addMenuItem(3, item3)
        menu.addMenuItem(4, item4)
        menu.addMenuItem(5, item5)
        menu.addMenuItem(6, item6)

        val adapter = CustomPopupMenuAdapter(menu, excludedIds = setOf(5), listener = listener)
        populateItemsAndWait(adapter)

        // Should exclude the invisible item2, excluded item5, and empty title item6.
        assertThat(adapter.itemCount).isEqualTo(4)
        val list = adapter.currentList
        list[0].apply {
            assertThat(this.itemId).isEqualTo(0)
            assertThat(this.title).isEqualTo("Item 0")
            assertTrue(this.isEnabled)
            assertFalse(this.showDivider)
        }
        list[1].apply {
            assertThat(this.itemId).isEqualTo(1)
            assertThat(this.title).isEqualTo("Item 1")
            assertTrue(this.isEnabled)
            assertTrue(this.showDivider)
        }
        list[2].apply {
            assertThat(this.itemId).isEqualTo(3)
            assertThat(this.title).isEqualTo("Item 3")
            assertTrue(this.isEnabled)
            assertTrue(this.showDivider)
        }
        list[3].apply {
            assertThat(this.itemId).isEqualTo(4)
            assertThat(this.title).isEqualTo("Item 4")
            assertFalse(this.isEnabled)
            assertFalse(this.showDivider)
        }
    }

    @Test
    fun testPopulateMenuItems_updatesMenu() {
        val menu = TestMenu.create(1, 2)
        menu.findItem(1).title = "Item 1"
        menu.findItem(2).title = "Item 2"

        val adapter = CustomPopupMenuAdapter(menu, emptySet(), listener)
        populateItemsAndWait(adapter)
        assertThat(adapter.itemCount).isEqualTo(2)

        // Add a new menu item.
        val item = TestMenuItem.create(/* groupId= */ 1, /* id= */ 3)
        item.title = "Item 3"
        menu.addMenuItem(3, item)
        // Remove an existing item.
        menu.removeItem(/* id= */ 2)

        populateItemsAndWait(adapter)

        // Verify that the adapter's list is updated to reflect the new state.
        val list = adapter.currentList
        assertThat(adapter.itemCount).isEqualTo(2)
        assertThat(list[0].itemId).isEqualTo(1)
        assertThat(list[1].itemId).isEqualTo(3)
    }

    @Test
    fun testViewHolder() {
        val itemView = spy(View(context))
        val menuContent = spy(View(context))
        val menuTitle = TextView(context)
        val menuShortcut = TextView(context)
        val menuDivider = View(context)
        `when`(itemView.findViewById<View>(R.id.menu_item_content)).thenReturn(menuContent)
        `when`(itemView.findViewById<View>(R.id.menu_item_title)).thenReturn(menuTitle)
        `when`(itemView.findViewById<View>(R.id.menu_item_shortcut)).thenReturn(menuShortcut)
        `when`(itemView.findViewById<View>(R.id.menu_item_divider)).thenReturn(menuDivider)

        val menuItemViewHolder = CustomPopupMenuAdapter.MenuItemViewHolder(itemView)
        // Test menu item 1: enabled and does not show a divider.
        val menuItem1 = TestMenuItem.create(1)
        val itemData1 =
            CustomPopupMenuAdapter.MenuItemData(
                itemId = menuItem1.itemId,
                title = "Item 1",
                isEnabled = true,
                shortcutChar = 'a',
                shortcutModifier = KeyEvent.META_CTRL_ON,
                showDivider = false,
                item = menuItem1,
            )
        menuItemViewHolder.bind(itemData1, listener)

        assertEquals(menuTitle.text, "Item 1")
        assertEquals(menuShortcut.text, "Ctrl+A")
        assertTrue(menuTitle.isEnabled)
        assertTrue(menuShortcut.isEnabled)
        assertTrue(menuContent.isEnabled)
        assertFalse(menuDivider.isVisible)
        val contentOnClickCaptor = ArgumentCaptor.forClass(View.OnClickListener::class.java)
        verify(menuContent).setOnClickListener(contentOnClickCaptor.capture())
        contentOnClickCaptor.value.onClick(itemView)
        verify(listener).onItemClick(menuItem1)

        // Clear all invocations before testing the next menu item.
        clearInvocations(menuContent)

        // Test menu item 2: disabled and show a divider.
        val menuItem2 = TestMenuItem.create(1)
        val itemData2 =
            CustomPopupMenuAdapter.MenuItemData(
                itemId = menuItem2.itemId,
                title = "Item 2",
                isEnabled = false,
                shortcutChar = '\b',
                shortcutModifier = KeyEvent.META_ALT_ON or KeyEvent.META_SHIFT_ON,
                showDivider = true,
                item = menuItem2,
            )
        menuItemViewHolder.bind(itemData2, listener)

        assertEquals(menuTitle.text, "Item 2")
        assertEquals(
            menuShortcut.text,
            "Alt+Shift+${context.getString(R.string.keyboard_key_backspace)}",
        )
        assertFalse(menuTitle.isEnabled)
        assertFalse(menuShortcut.isEnabled)
        assertFalse(menuContent.isEnabled)
        assertTrue(menuDivider.isVisible)
        verify(menuContent).setOnClickListener(null)
    }
}
