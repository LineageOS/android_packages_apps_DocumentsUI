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

import android.content.Context
import android.platform.test.annotations.EnableFlags
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.media3.ui.PlayerView
import androidx.recyclerview.selection.ItemDetailsLookup.ItemDetails
import androidx.recyclerview.selection.Selection
import androidx.recyclerview.selection.SelectionTracker
import androidx.test.annotation.UiThreadTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.Model
import com.android.documentsui.ModelId
import com.android.documentsui.R
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.UserId
import com.android.documentsui.dirlist.FocusHandler
import com.android.documentsui.dirlist.KeyboardEventListener
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.rules.InstantTaskExecutorRule
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.testing.TestEventListener
import com.android.documentsui.util.FlagUtils
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@RunWith(AndroidJUnit4::class)
@SmallTest
@EnableFlags(FLAG_USE_MATERIAL3)
class PeekInputHandlerTest {

    @get:Rule val instantTaskExecutorRule = InstantTaskExecutorRule()

    @get:Rule val setFlags = OverrideFlagsRule()

    private lateinit var peekController: PeekController
    private lateinit var model: Model
    private lateinit var selectionHelper: SelectionTracker<String>
    private lateinit var selection: Selection<String>
    private lateinit var focusHandler: FocusHandler
    private lateinit var handler: PeekInputHandler
    private lateinit var context: Context

    private lateinit var doc0: DocumentInfo
    private lateinit var doc1: DocumentInfo
    private lateinit var doc2: DocumentInfo
    private lateinit var modelId0: String
    private lateinit var modelId1: String
    private lateinit var modelId2: String

    private val delegateReturn = TestEventListener<Boolean>()
    private val delegate =
        object : KeyboardEventListener<ItemDetails<String>>() {
            override fun onKey(
                details: ItemDetails<String>?,
                keyCode: Int,
                event: KeyEvent,
            ): Boolean {
                delegateReturn.accept(true)
                return delegateReturn.lastValue
            }
        }

    @Before
    fun setUp() {
        assumeTrue(
            "Skipping test because FLAG_USE_PEEK_PREVIEW_RO is disabled",
            FlagUtils.isUsePeekPreviewFlagEnabled(),
        )
        peekController = mock()
        model = mock()
        selectionHelper = mock()
        focusHandler = mock()
        context = InstrumentationRegistry.getInstrumentation().targetContext

        delegateReturn.reset()

        doc0 =
            DocumentInfo().apply {
                userId = UserId.of(0)
                authority = "test_authority"
                documentId = "doc_id_0"
            }
        doc1 =
            DocumentInfo().apply {
                userId = UserId.of(0)
                authority = "test_authority"
                documentId = "doc_id_1"
            }
        doc2 =
            DocumentInfo().apply {
                userId = UserId.of(0)
                authority = "test_authority"
                documentId = "doc_id_2"
            }

        modelId0 = ModelId.build(doc0.userId, doc0.authority, "doc_id_0")!!
        modelId1 = ModelId.build(doc1.userId, doc1.authority, "doc_id_1")!!
        modelId2 = ModelId.build(doc2.userId, doc2.authority, "doc_id_2")!!

        selection = mock()
        whenever(selectionHelper.selection).thenReturn(selection)
        whenever(selection.size()).thenReturn(1)
        whenever(selection.isEmpty).thenReturn(false)

        whenever(model.modelIds).thenReturn(arrayOf(modelId0, modelId1, modelId2))
        whenever(model.getDocument(modelId0)).thenReturn(doc0)
        whenever(model.getDocument(modelId1)).thenReturn(doc1)
        whenever(model.getDocument(modelId2)).thenReturn(doc2)

        handler = PeekInputHandler(peekController, model, selectionHelper, focusHandler, delegate)
    }

    @Test
    fun testSpacebar_togglesPreviewOn() {
        whenever(selection.iterator()).thenReturn(mutableListOf(modelId0).iterator())
        whenever(peekController.isPeekActive).thenReturn(false)

        val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE)
        assertTrue(handler.onKey(null, event.keyCode, event))

        verify(peekController).peekDocument(doc0)
        delegateReturn.assertNotCalled()
        verify(focusHandler, never()).focusDirectoryList()
    }

    @Test
    fun testSpacebar_togglesPreviewOff() {
        whenever(peekController.isPeekActive).thenReturn(true)

        val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE)
        assertTrue(handler.onKey(null, event.keyCode, event))

        verify(peekController).hide()
        delegateReturn.assertNotCalled()
    }

    @Test
    fun testOnKey_delegatesWhenNotHandled() {
        val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)
        assertTrue(handler.onKey(null, event.keyCode, event))
        delegateReturn.assertCalled()
        delegateReturn.assertLastArgument(true)
    }

    @Test
    fun testSpacebar_multiSelectionNoOp() {
        whenever(selection.size()).thenReturn(2)
        whenever(peekController.isPeekActive).thenReturn(false)

        val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE)
        assertTrue(handler.onKey(null, event.keyCode, event))

        verify(peekController, never()).peekDocument(any())
        delegateReturn.assertNotCalled()
    }

    @Test
    fun testInactiveHandler_ignoresEvents() {
        whenever(peekController.isPeekActive).thenReturn(false)

        val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)
        assertFalse(handler.onKeyDown(event.keyCode, event))
        verify(focusHandler, never()).focusDirectoryList()
    }

    @Test
    fun testDismissal_hidesFragment() {
        whenever(peekController.isPeekActive).thenReturn(true)

        val escEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE)
        assertTrue(handler.onKeyDown(escEvent.keyCode, escEvent))
        verify(peekController).hide()
    }

    @Test
    fun testDispatchKeyEvent_escape_whenActive_consumesDownAndUp() {
        whenever(peekController.isPeekActive).thenReturn(true)

        val downEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE)
        assertTrue(handler.dispatchKeyEvent(downEvent))
        verify(peekController).hide()

        // Peek overlay becomes inactive after hide() is called
        whenever(peekController.isPeekActive).thenReturn(false)

        val upEvent = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE)
        assertTrue(handler.dispatchKeyEvent(upEvent))
    }

    @Test
    fun testDispatchKeyEvent_escape_whenInactive_ignoredOnDownAndUp() {
        whenever(peekController.isPeekActive).thenReturn(false)

        val downEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE)
        assertFalse(handler.dispatchKeyEvent(downEvent))
        verify(peekController, never()).hide()

        val upEvent = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE)
        assertFalse(handler.dispatchKeyEvent(upEvent))
    }

    @Test
    fun testDispatchKeyEvent_whenActive_delegatesDownToOnKeyDown() {
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(selection.iterator()).thenReturn(mutableListOf(modelId0).iterator())

        val eventRight = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(handler.dispatchKeyEvent(eventRight))
        verify(peekController).updateDocument(doc1)

        val eventRightUp = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFalse(handler.dispatchKeyEvent(eventRightUp))
    }

    @Test
    fun testDispatchKeyEvent_whenInactive_ignoresEvents() {
        whenever(peekController.isPeekActive).thenReturn(false)

        val eventRight = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFalse(handler.dispatchKeyEvent(eventRight))
        verify(peekController, never()).updateDocument(any())
    }

    @Test
    fun testNavigateForward_dpadRight() {
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(selection.iterator()).thenReturn(mutableListOf(modelId0).iterator())

        val eventRight = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(handler.onKeyDown(eventRight.keyCode, eventRight))

        verify(selectionHelper).clearSelection()
        verify(selectionHelper).select(modelId1)
        verify(focusHandler).updateFocusPosition(modelId1)
        verify(peekController).updateDocument(doc1)
    }

    @Test
    fun testNavigateForward_dpadDown_inListMode() {
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(selection.iterator()).thenReturn(mutableListOf(modelId0).iterator())

        val eventDown = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(handler.onKeyDown(eventDown.keyCode, eventDown))

        verify(selectionHelper).clearSelection()
        verify(selectionHelper).select(modelId1)
        verify(focusHandler).updateFocusPosition(modelId1)
        verify(peekController).updateDocument(doc1)
    }

    @Test
    fun testNavigateForward_boundary() {
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(selection.iterator()).thenAnswer { mutableListOf(modelId2).iterator() }

        val eventDown = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(handler.onKeyDown(eventDown.keyCode, eventDown))

        val eventRight = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(handler.onKeyDown(eventRight.keyCode, eventRight))

        verify(selectionHelper, never()).clearSelection()
        verify(selectionHelper, never()).select(any())
        verify(focusHandler, never()).updateFocusPosition(any())
        verify(peekController, never()).updateDocument(any())
    }

    @Test
    fun testNavigateBackward_dpadLeft() {
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(selection.iterator()).thenReturn(mutableListOf(modelId1).iterator())

        val eventLeft = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue(handler.onKeyDown(eventLeft.keyCode, eventLeft))

        verify(selectionHelper).clearSelection()
        verify(selectionHelper).select(modelId0)
        verify(focusHandler).updateFocusPosition(modelId0)
        verify(peekController).updateDocument(doc0)
    }

    @Test
    fun testNavigateBackward_dpadUp_inListMode() {
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(selection.iterator()).thenReturn(mutableListOf(modelId1).iterator())

        val eventUp = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(handler.onKeyDown(eventUp.keyCode, eventUp))

        verify(selectionHelper).clearSelection()
        verify(selectionHelper).select(modelId0)
        verify(focusHandler).updateFocusPosition(modelId0)
        verify(peekController).updateDocument(doc0)
    }

    @Test
    fun testNavigateBackward_boundary() {
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(selection.iterator()).thenAnswer { mutableListOf(modelId0).iterator() }

        val eventUp = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(handler.onKeyDown(eventUp.keyCode, eventUp))

        val eventLeft = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue(handler.onKeyDown(eventLeft.keyCode, eventLeft))

        verify(selectionHelper, never()).clearSelection()
        verify(selectionHelper, never()).select(any())
        verify(focusHandler, never()).updateFocusPosition(any())
        verify(peekController, never()).updateDocument(any())
    }

    @Test
    fun testNavigate_dpadDown_inGridMode_navigatesToDocumentInNextRow() {
        val gridHandler =
            PeekInputHandler(
                peekController,
                model,
                selectionHelper,
                focusHandler,
                delegate,
                columnCountProvider = { 2 },
            )
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(selection.iterator()).thenReturn(mutableListOf(modelId0).iterator())
        val eventDown = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)

        assertTrue(gridHandler.onKeyDown(eventDown.keyCode, eventDown))

        verify(selectionHelper).clearSelection()
        verify(selectionHelper).select(modelId2)
        verify(focusHandler).updateFocusPosition(modelId2)
        verify(peekController).updateDocument(doc2)
    }

    @Test
    fun testNavigate_dpadUp_inGridMode_navigatesToDocumentInPreviousRow() {
        val gridHandler =
            PeekInputHandler(
                peekController,
                model,
                selectionHelper,
                focusHandler,
                delegate,
                columnCountProvider = { 2 },
            )
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(selection.iterator()).thenReturn(mutableListOf(modelId2).iterator())
        val eventUp = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)

        assertTrue(gridHandler.onKeyDown(eventUp.keyCode, eventUp))

        verify(selectionHelper).clearSelection()
        verify(selectionHelper).select(modelId0)
        verify(focusHandler).updateFocusPosition(modelId0)
        verify(peekController).updateDocument(doc0)
    }

    @Test
    fun testNavigate_dpadRight_inGridMode_navigatesToAdjacentDocument() {
        val gridHandler =
            PeekInputHandler(
                peekController,
                model,
                selectionHelper,
                focusHandler,
                delegate,
                columnCountProvider = { 2 },
            )
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(selection.iterator()).thenReturn(mutableListOf(modelId0).iterator())
        val eventRight = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)

        assertTrue(gridHandler.onKeyDown(eventRight.keyCode, eventRight))

        verify(selectionHelper).clearSelection()
        verify(selectionHelper).select(modelId1)
        verify(focusHandler).updateFocusPosition(modelId1)
        verify(peekController).updateDocument(doc1)
    }

    @Test
    fun testNavigate_dpadLeft_inGridMode_navigatesToAdjacentDocument() {
        val gridHandler =
            PeekInputHandler(
                peekController,
                model,
                selectionHelper,
                focusHandler,
                delegate,
                columnCountProvider = { 2 },
            )
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(selection.iterator()).thenReturn(mutableListOf(modelId1).iterator())
        val eventLeft = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)

        assertTrue(gridHandler.onKeyDown(eventLeft.keyCode, eventLeft))

        verify(selectionHelper).clearSelection()
        verify(selectionHelper).select(modelId0)
        verify(focusHandler).updateFocusPosition(modelId0)
        verify(peekController).updateDocument(doc0)
    }

    @Test
    fun testNavigate_dpadDown_inGridMode_navigatesToLastItemWhenNoItemDirectlyBelow() {
        // Grid setup with 3 items in a 2-column grid:
        // Row 0: [modelId0 (index 0), modelId1 (index 1)]
        // Row 1: [modelId2 (index 2), <empty>]
        val gridHandler =
            PeekInputHandler(
                peekController,
                model,
                selectionHelper,
                focusHandler,
                delegate,
                columnCountProvider = { 2 },
            )
        whenever(peekController.isPeekActive).thenReturn(true)
        // Currently previewing modelId1 at index 1 (Row 0, Col 1)
        whenever(selection.iterator()).thenReturn(mutableListOf(modelId1).iterator())

        val eventDown = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(gridHandler.onKeyDown(eventDown.keyCode, eventDown))

        verify(selectionHelper).clearSelection()
        verify(selectionHelper).select(modelId2)
        verify(focusHandler).updateFocusPosition(modelId2)
        verify(peekController).updateDocument(doc2)
    }

    @Test
    fun testNavigate_dpadUpDown_inGridMode_boundary() {
        // Grid setup with 3 items in a 2-column grid:
        // Row 0: [modelId0 (index 0), modelId1 (index 1)]
        // Row 1: [modelId2 (index 2), <empty>]
        val gridHandler =
            PeekInputHandler(
                peekController,
                model,
                selectionHelper,
                focusHandler,
                delegate,
                columnCountProvider = { 2 },
            )
        whenever(peekController.isPeekActive).thenReturn(true)

        // Moving down (+2 span) from the last row (index 2)
        whenever(selection.iterator()).thenAnswer { mutableListOf(modelId2).iterator() }
        val eventDown = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(gridHandler.onKeyDown(eventDown.keyCode, eventDown))

        // Moving up (-2 span) from the top row (index 1)
        whenever(selection.iterator()).thenAnswer { mutableListOf(modelId1).iterator() }
        val eventUp = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(gridHandler.onKeyDown(eventUp.keyCode, eventUp))

        // Ensure key events are consumed without updating selection/focus to invalid positions
        verify(selectionHelper, never()).clearSelection()
        verify(selectionHelper, never()).select(any())
        verify(focusHandler, never()).updateFocusPosition(any())
        verify(peekController, never()).updateDocument(any())
    }

    @Test
    fun testUnrelatedKeys_areIgnored() {
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(selection.iterator()).thenReturn(mutableListOf(modelId1).iterator())

        val eventA = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A)
        assertFalse(handler.onKeyDown(eventA.keyCode, eventA))

        verify(selectionHelper, never()).clearSelection()
        verify(selectionHelper, never()).select(any())
        verify(focusHandler, never()).updateFocusPosition(any())
        verify(peekController, never()).updateDocument(any())
    }

    @Test
    fun testNavigateForward_whenCurrentFileDeleted_navigatesToNextSiblingAndUpdatesFocus() {
        // Initially preview doc1 (index 1)
        whenever(peekController.isPeekActive).thenReturn(false)
        whenever(selection.iterator()).thenReturn(mutableListOf(modelId1).iterator())
        val spaceEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE)
        assertTrue(handler.onKey(null, spaceEvent.keyCode, spaceEvent))
        verify(peekController).peekDocument(doc1)

        // Simulate doc1 being deleted in another window
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(model.modelIds).thenReturn(arrayOf(modelId0, modelId2))
        whenever(selection.size()).thenReturn(0)
        whenever(selection.isEmpty).thenReturn(true)
        whenever(selection.iterator()).thenReturn(mutableListOf<String>().iterator())

        // Press right to navigate forward
        val eventRight = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(handler.onKeyDown(eventRight.keyCode, eventRight))

        verify(selectionHelper).clearSelection()
        verify(selectionHelper).select(modelId2)
        verify(focusHandler).updateFocusPosition(modelId2)
        verify(peekController).updateDocument(doc2)
    }

    @Test
    fun testNavigateBackward_whenCurrentFileDeleted_navigatesToPreviousSiblingAndUpdatesFocus() {
        // Initially preview doc1 (index 1)
        whenever(peekController.isPeekActive).thenReturn(false)
        whenever(selection.iterator()).thenReturn(mutableListOf(modelId1).iterator())
        val spaceEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE)
        assertTrue(handler.onKey(null, spaceEvent.keyCode, spaceEvent))
        verify(peekController).peekDocument(doc1)

        // Simulate doc1 being deleted in another window
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(model.modelIds).thenReturn(arrayOf(modelId0, modelId2))
        whenever(selection.size()).thenReturn(0)
        whenever(selection.isEmpty).thenReturn(true)
        whenever(selection.iterator()).thenReturn(mutableListOf<String>().iterator())

        // Press left to navigate backward
        val eventLeft = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue(handler.onKeyDown(eventLeft.keyCode, eventLeft))

        verify(selectionHelper).clearSelection()
        verify(selectionHelper).select(modelId0)
        verify(focusHandler).updateFocusPosition(modelId0)
        verify(peekController).updateDocument(doc0)
    }

    @Test
    fun testNavigateForward_whenLastFileDeleted_navigatesToNewLastSibling() {
        // Initially preview doc2 (index 2)
        whenever(peekController.isPeekActive).thenReturn(false)
        whenever(selection.iterator()).thenReturn(mutableListOf(modelId2).iterator())
        val spaceEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE)
        assertTrue(handler.onKey(null, spaceEvent.keyCode, spaceEvent))
        verify(peekController).peekDocument(doc2)

        // Simulate doc2 being deleted in another window
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(model.modelIds).thenReturn(arrayOf(modelId0, modelId1))
        whenever(selection.size()).thenReturn(0)
        whenever(selection.isEmpty).thenReturn(true)
        whenever(selection.iterator()).thenReturn(mutableListOf<String>().iterator())

        // Press down to navigate forward
        val eventDown = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(handler.onKeyDown(eventDown.keyCode, eventDown))

        verify(selectionHelper).clearSelection()
        verify(selectionHelper).select(modelId1)
        verify(focusHandler).updateFocusPosition(modelId1)
        verify(peekController).updateDocument(doc1)
    }

    @Test
    fun testNavigate_whenAllFilesDeleted_doesNotCrashOrUpdate() {
        // Initially preview doc0 (index 0)
        whenever(peekController.isPeekActive).thenReturn(false)
        whenever(selection.iterator()).thenReturn(mutableListOf(modelId0).iterator())
        val spaceEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE)
        assertTrue(handler.onKey(null, spaceEvent.keyCode, spaceEvent))
        verify(peekController).peekDocument(doc0)

        // Simulate all files deleted
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(model.modelIds).thenReturn(emptyArray())
        whenever(selection.size()).thenReturn(0)
        whenever(selection.isEmpty).thenReturn(true)
        whenever(selection.iterator()).thenReturn(mutableListOf<String>().iterator())

        val eventRight = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(handler.onKeyDown(eventRight.keyCode, eventRight))

        verify(peekController, never()).updateDocument(any())
    }

    private fun createFocusableView(): View {
        return View(context).apply {
            isFocusable = true
            isFocusableInTouchMode = true
        }
    }

    private fun setupPeekContainer(vararg views: View): FrameLayout {
        val container = FrameLayout(context)
        views.forEach { container.addView(it) }
        whenever(peekController.isPeekActive).thenReturn(true)
        whenever(peekController.peekContainer).thenReturn(container)
        return container
    }

    @Test
    @UiThreadTest
    fun testTabKey_loopsFocusForward() {
        val view1 = createFocusableView()
        val view2 = createFocusableView()
        setupPeekContainer(view1, view2)

        // Focus the last view in the container
        view2.requestFocus()
        assertTrue(view2.isFocused)

        val tabEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)
        assertTrue(handler.onKeyDown(tabEvent.keyCode, tabEvent))

        // Focus should have looped back to the first view
        assertTrue(view1.isFocused)
        assertFalse(view2.isFocused)
    }

    @Test
    @UiThreadTest
    fun testTabKey_loopsFocusBackward() {
        val view1 = createFocusableView()
        val view2 = createFocusableView()
        setupPeekContainer(view1, view2)

        // Focus the first view in the container
        view1.requestFocus()
        assertTrue(view1.isFocused)

        // Shift + Tab event
        val shiftTabEvent =
            KeyEvent(
                0,
                0,
                KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_TAB,
                0,
                KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON,
            )
        assertTrue(handler.onKeyDown(shiftTabEvent.keyCode, shiftTabEvent))

        // Focus should have looped around to the last view
        assertTrue(view2.isFocused)
        assertFalse(view1.isFocused)
    }

    @Test
    @UiThreadTest
    fun testTabKey_doesNotLoopWhenNextFocusIsWithinContainer() {
        val view1 = createFocusableView()
        val view2 = createFocusableView()
        setupPeekContainer(view1, view2)

        // Focus the first view in the container
        view1.requestFocus()
        assertTrue(view1.isFocused)

        val tabEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)
        // Should return true because it programmatically moves focus to view2 inside the container
        assertTrue(handler.onKeyDown(tabEvent.keyCode, tabEvent))

        // Focus should have changed to view2
        assertTrue(view2.isFocused)
        assertFalse(view1.isFocused)
    }

    @Test
    @UiThreadTest
    fun testTabKey_focusOutsideContainer_movesFocusIntoContainer() {
        val rootLayout = FrameLayout(context)
        val externalView = createFocusableView()
        val view1 = createFocusableView()
        val view2 = createFocusableView()
        val container = setupPeekContainer(view1, view2)

        rootLayout.addView(externalView)
        rootLayout.addView(container)

        // Focus the external view (outside container)
        externalView.requestFocus()
        assertTrue(externalView.isFocused)

        val tabEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)
        assertTrue(handler.onKeyDown(tabEvent.keyCode, tabEvent))

        // Focus should have moved to the first focusable view inside the container
        assertTrue(view1.isFocused)
        assertFalse(externalView.isFocused)
    }

    @Test
    @UiThreadTest
    fun testTabKey_focusOutsideContainer_entersToolbarFirst() {
        val rootLayout = FrameLayout(context)
        val externalView = createFocusableView()
        val toolbar = FrameLayout(context).apply { id = R.id.peek_toolbar }
        val previewFrame = FrameLayout(context).apply { id = R.id.peek_preview_frame }
        val toolbarButton = createFocusableView()
        val playerView =
            PlayerView(context).apply {
                isFocusable = true
                isFocusableInTouchMode = true
            }

        toolbar.addView(toolbarButton)
        previewFrame.addView(playerView)
        val container = setupPeekContainer(toolbar, previewFrame)
        rootLayout.addView(externalView)
        rootLayout.addView(container)

        // Focus the external view (outside container)
        externalView.requestFocus()
        assertTrue(externalView.isFocused)

        val tabEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)
        assertTrue(handler.onKeyDown(tabEvent.keyCode, tabEvent))

        // First tab: focus should go to toolbarButton
        assertTrue(toolbarButton.isFocused)
        assertFalse(playerView.isFocused)
        assertFalse(externalView.isFocused)

        // Second tab: focus should go to playerView inside preview frame
        assertTrue(handler.onKeyDown(tabEvent.keyCode, tabEvent))
        assertTrue(playerView.isFocused)
        assertFalse(toolbarButton.isFocused)

        // Third tab: focus should loop back to toolbarButton
        assertTrue(handler.onKeyDown(tabEvent.keyCode, tabEvent))
        assertTrue(toolbarButton.isFocused)
        assertFalse(playerView.isFocused)
    }

    @Test
    @UiThreadTest
    fun testTabKey_withFocusBeforeDescendants_focusesToolbarThenPreviewFrameThenControls() {
        val rootLayout = FrameLayout(context)
        val externalView = createFocusableView()
        val toolbar = FrameLayout(context).apply { id = R.id.peek_toolbar }
        val previewFrame =
            FrameLayout(context).apply {
                id = R.id.peek_preview_frame
                isFocusable = true
                isFocusableInTouchMode = true
                descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            }
        val toolbarButton = createFocusableView()
        val playerControl = createFocusableView()

        toolbar.addView(toolbarButton)
        previewFrame.addView(playerControl)
        val container = setupPeekContainer(toolbar, previewFrame)
        rootLayout.addView(externalView)
        rootLayout.addView(container)

        externalView.requestFocus()
        assertTrue(externalView.isFocused)

        val tabEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)

        // Tab 1: enters toolbar
        assertTrue(handler.onKeyDown(tabEvent.keyCode, tabEvent))
        assertTrue(toolbarButton.isFocused)

        // Tab 2: moves to previewFrame (before descendants)
        assertTrue(handler.onKeyDown(tabEvent.keyCode, tabEvent))
        assertTrue(previewFrame.isFocused)

        // Tab 3: moves to player control inside previewFrame
        assertTrue(handler.onKeyDown(tabEvent.keyCode, tabEvent))
        assertTrue(playerControl.isFocused)

        // Tab 4: loops back to toolbar
        assertTrue(handler.onKeyDown(tabEvent.keyCode, tabEvent))
        assertTrue(toolbarButton.isFocused)
    }

    @Test
    @UiThreadTest
    fun testTabKey_withFocusBlockDescendants_focusesToolbarThenPreviewFrameAndSkipsChildren() {
        val rootLayout = FrameLayout(context)
        val externalView = createFocusableView()
        val toolbar = FrameLayout(context).apply { id = R.id.peek_toolbar }
        val previewFrame =
            FrameLayout(context).apply {
                id = R.id.peek_preview_frame
                isFocusable = true
                isFocusableInTouchMode = true
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
        val toolbarButton = createFocusableView()
        val staticChild = createFocusableView()

        toolbar.addView(toolbarButton)
        previewFrame.addView(staticChild)
        val container = setupPeekContainer(toolbar, previewFrame)
        rootLayout.addView(externalView)
        rootLayout.addView(container)

        externalView.requestFocus()
        assertTrue(externalView.isFocused)

        val tabEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)

        // Tab 1: enters toolbar
        assertTrue(handler.onKeyDown(tabEvent.keyCode, tabEvent))
        assertTrue(toolbarButton.isFocused)

        // Tab 2: moves to previewFrame
        assertTrue(handler.onKeyDown(tabEvent.keyCode, tabEvent))
        assertTrue(previewFrame.isFocused)

        // Tab 3: loops back to toolbar directly, skipping staticChild because descendants are
        // blocked
        assertTrue(handler.onKeyDown(tabEvent.keyCode, tabEvent))
        assertTrue(toolbarButton.isFocused)
        assertFalse(staticChild.isFocused)
    }

    @Test
    @UiThreadTest
    fun testShiftTabKey_withFocusBeforeDescendants_loopsBackwardThroughControlsAndPreviewFrame() {
        val toolbar = FrameLayout(context).apply { id = R.id.peek_toolbar }
        val previewFrame =
            FrameLayout(context).apply {
                id = R.id.peek_preview_frame
                isFocusable = true
                isFocusableInTouchMode = true
                descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            }
        val toolbarButton = createFocusableView()
        val playerControl = createFocusableView()

        toolbar.addView(toolbarButton)
        previewFrame.addView(playerControl)
        setupPeekContainer(toolbar, previewFrame)

        toolbarButton.requestFocus()
        assertTrue(toolbarButton.isFocused)

        val shiftTabEvent =
            KeyEvent(
                0,
                0,
                KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_TAB,
                0,
                KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON,
            )

        // Shift+Tab 1: loops backward to playerControl
        assertTrue(handler.onKeyDown(shiftTabEvent.keyCode, shiftTabEvent))
        assertTrue(playerControl.isFocused)

        // Shift+Tab 2: moves backward to previewFrame
        assertTrue(handler.onKeyDown(shiftTabEvent.keyCode, shiftTabEvent))
        assertTrue(previewFrame.isFocused)

        // Shift+Tab 3: loops back to toolbarButton
        assertTrue(handler.onKeyDown(shiftTabEvent.keyCode, shiftTabEvent))
        assertTrue(toolbarButton.isFocused)
    }

    @Test
    @UiThreadTest
    fun testShiftTabKey_withFocusBlockDescendants_loopsBackwardToPreviewFrameSkippingChildren() {
        val toolbar = FrameLayout(context).apply { id = R.id.peek_toolbar }
        val previewFrame =
            FrameLayout(context).apply {
                id = R.id.peek_preview_frame
                isFocusable = true
                isFocusableInTouchMode = true
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
        val toolbarButton = createFocusableView()
        val staticChild = createFocusableView()

        toolbar.addView(toolbarButton)
        previewFrame.addView(staticChild)
        setupPeekContainer(toolbar, previewFrame)

        toolbarButton.requestFocus()
        assertTrue(toolbarButton.isFocused)

        val shiftTabEvent =
            KeyEvent(
                0,
                0,
                KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_TAB,
                0,
                KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON,
            )

        // Shift+Tab 1: loops backward directly to previewFrame, skipping staticChild
        assertTrue(handler.onKeyDown(shiftTabEvent.keyCode, shiftTabEvent))
        assertTrue(previewFrame.isFocused)
        assertFalse(staticChild.isFocused)

        // Shift+Tab 2: moves back to toolbarButton
        assertTrue(handler.onKeyDown(shiftTabEvent.keyCode, shiftTabEvent))
        assertTrue(toolbarButton.isFocused)
    }
}
