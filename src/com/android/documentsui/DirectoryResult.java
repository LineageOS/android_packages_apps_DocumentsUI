/*
 * Copyright (C) 2013 The Android Open Source Project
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

import static com.android.documentsui.util.FlagUtils.isSearchV2Enabled;
import static com.android.documentsui.util.FlagUtils.isSyncStateEnabled;

import android.content.ContentProviderClient;
import android.database.Cursor;
import android.os.FileUtils;
import android.util.Log;

import androidx.annotation.Nullable;

import com.android.documentsui.archives.ArchivesProvider;
import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.loaders.QueryOptions;

import java.util.HashSet;
import java.util.Set;

public class DirectoryResult implements AutoCloseable {

    private static final String TAG = "DirectoryResult";

    public Exception exception;
    public DocumentInfo doc;
    ContentProviderClient client;

    private Cursor mCursor;
    private @Nullable Set<String> mFileNames;
    private @Nullable String[] mModelIds;
    private @Nullable Set<String> mSyncInProgressModelIds;

    private boolean mHasLimitedFunctionalityWhenOffline = false;

    /** The query used when searching that originated this search result. */
    private @Nullable String mQuery;

    /** The query options used that originated this search result. */
    private @Nullable QueryOptions mQueryOptions;

    @Nullable
    public String getQuery() {
        return mQuery;
    }

    public void setQuery(@Nullable String query) {
        mQuery = query;
    }

    @Nullable
    public QueryOptions getQueryOptions() {
        return mQueryOptions;
    }

    public void setQueryOptions(@Nullable QueryOptions queryOptions) {
        mQueryOptions = queryOptions;
    }

    @Override
    public void close() {
        FileUtils.closeQuietly(mCursor);
        if (client != null && doc.isInArchive()) {
            ArchivesProvider.releaseArchive(client, doc.derivedUri);
        }
        FileUtils.closeQuietly(client);
        client = null;
        doc = null;

        setCursor(null);
    }

    /**
     * Sets the client on this result. Generally, this should be considered an ownership
     * transfer. The caller should set its own reference to null, to prevent further interactions
     * with the client.
     * @param client The client whose ownership is transferred to this result.
     */
    public void setClient(ContentProviderClient client) {
        this.client = client;
    }

    /**
     * @return The cursor associated with this directory result.
     */
    public @Nullable Cursor getCursor() {
        return mCursor;
    }

    /**
     * @return The model IDs associated with this directory result.
     */
    public @Nullable String[] getModelIds() {
        return mModelIds;
    }

    /**
     * @return The file names associated with this directory result.
     */
    public @Nullable Set<String> getFileNames() {
        return mFileNames;
    }

    /**
     * @return The model IDs for documents that have a sync in progress.
     */
    public @Nullable Set<String> getSyncInProgressModelIds() {
        return mSyncInProgressModelIds;
    }

    /**
     * Whether the directory result is from querying a single root that has limited functionality
     * when offline or is from querying multiple roots where at least one of them has limited
     * functionality when offline and contains files.
     */
    public boolean getHasLimitedFunctionalityWhenOffline() {
        return mHasLimitedFunctionalityWhenOffline;
    }

    /** Update the cursor and populate cursor-related fields. */
    public void setCursor(Cursor cursor) {
        mCursor = cursor;

        if (mCursor == null) {
            mFileNames = null;
            mModelIds = null;
            mSyncInProgressModelIds = null;
        } else {
            loadDataFromCursor();
        }
    }

    public void setHasLimitedFunctionalityWhenOffline(boolean hasLimitedFunctionalityWhenOffline) {
        mHasLimitedFunctionalityWhenOffline = hasLimitedFunctionalityWhenOffline;
    }

    /** Populate cursor-related field. Must not be called from UI thread. */
    private void loadDataFromCursor() {
        ThreadHelper.assertNotOnMainThread();
        int cursorCount = mCursor.getCount();
        String[] modelIds = new String[cursorCount];
        Set<String> fileNames = new HashSet<>();
        Set<String> syncInProgressModelIds = new HashSet<>();
        try {
            mCursor.moveToPosition(-1);
            for (int pos = 0; pos < cursorCount; ++pos) {
                if (!mCursor.moveToNext()) {
                    Log.e(TAG, "Fail to move cursor to next pos: " + pos);
                    return;
                }

                // Generates a Model ID for a cursor entry that refers to a document. The Model
                // ID is a unique string that can be used to identify the document referred to by
                // the cursor. Prefix the ids with the authority to avoid collisions.
                modelIds[pos] = ModelId.build(mCursor);
                // A null ModelId (e.g. from a null cursor or suppressed exceptions during row
                // retrieval) leads to blank rows in the file list, so we must treat it as an error.
                if (isSearchV2Enabled() && modelIds[pos] == null) {
                    throw new IllegalStateException(
                            "ModelId is null, possible DeadObjectException or stale cursor");
                }
                DocumentInfo docInfo = DocumentInfo.fromDirectoryCursor(mCursor);
                fileNames.add(docInfo.displayName);

                if (isSyncStateEnabled()
                        && (docInfo.hasUploadInProgress() || docInfo.hasDownloadInProgress())) {
                    syncInProgressModelIds.add(modelIds[pos]);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Exception when moving cursor. Stale cursor?", e);
            if (isSearchV2Enabled()) {
                this.exception = e;
            }
            return;
        }

        // Model related data is only non-null when no error iterating through cursor.
        mModelIds = modelIds;
        mFileNames = fileNames;
        mSyncInProgressModelIds = syncInProgressModelIds;
    }
}
