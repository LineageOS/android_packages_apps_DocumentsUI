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
import android.graphics.Point
import android.graphics.Rect
import android.platform.test.annotations.EnableFlags
import android.util.Size
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.widget.PopupWindow
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.R
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.testing.TestMenu
import com.android.documentsui.util.Material3Config.Companion.getRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify

@RunWith(AndroidJUnit4::class)
@SmallTest
// use_material3 flag is required to inflate the M3-specific XML in the class.
@EnableFlags(FLAG_USE_MATERIAL3)
class CustomPopupMenuTest {

    @get:Rule val overrideFlagsRule = OverrideFlagsRule()

    private lateinit var context: Context
    private lateinit var menu: Menu
    private lateinit var anchor: View
    private lateinit var customPopupMenu: CustomPopupMenu
    private lateinit var sizeHelper: PopupSizeHelper

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.setTheme(getRes(R.style.DocumentsTheme))
        context.theme.applyStyle(getRes(R.style.DocumentsDefaultTheme), false)

        menu = TestMenu.create(1, 2, 3)
        anchor = mock(View::class.java)
        customPopupMenu =
            CustomPopupMenu(context, menu, anchor, MenuType.Context(OffsetToAnchor(100, 100)))
    }

    @Test
    fun testInit() {
        val popup = customPopupMenu.getPopupWindow()
        assertNotNull(popup)
        assertTrue(popup!!.isOutsideTouchable)
        assertTrue(popup!!.overlapAnchor)
    }

    @Test
    fun testShowOverflowMenu() {
        val overflowMenu = CustomPopupMenu(context, menu, anchor, MenuType.Overflow)
        assertFalse(overflowMenu.getPopupWindow()!!.overlapAnchor)
        val mockPopupWindow = mock(PopupWindow::class.java)
        overflowMenu.setPopupWindowForTesting(mockPopupWindow)
        overflowMenu.show()
        verify(mockPopupWindow).showAsDropDown(eq(anchor), eq(0), eq(0), eq(Gravity.END))
    }

    @Test
    fun testAnchorDetached_dismisses() {
        val mockAnchor = mock(View::class.java)
        val captor = ArgumentCaptor.forClass(View.OnAttachStateChangeListener::class.java)

        val popup = CustomPopupMenu(context, menu, mockAnchor, MenuType.Overflow)
        verify(mockAnchor).addOnAttachStateChangeListener(captor.capture())

        val mockPopup = mock(PopupWindow::class.java)
        popup.setPopupWindowForTesting(mockPopup)

        captor.value.onViewDetachedFromWindow(mockAnchor)
        verify(mockPopup).dismiss()
    }

    @Test
    fun testPopupSizeHelper_topLeftQuadrant_popsDownwardRight() {
        // Trigger X = AnchorPoint.x + xOffset = 100 + 50 = 150 < 1000/2.
        // Trigger Y = AnchorPoint.y + yOffset = 100 + 50 = 150 < 1000/2.
        val offsetToAnchor = OffsetToAnchor(50, 50)
        val sizeHelper =
            PopupSizeHelper(
                anchorPoint,
                anchorSize,
                windowRect,
                MenuType.Context(offsetToAnchor),
                POPUP_MARGIN,
            )

        val maxSize = sizeHelper.calculateMaxPopupSize()

        // pop right -> maxWidth = windowRight - popupMargin - triggerX = 1000 - 10 - 150 = 840.
        // pop down -> maxHeight = windowBottom - popupMargin - triggerY = 1000 - 10 - 150 = 840.
        assertEquals(840, maxSize.width)
        assertEquals(840, maxSize.height)

        val finalOffsetLtr = sizeHelper.calculateFinalOffsetForContextMenu(popupSize, isRtl = false)

        // pop right -> popupX = 150. xOffset = 150 - 100 = 50.
        // pop down -> popupY = 150. yOffset = 150 - 100 = 50.
        assertEquals(50, finalOffsetLtr.x)
        assertEquals(50, finalOffsetLtr.y)

        val finalOffsetRtl = sizeHelper.calculateFinalOffsetForContextMenu(popupSize, isRtl = true)
        // popupX = 150. xOffset = 150 - 100 - 50 + 200 = 200.
        assertEquals(200, finalOffsetRtl.x)
        assertEquals(50, finalOffsetRtl.y)
    }

    @Test
    fun testPopupSizeHelper_topRightQuadrant_popsDownwardLeft() {
        // Trigger X = 100 + 600 = 700 >= 1000/2, Trigger Y = 100 + 50 = 150 < 1000/2.
        val offsetToAnchor = OffsetToAnchor(600, 50)
        val sizeHelper =
            PopupSizeHelper(
                anchorPoint,
                anchorSize,
                windowRect,
                MenuType.Context(offsetToAnchor),
                POPUP_MARGIN,
            )

        val maxSize = sizeHelper.calculateMaxPopupSize()

        // pop left -> maxWidth = 700 - 10 = 690.
        // pop down -> maxHeight = 1000 - 10 - 150 = 840.
        assertEquals(690, maxSize.width)
        assertEquals(840, maxSize.height)

        val finalOffsetLtr = sizeHelper.calculateFinalOffsetForContextMenu(popupSize, isRtl = false)

        // pop left -> popupX = 700 - 200 = 500. xOffset = 500 - 100 = 400.
        // pop down -> popupY = 150. yOffset = 150 - 100 = 50.
        assertEquals(400, finalOffsetLtr.x)
        assertEquals(50, finalOffsetLtr.y)

        val finalOffsetRtl = sizeHelper.calculateFinalOffsetForContextMenu(popupSize, isRtl = true)

        // popupX = 500. xOffset = 500 - 100 - 50 + 200 = 550.
        assertEquals(550, finalOffsetRtl.x)
        assertEquals(50, finalOffsetRtl.y)
    }

    @Test
    fun testPopupSizeHelper_bottomLeftQuadrant_popsUpwardRight() {
        // Trigger X = 100 + 50 = 150 < 1000/2, Trigger Y = 100 + 600 = 700 >= 1000/2.
        val offsetToAnchor = OffsetToAnchor(50, 600)
        val sizeHelper =
            PopupSizeHelper(
                anchorPoint,
                anchorSize,
                windowRect,
                MenuType.Context(offsetToAnchor),
                POPUP_MARGIN,
            )

        val maxSize = sizeHelper.calculateMaxPopupSize()

        // pop right -> maxWidth = 1000 - 10 - 150 = 840.
        // pop up -> maxHeight = 700 - 10 = 690.
        assertEquals(840, maxSize.width)
        assertEquals(690, maxSize.height)

        val finalOffsetLtr = sizeHelper.calculateFinalOffsetForContextMenu(popupSize, isRtl = false)

        // pop right -> popupX = 150. xOffset = 150 - 100 = 50.
        // pop up -> popupY = 700 - 200 = 500. yOffset = 500 - 100 = 400.
        assertEquals(50, finalOffsetLtr.x)
        assertEquals(400, finalOffsetLtr.y)

        val finalOffsetRtl = sizeHelper.calculateFinalOffsetForContextMenu(popupSize, isRtl = true)

        // popupX = 150. xOffset = 150 - 100 - 50 + 200 = 200.
        assertEquals(200, finalOffsetRtl.x)
        assertEquals(400, finalOffsetRtl.y)
    }

    @Test
    fun testPopupSizeHelper_bottomRightQuadrant_popsUpwardLeft() {
        // Trigger X = 100 + 700 = 700 >= 1000/2, Trigger Y = 100 + 600 = 700 < 1000/2
        val offsetToAnchor = OffsetToAnchor(600, 600)
        val sizeHelper =
            PopupSizeHelper(
                anchorPoint,
                anchorSize,
                windowRect,
                MenuType.Context(offsetToAnchor),
                POPUP_MARGIN,
            )

        val maxSize = sizeHelper.calculateMaxPopupSize()

        // pop left -> maxWidth = 700 - 10 = 690.
        // pop up -> maxHeight = 700 - 10 = 690.
        assertEquals(690, maxSize.width)
        assertEquals(690, maxSize.height)

        val finalOffsetLtr = sizeHelper.calculateFinalOffsetForContextMenu(popupSize, isRtl = false)

        // pop left -> popupX = 700 - 200 = 500. xOffset = 500 - 100 = 400.
        // pop up -> popupY = 700 - 200 = 500. yOffset = 500 - 100 = 400.
        assertEquals(400, finalOffsetLtr.x)
        assertEquals(400, finalOffsetLtr.y)

        val finalOffsetRtl = sizeHelper.calculateFinalOffsetForContextMenu(popupSize, isRtl = true)

        // popupX = 500. xOffset = 500 - 100 - 50 + 200 = 550.
        assertEquals(550, finalOffsetRtl.x)
        assertEquals(400, finalOffsetRtl.y)
    }

    @Test
    fun testPopupSizeHelper_calculateFinalOffsetForContextMenu_throwForOverflow() {
        val sizeHelper =
            PopupSizeHelper(anchorPoint, anchorSize, windowRect, MenuType.Overflow, POPUP_MARGIN)
        assertThrows(IllegalArgumentException::class.java) {
            sizeHelper.calculateFinalOffsetForContextMenu(popupSize, isRtl = false)
        }
    }

    @Test
    fun testPopupSizeHelper_calculateMaxPopupSize_overflowMenu() {
        val sizeHelper =
            PopupSizeHelper(anchorPoint, anchorSize, windowRect, MenuType.Overflow, POPUP_MARGIN)

        val maxSize = sizeHelper.calculateMaxPopupSize()

        // Overflow menu uses space strictly below the anchor.
        // popupY = anchorPoint.x + ANCHOR_HEIGHT = 100 + 50 = 150.
        // maxHeight = windowBottom - margin - popupY = 1000 - 10 - 150 = 840.
        assertEquals(1000 - 10 * 2, maxSize.width)
        assertEquals(840, maxSize.height)
    }

    companion object {
        val anchorPoint = Point(100, 100)
        val anchorSize = Size(50, 50)
        val windowRect = Rect(0, 0, 1000, 1000)
        val popupSize = Size(200, 200)
        const val POPUP_MARGIN = 10
    }
}
