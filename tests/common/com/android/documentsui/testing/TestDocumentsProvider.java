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

package com.android.documentsui.testing;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.MimeTypeFilter;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsProvider;
import android.util.Log;

import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.loaders.ObserverRegistrationManager;

import java.io.FileNotFoundException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Test doubles of {@link DocumentsProvider} to isolate document providers. This is not registered
 * or exposed through AndroidManifest, but only used locally.
 */
public class TestDocumentsProvider extends DocumentsProvider {

    private static final String TAG = "TestDocumentsProvider";

    private static boolean matchSearchQueryArguments(
            Bundle queryArgs, String displayName, String mimeType, long lastModified, long size) {
        if (queryArgs == null) {
            return true;
        }

        final String argDisplayName =
                queryArgs.getString(DocumentsContract.QUERY_ARG_DISPLAY_NAME, "");
        if (!argDisplayName.isEmpty()) {
            if (!displayName.toLowerCase().contains(argDisplayName.toLowerCase())) {
                return false;
            }
        }

        final long argFileSize =
                queryArgs.getLong(
                        DocumentsContract.QUERY_ARG_FILE_SIZE_OVER, -1 /* defaultValue */);
        if (argFileSize != -1 && size < argFileSize) {
            return false;
        }

        final long argLastModified =
                queryArgs.getLong(
                        DocumentsContract.QUERY_ARG_LAST_MODIFIED_AFTER, -1 /* defaultValue */);
        if (argLastModified != -1 && lastModified < argLastModified) {
            return false;
        }

        final String[] argMimeTypes =
                queryArgs.getStringArray(DocumentsContract.QUERY_ARG_MIME_TYPES);
        if (argMimeTypes != null && argMimeTypes.length > 0) {
            mimeType = Intent.normalizeMimeType(mimeType);
            for (String type : argMimeTypes) {
                if (MimeTypeFilter.matches(mimeType, Intent.normalizeMimeType(type))) {
                    return true;
                }
            }
            return false;
        }
        return true;
    }

    private String[] DOCUMENTS_PROJECTION = new String[] {
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
            Document.COLUMN_SUMMARY,
            Document.COLUMN_SIZE,
            Document.COLUMN_ICON
    };

    /** Faked result for {@link #queryChildDocuments(String, String[], String)}. */
    private DocumentInfo[] mNextChildDocuments;

    /** Faked result for {@link #queryRecentDocuments(String, String[])}. */
    private DocumentInfo[] mNextRecentDocuments;

    /**
     * Faked result for {@link #queryTrashDocuments(String, String[], Bundle, CancellationSignal)}.
     */
    private DocumentInfo[] mNextTrashDocuments;

    /** Runtime exception thrown in either querySearchDocuments() or queryChildDocuments(). */
    private String mRuntimeMessage;

    /** Artificial delay added before this provider returns its results, 0 means no delay. */
    private long mQueryDelayMs = 0;

    /** The notification URI to set on returned cursors, or null if unset. */
    private @Nullable Uri mNotificationUri = null;

    /** Optional fake content resolver wrapper used for dispatching URI notifications. */
    private @Nullable TestContentResolverWrapper mResolverWrapper = null;

    /**
     * A Semaphore is used here as a signaling mechanism to allow the main test thread to signal
     * background threads running queryChildDocuments to return immediately. Typically, a Semaphore
     * guards a resource with N permits. However, when initialized with 0 permits, it serves as a
     * blocking gate with built-in concurrency safety, avoiding the need for raw synchronization
     * primitives.
     */
    private final Semaphore mQueryDelaySemaphore = new Semaphore(0);

    /** Maps from document ID to a summary, that will be used when querying for summaries. */
    private final Map<String, String> mNextSummaries = new HashMap<>();

    /**
     * Maps from document ID to a DocumentInfo. Previously queryDocument was coupled to summaries,
     * this allows setting full metadata directly for specific calls while maintaining fallback.
     */
    private final Map<String, DocumentInfo> mExpectedQueryDocuments = new HashMap<>();

    /** The last query args passed to {@link #queryChildDocuments()}. */
    private @Nullable Bundle mLastQueryArgs = null;

    /** The last parent document ID passed to subtree search. */
    private @Nullable String mLastSubtreeSearchParentDocumentId = null;

    /** The last URI passed to any query method. */
    private @Nullable Uri mLastQueryUri = null;

    /** A custom cursor to be returned by the next query call. */
    private @Nullable Cursor mNextCursor = null;

    /** Latch used to block cursor close operations. */
    private CountDownLatch mCloseLatch = null;

    /** Sets the summaries that should be emulated. */
    public void setDocumentSummaries(Map<String, String> summaries) {
        mNextSummaries.clear();
        mNextSummaries.putAll(summaries);
    }

    public String getAuthority() {
        return mAuthority;
    }

    @Nullable
    public Bundle getLastQueryArgs() {
        return mLastQueryArgs;
    }

    public void setLastQueryArgs(@Nullable Bundle lastQueryArgs) {
        mLastQueryArgs = lastQueryArgs;
    }

    @Nullable
    public Uri getLastQueryUri() {
        return mLastQueryUri;
    }

    /** Sets a custom cursor to be returned by the next query call. */
    public void setNextCursor(@Nullable Cursor cursor) {
        mNextCursor = cursor;
    }

    /** Returns the custom cursor if set, and resets the field to null. */
    private @Nullable Cursor consumeNextCursor() {
        Cursor cursor = mNextCursor;
        mNextCursor = null;
        return cursor;
    }

    /**
     * Registers a document to be returned by a subsequent queryDocument call, enabling explicit
     * metadata testing for scoped searches.
     */
    public void setNextExpectedQueryDocumentCall(DocumentInfo doc) {
        mExpectedQueryDocuments.put(doc.documentId, doc);
    }

    @Nullable
    public String getLastSubtreeSearchParentDocumentId() {
        return mLastSubtreeSearchParentDocumentId;
    }

    /**
     * A latch that will be decremented when a query is about to be delayed. This allows tests to
     * synchronize with the start of the delay.
     */
    @Nullable private CountDownLatch mQueryDelayLatch = null;
    private final String mAuthority;

    private Cursor mLastChildDocumentsCursor;
    private Cursor mPenultimateChildDocumentsCursor;
    private Cursor mLastRecentDocumentsCursor;
    private Cursor mPenultimateRecentDocumentsCursor;
    private Cursor mLastSearchDocumentsCursor;
    private Cursor mPenultimateSearchDocumentsCursor;

    // Emulates FileSystemProvider's support for search result limiting.
    private Boolean mSupportsSearchResultLimit = false;
    private static final int DEFAULT_MAX_RESULTS = 23;  /* FileSystemProvider.DEFAULT_MAX_RESULTS */

    public TestDocumentsProvider(Context context, String authority) {
        mAuthority = authority;
        ProviderInfo info = new ProviderInfo();
        info.authority = authority;
        attachInfoForTesting(context, info);
    }

    @Override
    public boolean refresh(Uri url, Bundle args, CancellationSignal signal) {
        return true;
    }

    @Override
    public Cursor queryRoots(String[] projection) throws FileNotFoundException {
        return null;
    }

    @Override
    public Cursor queryDocument(String documentId, String[] projection)
            throws FileNotFoundException {
        maybeThrowException();
        maybeDelayQueryResults();

        if (mExpectedQueryDocuments.containsKey(documentId)) {
            return createDocumentsCursor(mExpectedQueryDocuments.get(documentId));
        }

        if (projection == null) {
            projection = new String[] {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_SUMMARY};
        }
        final TestCursor result = new TestCursor(projection);
        result.setCloseLatch(mCloseLatch);

        // This provider might be used to check for the existence of a doc.
        // If it doesn't exist in the test model, we should return an empty cursor.
        if (!mNextSummaries.containsKey(documentId)) {
            Log.d(TAG, "queryDocument(): document not found: " + documentId);
            return result;
        }

        final MatrixCursor.RowBuilder row = result.newRow();
        row.add(Document.COLUMN_DOCUMENT_ID, documentId);
        row.add(Document.COLUMN_SUMMARY, mNextSummaries.getOrDefault(documentId, null));

        Log.d(TAG, "queryDocument(): document found: " + documentId);
        return result;
    }

    @Override
    public Cursor queryChildDocuments(String parentDocumentId, String[] projection,
            String sortOrder) throws FileNotFoundException {
        mLastQueryUri = DocumentsContract.buildChildDocumentsUri(mAuthority, parentDocumentId);
        Cursor nextCursor = consumeNextCursor();
        if (nextCursor != null) return nextCursor;

        maybeThrowException();
        maybeDelayQueryResults();

        if (mNextChildDocuments != null) {
            Log.d(TAG, "queryChildDocuments: returning from mNextChildDocuments");
            setLastChildCursor(createDocumentsCursor(mNextChildDocuments));
            return mLastChildDocumentsCursor;
        }

        // If the summaries has been set, use it.
        if (!mNextSummaries.isEmpty()) {
            final TestCursor result =
                    new TestCursor(
                            new String[] {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_SUMMARY});
            result.setCloseLatch(mCloseLatch);
            for (String documentId : mNextSummaries.keySet()) {
                final MatrixCursor.RowBuilder row = result.newRow();
                row.add(Document.COLUMN_DOCUMENT_ID, documentId);
                row.add(Document.COLUMN_SUMMARY, mNextSummaries.getOrDefault(documentId, null));
            }
            Log.d(TAG, "queryChildDocuments: returning from mNextSummaries");
            setLastChildCursor(result);
            return result;
        }
        Log.d(TAG, "queryChildDocuments: returning null");
        return null;
    }

    @Override
    public Cursor queryChildDocuments(
            String parentDocumentId, String[] projection, Bundle queryArgs)
            throws FileNotFoundException {
        mLastQueryArgs = queryArgs;
        return queryChildDocuments(parentDocumentId, projection, (String) null);
    }

    /**
     * Enables notification URI on returned cursors and couples it with the provided fake resolver
     * wrapper.
     */
    public void enableNotificationUriOnCursors(TestContentResolverWrapper resolverWrapper) {
        mNotificationUri = Uri.parse(String.format("content://%s/notification", mAuthority));
        mResolverWrapper = resolverWrapper;
    }

    /** Disables notification URI on returned cursors and uncouples the fake resolver wrapper. */
    public void disableNotificationUriOnCursors() {
        mNotificationUri = null;
        mResolverWrapper = null;
    }

    /** Manually triggers a content change notification on the last returned cursor or URI. */
    public void dispatchContentChanged() {
        if (mNotificationUri != null && mResolverWrapper != null) {
            mResolverWrapper.notifyObservers(mNotificationUri);
        } else {
            if (mLastChildDocumentsCursor instanceof TestCursor) {
                ((TestCursor) mLastChildDocumentsCursor).mockOnChange();
            }
            if (mLastRecentDocumentsCursor instanceof TestCursor) {
                ((TestCursor) mLastRecentDocumentsCursor).mockOnChange();
            }
            if (mLastSearchDocumentsCursor instanceof TestCursor) {
                ((TestCursor) mLastSearchDocumentsCursor).mockOnChange();
            }
        }
    }

    private void setLastChildCursor(Cursor cursor) {
        mPenultimateChildDocumentsCursor = mLastChildDocumentsCursor;
        mLastChildDocumentsCursor = cursor;
    }

    private void setLastRecentCursor(Cursor cursor) {
        mPenultimateRecentDocumentsCursor = mLastRecentDocumentsCursor;
        mLastRecentDocumentsCursor = cursor;
    }

    private void setLastSearchCursor(Cursor cursor) {
        mPenultimateSearchDocumentsCursor = mLastSearchDocumentsCursor;
        mLastSearchDocumentsCursor = cursor;
    }

    /** Reverts the last returned cursor to the previous one (e.g. after a cancelled load). */
    public void cancelLastCursor() {
        mLastChildDocumentsCursor = mPenultimateChildDocumentsCursor;
        mLastRecentDocumentsCursor = mPenultimateRecentDocumentsCursor;
        mLastSearchDocumentsCursor = mPenultimateSearchDocumentsCursor;
    }

    @Override
    public ParcelFileDescriptor openDocument(String documentId, String mode,
            CancellationSignal signal) throws FileNotFoundException {
        return null;
    }

    @Override
    public Cursor queryRecentDocuments(String rootId, String[] projection) {
        mLastQueryUri = DocumentsContract.buildRecentDocumentsUri(mAuthority, rootId);

        maybeThrowException();
        maybeDelayQueryResults();

        Cursor nextCursor = consumeNextCursor();
        if (nextCursor != null) return nextCursor;

        mLastRecentDocumentsCursor = createDocumentsCursor(mNextRecentDocuments);
        setLastRecentCursor(mLastRecentDocumentsCursor);
        return mLastRecentDocumentsCursor;
    }

    @Override
    public Cursor queryRecentDocuments(
            String rootId, String[] projection, Bundle queryArgs, CancellationSignal signal) {
        mLastQueryUri = DocumentsContract.buildRecentDocumentsUri(mAuthority, rootId);
        mLastQueryArgs = queryArgs;

        maybeThrowException();
        maybeDelayQueryResults();

        Cursor nextCursor = consumeNextCursor();
        if (nextCursor != null) return nextCursor;

        return queryRecentDocuments(rootId, projection);
    }

    @Nullable
    @Override
    public Cursor queryTrashDocuments(
            @NonNull String rootId,
            @Nullable String[] projection,
            @Nullable Bundle queryArgs,
            @Nullable CancellationSignal signal)
            throws FileNotFoundException {
        maybeThrowException();
        return createDocumentsCursor(mNextTrashDocuments);
    }

    private String getStringColumn(Cursor cursor, String name) {
        return cursor.getString(cursor.getColumnIndexOrThrow(name));
    }

    private long getLongColumn(Cursor cursor, String name) {
        return cursor.getLong(cursor.getColumnIndexOrThrow(name));
    }

    @Override
    public Cursor querySearchDocuments(@NonNull String rootId, @Nullable String[] projection,
            @NonNull Bundle queryArgs) {
        String query = queryArgs.getString(DocumentsContract.QUERY_ARG_DISPLAY_NAME);
        mLastQueryUri = DocumentsContract.buildSearchDocumentsUri(mAuthority, rootId, query);
        mLastQueryArgs = queryArgs;

        maybeThrowException();
        maybeDelayQueryResults();

        Cursor nextCursor = consumeNextCursor();
        if (nextCursor != null) {
            setLastSearchCursor(nextCursor);
            return nextCursor;
        }

        TestCursor cursor = new TestCursor(DOCUMENTS_PROJECTION);
        if (mNotificationUri != null) {
            Bundle extras = new Bundle();
            extras.putParcelable(
                    ObserverRegistrationManager.EXTRA_NOTIFICATION_URI, mNotificationUri);
            cursor.setExtras(extras);
        }

        int maxResults = -1;
        if (mSupportsSearchResultLimit) {
            // FileSystemProvider has no concept of "all search results" (the -1/ALL_RESULTS option
            // used within parts of DocumentsUI); if no limit, or a negative limit is sent, it
            // will always apply its default limit. We emulate that behaviour here for testing.
            maxResults = queryArgs.getInt(ContentResolver.QUERY_ARG_LIMIT, DEFAULT_MAX_RESULTS);
            if (maxResults < 0) {
                maxResults = DEFAULT_MAX_RESULTS;
            }
        }

        if (mNextChildDocuments == null) {
            setLastSearchCursor(cursor);
            return cursor;
        }

        Cursor nextDocsCursor = createDocumentsCursor(mNextChildDocuments);
        for (boolean hasNext = nextDocsCursor.moveToFirst();
                hasNext && ((maxResults < 0) || (cursor.getCount() < maxResults));
                hasNext = nextDocsCursor.moveToNext()) {
            String displayName = getStringColumn(nextDocsCursor, Document.COLUMN_DISPLAY_NAME);
            String mimeType = getStringColumn(nextDocsCursor, Document.COLUMN_MIME_TYPE);
            long lastModified = getLongColumn(nextDocsCursor, Document.COLUMN_LAST_MODIFIED);
            long size = getLongColumn(nextDocsCursor, Document.COLUMN_SIZE);

            if (matchSearchQueryArguments(queryArgs, displayName, mimeType, lastModified, size)) {
                cursor.newRow()
                        .add(
                                Document.COLUMN_DOCUMENT_ID,
                                getStringColumn(nextDocsCursor, Document.COLUMN_DOCUMENT_ID))
                        .add(
                                Document.COLUMN_MIME_TYPE,
                                getStringColumn(nextDocsCursor, Document.COLUMN_MIME_TYPE))
                        .add(
                                Document.COLUMN_DISPLAY_NAME,
                                getStringColumn(nextDocsCursor, Document.COLUMN_DISPLAY_NAME))
                        .add(
                                Document.COLUMN_LAST_MODIFIED,
                                getLongColumn(nextDocsCursor, Document.COLUMN_LAST_MODIFIED))
                        .add(
                                Document.COLUMN_FLAGS,
                                getLongColumn(nextDocsCursor, Document.COLUMN_FLAGS))
                        .add(
                                Document.COLUMN_SUMMARY,
                                getStringColumn(nextDocsCursor, Document.COLUMN_SUMMARY))
                        .add(
                                Document.COLUMN_SIZE,
                                getLongColumn(nextDocsCursor, Document.COLUMN_SIZE))
                        .add(
                                Document.COLUMN_ICON,
                                getLongColumn(nextDocsCursor, Document.COLUMN_ICON));
            }
        }
        Log.d(TAG, "Delivering " + cursor.getCount() + " results");
        cursor.setCloseLatch(mCloseLatch);
        setLastSearchCursor(cursor);
        return cursor;
    }

    @Override
    public Cursor querySearchDocuments(
            @NonNull String parentDocumentId,
            @Nullable String[] projection,
            @NonNull Bundle queryArgs,
            @Nullable CancellationSignal signal)
            throws FileNotFoundException {
        Uri subtreeUri = DocumentsContract.buildDocumentUri(mAuthority, parentDocumentId);
        String query = queryArgs.getString(DocumentsContract.QUERY_ARG_DISPLAY_NAME);
        mLastQueryUri = DocumentsContract.buildSearchDocumentsUri(subtreeUri, query);
        mLastQueryArgs = queryArgs;

        Cursor nextCursor = consumeNextCursor();
        if (nextCursor != null) {
            setLastSearchCursor(nextCursor);
            return nextCursor;
        }

        mLastSubtreeSearchParentDocumentId = parentDocumentId;

        // Arbitrarily pass "root" as the rootId, since the current test implementation
        // returns search results provided by the test without validating the root ID.
        return querySearchDocuments("root", projection, queryArgs);
    }

    @Override
    public Cursor querySearchDocuments(String rootId, String query, String[] projection) {
        mLastQueryUri = DocumentsContract.buildSearchDocumentsUri(mAuthority, rootId, query);

        maybeThrowException();
        maybeDelayQueryResults();

        Cursor nextCursor = consumeNextCursor();
        if (nextCursor != null) {
            setLastSearchCursor(nextCursor);
            return nextCursor;
        }

        if (mNextChildDocuments == null) {
            return null;
        }

        // Note that createDocumentsCursor sets the mCloseLatch on the cursor, thus we do not need
        // to set it again.
        Cursor result = filterCursorByString(createDocumentsCursor(mNextChildDocuments), query);
        setLastSearchCursor(result);
        return result;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    /**
     * Sets the next return value for {@link #queryChildDocuments(String, String[], String)}.
     * @param docs docs to return for next query.
     */
    public void setNextChildDocumentsReturns(DocumentInfo... docs) {
        mNextChildDocuments = docs;
    }

    private void maybeThrowException() {
        if (mRuntimeMessage != null) {
            throw new RuntimeException(mRuntimeMessage);
        }
    }

    /**
     * Sets the artificial delay added before this provider returns its results. Setting the delay
     * to a non-positive number causes the results to be returned immediately.
     */
    public void setQueryDelay(long queryDelayMs) {
        Log.d(TAG, "Setting delay " + queryDelayMs + "ms on " + mAuthority);
        mQueryDelayMs = queryDelayMs;
        mQueryDelaySemaphore.drainPermits();
    }

    /**
     * Sets a latch to be activated when the query delay is about to be triggered. If the set
     * `latch` is null, the latch is cleared and no latch count down is called.
     * @param latch Either a latch to be used or null.
     */
    public void setQueryDelayLatch(@Nullable CountDownLatch latch) {
        Log.d(TAG, "Setting query delay latch to " + latch);
        mQueryDelayLatch = latch;
    }

    /**
     * If a query is currently happening, cancel the query before the `mQueryDelayMs` has fully
     * finished.
     */
    public void cancelQueryDelay() {
        mQueryDelayMs = 0;
        mQueryDelaySemaphore.release();
    }

    private void maybeDelayQueryResults() {
        if (mQueryDelayMs <= 0) {
            Log.d(TAG, "Immediate delivery of results for " + mAuthority);
            return;
        }
        if (mQueryDelayLatch != null) {
            Log.d(TAG, "Decrementing count on the queryDealyLatch " + mQueryDelayLatch);
            mQueryDelayLatch.countDown();
        }
        Log.d(TAG, "Delaying query results by " + mQueryDelayMs + "ms for " + mAuthority);
        try {
            if (mQueryDelayMs > 0) {
                // Try to acquire the semaphore, there are no permits available so this will wait
                // until either the timeout expires OR the semaphore is released (which is the way
                // to force the flow to continue.
                mQueryDelaySemaphore.tryAcquire(mQueryDelayMs, TimeUnit.MILLISECONDS);
            }
        } catch (InterruptedException e) {
            Log.w(TAG, "Interrupted while waiting for query delay", e);
        }
        Log.d(TAG, "Delay of " + mQueryDelayMs + "ms for " + mAuthority + " done");
    }

    /**
     * Sets the runtime exception thrown in either querySearchDocuments or queryChildDocuments. If
     * the message is set to null, no exception is thrown. A non-null message causes an exception
     * to be thrown, interrupting a regular flow of document query.
     * @param message The message to be used with a Runtime exception.
     */
    public void setThrownRuntimeMessage(String message) {
        mRuntimeMessage = message;
    }

    /**
     * Allows TestDocumentsProvider to emulate search result limiting feature of FileSystemProvider.
     * @param supportsLimit Whether {@link #querySearchDocuments(String, String[], Bundle)}
     *                      should limit results.
     */
    public void setSupportsSearchResultLimit(Boolean supportsLimit) {
        mSupportsSearchResultLimit = supportsLimit;
    }

    public void setNextRecentDocumentsReturns(DocumentInfo... docs) {
        mNextRecentDocuments = docs;
    }

    /**
     * Sets the documents to be returned by the next call to {@link #queryTrashDocuments(String,
     * String[], Bundle, CancellationSignal)}.
     *
     * @param docs The documents to be returned in the cursor.
     */
    public void setNextTrashDocumentsReturns(DocumentInfo... docs) {
        mNextTrashDocuments = docs;
    }

    /**
     * Sets a latch to be used for close operation of returned cursors. To have an effect this
     * method must be called before any document or search queries are received by this provider.
     */
    public void setCloseLatch(CountDownLatch latch) {
        mCloseLatch = latch;
    }

    private Cursor createDocumentsCursor(DocumentInfo... docs) {
        if (docs == null) return null;
        TestCursor cursor = new TestCursor(DOCUMENTS_PROJECTION);
        for (DocumentInfo doc : docs) {
            cursor.newRow()
                    .add(Document.COLUMN_DOCUMENT_ID, doc.documentId)
                    .add(Document.COLUMN_MIME_TYPE, doc.mimeType)
                    .add(Document.COLUMN_DISPLAY_NAME, doc.displayName)
                    .add(Document.COLUMN_LAST_MODIFIED, doc.lastModified)
                    .add(Document.COLUMN_FLAGS, doc.flags)
                    .add(
                            Document.COLUMN_SUMMARY,
                            mNextSummaries.getOrDefault(doc.documentId, doc.summary))
                    .add(Document.COLUMN_SIZE, doc.size)
                    .add(Document.COLUMN_ICON, doc.icon);
        }

        cursor.setCloseLatch(mCloseLatch);
        if (mNotificationUri != null) {
            Bundle extras = new Bundle();
            extras.putParcelable(
                    ObserverRegistrationManager.EXTRA_NOTIFICATION_URI, mNotificationUri);
            cursor.setExtras(extras);
        }

        return cursor;
    }

    private Cursor filterCursorByString(@NonNull Cursor cursor, String query) {
        final int count = cursor.getCount();
        final String[] columnNames = cursor.getColumnNames();

        final TestCursor resultCursor = new TestCursor(columnNames);
        resultCursor.setCloseLatch(mCloseLatch);
        if (mNotificationUri != null) {
            Bundle extras = new Bundle();
            extras.putParcelable(
                    ObserverRegistrationManager.EXTRA_NOTIFICATION_URI, mNotificationUri);
            resultCursor.setExtras(extras);
        }
        cursor.moveToPosition(-1);
        for (int i = 0; i < count; i++) {
            cursor.moveToNext();
            final int index = cursor.getColumnIndex(Document.COLUMN_DISPLAY_NAME);
            if (!cursor.getString(index).contains(query)) {
                continue;
            }

            final MatrixCursor.RowBuilder builder = resultCursor.newRow();
            final int columnCount = cursor.getColumnCount();
            for (int j = 0; j < columnCount; j++) {
                final int type = cursor.getType(j);
                switch (type) {
                    case Cursor.FIELD_TYPE_INTEGER:
                        builder.add(cursor.getLong(j));
                        break;

                    case Cursor.FIELD_TYPE_STRING:
                        builder.add(cursor.getString(j));
                        break;

                    default:
                        break;
                }
            }
        }
        cursor.moveToPosition(-1);
        return resultCursor;
    }
}
