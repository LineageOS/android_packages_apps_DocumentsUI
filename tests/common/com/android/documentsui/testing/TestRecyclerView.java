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

package com.android.documentsui.testing;

import android.content.Context;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.InstrumentationRegistry;

import com.android.documentsui.TestConfigStore;
import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.dirlist.DocumentHolder;
import com.android.documentsui.dirlist.TestDocumentsAdapter;

import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;

public class TestRecyclerView extends RecyclerView {

    private List<RecyclerView.ViewHolder> mHolders = new ArrayList<>();
    private TestDocumentsAdapter adapter;
    private RecyclerView.LayoutManager mLayoutManager;

    public TestRecyclerView(Context context) {
        super(context);
    }

    @Override
    public ViewHolder getChildViewHolder(View child) {
        return mHolders.get(0);
    }

    public void setHolders(List<ViewHolder> holders) {
        mHolders = holders;
    }

    @Override
    public ViewHolder findViewHolderForAdapterPosition(int position) {
        return mHolders.get(position);
    }

    @Override
    public int getChildAdapterPosition(View child) {
        for (int i = 0; i < mHolders.size(); i++) {
            if (mHolders.get(i).itemView == child) {
                return i;
            }
        }
        return RecyclerView.NO_POSITION;
    }

    @Override
    public void addOnScrollListener(OnScrollListener listener) {
    }

    public int scrollPos = NO_POSITION;

    @Override
    public void scrollToPosition(int position) {
        scrollPos = position;
    }

    @Override
    public void smoothScrollToPosition(int position) {
    }

    @Override
    public RecyclerView.Adapter getAdapter() {
        return adapter;
    }

    @Override
    public void setLayoutManager(LayoutManager manager) {
        mLayoutManager = manager;
    }

    @Override
    public RecyclerView.LayoutManager getLayoutManager() {
        return mLayoutManager;
    }

    public void setItems(List<String> modelIds) {
        mHolders = new ArrayList<>();
        for (String modelId: modelIds) {
            View itemView = Views.createTestView();
            Mockito.when(itemView.isEnabled()).thenReturn(true);
            mHolders.add(new TestViewHolder(getContext(), itemView));
        }
        adapter.updateTestModelIds(modelIds);
        // Set the last model as the last visible position for testing purpose.
        if (mLayoutManager instanceof TestGridLayoutManager) {
            ((TestGridLayoutManager) mLayoutManager)
                    .setLastVisibleItemPosition(modelIds.size() - 1);
        }
    }

    /**
     * Set the measured width and height of the View.
     * @param measuredWidth
     * @param measuredHeight
     */
    public void setMeasuredWithAndHeight(int measuredWidth, int measuredHeight) {
        setMeasuredDimension(measuredWidth, measuredHeight);
    }

    public static TestRecyclerView create(List<String> modelIds) {
        final TestRecyclerView view =
                new TestRecyclerView(InstrumentationRegistry.getTargetContext());
        view.mHolders = new ArrayList<>();
        for (String modelId: modelIds) {
            View itemView = Views.createTestView();
            Mockito.when(itemView.isEnabled()).thenReturn(true);
            view.mHolders.add(new TestViewHolder(view.getContext(), itemView));
        }
        view.adapter = new TestDocumentsAdapter(modelIds);
        return view;
    }

    public void assertItemViewFocused(int pos) {
        Mockito.verify(mHolders.get(pos).itemView).requestFocus();
    }

    /** Set item view's enable/disable by mocking its isEnabled() method. */
    public void setItemEnabled(int pos, boolean enabled) {
        View itemView = mHolders.get(pos).itemView;
        Mockito.when(itemView.isEnabled()).thenReturn(enabled);
    }

    public static class TestViewHolder extends DocumentHolder {
        public TestViewHolder(Context context, View itemView) {
            super(context, itemView, new TestConfigStore());
        }

        @Override
        public void bind(
                DocumentInfo doc,
                String modelId,
                @Nullable String summary,
                boolean justFinishedSync) {}
    }
}
