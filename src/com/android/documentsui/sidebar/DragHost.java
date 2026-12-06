/*
 * Copyright (C) 2017 The Android Open Source Project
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

import static com.android.documentsui.util.FlagUtils.isDragsFromOtherAppsEnabled;
import static com.android.documentsui.util.FlagUtils.isUseMaterial3FlagEnabled;

import android.app.Activity;
import android.util.Log;
import android.view.View;

import com.android.documentsui.AbstractDragHost;
import com.android.documentsui.ActionHandler;
import com.android.documentsui.DragAndDropManager;
import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.base.Lookup;
import com.android.documentsui.base.SidebarEntryItemInfo;

/**
 * Drag host for items in {@link RootsFragment}.
 */
class DragHost extends AbstractDragHost {

    private static final String TAG = "RootsDragHost";
    private static final int DRAG_LOAD_TIME_OUT = 500;

    private final Activity mActivity;
    private final Lookup<View, Item> mDestinationLookup;
    private final ActionHandler mActions;
    private View mCurrentDragEnteredView;

    DragHost(
            Activity activity,
            DragAndDropManager dragAndDropManager,
            Lookup<View, Item> destinationLookup,
            ActionHandler actions) {
        super(dragAndDropManager);
        mActivity = activity;
        mDragAndDropManager = dragAndDropManager;
        mDestinationLookup = destinationLookup;
        mActions = actions;
    }

    @Override
    public void runOnUiThread(Runnable runnable) {
        mActivity.runOnUiThread(runnable);
    }

    @Override
    public boolean canHandleDragEvent(View v) {
        if (!isDragsFromOtherAppsEnabled() && !mDragAndDropManager.isDragFromSameApp()) {
            return false;
        }
        return v instanceof RootItemView;
    }

    @Override
    public void setDropTargetHighlight(View v, boolean highlight) {
        // SpacerView doesn't have DragListener so this view is guaranteed to be a RootItemView.
        RootItemView itemView = (RootItemView) v;
        itemView.setHighlight(highlight);
    }

    @Override
    public void onViewHovered(View v) {
        // SpacerView doesn't have DragListener so this view is guaranteed to be a RootItemView.
        RootItemView itemView = (RootItemView) v;
        itemView.drawRipple();

        final Item item = mDestinationLookup.lookup(v);
        if (item != null) {
            item.open();
        }
    }

    @Override
    public void onDragEntered(View v) {
        mCurrentDragEnteredView = v;
        final Item item = mDestinationLookup.lookup(v);

        // If a read-only root, no need to see if top level is writable (it's not)
        if (!item.isDropTarget()) {
            mDragAndDropManager.updateStateToNotAllowed(v);

            if (isUseMaterial3FlagEnabled()) {
                // SpacerView doesn't have DragListener so this view is guaranteed to be a
                // RootItemView.
                RootItemView itemView = (RootItemView) v;
                itemView.setError(true);
            }
            return;
        }

        final BaseSidebarEntryItem sidebarItem = (BaseSidebarEntryItem) item;
        if (mDragAndDropManager.updateState(v, sidebarItem.getItemInfo(), null)
                == DragAndDropManager.STATE_UNKNOWN) {
            SidebarEntryItemInfo itemInfo = sidebarItem.getItemInfo();
            mActions.getDocument(
                    itemInfo.getRoot().authority,
                    itemInfo.getDocumentId(),
                    itemInfo.getRoot().userId,
                    DRAG_LOAD_TIME_OUT,
                    (DocumentInfo doc) -> {
                        if (mCurrentDragEnteredView == null) {
                            // getDocument task takes too long to return, the view is not being
                            // drag-entered anymore, no need to update drop shadow.
                            return;
                        }
                        updateDropShadow(v, sidebarItem, doc);
                    });
        }
    }

    @Override
    public void onDragExited(View v) {
        super.onDragExited(v);
        // Reset this because the drag moves to another sidebar root.
        mCurrentDragEnteredView = null;
    }

    @Override
    public void onDragEnded() {
        super.onDragEnded();
        // Reset this because the drag has ended. This can be triggered without triggering
        // `onDragExited`, e.g. drag to a root and release immediately.
        mCurrentDragEnteredView = null;
    }

    private void updateDropShadow(View v, BaseSidebarEntryItem sidebarItem, DocumentInfo destDoc) {
        if (destDoc == null) {
            Log.e(TAG, "Destination DocumentInfo is null. Defaulting to unknown.");
        } else {
            sidebarItem.setDocInfo(destDoc);
            mDragAndDropManager.updateState(v, sidebarItem.getItemInfo(), destDoc);
        }
    }
}
