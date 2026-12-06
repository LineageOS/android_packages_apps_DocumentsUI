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

package com.android.documentsui;

import static com.android.documentsui.base.SharedMinimal.DEBUG;
import static com.android.documentsui.base.SharedMinimal.VERBOSE;
import static com.android.documentsui.util.FlagUtils.isSearchV2Enabled;
import static com.android.documentsui.util.FlagUtils.isSyncStateEnabled;
import static com.android.documentsui.util.FlagUtils.isUpdateLoadingStateOnNullExtrasEnabled;

import android.app.AuthenticationRequiredException;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.util.Log;

import androidx.annotation.IntDef;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.recyclerview.selection.Selection;

import com.android.documentsui.base.DocumentFilters;
import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.base.EventListener;
import com.android.documentsui.base.Features;
import com.android.documentsui.base.UserId;
import com.android.documentsui.sorting.InMemorySortingCursorWrapper;
import com.android.documentsui.sorting.SortDimension;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The data model for the current loaded directory.
 */
public class Model {

    private static final String TAG = "Model";

    public @Nullable String info;
    public @Nullable String error;
    public @Nullable DocumentInfo doc;

    /** Keeps track if the update method has been called. */
    private boolean mUpdated = false;

    private final Features mFeatures;

    /** Maps Model ID to cursor positions, for looking up items by Model ID. */
    private final Map<String, Integer> mPositions = new HashMap<>();
    private final Set<String> mFileNames = new HashSet<>();
    private final Set<String> mSyncInProgressModelIds = new HashSet<>();

    private boolean mIsLoading;
    private boolean mHasLimitedFunctionalityWhenOffline;

    private List<EventListener<Update>> mUpdateListeners = new ArrayList<>();

    /** Used to update the summaries. */
    private final ModelSummariesUpdate mSummariesUpdate = new ModelSummariesUpdate();

    private @Nullable Cursor mCursor;
    private int mCursorCount;
    private String mIds[] = new String[0];

    public Model(Features features) {
        mFeatures = features;
    }

    public void addUpdateListener(EventListener<Update> listener) {
        mUpdateListeners.add(listener);
    }

    public void removeUpdateListener(EventListener<Update> listener) {
        mUpdateListeners.remove(listener);
    }

    private void notifyUpdateListeners() {
        for (EventListener<Update> handler: mUpdateListeners) {
            handler.accept(Update.UPDATE);
        }
    }

    private void notifyUpdateListeners(Exception e) {
        Update error = new Update(e, mFeatures.isRemoteActionsEnabled());
        for (EventListener<Update> handler: mUpdateListeners) {
            handler.accept(error);
        }
    }

    private void handleUpdateException(Exception e) {
        reset(); // Resets this model to avoid access to old cursors.
        notifyUpdateListeners(e);
    }

    /** Adds a summary update listener. */
    public void addSummaryUpdateListener(SummaryUpdateListener listener) {
        mSummariesUpdate.addSummaryUpdateListener(listener);
    }

    /** Removes a summary update listener. */
    public void removeSummaryUpdateListener(SummaryUpdateListener listener) {
        mSummariesUpdate.removeSummaryUpdateListener(listener);
    }

    /** Updates the summaries in the model. Delegates to ModelSummariesUpdate. */
    public void updateSummaries(Map<String, String> summaries) {
        // Pass the mPositions map to the updateSummaries method.
        mSummariesUpdate.updateSummaries(summaries, mPositions);
    }

    /** Gets the summary for a given model ID. Delegates to ModelSummariesUpdate. */
    public @Nullable String getSummary(String modelId) {
        return mSummariesUpdate.getSummary(modelId);
    }

    public void reset() {
        mCursor = null;
        mCursorCount = 0;
        mIds = new String[0];
        mPositions.clear();
        info = null;
        error = null;
        doc = null;
        mIsLoading = false;
        mHasLimitedFunctionalityWhenOffline = false;
        mFileNames.clear();
        mSyncInProgressModelIds.clear();
        mSummariesUpdate.reset();
        mUpdated = false;
        notifyUpdateListeners();
    }

    /**
     * Attempts to re-sort the model in-place if the current cursor is an
     * InMemorySortingCursorWrapper. This avoids a full reload from the provider.
     *
     * @return true if the model was re-sorted in-place, false otherwise.
     */
    public boolean reSort(SortDimension dimension) {
        if (mCursor instanceof InMemorySortingCursorWrapper) {
            InMemorySortingCursorWrapper wrapper = (InMemorySortingCursorWrapper) mCursor;

            // Perform the in-memory sort.
            wrapper.reSort(dimension);

            // Update our local mapping state to match the new cursor order.
            mIds = wrapper.getModelIds();
            mPositions.clear();
            for (int i = 0; i < mCursorCount; ++i) {
                mPositions.put(mIds[i], i);
            }

            notifyUpdateListeners();
            return true;
        }
        return false;
    }

    /**
     * Updates the model with the given directory result.
     *
     * @param result The directory result to update the model with.
     */
    public void update(DirectoryResult result) {
        assert(result != null);
        if (DEBUG) {
            Log.i(TAG, "Updating model with new result set.");
        }

        if (result.exception != null) {
            Log.e(TAG, "Error while loading directory contents", result.exception);
            handleUpdateException(result.exception);
            return;
        }

        mCursor = result.getCursor();
        if (mCursor == null) {
            handleUpdateException(new IllegalStateException("Cursor is null."));
            return;
        }
        mCursorCount = mCursor.getCount();
        doc = result.doc;

        final String[] modelIds = result.getModelIds();
        final Set<String> fileNames = result.getFileNames();
        if (modelIds == null || fileNames == null) {
            handleUpdateException(new IllegalStateException("Model IDs or file names are null."));
            return;
        }

        mIds = modelIds;
        mFileNames.clear();
        mFileNames.addAll(fileNames);

        // Populate the positions.
        mPositions.clear();
        for (int i = 0; i < mCursorCount; ++i) {
            mPositions.put(mIds[i], i);
        }

        // Remember that the model has been updated with result without error.
        mUpdated = true;

        if (isSyncStateEnabled()) {
            mSyncInProgressModelIds.clear();
            if (result.getSyncInProgressModelIds() != null) {
                mSyncInProgressModelIds.addAll(result.getSyncInProgressModelIds());
            }
            mHasLimitedFunctionalityWhenOffline = result.getHasLimitedFunctionalityWhenOffline();
        }

        final Bundle extras = mCursor.getExtras();
        if (extras == null) {
            if (isSearchV2Enabled() || isUpdateLoadingStateOnNullExtrasEnabled()) {
                mIsLoading = false;
            }
        } else {
            info = extras.getString(DocumentsContract.EXTRA_INFO);
            error = extras.getString(DocumentsContract.EXTRA_ERROR);
            mIsLoading = extras.getBoolean(DocumentsContract.EXTRA_LOADING, false);
        }

        notifyUpdateListeners();
    }

    public Set<String> getSyncInProgressModelIds() {
        return mSyncInProgressModelIds;
    }

    /**
     * Whether the directory result is from querying a single root that has limited functionality
     * when offline or is from querying multiple roots where at least one of them has limited
     * functionality when offline and contains files.
     */
    public boolean hasLimitedFunctionalityWhenOffline() {
        return mHasLimitedFunctionalityWhenOffline;
    }

    /**
     * Explicitly sets whether this model is in the loading state or not.
     * @param loading If this model is considered to be loading new content.
     */
    public void setLoading(boolean loading) {
        if (isSearchV2Enabled()) {
            if (mIsLoading != loading) {
                mIsLoading = loading;
                notifyUpdateListeners();
            }
        }
    }

    @VisibleForTesting
    public int getItemCount() {
        return mCursorCount;
    }

    public boolean hasFileWithName(String name) {
        return mFileNames.contains(name);
    }

    public @Nullable Cursor getItem(String modelId) {
        Integer pos = mPositions.get(modelId);
        if (pos == null) {
            if (DEBUG) {
                Log.d(TAG, "Unabled to find cursor position for modelId: " + modelId);
            }
            return null;
        }

        if (!mCursor.moveToPosition(pos)) {
            if (DEBUG) {
                Log.d(TAG,
                    "Unabled to move cursor to position " + pos + " for modelId: " + modelId);
            }
            return null;
        }

        return mCursor;
    }

    public boolean isLoading() {
        return mIsLoading;
    }

    public List<DocumentInfo> getDocuments(Selection<String> selection) {
        return loadDocuments(selection, DocumentFilters.ANY);
    }

    public @Nullable DocumentInfo getDocument(String modelId) {
        final Cursor cursor = getItem(modelId);
        return (cursor == null)
                ? null
                : DocumentInfo.fromDirectoryCursor(cursor);
    }

    public List<DocumentInfo> loadDocuments(Selection<String> selection, Predicate<Cursor> filter) {
        final int size = (selection != null) ? selection.size() : 0;

        final List<DocumentInfo> docs =  new ArrayList<>(size);
        DocumentInfo doc;
        for (String modelId: selection) {
            doc = loadDocument(modelId, filter);
            if (doc != null) {
                docs.add(doc);
            }
        }
        return docs;
    }

    public boolean hasDocuments(Selection<String> selection, Predicate<Cursor> filter) {
        for (String modelId: selection) {
            if (loadDocument(modelId, filter) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return DocumentInfo, or null. If filter returns false, null will be returned.
     */
    private @Nullable DocumentInfo loadDocument(String modelId, Predicate<Cursor> filter) {
        final Cursor cursor = getItem(modelId);

        if (cursor == null) {
            Log.w(TAG, "Unable to obtain document for modelId: " + modelId);
            return null;
        }

        if (filter.test(cursor)) {
            return DocumentInfo.fromDirectoryCursor(cursor);
        }

        if (VERBOSE) Log.v(TAG, "Filtered out document from results: " + modelId);
        return null;
    }

    public Uri getItemUri(String modelId) {
        final Cursor cursor = getItem(modelId);
        return DocumentInfo.getUri(cursor);
    }

    public UserId getItemUserId(String modelId) {
        final Cursor cursor = getItem(modelId);
        return DocumentInfo.getUserId(cursor);
    }

    /**
     * @return An ordered array of model IDs representing the documents in the model. It is sorted
     *         according to the current sort order, which was set by the last model update.
     */
    public String[] getModelIds() {
        return mIds;
    }

    /**
     * @return Whether this model has been updated with directory result.
     */
    public boolean isUpdated() {
        return mUpdated;
    }

    /**
     * @return Whether the model is empty.
     */
    public boolean isEmpty() {
        return mIds.length == 0;
    }

    public static class Update {

        public static final Update UPDATE = new Update();

        @IntDef(value = {
                TYPE_UPDATE,
                TYPE_UPDATE_EXCEPTION
        })
        @Retention(RetentionPolicy.SOURCE)
        public @interface UpdateType {}
        public static final int TYPE_UPDATE = 0;
        public static final int TYPE_UPDATE_EXCEPTION = 1;

        private final @UpdateType int mUpdateType;
        private final @Nullable Exception mException;
        private final boolean mRemoteActionEnabled;

        private Update() {
            mUpdateType = TYPE_UPDATE;
            mException = null;
            mRemoteActionEnabled = false;
        }

        public Update(Exception exception, boolean remoteActionsEnabled) {
            assert(exception != null);
            mUpdateType = TYPE_UPDATE_EXCEPTION;
            mException = exception;
            mRemoteActionEnabled = remoteActionsEnabled;
        }

        public boolean isUpdate() {
            return mUpdateType == TYPE_UPDATE;
        }

        public boolean hasException() {
            return mUpdateType == TYPE_UPDATE_EXCEPTION;
        }

        public boolean hasAuthenticationException() {
            return mRemoteActionEnabled
                    && hasException()
                    && mException instanceof AuthenticationRequiredException;
        }

        public boolean hasCrossProfileException() {
            return mRemoteActionEnabled
                    && hasException()
                    && mException instanceof CrossProfileException;
        }

        public @Nullable Exception getException() {
            return mException;
        }
    }
}
