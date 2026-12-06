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

package com.android.documentsui.util

import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView

/** Utility methods for view manipulation. */
object ViewUtils {

    /**
     * Shifts padding from a parent view to a child view.
     *
     * This is useful for expanding touch/drag targets of child views to the parent's boundaries
     * while maintaining visual alignment.
     *
     * @param parent The parent view to shift padding from.
     * @param child The child view to shift padding to.
     * @param shiftVertical Whether to shift vertical padding as well.
     * @param keepChildStartPadding Whether to keep the child's original start padding. If false,
     *   the child's start padding will be overwritten by the parent's shifted start padding
     *   (instead of added to it).
     */
    @JvmStatic
    fun shiftPaddingToChild(
        parent: View,
        child: View,
        shiftVertical: Boolean,
        keepChildStartPadding: Boolean,
    ) {
        val ltr = if (parent.layoutDirection == View.LAYOUT_DIRECTION_LTR) 1 else 0
        val rtl = 1 - ltr

        val pL = parent.paddingLeft
        val pT = parent.paddingTop
        val pR = parent.paddingRight
        val pB = parent.paddingBottom

        // Shift horizontal padding.
        // Parent padding start becomes 0, padding end remains.
        parent.setPadding(
            pL * rtl,
            if (shiftVertical) 0 else pT,
            pR * ltr,
            if (shiftVertical) 0 else pB,
        )
        if (shiftVertical) {
            parent.minimumHeight = 0
        }

        val cL = child.paddingLeft
        val cT = child.paddingTop
        val cR = child.paddingRight
        val cB = child.paddingBottom

        var newL = cL + (pL * ltr)
        var newR = cR + (pR * rtl)

        if (!keepChildStartPadding) {
            if (ltr == 1) {
                newL = pL
            } else {
                newR = pR
            }
        }

        child.setPadding(
            newL,
            if (shiftVertical) cT + pT else cT,
            newR,
            if (shiftVertical) cB + pB else cB,
        )
    }

    /**
     * Search the next focus starting from [startView] in the [direction]. Compared to the default
     * `startView.focusSearch` this method does one additional check:
     * * If the next focused view is a RecyclerView, and it's not focusable, it will continue to
     *   search the next focused view.
     *
     * This is because a recent change in b/406190006 modifies the focusSearch logic related to
     * RecyclerView, which causes a discrepancy between "the view returned by focusSearch()" and the
     * actual view to be focused next. For example, for a tree hierarchy like this:
     * [view1, RecyclerView, view2], view1.focusSearch(forward) will always return the RecyclerView,
     * and the RecyclerView itself will then decide which child to focus, if there's no children to
     * focus, it will focus the next one in the hierarchy, e.g. view2, if view2 is not focusable,
     * the search continues.
     *
     * This discrepancy breaks our custom tab navigation logic in
     * [com.android.documentsui.SharedInputHandler] and [com.android.documentsui.FocusManager],
     * that's why we create this `customFocusSearch`, it does additional focusSearch in certain
     * scenarios to make sure the view returned by the focusSearch is the actual view to be focused.
     *
     * @return the view to be focused next, or null if none can be found.
     */
    @JvmStatic
    fun customFocusSearch(startView: View, direction: Int): View? {
        val nextFocus = startView.focusSearch(direction) ?: return null
        val shouldContinue = shouldContinueSearch(nextFocus)
        if (!shouldContinue) {
            return nextFocus
        }
        // Try 3 times maximum, given we don't have a lot of RecyclerView list laid together in
        // the tree hierarchy, review this if the thing changes.
        var next = nextFocus
        var maxAttempt = 3
        while (maxAttempt-- > 0) {
            next = next.focusSearch(direction) ?: return null
            if (!shouldContinueSearch(next)) {
                return next
            }
        }
        Log.w("customFocusSearch", "Could not find a valid view-to-be-focused after 3 attempts.")
        return null
    }

    @JvmStatic
    private fun shouldContinueSearch(nextFocus: View): Boolean {
        // Only continue search when the next focus is a RecyclerView, because the actual
        // to-be-focused view might be a different view (e.g. child or view after it).
        return if (nextFocus is RecyclerView) {
            if (!nextFocus.isFocusable) {
                // The recycler view itself is not focusable, need to search again.
                true
            } else if (nextFocus.descendantFocusability == ViewGroup.FOCUS_AFTER_DESCENDANTS) {
                // The recycler view is focusable but needs to be focused after descendants,
                // need to search again.
                true
            } else {
                false
            }
        } else {
            false
        }
    }
}
