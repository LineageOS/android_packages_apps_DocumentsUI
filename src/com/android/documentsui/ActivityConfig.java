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

import static com.android.documentsui.util.FlagUtils.isSyncStateEnabled;

import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.base.DocumentStack;
import com.android.documentsui.base.State;

/**
 * Provides support for specializing the DirectoryFragment to the "host" Activity.
 * Feel free to expand the role of this class to handle other specializations.
 */
public abstract class ActivityConfig {

    /**
     * Subtly different from isDocumentEnabled. The reason may be illuminated as follows. A folder
     * is enabled such that it may be double clicked, even in settings when the folder itself cannot
     * be selected. This may also be true of container types.
     */
    public boolean canSelectType(DocumentInfo doc, State state, boolean isOnline) {

        // This canSelectType type is implemented in the base class (ActivityConfig, this class)
        // and can be overridden in its subclasses (files.Config, which does not override, and
        // picker.Config, which does override).
        //
        // As of June 2026, DocumentsUI files-and-folders had a 2x2 matrix of states: (disabled |
        // enabled) x (not-selectable | selectable). As discussed on b/525155276, this was
        // confusing and in July 2026, we simplified to two states: disabled-and-not-selectable,
        // enabled-and-selectable. Abled-ness was the same as selectable. That change was guarded
        // by the isPickerFilterShowsGrayedOutEnabled flag.
        //
        // However, some tests (in SyncStateUiTest) assumed that, in file-manager (not file-picker)
        // mode, disabled-when-offline items were still able to have their right-click context-menu
        // shown, even though they were disabled. In-file-picker-mode was exempt from such tests
        // because SyncStateUiTest.kt literally says:
        //
        // assumeFalse(
        //     "Virtual files can't be selected in picker mode and so don't have menus",
        //     isInPicker,
        // )
        //
        // In the short term, to keep the tests green, we do "simplify from four to two states"
        // only in the file-picker, and thus comment out the code below in this base class (so that
        // file-manager has "four states" and so items in the weird disabled-but-selectable state
        // can be right-click-menu-able). In the long term, to meet the consistency vision as
        // articuted by UX in b/525155276, possibly after further UX consultation on disabledness
        // and right-click-ability, we should uncomment the code and adjust the tests.

        // if (isPickerFilterShowsGrayedOutEnabled()) {
        //     return isDocumentEnabled(doc, state, isOnline);
        // }

        // We should also then re-add this fragment back to canSelectType's doc comment.
        /*
         * <p>That (above) is the historical semantics. When
         * FlagUtils.isPickerFilterShowsGrayedOutEnabled, there is no subtle difference.
         */

        return true;
    }

    /** Returns whether a document is enabled. */
    public boolean isDocumentEnabled(DocumentInfo doc, State state, boolean isOnline) {
        if (!isSyncStateEnabled()) {
            return true;
        }
        if (doc.isDirectory()) {
            // Directories are always enabled.
            return true;
        }
        return isContentAvailable(doc, state, isOnline);
    }

    /**
     * Returns whether the document has content available, either locally or that can be downloaded.
     * Content is assumed to always be available if the system is online or the document is not on a
     * root that has limited functionality when offline.
     *
     * <p>However, is this is not the case, then files are only available if their content is
     * available locally and directories are assumed unavailable because they may contain files that
     * don't have available content.
     */
    public boolean isContentAvailable(DocumentInfo doc, State state, boolean isOnline) {
        if (!isSyncStateEnabled()) {
            return true;
        }

        if (!doc.rootHasLimitedFunctionalityWhenOffline) {
            // Documents on roots that are not affected by the online status are always available.
            return true;
        }

        if (isOnline) {
            // The content should be downloadable and thus available.
            return true;
        }

        if (doc.isDirectory()) {
            // Directories may contain files that don't have available content.
            return false;
        }

        return doc.isContentAvailableLocally();
    }

    /**
     * When managed mode is enabled, there will be special UI behaviors: 1) active downloads will be
     * visible in the UI. 2) Android/[data|obb|sandbox] directories will not be hidden.
     */
    public boolean managedModeEnabled(DocumentStack stack) {
        return false;
    }

    /**
     * Whether drag n' drop is allowed in this context
     */
    public boolean dragAndDropEnabled() {
        return false;
    }
}
