/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.documentsui.queries

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout

/**
 * The custom view class that wraps the docked search bar. This is created so we can make the
 * container show focus ring when the child view EditText is focused.
 *
 * Note: `addStatesFromChildren="true"` can copy child view's state to the parent, but it doesn't
 * work for our scenario, because the docked search bar has an EditText and a clear button, both of
 * them can receive focus, we only want EditText's focus to be passed to the parent.
 */
class DockedSearchBarWrapper
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
    defStyleRes: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr, defStyleRes) {
    // We don't actually want the wrapper view to receive the focus, we just want it to show focus
    // ring when its child EditText receives the focus, this custom state is purely for the styling
    // purpose.
    private var isCustomFocused = false

    fun setCustomFocused(focused: Boolean) {
        if (isCustomFocused != focused) {
            isCustomFocused = focused
            refreshDrawableState()
        }
    }

    override fun onCreateDrawableState(extraSpace: Int): IntArray {
        // Only show the focus ring when not in touch mode (i.e. keyboard triggered).
        if (isCustomFocused && !isInTouchMode) {
            val drawableState = super.onCreateDrawableState(extraSpace + 1)
            mergeDrawableStates(drawableState, intArrayOf(android.R.attr.state_focused))
            return drawableState
        }
        return super.onCreateDrawableState(extraSpace)
    }
}
