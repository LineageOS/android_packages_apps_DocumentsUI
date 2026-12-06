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
import android.util.Size
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.PopupWindow
import androidx.annotation.VisibleForTesting
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.android.documentsui.R

/**
 * The offset relative to the anchor view, it's always the distance between the start of the anchor
 * and the start of the popup regardless of LTR or RTL.
 * * LTR: it's the distance between the left edge of the 2 views.
 * * RTL: it's the distance between the right edge of the 2 views.
 *
 * <p>A positive xOffset always push the popup to the right of the anchor view regardless of LTR or
 * RTL.
 */
data class OffsetToAnchor(val x: Int, val y: Int)

/**
 * The type of the custom popup menu.
 * * Overflow menu: the 3-dot menu, usually triggered from the toolbar's 3-dot button.
 * * Context menu: the context menu triggered at a certain view with the specified `offsetToAnchor`.
 *   The final offset might change depends on the pop direction.
 *
 * <p>Note: the Overflow menu doesn't support `offsetToAnchor` because the menu is always displayed
 * below the anchor view, the end of the popup aligns with the end of the anchor.
 */
sealed class MenuType {
    object Overflow : MenuType()

    data class Context(val offsetToAnchor: OffsetToAnchor) : MenuType()
}

/**
 * A custom popup menu that uses a RecyclerView to display menu items from [menu] at the [anchor]
 * view, with a given [menuType]. The item ids in [excludedIds] will not show from the [menu].
 *
 * <p>This allows for precise control over menu item height and overall styling.
 */
class CustomPopupMenu
@JvmOverloads
constructor(
    private val context: Context,
    menu: Menu,
    private val anchor: View,
    private val menuType: MenuType,
    excludedIds: Set<Int> = emptySet(),
) {

    private var popupWindow: PopupWindow? = null
    private val popupWindowMargin =
        context.resources.getDimensionPixelSize(R.dimen.menu_container_margin)
    private var menuItemClickListener: MenuItem.OnMenuItemClickListener? = null
    // popup_menu_container only has one view, so the inflated view is that view itself.
    private val recyclerView: RecyclerView =
        LayoutInflater.from(context).inflate(R.layout.popup_menu_container, /* root= */ null)
            as RecyclerView
    private val adapter: CustomPopupMenuAdapter
    private val sizeHelper =
        PopupSizeHelper(
            getAnchorPoint(),
            Size(anchor.width, anchor.height),
            getWindowRect(),
            menuType,
            popupWindowMargin,
        )

    init {
        recyclerView.layoutManager = LinearLayoutManager(context)

        adapter =
            CustomPopupMenuAdapter(
                menu,
                excludedIds,
                object : CustomPopupMenuAdapter.OnItemClickListener {
                    override fun onItemClick(item: MenuItem) {
                        dismiss()

                        // Menu items added from the [ApprovedDocMenuController] and 3-dot menu
                        // items have item level handler bound, we will try to execute that first,
                        // if there's nothing bound (returning false), then we run our own
                        // onMenuItemClick handler.
                        if (!menu.performIdentifierAction(item.itemId, 0)) {
                            menuItemClickListener?.onMenuItemClick(item)
                        }
                    }
                },
            )
        recyclerView.adapter = adapter

        popupWindow =
            PopupWindow(
                    recyclerView,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    true,
                )
                .apply {
                    elevation = context.resources.getDimension(R.dimen.menu_container_elevation)
                    val background = context.getDrawable(R.drawable.popup_menu_container_background)
                    setBackgroundDrawable(background)
                    isOutsideTouchable = true
                    overlapAnchor =
                        when (menuType) {
                            is MenuType.Overflow -> false
                            is MenuType.Context -> true
                        }
                    setOnDismissListener { popupWindow = null }
                }

        // Dismiss the popup window when the anchor view is detached from the window, e.g. when the
        // popup window shows and the window size changes (which destroy the old anchor), we want to
        // dismiss the window.
        anchor.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {}

                override fun onViewDetachedFromWindow(v: View) {
                    dismiss()
                }
            }
        )
    }

    fun setOnMenuItemClickListener(listener: MenuItem.OnMenuItemClickListener?) {
        menuItemClickListener = listener
    }

    /** Show menu popup window with the [menuType] at the [anchor] view. */
    fun show() {
        populateItemsAndSetSize { popupSize ->
            when (menuType) {
                is MenuType.Overflow -> {
                    // Given the 3-dot menu is so close to the window edge, we always enforce
                    // Gravity.END to make sure the popup window's right side aligns with the
                    // trigger button's right side, so that the popup window's right side won't
                    // overlap with the app window.
                    popupWindow?.showAsDropDown(anchor, 0, 0, Gravity.END)
                    // Note: no complex calculation needed for the offset because overflow menu is
                    // always showing below the anchor view, if there's no enough space it will just
                    // show scrollbar.
                }

                is MenuType.Context -> {
                    // Context menu can be triggered towards different directions based on the
                    // triggering position, e.g. to right downwards or to left upwards. We need to
                    // use the initial `offsetToAnchor` to determine its pop direction and calculate
                    // the top-left corner point offset depends on the direction.
                    val offset =
                        sizeHelper.calculateFinalOffsetForContextMenu(
                            popupSize,
                            anchor.layoutDirection == View.LAYOUT_DIRECTION_RTL,
                        )
                    popupWindow?.showAsDropDown(anchor, offset.x, offset.y)
                }
            }
        }
    }

    private fun populateItemsAndSetSize(callback: (Size) -> Unit) {
        // ListAdapter submit list asynchronously, need to measure content after update commits.
        adapter.populateMenuItems {
            val maxPopupSize = sizeHelper.calculateMaxPopupSize()
            recyclerView.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )

            val popupWidth = minOf(recyclerView.measuredWidth, maxPopupSize.width)
            val popupHeight = minOf(recyclerView.measuredHeight, maxPopupSize.height)
            popupWindow?.width = popupWidth
            popupWindow?.height = popupHeight

            // Race condition: manual measurement above breaks the normal request layout flow
            // sometimes,
            // cuasuing not all items are rendered in RecyclerView. We must request layout again so
            // the
            // RecyclerView actually binds the newly added items during the next frame.
            recyclerView.requestLayout()

            callback(Size(popupWidth, popupHeight))
        }
    }

    /**
     * When the `menu` (passed via constructor) is updated in-place outside, call this method to
     * update the internal RecyclerView with the new items and update the window width and height
     * accordingly based on the new content.
     */
    fun updateMenu() {
        popupWindow?.let { window ->
            // The newly added item will cause recycler view height change, we need to
            // re-calculate its size and update the window size and position accordingly.
            populateItemsAndSetSize { popupSize ->
                if (!window.isShowing) {
                    return@populateItemsAndSetSize
                }

                when (menuType) {
                    is MenuType.Overflow -> {
                        window.update(anchor, popupSize.width, popupSize.height)
                    }
                    is MenuType.Context -> {
                        val offset =
                            sizeHelper.calculateFinalOffsetForContextMenu(
                                popupSize,
                                anchor.layoutDirection == View.LAYOUT_DIRECTION_RTL,
                            )
                        window.update(anchor, offset.x, offset.y, popupSize.width, popupSize.height)
                    }
                }
            }
        }
    }

    fun dismiss() {
        popupWindow?.dismiss()
    }

    /** Get the visible app window boundary in screen coordinates. */
    private fun getWindowRect(): Rect {
        val windowRect = Rect()
        anchor.getWindowVisibleDisplayFrame(windowRect)
        return windowRect
    }

    /** Get the anchor's top-left coordinates on the screen. */
    private fun getAnchorPoint(): Point {
        val anchorLoc = IntArray(2)
        anchor.getLocationOnScreen(anchorLoc)
        return Point(anchorLoc[0], anchorLoc[1])
    }

    @VisibleForTesting
    fun getPopupWindow(): PopupWindow? {
        return popupWindow
    }

    @VisibleForTesting
    fun setPopupWindowForTesting(popup: PopupWindow) {
        popupWindow = popup
    }
}

/** Isolate all size relate calculations into this helper class to make it view-agnostic. */
class PopupSizeHelper(
    private val anchorPoint: Point,
    private val anchorSize: Size,
    private val windowRect: Rect,
    private val menuType: MenuType,
    private val popupWindowMargin: Int,
) {

    /**
     * Calculate the max popup window size based on the app window size and the enforced margin,
     * while taking the pop direction into consideration.
     */
    fun calculateMaxPopupSize(): Size {
        when (menuType) {
            is MenuType.Overflow -> {
                val maxWidth = windowRect.width() - popupWindowMargin * 2
                val popupY = anchorPoint.y + anchorSize.height
                // Overflow menu is always pop downward, only use the space available strictly below
                // the anchor.
                val maxHeight = windowRect.bottom - popupWindowMargin - popupY
                return Size(maxWidth, maxHeight)
            }

            is MenuType.Context -> {
                val triggerX = anchorPoint.x + menuType.offsetToAnchor.x
                val triggerY = anchorPoint.y + menuType.offsetToAnchor.y

                // Split the screen into 4 quadrants and determine the available space based on
                // which direction it pops up towards to.
                val centerX = windowRect.centerX()
                val centerY = windowRect.centerY()

                val maxWidth =
                    if (triggerX < centerX) {
                        // Left half -> pop to right, available width is on the right side of the
                        // triggering point.
                        windowRect.right - popupWindowMargin - triggerX
                    } else {
                        // Right half -> pop to left, available width is on the left side of the
                        // triggering point.
                        triggerX - windowRect.left - popupWindowMargin
                    }

                val maxHeight =
                    if (triggerY < centerY) {
                        // Top half -> pop downward, available height is below the triggering point.
                        windowRect.bottom - popupWindowMargin - triggerY
                    } else {
                        // Top half -> pop upward, available height is above the triggering point.
                        triggerY - windowRect.top - popupWindowMargin
                    }

                return Size(maxWidth, maxHeight)
            }
        }
    }

    /**
     * Calculate the final offset of the context menu popup window relative to the anchor. The popup
     * can pop towards different directions. We need to use the initial `offsetToAnchor` as one of
     * the 4 corner points based on the direction and calculate the final top-left point of the
     * popup window relative to the anchor.
     */
    fun calculateFinalOffsetForContextMenu(popupSize: Size, isRtl: Boolean): OffsetToAnchor {
        if (menuType !is MenuType.Context) {
            throw IllegalArgumentException("This method can only be called with Context menu.")
        }

        val triggerX = anchorPoint.x + menuType.offsetToAnchor.x
        val triggerY = anchorPoint.y + menuType.offsetToAnchor.y

        // Split the screen into 4 quadrants and determine the pop direction based on which
        // quadrant the triggering point belongs to. We are not shifting the triggering point,
        // this makes sure the popup window always has one corner align with the triggering
        // point.
        val centerX = windowRect.centerX()
        val centerY = windowRect.centerY()
        val popupX =
            if (triggerX < centerX) {
                // Left half -> pop to right.
                triggerX
            } else {
                // Right half -> pop to left.
                triggerX - popupSize.width
            }

        val popupY =
            if (triggerY < centerY) {
                // Top half -> pop downward.
                triggerY
            } else {
                // Bottom half -> pop upward.
                triggerY - popupSize.height
            }

        val xOffset =
            if (isRtl) {
                // In RTL, X coordinate is still the physical left edge (view end) coordinate, the
                // xOffset is the distance between the right edge (view start) of the popup and
                // the right edge (view start) of the anchor.
                // * (anchorX + anchorWidth) is the right edge of the anchor.
                // * (anchorX + anchorWidth) + xOffset is the right edge of the popup.
                // * (anchorX + anchorWidth) + xOffset - popupWidth is the left edge of the popup.
                // So xOffset = popupX - (anchorX + anchorWidth) + popupWidth.
                popupX - anchorPoint.x - anchorSize.width + popupSize.width
            } else {
                popupX - anchorPoint.x
            }

        return OffsetToAnchor(xOffset, popupY - anchorPoint.y)
    }
}
