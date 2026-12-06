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

package com.android.documentsui.peek

import android.view.KeyEvent
import android.view.View
import androidx.recyclerview.selection.SelectionTracker
import com.android.documentsui.Model
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.dirlist.FocusHandler

import java.util.function.IntSupplier

/**
 * Interface for controlling the Peek UI.
 *
 * Peek uses a read-only flag as it requires large dependencies. To ensure tests that integrate
 * throughout the system can continue to work BUT ensuring that R8 continues to strip out the
 * dependencies, this interface decouples the code paths that use Peek from the rest of the
 * application.
 */
interface PeekController {
    /** True if the Peek overlay is currently active/visible. */
    val isPeekActive: Boolean

    /** The container view of the Peek overlay, if active. */
    val peekContainer: View?

    /** Show the Peek overlay for the given document. */
    fun peekDocument(doc: DocumentInfo)

    /** Hide the Peek overlay. */
    fun hide()

    /** Update the document shown in the Peek overlay. */
    fun updateDocument(doc: DocumentInfo)

    /** Dispatch key events for Peek. */
    fun dispatchKeyEvent(
        event: KeyEvent,
        model: Model,
        selectionHelper: SelectionTracker<String>,
        focusHandler: FocusHandler,
    ): Boolean

    /** Handle key events when Peek is active. */
    fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
        model: Model,
        selectionHelper: SelectionTracker<String>,
        focusHandler: FocusHandler,
    ): Boolean

    /** Get or create the input handler for Peek. */
    fun getOrCreateInputHandler(
        model: Model,
        selectionHelper: SelectionTracker<String>,
        focusHandler: FocusHandler,
        columnCountProvider: IntSupplier = IntSupplier { 1 },
    ): PeekInputHandler
}
