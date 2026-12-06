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
package com.android.documentsui.testing

import android.view.KeyEvent
import android.view.View
import androidx.recyclerview.selection.SelectionTracker
import com.android.documentsui.Model
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.dirlist.FocusHandler
import com.android.documentsui.peek.PeekController
import com.android.documentsui.peek.PeekInputHandler
import java.util.function.IntSupplier
import org.mockito.kotlin.mock

class TestPeekViewManager : PeekController {

    val peekDocument = TestEventListener<DocumentInfo>()

    override val isPeekActive: Boolean
        get() = false

    override var peekContainer: View? = null

    override fun peekDocument(doc: DocumentInfo) {
        peekDocument.accept(doc)
    }

    override fun hide() {}

    override fun updateDocument(doc: DocumentInfo) {}

    override fun dispatchKeyEvent(
        event: KeyEvent,
        model: Model,
        selectionHelper: SelectionTracker<String>,
        focusHandler: FocusHandler,
    ): Boolean = false

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
        model: Model,
        selectionHelper: SelectionTracker<String>,
        focusHandler: FocusHandler,
    ): Boolean = false

    override fun getOrCreateInputHandler(
        model: Model,
        selectionHelper: SelectionTracker<String>,
        focusHandler: FocusHandler,
        columnCountProvider: IntSupplier,
    ): PeekInputHandler {
        return mock<PeekInputHandler>()
    }
}
