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
import android.text.TextUtils
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.get
import androidx.core.view.size
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.android.documentsui.R
import java.util.Locale.getDefault

/** Adapter for [CustomPopupMenu] that displays items from an Android Menu. */
class CustomPopupMenuAdapter
@JvmOverloads
constructor(
    private val menu: Menu,
    private val excludedIds: Set<Int> = emptySet(),
    private val listener: OnItemClickListener,
) :
    ListAdapter<CustomPopupMenuAdapter.MenuItemData, CustomPopupMenuAdapter.MenuItemViewHolder>(
        MenuItemDiffCallback()
    ) {

    interface OnItemClickListener {
        fun onItemClick(item: MenuItem)
    }

    /**
     * An immutable snapshot of a [MenuItem]'s state.
     *
     * We explicitly extract properties (like [title], [isEnabled], [shortcutChar] used in the
     * [MenuItemViewHolder]'s `bind()` method) rather than solely relying on the [MenuItem]
     * reference. If the underlying [MenuItem] is mutated in-place (e.g., by the
     * ApprovedDocMenuController), extracting these fields ensures that [DiffUtil] correctly detects
     * changes between the old and new snapshots and updates the UI accordingly.
     */
    data class MenuItemData(
        val itemId: Int,
        val title: CharSequence,
        val isEnabled: Boolean,
        val shortcutChar: Char,
        val shortcutModifier: Int,
        val showDivider: Boolean,
        val item: MenuItem,
    )

    class MenuItemDiffCallback : DiffUtil.ItemCallback<MenuItemData>() {
        override fun areItemsTheSame(oldItem: MenuItemData, newItem: MenuItemData): Boolean {
            return oldItem.itemId == newItem.itemId
        }

        override fun areContentsTheSame(oldItem: MenuItemData, newItem: MenuItemData): Boolean {
            return oldItem == newItem
        }
    }

    private fun getMenuItems(): List<MenuItemData> {
        val items = mutableListOf<MenuItemData>()
        var lastGroupId = -1
        var isFirst = true
        for (i in 0 until menu.size) {
            val item = menu[i]
            if (
                item.isVisible &&
                    !excludedIds.contains(item.itemId) &&
                    !TextUtils.isEmpty(item.title)
            ) {
                val currentGroupId = item.groupId
                // Show divider if the group ID changes between visible items.
                val showDivider = !isFirst && currentGroupId != lastGroupId
                items.add(
                    MenuItemData(
                        itemId = item.itemId,
                        title = item.title!!,
                        isEnabled = item.isEnabled,
                        shortcutChar = item.alphabeticShortcut,
                        shortcutModifier = item.alphabeticModifiers,
                        showDivider = showDivider,
                        item = item,
                    )
                )
                lastGroupId = currentGroupId
                isFirst = false
            }
        }
        return items
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MenuItemViewHolder {
        val view =
            LayoutInflater.from(parent.context).inflate(R.layout.popup_menu_item, parent, false)
        return MenuItemViewHolder(view)
    }

    override fun onBindViewHolder(holder: MenuItemViewHolder, position: Int) {
        val itemViewModel = getItem(position)
        holder.bind(itemViewModel, listener)
    }

    fun populateMenuItems(commitCallback: Runnable? = null) {
        submitList(getMenuItems(), commitCallback)
    }

    /** The RecyclerView ViewHolder for the single menu item. */
    class MenuItemViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val divider: View = itemView.findViewById(R.id.menu_item_divider)
        private val content: View = itemView.findViewById(R.id.menu_item_content)
        private val title: TextView = itemView.findViewById(R.id.menu_item_title)
        private val shortcut: TextView = itemView.findViewById(R.id.menu_item_shortcut)

        fun bind(itemData: MenuItemData, listener: OnItemClickListener) {
            title.text = itemData.title
            shortcut.text =
                extractShortcutString(
                    itemView.context,
                    itemData.shortcutChar,
                    itemData.shortcutModifier,
                )

            divider.visibility = if (itemData.showDivider) View.VISIBLE else View.GONE

            content.isEnabled = itemData.isEnabled
            title.isEnabled = itemData.isEnabled
            shortcut.isEnabled = itemData.isEnabled

            if (itemData.isEnabled) {
                content.setOnClickListener { listener.onItemClick(itemData.item) }
            } else {
                content.setOnClickListener(null)
            }
        }
    }

    companion object {
        private fun extractShortcutString(
            context: Context,
            shortcutChar: Char,
            shortcutModifier: Int,
        ): String {
            if (shortcutChar.code != 0) {
                val modifiersString = modifiersToString(shortcutModifier)
                val charString = shortcutCharToString(context, shortcutChar)
                return if (modifiersString.isEmpty()) shortcutChar.toString()
                else "$modifiersString+$charString"
            }
            return ""
        }

        private fun modifiersToString(modifiers: Int): String {
            val sb = StringBuilder()
            if ((modifiers and KeyEvent.META_ALT_ON) != 0) {
                sb.append("Alt")
            }
            if ((modifiers and KeyEvent.META_CTRL_ON) != 0) {
                if (!sb.isEmpty()) sb.append("+")
                sb.append("Ctrl")
            }
            if ((modifiers and KeyEvent.META_SHIFT_ON) != 0) {
                if (!sb.isEmpty()) sb.append("+")
                sb.append("Shift")
            }
            return sb.toString()
        }

        private fun shortcutCharToString(context: Context, shortcutChar: Char): String {
            return when (shortcutChar) {
                '\n' -> context.getString(R.string.keyboard_key_enter)
                '\b' -> context.getString(R.string.keyboard_key_backspace)
                else -> shortcutChar.toString().uppercase(getDefault())
            }
        }
    }
}
