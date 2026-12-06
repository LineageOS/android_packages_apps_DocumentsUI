/*
 * Copyright (C) 2016 The Android Open Source Project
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

package com.android.documentsui;

import static com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3;
import static com.android.documentsui.util.FlagUtils.isUsePeekPreviewFlagEnabled;
import static com.android.documentsui.util.Material3Config.getRes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.res.ColorStateList;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

import androidx.recyclerview.selection.SelectionTracker;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.documentsui.base.UserId;
import com.android.documentsui.dirlist.DocumentHolder;
import com.android.documentsui.dirlist.TestData;
import com.android.documentsui.dirlist.TestDocumentsAdapter;
import com.android.documentsui.rules.OverrideFlagsRule;
import com.android.documentsui.testing.KeyEvents;
import com.android.documentsui.testing.TestFeatures;
import com.android.documentsui.testing.TestGridLayoutManager;
import com.android.documentsui.testing.TestModel;
import com.android.documentsui.testing.TestRecyclerView;
import com.android.documentsui.testing.Views;

import com.google.android.material.button.MaterialButton;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class FocusManagerTest {

    @Rule public final OverrideFlagsRule mOverrideFlagsRule = new OverrideFlagsRule();

    private static final String TEST_AUTHORITY = "test_authority";

    private static final List<String> ITEMS = TestData.create(10);

    private FocusManager mManager;
    private FocusTestRecyclerView mView;
    private TestGridLayoutManager mTestGridLayoutManager;
    private SelectionTracker<String> mSelectionMgr;
    private TestFeatures mFeatures;

    private static class FocusTestRecyclerView extends TestRecyclerView {
        private TestDocumentsAdapter mAdapter;

        FocusTestRecyclerView(Context context) {
            super(context);
        }

        @Override
        protected LayoutParams generateDefaultLayoutParams() {
            // Provide default LayoutParams when child views are added to this RecyclerView.
            // By default, RecyclerView delegates layout params generation to its LayoutManager,
            // which throws an IllegalStateException if no real LayoutManager is attached.
            return new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        @Override
        protected boolean checkLayoutParams(ViewGroup.LayoutParams p) {
            // Allow direct addition of mock child views without strict LayoutParams type checks.
            return true;
        }

        @Override
        public RecyclerView.Adapter getAdapter() {
            return mAdapter != null ? mAdapter : super.getAdapter();
        }

        @Override
        public void setItems(List<String> modelIds) {
            removeAllViews();
            List<RecyclerView.ViewHolder> holders = new ArrayList<>();
            for (String modelId : modelIds) {
                View itemView = Views.createTestView();
                when(itemView.isEnabled()).thenReturn(true);
                holders.add(new TestViewHolder(getContext(), itemView));
                // Add the view to the ViewGroup so view.getParent() returns this RecyclerView.
                addView(itemView);
            }
            setHolders(holders);
            if (mAdapter == null) {
                mAdapter = new TestDocumentsAdapter(modelIds);
            } else {
                mAdapter.updateTestModelIds(modelIds);
            }
            if (getLayoutManager() instanceof TestGridLayoutManager) {
                // Ensure the layout manager reports the last item as visible for bounds checks.
                ((TestGridLayoutManager) getLayoutManager())
                        .setLastVisibleItemPosition(modelIds.size() - 1);
            }
        }

        public static FocusTestRecyclerView create(List<String> modelIds) {
            FocusTestRecyclerView view =
                    new FocusTestRecyclerView(
                            InstrumentationRegistry.getInstrumentation().getTargetContext());
            view.setItems(modelIds);
            return view;
        }
    }

    @Before
    public void setUp() throws Exception {
        mView = FocusTestRecyclerView.create(ITEMS);
        mTestGridLayoutManager = TestGridLayoutManager.create();
        mView.setLayoutManager(mTestGridLayoutManager);

        mSelectionMgr = SelectionHelpers.createTestInstance(ITEMS);
        mFeatures = new TestFeatures();
        mManager = new FocusManager(mFeatures, mSelectionMgr, null, null, 0).reset(mView,
                new TestModel(UserId.DEFAULT_USER, TEST_AUTHORITY, mFeatures));
    }

    @Test
    public void testFocus() {
        mManager.focusDocument(Integer.toString(3));
        mView.assertItemViewFocused(3);
     }

    @Test
    public void testPendingFocus() {
       mManager.focusDocument(Integer.toString(10));
       List<String> mutableItems = TestData.create(11);
       mView.setItems(mutableItems);
       mManager.onLayoutCompleted();
       // Should only be called once
       mView.assertItemViewFocused(10);
    }

    @Test
    public void testUpdateFocusPosition() {
        assumeTrue(
                "Skipping test because FLAG_USE_PEEK_PREVIEW_RO is disabled",
                isUsePeekPreviewFlagEnabled());
        mManager.updateFocusPosition(Integer.toString(3));
        assertEquals(3, mView.scrollPos);

        // Verify that focus was not grabbed by the item view, keeping Peek overlay focused.
        View itemView = mView.findViewHolderForAdapterPosition(3).itemView;
        verify(itemView, never()).requestFocus();

        // Verify that when focus returns to the directory list, item 3 receives focus.
        assertTrue(mManager.focusDirectoryList());
        mView.assertItemViewFocused(3);
    }

    @Test
    public void testFocusDirectoryList_noItemsToFocus() {
        mView = FocusTestRecyclerView.create(new ArrayList<>());
        mManager = new FocusManager(
                mFeatures, SelectionHelpers.createTestInstance(), null, null, 0)
                .reset(mView, new TestModel(UserId.DEFAULT_USER, TEST_AUTHORITY, mFeatures));
        assertFalse(mManager.focusDirectoryList());
    }

    @Test
    public void testFocusDirectoryList_noVisibleItems() {
        mTestGridLayoutManager.setFirstVisibleItemPosition(RecyclerView.NO_POSITION);
        assertFalse(mManager.focusDirectoryList());
    }

    @Test
    @DisableFlags(FLAG_USE_MATERIAL3)
    public void testFocusDirectoryList_hasSelection() {
        mSelectionMgr.select("0");
        assertFalse(mManager.focusDirectoryList());
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testFocusDirectoryList_hasSelection_StillCanFocus() {
        // When use_material3 is on, even the directory list has a file selected, we still allow the
        // focusDirectoryList() happen.
        mSelectionMgr.select("0");
        assertTrue(mManager.focusDirectoryList());
    }

    @Test
    public void testFocusDirectoryList_invalidContentScope() {
        mManager = new FocusManager(
                mFeatures, SelectionHelpers.createTestInstance(), null, null, 0);
        // pass if no exception is thrown.
        mManager.focusDirectoryList();
    }

    @Test
    public void testOnFocusChange_invalidContentScope() {
        mManager = new FocusManager(
                mFeatures, SelectionHelpers.createTestInstance(), null, null, 0);
        // pass if no exception is thrown.
        mManager.onFocusChange(Views.createTestView(), true);
    }

    @Test
    public void testClearFocus_invalidContentScope() {
        mManager = new FocusManager(
                mFeatures, SelectionHelpers.createTestInstance(), null, null, 0);
        // pass if no exception is thrown.
        mManager.clearFocus();
    }

    @Test
    public void testFocusDocument_invalidContentScope() {
        mManager = new FocusManager(
                mFeatures, SelectionHelpers.createTestInstance(), null, null, 0);
        // pass if no exception is thrown.
        mManager.focusDocument(Integer.toString(0));
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testFocusDirectoryList_SkipsMessageBanner() {
        // Setup: Add a null item to represent the message banner at position 0.
        List<String> itemsWithBanner = new ArrayList<>();
        itemsWithBanner.add(null);
        itemsWithBanner.addAll(ITEMS);

        mView.setItems(itemsWithBanner);
        mManager.reset(mView, new TestModel(UserId.DEFAULT_USER, TEST_AUTHORITY, mFeatures));

        mTestGridLayoutManager.setFirstVisibleItemPosition(0);

        // Action: focus the directory list.
        assertTrue(mManager.focusDirectoryList());

        // Verification: It should skip position 0 (null) and focus position 1 (id "0").
        mView.assertItemViewFocused(1);
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testFocusDirectoryList_SkipsDisabledItems() {
        mView.setItemEnabled(0, false);
        mView.setItemEnabled(1, false);
        mManager.reset(mView, new TestModel(UserId.DEFAULT_USER, TEST_AUTHORITY, mFeatures));

        mTestGridLayoutManager.setFirstVisibleItemPosition(0);
        mTestGridLayoutManager.setLastVisibleItemPosition(5);

        // Action: focus the directory list.
        assertTrue(mManager.focusDirectoryList());

        // Verification: It should skip position 0,1 (disabled) and focus position 2.
        mView.assertItemViewFocused(2);
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testSetButtonFocus_normalButton() {
        Button button = mock(Button.class);

        FocusManager.setButtonFocusStyle(button);

        // Verify the focus listener is not added for normal button.
        verify(button, never()).setOnFocusChangeListener(any());
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testSetButtonFocus_materialButton() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        // Material button requires a material theme.
        context.setTheme(getRes(R.style.DocumentsTheme));
        context.getTheme().applyStyle(getRes(R.style.DocumentsDefaultTheme), false);

        MaterialButton button = spy(new MaterialButton(context));
        ColorStateList originalColor = mock(ColorStateList.class);
        int originalWidth = 50; // a random big number
        button.setStrokeColor(originalColor);
        button.setStrokeWidth(originalWidth);
        when(button.hasWindowFocus()).thenReturn(true);

        FocusManager.setButtonFocusStyle(button);

        ArgumentCaptor<View.OnFocusChangeListener> focusChangeCaptor =
                ArgumentCaptor.forClass(View.OnFocusChangeListener.class);
        verify(button).setOnFocusChangeListener(focusChangeCaptor.capture());

        // Verify button style has changed when it's focused.
        focusChangeCaptor.getValue().onFocusChange(button, /* hasFocus= */ true);
        assertNotEquals(originalColor, button.getStrokeColor());
        assertNotEquals(originalWidth, button.getStrokeWidth());

        // Verify button style will be restored when it's not focused.
        focusChangeCaptor.getValue().onFocusChange(button, /* hasFocus= */ false);
        assertEquals(originalColor, button.getStrokeColor());
        assertEquals(originalWidth, button.getStrokeWidth());
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testHandleKey_NavigationKey_ShiftPressed_SetsFocusRingActive() {
        KeyEvent event = KeyEvents.createShiftKey(KeyEvent.ACTION_DOWN);
        DocumentHolder doc = (DocumentHolder) mView.findViewHolderForAdapterPosition(0);

        mManager.handleKey(doc, KeyEvent.KEYCODE_DPAD_UP, event);

        assertTrue(mManager.isFocusRingActive());
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testHandleKey_NavigationKey_CtrlPressed_SetsFocusRingActive() {
        KeyEvent event = KeyEvents.createCtrlKey(KeyEvent.ACTION_DOWN);
        DocumentHolder doc = (DocumentHolder) mView.findViewHolderForAdapterPosition(0);

        mManager.handleKey(doc, KeyEvent.KEYCODE_DPAD_DOWN, event);

        assertTrue(mManager.isFocusRingActive());
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testHandleKey_NavigationKey_NoModifiers_SetsFocusRingInactive() {
        KeyEvent event =
                KeyEvents.createTestEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP, 0);
        DocumentHolder doc = (DocumentHolder) mView.findViewHolderForAdapterPosition(0);

        mManager.handleKey(doc, KeyEvent.KEYCODE_DPAD_UP, event);

        assertFalse(mManager.isFocusRingActive());
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testHandleKey_CtrlSpace_SetsFocusRingActive() {
        KeyEvent event = KeyEvents.createCtrlKey(KeyEvent.ACTION_DOWN);
        DocumentHolder doc = (DocumentHolder) mView.findViewHolderForAdapterPosition(0);

        mManager.handleKey(doc, KeyEvent.KEYCODE_SPACE, event);

        assertTrue(mManager.isFocusRingActive());
    }

    @Test
    public void testHandleKey_dpadRight_inListMode_focusesNextItem() {
        assumeTrue(
                "Skipping test because FLAG_USE_PEEK_PREVIEW_RO is disabled",
                isUsePeekPreviewFlagEnabled());
        when(mTestGridLayoutManager.getSpanCount()).thenReturn(1);
        DocumentHolder doc = (DocumentHolder) mView.findViewHolderForAdapterPosition(1);
        View currentView = doc.itemView;
        View nextView = mView.findViewHolderForAdapterPosition(2).itemView;
        when(currentView.focusSearch(View.FOCUS_FORWARD)).thenReturn(nextView);

        KeyEvent event =
                KeyEvents.createTestEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0);
        assertTrue(mManager.handleKey(doc, KeyEvent.KEYCODE_DPAD_RIGHT, event));
        mView.assertItemViewFocused(2);
    }

    @Test
    public void testHandleKey_dpadLeft_inListMode_focusesPreviousItem() {
        assumeTrue(
                "Skipping test because FLAG_USE_PEEK_PREVIEW_RO is disabled",
                isUsePeekPreviewFlagEnabled());
        when(mTestGridLayoutManager.getSpanCount()).thenReturn(1);
        DocumentHolder doc = (DocumentHolder) mView.findViewHolderForAdapterPosition(1);
        View currentView = doc.itemView;
        View prevView = mView.findViewHolderForAdapterPosition(0).itemView;
        when(currentView.focusSearch(View.FOCUS_BACKWARD)).thenReturn(prevView);

        KeyEvent event =
                KeyEvents.createTestEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 0);
        assertTrue(mManager.handleKey(doc, KeyEvent.KEYCODE_DPAD_LEFT, event));
        mView.assertItemViewFocused(0);
    }

    @Test
    public void testHandleKey_dpadRight_inGridMode_focusesNextItem() {
        assumeTrue(
                "Skipping test because FLAG_USE_PEEK_PREVIEW_RO is disabled",
                isUsePeekPreviewFlagEnabled());
        when(mTestGridLayoutManager.getSpanCount()).thenReturn(4);
        DocumentHolder doc = (DocumentHolder) mView.findViewHolderForAdapterPosition(1);
        View currentView = doc.itemView;
        View nextView = mView.findViewHolderForAdapterPosition(2).itemView;
        when(currentView.focusSearch(View.FOCUS_FORWARD)).thenReturn(nextView);

        KeyEvent event =
                KeyEvents.createTestEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0);
        assertTrue(mManager.handleKey(doc, KeyEvent.KEYCODE_DPAD_RIGHT, event));
        mView.assertItemViewFocused(2);
    }

    @Test
    public void testHandleKey_dpadLeft_inGridMode_focusesPreviousItem() {
        assumeTrue(
                "Skipping test because FLAG_USE_PEEK_PREVIEW_RO is disabled",
                isUsePeekPreviewFlagEnabled());
        when(mTestGridLayoutManager.getSpanCount()).thenReturn(4);
        DocumentHolder doc = (DocumentHolder) mView.findViewHolderForAdapterPosition(1);
        View currentView = doc.itemView;
        View prevView = mView.findViewHolderForAdapterPosition(0).itemView;
        when(currentView.focusSearch(View.FOCUS_BACKWARD)).thenReturn(prevView);

        KeyEvent event =
                KeyEvents.createTestEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 0);
        assertTrue(mManager.handleKey(doc, KeyEvent.KEYCODE_DPAD_LEFT, event));
        mView.assertItemViewFocused(0);
    }
}


