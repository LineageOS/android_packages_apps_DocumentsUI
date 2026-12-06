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

package com.android.documentsui.sidebar;

import static com.android.documentsui.util.Material3Config.getRes;

import android.view.DragEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.LayoutRes;
import androidx.annotation.Nullable;

import com.android.documentsui.MenuManager;
import com.android.documentsui.R;
import com.android.documentsui.base.State;
import com.android.documentsui.base.UserId;

/**
 * Describes a root navigation point of documents. Each one of them is presented as an item in the
 * sidebar
 */
public abstract class Item {
    private final @LayoutRes int mLayoutId;
    /**
     * This is to manage the item selection state in RecyclerView, with ListView the selection
     * state is managed by the list via `setChoiceMode`, but there's no such thing in RecyclerView,
     * we need to maintain that in the model layer here and do control the selection logic in the
     * adapter.
     */
    private boolean mIsSelected;

    public final UserId userId;
    final String stringId;

    public Item(@LayoutRes int layoutId, String stringId, UserId userId) {
        mLayoutId = layoutId;
        this.stringId = stringId;
        this.userId = userId;
    }

    public View getView(View convertView, ViewGroup parent) {
        if (convertView == null
                || (Integer) convertView.getTag(getRes(R.id.layout_id_tag)) != mLayoutId) {
            convertView = LayoutInflater.from(parent.getContext())
                    .inflate(mLayoutId, parent, false);
        }
        convertView.setTag(getRes(R.id.layout_id_tag), mLayoutId);
        bindView(convertView);
        return convertView;
    }

    abstract void bindView(View convertView);

    abstract boolean isRoot();

    boolean isShortcut() {
        return false;
    }

    abstract void open();

    /**
     * Get the root or app summary such as account information.
     */
    public @Nullable String getSummary() {
        return null;
    }

    boolean isDropTarget() {
        return false;
    }

    boolean dropOn(DragEvent event) {
        return false;
    }

    boolean showAppDetails() {
        return false;
    }

    /** Returns true if this item supports showing app details on long press. */
    boolean supportsShowAppDetails(State state) {
        return false;
    }

    /** Returns true if this item supports context menu. */
    public boolean supportsContextMenu() {
        return false;
    }

    void createContextMenu(Menu menu, MenuInflater inflater, MenuManager menuManager) {}

    public void setSelected(boolean selected) {
        mIsSelected = selected;
    }

    public boolean isSelected() {
        return mIsSelected;
    }
}
