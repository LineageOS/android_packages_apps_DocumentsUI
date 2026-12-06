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

package com.android.documentsui.dirlist

import android.content.Context
import android.util.AttributeSet
import android.widget.RelativeLayout
import com.android.documentsui.R

/**
 * The custom view class which represents the document item for the grid view in the directory list.
 * Having a custom class because we need to mix in the custom drawable state.
 */
class GridDocumentView
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0) :
    RelativeLayout(context, attrs, defStyleAttr) {

    private val mStateFocusRing = intArrayOf(R.attr.state_focus_ring)
    private var mFocusRingActive = false

    fun setFocusRingActive(active: Boolean) {
        if (mFocusRingActive != active) {
            mFocusRingActive = active
            refreshDrawableState()
        }
    }

    override fun onCreateDrawableState(extraSpace: Int): IntArray {
        val drawableState = super.onCreateDrawableState(extraSpace + 1)
        if (mFocusRingActive) {
            mergeDrawableStates(drawableState, mStateFocusRing)
        }
        return drawableState
    }
}
