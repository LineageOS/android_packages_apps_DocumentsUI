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

package com.android.documentsui.dirlist;

import static com.android.documentsui.ActionHandler.VIEW_TYPE_NONE;
import static com.android.documentsui.ActionHandler.VIEW_TYPE_PREVIEW;
import static com.android.documentsui.ActionHandler.VIEW_TYPE_REGULAR;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.view.KeyEvent;

import androidx.recyclerview.selection.ItemDetailsLookup.ItemDetails;
import androidx.recyclerview.selection.SelectionTracker;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.documentsui.ActionHandler;
import com.android.documentsui.SelectionHelpers;
import com.android.documentsui.flags.Flags;
import com.android.documentsui.rules.OverrideFlagsRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

@RunWith(AndroidJUnit4.class)
@SmallTest
public final class InputHandlersTest {

    @Rule public final OverrideFlagsRule mOverrideFlagsRule = new OverrideFlagsRule();

    private static final List<String> ITEMS = TestData.create(100);

    private InputHandlers mInputHandlers;
    private ActionHandler mActionHandler;
    private SelectionTracker<String> mSelectionHelper;
    private TestFocusHandler mFocusHandler;
    private RecyclerView mRecyclerView;
    private KeyboardEventListener<ItemDetails<String>> mKeyInputHandler;
    private TestItemDetails mDetails;

    @Before
    public void setUp() {
        mActionHandler = mock(ActionHandler.class);
        mSelectionHelper = SelectionHelpers.createTestInstance(ITEMS);
        mFocusHandler = new TestFocusHandler();
        mRecyclerView = mock(RecyclerView.class);

        mInputHandlers =
                new InputHandlers(
                        mActionHandler,
                        mSelectionHelper,
                        SelectionHelpers.CAN_SET_ANYTHING,
                        mFocusHandler,
                        mRecyclerView,
                        item -> false);

        mKeyInputHandler = mInputHandlers.createKeyHandler();
        mDetails = new TestItemDetails();
        mDetails.at(0);
    }

    @Test
    public void testSpacebar_doesNotTriggerPreview() {
        KeyEvent event = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE);
        boolean handled = mKeyInputHandler.onKey(mDetails, KeyEvent.KEYCODE_SPACE, event);

        assertFalse(handled);
        verify(mActionHandler, never()).openItem(any(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags({Flags.FLAG_DESKTOP_FILE_HANDLING_RO, Flags.FLAG_USE_NEW_OPEN_WITH})
    public void testEnter_withFlagsEnabled_triggersOpenItemNoneViewType() {
        KeyEvent event = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER);
        when(mActionHandler.openItem(eq(mDetails), anyInt(), anyInt())).thenReturn(true);

        boolean handled = mKeyInputHandler.onKey(mDetails, KeyEvent.KEYCODE_ENTER, event);

        assertTrue(handled);
        verify(mActionHandler).openItem(eq(mDetails), eq(VIEW_TYPE_REGULAR), eq(VIEW_TYPE_NONE));
    }

    @Test
    @DisableFlags({Flags.FLAG_DESKTOP_FILE_HANDLING_RO, Flags.FLAG_USE_NEW_OPEN_WITH})
    public void testEnter_withFlagsDisabled_triggersOpenItemPreviewViewType() {
        KeyEvent event = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER);
        when(mActionHandler.openItem(eq(mDetails), anyInt(), anyInt())).thenReturn(true);

        boolean handled = mKeyInputHandler.onKey(mDetails, KeyEvent.KEYCODE_ENTER, event);

        assertTrue(handled);
        verify(mActionHandler).openItem(eq(mDetails), eq(VIEW_TYPE_REGULAR), eq(VIEW_TYPE_PREVIEW));
    }
}
