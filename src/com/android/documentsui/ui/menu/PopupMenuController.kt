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
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.annotation.VisibleForTesting
import androidx.appcompat.widget.ActionMenuView
import androidx.appcompat.widget.Toolbar
import androidx.core.view.get
import androidx.core.view.isVisible
import androidx.core.view.size
import java.util.WeakHashMap

/**
 * Controller for managing custom popup menus. It tracks the active popup and ensures it's dismissed
 * when required (e.g., activity destruction).
 */
class PopupMenuController(private val context: Context) {

    private var activePopupMenu: CustomPopupMenu? = null

    /**
     * Track if the toolbar (View)'s overflow menu button has been injected or not, this is to avoid
     * the unnecessary re-bind.
     */
    private val injectedToolbars = WeakHashMap<View, Boolean>()

    companion object {
        private const val TAG = "PopupMenuController"
    }

    /** Dismisses the currently active popup menu if any. */
    fun dismissActivePopupMenu() {
        activePopupMenu?.dismiss()
        activePopupMenu = null
    }

    /**
     * Shows a custom context menu for the given [menu] with the [x] and [y] offsets relative to
     * [anchor].
     */
    fun showContextMenu(
        menu: Menu,
        anchor: View,
        x: Int,
        y: Int,
        listener: MenuItem.OnMenuItemClickListener,
    ) {
        dismissActivePopupMenu()
        val popup = CustomPopupMenu(context, menu, anchor, MenuType.Context(OffsetToAnchor(x, y)))
        popup.setOnMenuItemClickListener(listener)
        activePopupMenu = popup
        popup.show()
    }

    /**
     * Shows a custom overflow menu using [CustomPopupMenu]. Filters out items that are already
     * visible as actions in the [toolbar].
     */
    private fun showCustomOverflowMenu(
        menu: Menu,
        anchor: View,
        toolbar: Toolbar,
        listener: MenuItem.OnMenuItemClickListener,
    ) {
        dismissActivePopupMenu()
        // The system toolbar shows some menu items on the bar and the remaining items in the
        // overflow dropdown. To replicate the same behavior, we need to find out which items are
        // already on the toolbar, and exclude them from the custom overflow dropdown.
        val excludedIds = findMenuItemsIdsOnToolbar(toolbar, anchor)

        val popup = CustomPopupMenu(context, menu, anchor, MenuType.Overflow, excludedIds)
        popup.setOnMenuItemClickListener(listener)
        activePopupMenu = popup
        popup.show()
    }

    /**
     * Inject the custom overflow menu to the given [toolbar]: find the overflow button rendered by
     * the toolbar and inject the custom click listener [clickListener]. When the overflow menu
     * button is clicked, it can display our custom overflow menu dropdown. An optional callback
     * [onPrepareOptionsMenu] is also supported which will be triggered before showing the custom
     * menu popup.
     */
    fun injectOverflowMenuToToolbar(
        toolbar: Toolbar,
        clickListener: MenuItem.OnMenuItemClickListener,
        onPrepareOptionsMenu: () -> Boolean,
    ) {
        // Avoid re-binding the click listener. This is based on the fact that if the toolbar
        // is not changed, the 3-dot menu button won't be changed either, so no need to re-bind
        // the touch listener.
        if (injectedToolbars[toolbar] == true) {
            return
        }
        val overflowButton = findOverflowButton(toolbar)
        if (overflowButton != null) {
            Log.d(TAG, "Custom popup menu applied for $toolbar")
            injectedToolbars[toolbar] = true
            overflowButton.setOnClickListener { v ->
                // The system built-in options menu (overflow menu) will call activity's
                // onPrepareOptionsMenu() by default when the 3-dot menu button is clicked, we
                // need to replicate the same behavior by accepting the callback parameter from
                // the activity.
                onPrepareOptionsMenu()
                showCustomOverflowMenu(toolbar.menu, v, toolbar, clickListener)
            }
        }
    }

    private fun findOverflowButton(toolbar: Toolbar): View? {
        val overflowDesc =
            context.getString(androidx.appcompat.R.string.abc_action_menu_overflow_description)
        for (i in 0 until toolbar.childCount) {
            val child = toolbar.getChildAt(i)
            if (child is ActionMenuView) {
                for (j in 0 until child.childCount) {
                    val innerChild = child.getChildAt(j)
                    // The overflow menu button's class is private, so we can't use the class to
                    // check its instance type, hence with the content description here.
                    if (innerChild.contentDescription?.toString() == overflowDesc) {
                        return innerChild
                    }
                }
            }
        }
        return null
    }

    @VisibleForTesting
    fun findMenuItemsIdsOnToolbar(toolbar: Toolbar, overflowButton: View): Set<Int> {
        val menu = toolbar.menu ?: return emptySet()
        val itemIds = mutableSetOf<Int>()

        for (i in 0 until menu.size) {
            val item = menu[i]
            if (!item.isVisible) continue

            if (isItemOnBar(toolbar, item, overflowButton)) {
                itemIds.add(item.itemId)
            }
        }
        return itemIds
    }

    private fun isItemOnBar(toolbar: Toolbar, item: MenuItem, overflowButton: View): Boolean {
        // If the item's action view exists, the action view itself will show on the bar instead of
        // the menu item view.
        if (item.actionView != null && isActionViewOnBar(toolbar, item.actionView!!)) {
            return true
        }
        // Even the item has ActionView, when it's not expanded (e.g. SearchView), the menu item
        // shows on the bar instead of the ActionView.
        val itemView = toolbar.findViewById<View>(item.itemId)
        return itemView != null && itemView !== overflowButton && itemView.isVisible
    }

    private fun isActionViewOnBar(toolbar: ViewGroup, actionView: View): Boolean {
        // For actionLayout="XXX" in the menu XML file, the action view (the layout) show as a
        // direct child of the ActionMenuView inside the toolbar.
        if (actionView.parent is ActionMenuView && actionView.parent.parent === toolbar) {
            return true
        }
        // For actionViewClass="androidx.appcompat.widget.SearchView" specifically, when it's
        // expanded, it shows as a direct child of the toolbar.
        return actionView.parent === toolbar
    }

    fun onMenuUpdated() {
        activePopupMenu?.updateMenu()
    }
}
