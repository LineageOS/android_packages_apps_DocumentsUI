/*
 * Copyright (C) 2025 The Android Open Source Project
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
package com.android.documentsui.peek

import android.view.KeyEvent
import android.view.View
import androidx.fragment.app.FragmentManager
import androidx.recyclerview.selection.SelectionTracker
import com.android.documentsui.Model
import com.android.documentsui.R
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.dirlist.FocusHandler
import com.android.documentsui.util.Material3Config.Companion.getRes

import java.util.function.IntSupplier

/** Manager that controls the Peek UI. */
class PeekViewManager(val fm: FragmentManager) : PeekController {
    companion object {
        private const val TAG = "PeekViewManager"
    }

    private var peekInputHandler: PeekInputHandler? = null

    override val isPeekActive: Boolean
        get() {
            val existingFragment = fm.findFragmentById(getRes(R.id.peek_overlay)) as? PeekFragment
            return existingFragment != null && !existingFragment.isHidden
        }

    override val peekContainer: View?
        get() = (fm.findFragmentById(getRes(R.id.peek_overlay)) as? PeekFragment)?.view

    /** Delegates to the Peek fragment to provide a Peek view of the given document. */
    override fun peekDocument(doc: DocumentInfo) {
        // Initialise a new Peek fragment or get the existing Peek fragment.
        val existingFragment = fm.findFragmentById(getRes(R.id.peek_overlay)) as? PeekFragment
        if (existingFragment == null) {
            val fragment = PeekFragment.create(doc)
            fm.beginTransaction().add(getRes(R.id.peek_overlay), fragment).commitAllowingStateLoss()
        } else {
            existingFragment.show(doc)
        }
    }

    override fun hide() {
        val existingFragment = fm.findFragmentById(getRes(R.id.peek_overlay)) as? PeekFragment
        existingFragment?.hide()
    }

    override fun updateDocument(doc: DocumentInfo) {
        val existingFragment = fm.findFragmentById(getRes(R.id.peek_overlay)) as? PeekFragment
        existingFragment?.updateDocument(doc)
    }

    override fun getOrCreateInputHandler(
        model: Model,
        selectionHelper: SelectionTracker<String>,
        focusHandler: FocusHandler,
        columnCountProvider: IntSupplier,
    ): PeekInputHandler {
        var handler = peekInputHandler
        if (
            handler == null || handler.model != model || handler.selectionHelper != selectionHelper
        ) {
            handler =
                PeekInputHandler(
                    this,
                    model,
                    selectionHelper,
                    focusHandler,
                    columnCountProvider = columnCountProvider,
                )
            peekInputHandler = handler
        }
        return handler
    }

    override fun dispatchKeyEvent(
        event: KeyEvent,
        model: Model,
        selectionHelper: SelectionTracker<String>,
        focusHandler: FocusHandler,
    ): Boolean {
        return getOrCreateInputHandler(model, selectionHelper, focusHandler).dispatchKeyEvent(event)
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
        model: Model,
        selectionHelper: SelectionTracker<String>,
        focusHandler: FocusHandler,
    ): Boolean {
        if (!isPeekActive) return false
        return getOrCreateInputHandler(model, selectionHelper, focusHandler)
            .onKeyDown(keyCode, event)
    }
}
