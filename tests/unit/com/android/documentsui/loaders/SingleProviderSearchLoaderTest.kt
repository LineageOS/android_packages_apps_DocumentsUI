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

package com.android.documentsui.loaders

import android.content.ContentResolver
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.os.BundleCompat
import androidx.test.filters.SmallTest
import com.android.documentsui.ContentLock
import com.android.documentsui.DirectoryResult
import com.android.documentsui.base.Shared
import com.android.documentsui.flags.Flags.FLAG_CLOUD_FEATURES
import com.android.documentsui.flags.Flags.FLAG_DOCUMENTSPROVIDER_ASYNC_SEQUENCE_NUMBER
import com.android.documentsui.flags.Flags.FLAG_IN_MEMORY_SORTING
import com.android.documentsui.flags.Flags.FLAG_OBSERVE_URI
import com.android.documentsui.flags.Flags.FLAG_USE_LOCAL_SEARCH_PROVIDER
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.flags.Flags.FLAG_USE_SEARCH_V2_READ_ONLY
import com.android.documentsui.prefs.LocalPreferences
import com.android.documentsui.queries.SearchableLocation
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.testing.TestContentResolverWrapper
import com.android.documentsui.testing.TestFileTypeLookup
import com.android.documentsui.testing.TestProvidersAccess
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.Mockito

/**
 * Unit tests for SingleProviderSearchLoader.
 *
 * This test suite verifies that the standalone synchronous search loader correctly constructs
 * search and recent URIs, applies query arguments, and handles asynchronous re-queries via its
 * internal observer.
 */
@RunWith(JUnit4::class)
@SmallTest
class SingleProviderSearchLoaderTest : BaseLoaderTest() {

    @get:Rule val setFlags = OverrideFlagsRule()

    private val contentLock = ContentLock()
    private val mimeTypeLookup = TestFileTypeLookup()
    private val root = TestProvidersAccess.DOWNLOADS
    private val location = SearchableLocation(root)
    private val fakeResolver = TestContentResolverWrapper()
    private val sortModel
        get() = environment.state.sortModel

    // Local copy of projection to avoid linkage issues with BaseFileLoader.kt top-level property.
    private val columns =
        arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
            Document.COLUMN_SUMMARY,
            Document.COLUMN_SIZE,
            Document.COLUMN_ICON,
        )

    @Before
    fun setUpTest() {
        // Reset mock provider before each test to ensure a clean state.
        environment.mockProviders[root.authority]?.setQueryDelay(0)
    }

    /** Verifies that a basic text search correctly queries the search documents URI. */
    @Test
    fun testBasicSearch() {
        val query = "test-query"
        val queryOptions = QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle())
        val loader =
            SingleProviderSearchLoader(
                activity,
                location,
                null,
                query,
                queryOptions,
                sortModel,
                mimeTypeLookup,
                contentLock,
            )

        loader.loadInBackground()

        val lastUri = environment.mockProviders[root.authority]?.lastQueryUri
        val lastArgs = environment.mockProviders[root.authority]?.lastQueryArgs

        assertNotNull(lastUri)
        assertThat(lastUri!!.toString()).contains("search")
        assertThat(lastUri.toString()).contains(query)
        assertNotNull(lastArgs)
        assertThat(lastArgs!!.getString(DocumentsContract.QUERY_ARG_DISPLAY_NAME)).isEqualTo(query)
    }

    /** Verifies that an empty query correctly targets the recent documents URI. */
    @Test
    fun testRecentsSearch() {
        val query = ""
        val queryOptions = QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle())
        val loader =
            SingleProviderSearchLoader(
                activity,
                location,
                null,
                query,
                queryOptions,
                sortModel,
                mimeTypeLookup,
                contentLock,
            )

        loader.loadInBackground()

        val lastUri = environment.mockProviders[root.authority]?.lastQueryUri
        assertNotNull(lastUri)
        assertThat(lastUri!!.toString()).contains("recent")
    }

    /**
     * Verifies the critical fix: triggering the observer must result in a re-query that applies the
     * captured sequence number.
     */
    @Test
    @EnableFlags(
        FLAG_DOCUMENTSPROVIDER_ASYNC_SEQUENCE_NUMBER,
        FLAG_USE_SEARCH_V2_READ_ONLY,
        FLAG_USE_MATERIAL3,
    )
    fun testAsyncRequeryFix() {
        val sequenceNumber = 123
        val mockProvider = environment.mockProviders[root.authority]!!

        // 1. Initial Load: Setup provider to return a "loading" cursor with a sequence number.
        val loadingCursor =
            MatrixCursor(columns).apply {
                val extras =
                    Bundle().apply {
                        putBoolean(DocumentsContract.EXTRA_LOADING, true)
                        putInt(Shared.QUERY_ARG_REQUERY_SEQUENCE, sequenceNumber)
                    }
                setExtras(extras)
            }
        mockProvider.setNextCursor(loadingCursor)

        val queryOptions = QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle())
        val loader =
            SingleProviderSearchLoader(
                activity,
                location,
                null,
                "query",
                queryOptions,
                sortModel,
                mimeTypeLookup,
                contentLock,
            )
        val listener = TestLoadCompletedOrCanceledListener(1)
        loader.registerListener(1, listener)

        loader.startLoading()
        listener.await()

        val firstArgs = mockProvider.lastQueryArgs
        assertNotNull(firstArgs)
        assertTrue(firstArgs!!.getBoolean(Shared.QUERY_ARG_USE_ASYNC))
        // First query shouldn't have a sequence number yet.
        assertThat(firstArgs.getInt(Shared.QUERY_ARG_REQUERY_SEQUENCE, -1)).isEqualTo(-1)

        // 2. Content Change: Simulate provider signaling that results are updated.
        // We set another cursor to be returned by the re-query to verify it actually happens.
        val finalCursor =
            MatrixCursor(columns).apply {
                val extras = Bundle().apply { putBoolean(DocumentsContract.EXTRA_LOADING, false) }
                setExtras(extras)
            }
        mockProvider.setNextCursor(finalCursor)

        listener.reset()
        loader.onContentChanged() // This mimics the internal observer triggering forceLoad().

        // 3. Verification: The loader must re-query and apply the captured sequence number.
        listener.await()
        val secondArgs = mockProvider.lastQueryArgs
        assertNotNull(secondArgs)
        assertThat(secondArgs!!.getInt(Shared.QUERY_ARG_REQUERY_SEQUENCE, -1))
            .isEqualTo(sequenceNumber)
    }

    @Test
    @EnableFlags(
        FLAG_USE_LOCAL_SEARCH_PROVIDER,
        FLAG_CLOUD_FEATURES,
        FLAG_USE_SEARCH_V2_READ_ONLY,
        FLAG_USE_MATERIAL3,
    )
    fun testSemanticSearchWorks() {
        val semanticRoot = TestProvidersAccess.LOCAL_SEARCH
        val semanticMockProvider = environment.mockProviders[semanticRoot.authority]!!
        val primaryMockProvider = environment.mockProviders[root.authority]!!

        // Setup successful semantic search provider response with a faked file.
        val semanticSearchDoc = environment.model.createFile("found-me-on-semantic-search")
        semanticMockProvider.setNextChildDocumentsReturns(semanticSearchDoc)

        // Ensure the primary provider has child documents set up so we can verify if it was
        // queried.
        primaryMockProvider.setNextChildDocumentsReturns(
            environment.model.createFile("should-not-be-reached")
        )

        // Mock preferences to enable consent.
        val mockPrefs = activity.getSharedPreferences("any", 0)
        Mockito.`when`(mockPrefs.getBoolean(LocalPreferences.KEY_SUMMARY_ENABLED, false))
            .thenReturn(true)

        val queryOptions = QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle())
        val loader =
            SingleProviderSearchLoader(
                activity,
                location,
                semanticRoot,
                "found-me", // Query matches "found-me-on-semantic-search"
                queryOptions,
                sortModel,
                mimeTypeLookup,
                contentLock,
            )

        val result = loader.loadInBackground()
        assertNotNull(result)

        // 1. Verify semantic provider was successfully queried.
        assertNotNull(semanticMockProvider.lastQueryUri)

        // 2. Verify wrapper authority override: must preserve physical root authority.
        val documents = getDocuments(result)
        assertThat(documents).hasSize(1)
        assertThat(documents[0].authority).isEqualTo(root.authority) // Downloads, NOT local_search!
        assertThat(documents[0].displayName).isEqualTo("found-me-on-semantic-search")

        // 3. Verify that the correct target root EXTRA_URI was passed to the semantic search
        // provider.
        val lastArgs = semanticMockProvider.lastQueryArgs
        assertNotNull(lastArgs)
        val extraUri = BundleCompat.getParcelable(lastArgs!!, EXTRA_URI, Uri::class.java)
        val expectedExtraUri = DocumentsContract.buildDocumentUri(root.authority, root.documentId)
        assertThat(extraUri).isEqualTo(expectedExtraUri)

        // 4. Verify primary provider query WAS NOT executed (short-circuiting succeeded).
        assertThat(primaryMockProvider.lastQueryUri).isNull()
    }

    /** Verifies that semantic search is attempted first when enabled and applicable. */
    @Test
    @EnableFlags(
        FLAG_USE_LOCAL_SEARCH_PROVIDER,
        FLAG_CLOUD_FEATURES,
        FLAG_USE_SEARCH_V2_READ_ONLY,
        FLAG_USE_MATERIAL3,
    )
    fun testSemanticSearchFallback() {
        val semanticRoot = TestProvidersAccess.LOCAL_SEARCH
        val semanticMockProvider = environment.mockProviders[semanticRoot.authority]!!
        val primaryMockProvider = environment.mockProviders[root.authority]!!

        // Setup semantic provider to fail or return null to trigger fallback.
        semanticMockProvider.setThrownRuntimeMessage("Semantic failure")
        primaryMockProvider.setNextChildDocumentsReturns(
            environment.model.createFile("fallback-file")
        )

        // Enable semantic search via prefs (mocked in activity).
        val mockPrefs = activity.getSharedPreferences("any", 0)
        Mockito.`when`(mockPrefs.getBoolean(LocalPreferences.KEY_SUMMARY_ENABLED, false))
            .thenReturn(true)

        val queryOptions = QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle())
        val loader =
            SingleProviderSearchLoader(
                activity,
                location,
                semanticRoot,
                "query",
                queryOptions,
                sortModel,
                mimeTypeLookup,
                contentLock,
            )

        loader.loadInBackground()

        // Verify that the semantic provider WAS attempted.
        assertNotNull(semanticMockProvider.lastQueryUri)
        // Verify that the primary provider WAS queried as a fallback.
        assertNotNull(primaryMockProvider.lastQueryUri)
    }

    /** Verifies that the loader skips local sorting when the provider reports results as sorted. */
    @Test
    fun testLoadInBackground_skipsLocalSort_whenProviderReportsSorted() {
        val queryOptions = QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle())
        val spySortModel = Mockito.spy(sortModel)
        val loader =
            SingleProviderSearchLoader(
                activity,
                location,
                null,
                "query",
                queryOptions,
                spySortModel,
                mimeTypeLookup,
                contentLock,
            )

        // Set up a cursor that reports it is already sorted using honored args.
        val sortedCursor =
            MatrixCursor(columns).apply {
                extras =
                    Bundle().apply {
                        putStringArray(
                            ContentResolver.EXTRA_HONORED_ARGS,
                            arrayOf(
                                ContentResolver.QUERY_ARG_SORT_COLUMNS,
                                ContentResolver.QUERY_ARG_SORT_DIRECTION,
                            ),
                        )
                    }
            }
        environment.mockProviders[root.authority]?.setNextCursor(sortedCursor)

        loader.loadInBackground()

        // Verify that sortCursor was not called.
        Mockito.verify(spySortModel, Mockito.never()).sortCursor(Mockito.any(), Mockito.any())
    }

    /**
     * Verifies that the loader uses in-memory sorting even when the provider reports sorted
     * results, provided the in-memory sorting flag is enabled.
     */
    @Test
    @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_IN_MEMORY_SORTING)
    fun testLoadInBackground_usesInMemorySort_whenProviderReportsSorted_andFlagEnabled() {
        val queryOptions = QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle())
        val spySortModel = Mockito.spy(sortModel)
        val loader =
            SingleProviderSearchLoader(
                activity,
                location,
                null,
                "query",
                queryOptions,
                spySortModel,
                mimeTypeLookup,
                contentLock,
            )

        // Set up a cursor that reports it is already sorted using honored args.
        val sortedCursor =
            MatrixCursor(columns).apply {
                extras =
                    Bundle().apply {
                        putStringArray(
                            ContentResolver.EXTRA_HONORED_ARGS,
                            arrayOf(
                                ContentResolver.QUERY_ARG_SORT_COLUMNS,
                                ContentResolver.QUERY_ARG_SORT_DIRECTION,
                            ),
                        )
                    }
            }
        environment.mockProviders[root.authority]?.setNextCursor(sortedCursor)

        loader.loadInBackground()

        // Verify that sortCursor WAS called with 3 arguments.
        Mockito.verify(spySortModel, Mockito.atLeastOnce())
            .sortCursor(Mockito.any(), Mockito.any(), Mockito.eq(true))
    }

    /**
     * Verifies that the loader does not skip local sorting when the provider reports only partial
     * sorting.
     */
    @Test
    @DisableFlags(FLAG_IN_MEMORY_SORTING)
    fun testLoadInBackground_doesNotSkipLocalSort_whenProviderReportsOnlyPartialSort() {
        val queryOptions = QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle())
        val spySortModel = Mockito.spy(sortModel)
        val loader =
            SingleProviderSearchLoader(
                activity,
                location,
                null,
                "query",
                queryOptions,
                spySortModel,
                mimeTypeLookup,
                contentLock,
            )

        // Set up a cursor that reports it is only partially sorted (missing direction).
        val partialSortedCursor =
            MatrixCursor(columns).apply {
                extras =
                    Bundle().apply {
                        putStringArray(
                            ContentResolver.EXTRA_HONORED_ARGS,
                            arrayOf(ContentResolver.QUERY_ARG_SORT_COLUMNS),
                        )
                    }
            }
        environment.mockProviders[root.authority]?.setNextCursor(partialSortedCursor)

        loader.loadInBackground()

        // Verify that sortCursor was called.
        Mockito.verify(spySortModel, Mockito.atLeastOnce()).sortCursor(Mockito.any(), Mockito.any())
    }

    /** Verifies that the loader does not skip local sorting when honored args is missing. */
    @Test
    @DisableFlags(FLAG_IN_MEMORY_SORTING)
    fun testLoadInBackground_doesNotSkipLocalSort_whenHonoredArgsIsMissing() {
        val queryOptions = QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle())
        val spySortModel = Mockito.spy(sortModel)
        val loader =
            SingleProviderSearchLoader(
                activity,
                location,
                null,
                "query",
                queryOptions,
                spySortModel,
                mimeTypeLookup,
                contentLock,
            )

        // Set up a cursor with empty extras (no honored args).
        val cursor = MatrixCursor(columns).apply { extras = Bundle() }
        environment.mockProviders[root.authority]?.setNextCursor(cursor)

        loader.loadInBackground()

        // Verify that sortCursor was called.
        Mockito.verify(spySortModel, Mockito.atLeastOnce()).sortCursor(Mockito.any(), Mockito.any())
    }

    /**
     * Verifies that the loader does not skip local sorting when the provider reports only partial
     * sorting (flag enabled).
     */
    @Test
    @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_IN_MEMORY_SORTING)
    fun testLoadInBackground_doesNotSkipLocalSort_whenProviderReportsOnlyPartialSort_flagEnabled() {
        val queryOptions = QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle())
        val spySortModel = Mockito.spy(sortModel)
        val loader =
            SingleProviderSearchLoader(
                activity,
                location,
                null,
                "query",
                queryOptions,
                spySortModel,
                mimeTypeLookup,
                contentLock,
            )

        // Set up a cursor that reports it is only partially sorted (missing direction).
        val partialSortedCursor =
            MatrixCursor(columns).apply {
                extras =
                    Bundle().apply {
                        putStringArray(
                            ContentResolver.EXTRA_HONORED_ARGS,
                            arrayOf(ContentResolver.QUERY_ARG_SORT_COLUMNS),
                        )
                    }
            }
        environment.mockProviders[root.authority]?.setNextCursor(partialSortedCursor)

        loader.loadInBackground()

        // Verify that sortCursor was called with 3 arguments.
        Mockito.verify(spySortModel, Mockito.atLeastOnce())
            .sortCursor(Mockito.any(), Mockito.any(), Mockito.eq(true))
    }

    /**
     * Verifies that the loader does not skip local sorting when honored args is missing (flag
     * enabled).
     */
    @Test
    @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_IN_MEMORY_SORTING)
    fun testLoadInBackground_doesNotSkipLocalSort_whenHonoredArgsIsMissing_flagEnabled() {
        val queryOptions = QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle())
        val spySortModel = Mockito.spy(sortModel)
        val loader =
            SingleProviderSearchLoader(
                activity,
                location,
                null,
                "query",
                queryOptions,
                spySortModel,
                mimeTypeLookup,
                contentLock,
            )

        // Set up a cursor with empty extras (no honored args).
        val cursor = MatrixCursor(columns).apply { extras = Bundle() }
        environment.mockProviders[root.authority]?.setNextCursor(cursor)

        loader.loadInBackground()

        // Verify that sortCursor was called with 3 arguments.
        Mockito.verify(spySortModel, Mockito.atLeastOnce())
            .sortCursor(Mockito.any(), Mockito.any(), Mockito.eq(true))
    }

    @Test
    fun testOnStartUnpausesObserver() {
        val loader = createTestLoader()

        val listener = TestLoadCompletedOrCanceledListener(1)
        loader.registerListener(1, listener)

        // Initial load
        loader.startLoading()
        listener.await()
        listener.reset()

        // Stop the loader; this pauses the observer
        loader.stopLoading()

        // Restarting should unpause
        loader.startLoading()
        listener.await()
        listener.reset()

        // Trigger change
        environment.mockProviders[root.authority]?.dispatchContentChanged()

        listener.await()
        assertThat(listener.loadCount).isAtLeast(3)
    }

    @Test
    fun testDeliverResultUnpausesObserver() {
        val loader = createTestLoader()

        val listener = TestLoadCompletedOrCanceledListener(1)
        loader.registerListener(1, listener)

        // Initial load
        loader.startLoading()
        listener.await()
        listener.reset()

        // deliverResult should unpause
        loader.deliverResult(DirectoryResult())

        // Trigger change
        environment.mockProviders[root.authority]?.dispatchContentChanged()

        listener.await()
        assertThat(listener.loadCount).isAtLeast(2)
    }

    @Test
    @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
    fun testObservesAfterLoadFinished_withNotificationUri() {
        environment.mockProviders[root.authority]?.enableNotificationUriOnCursors(fakeResolver)
        val loader = createTestLoader()

        val listener = TestLoadCompletedOrCanceledListener(1)
        loader.registerListener(1, listener)

        // Initial load registers the observer.
        loader.startLoading()
        listener.await()
        listener.reset()

        environment.mockProviders[root.authority]?.dispatchContentChanged()

        // Verify that content changes after load finished trigger a reload.
        listener.await()
        assertThat(listener.loadCount).isEqualTo(2)
    }

    @Test
    fun testObservesAfterLoadFinished_withoutNotificationUri() {
        environment.mockProviders[root.authority]?.disableNotificationUriOnCursors()
        val loader = createTestLoader()

        val listener = TestLoadCompletedOrCanceledListener(1)
        loader.registerListener(1, listener)

        // Initial load registers the observer.
        loader.startLoading()
        listener.await()
        listener.reset()

        environment.mockProviders[root.authority]?.dispatchContentChanged()

        // Verify that content changes after load finished trigger a reload.
        listener.await()
        assertThat(listener.loadCount).isEqualTo(2)
    }

    @Test
    @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
    fun testObserves_afterCancellationAndStartLoading_withNotificationUri() {
        val provider = environment.mockProviders[root.authority]!!
        provider.enableNotificationUriOnCursors(fakeResolver)
        val loader = createTestLoader()

        val listener = TestLoadCompletedOrCanceledListener(1)
        loader.registerListener(1, listener)

        // Initial load registers the observer.
        loader.startLoading()
        listener.await()
        listener.reset()

        // Start a second load and cancel it before delivery.
        val cancelledResult = loader.loadInBackground()
        loader.onCanceled(cancelledResult)
        // Starting the loader again unpauses the observer and re-delivers the cached result.
        loader.startLoading()
        listener.await()
        // Verify that the loader re-delivers the cached result upon starting.
        assertThat(listener.loadCount).isEqualTo(2)
        listener.reset()

        // Trigger content change notification to verify the unpaused observer triggers a reload.
        provider.dispatchContentChanged()

        // Verify that content changes trigger a reload.
        listener.await()
        assertThat(listener.loadCount).isEqualTo(3)
    }

    @Test
    @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
    fun testObserves_afterCancellationAndStartLoading_withoutNotificationUri() {
        val provider = environment.mockProviders[root.authority]!!
        provider.disableNotificationUriOnCursors()
        val loader = createTestLoader()

        val listener = TestLoadCompletedOrCanceledListener(1)
        loader.registerListener(1, listener)

        // Initial load registers the observer.
        loader.startLoading()
        listener.await()
        listener.reset()

        // Start a second load and cancel it before delivery.
        val cancelledResult = loader.loadInBackground()
        loader.onCanceled(cancelledResult)
        provider.cancelLastCursor()

        // Starting the loader again unpauses the observer and re-delivers the cached result.
        loader.startLoading()
        listener.await()
        // Verify that the loader re-delivers the cached result upon starting.
        assertThat(listener.loadCount).isEqualTo(2)
        listener.reset()

        // Trigger content change notification to verify the unpaused observer triggers a reload.
        provider.dispatchContentChanged()

        // Verify that content changes trigger a reload.
        listener.await()
        assertThat(listener.loadCount).isEqualTo(3)
    }

    @Test
    @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
    fun testObserves_afterCancellation_withNotificationUri() {
        val provider = environment.mockProviders[root.authority]!!
        provider.enableNotificationUriOnCursors(fakeResolver)
        val loader = createTestLoader()

        val listener = TestLoadCompletedOrCanceledListener(1)
        loader.registerListener(1, listener)

        // Initial load registers the observer.
        loader.startLoading()
        listener.await()
        listener.reset()

        // Start a second load and cancel it before delivery.
        val cancelledResult = loader.loadInBackground()
        loader.onCanceled(cancelledResult)
        // A subsequent load delivers its result, which unpauses the observer.
        val refreshedResult = loader.loadInBackground()
        loader.deliverResult(refreshedResult)
        listener.await()
        // Verify that the loader delivers the refreshed result.
        assertThat(listener.loadCount).isEqualTo(2)
        listener.reset()

        // Trigger content change notification to verify the unpaused observer triggers a reload.
        provider.dispatchContentChanged()

        // Verify that content changes trigger a reload.
        listener.await()
        assertThat(listener.loadCount).isEqualTo(3)
    }

    @Test
    @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
    fun testObserves_afterCancellation_withoutNotificationUri() {
        val provider = environment.mockProviders[root.authority]!!
        provider.disableNotificationUriOnCursors()
        val loader = createTestLoader()

        val listener = TestLoadCompletedOrCanceledListener(1)
        loader.registerListener(1, listener)

        // Initial load registers the observer.
        loader.startLoading()
        listener.await()
        listener.reset()

        // Start a second load and cancel it before delivery.
        val cancelledResult = loader.loadInBackground()
        loader.onCanceled(cancelledResult)
        // A subsequent load delivers its result, which unpauses the observer.
        val refreshedResult = loader.loadInBackground()
        loader.deliverResult(refreshedResult)
        listener.await()
        // Verify that the loader delivers the refreshed result.
        assertThat(listener.loadCount).isEqualTo(2)
        listener.reset()

        // Trigger content change notification to verify the unpaused observer triggers a reload.
        provider.dispatchContentChanged()

        // Verify that content changes trigger a reload.
        listener.await()
        assertThat(listener.loadCount).isEqualTo(3)
    }

    @Test
    @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
    fun testStopsObservingAfterReset_withNotificationUri() {
        environment.mockProviders[root.authority]?.enableNotificationUriOnCursors(fakeResolver)
        val loader = createTestLoader()
        val listener = TestLoadCompletedOrCanceledListener(1)
        loader.registerListener(1, listener)

        // Initial load registers the observer.
        loader.startLoading()
        listener.await()
        listener.reset()

        // Calling reset unregisters the observer.
        loader.reset()
        environment.mockProviders[root.authority]?.dispatchContentChanged()

        // Verify that content changes after reset do not trigger a reload.
        assertThat(listener.loadCount).isEqualTo(1)
    }

    @Test
    @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
    fun testStopsObservingAfterReset_withoutNotificationUri() {
        environment.mockProviders[root.authority]?.disableNotificationUriOnCursors()
        val loader = createTestLoader()
        val listener = TestLoadCompletedOrCanceledListener(1)
        loader.registerListener(1, listener)

        // Initial load registers the observer.
        loader.startLoading()
        listener.await()
        listener.reset()

        // Calling reset unregisters the observer.
        loader.reset()
        environment.mockProviders[root.authority]?.dispatchContentChanged()

        // Verify that content changes after reset do not trigger a reload.
        assertThat(listener.loadCount).isEqualTo(1)
    }

    private fun createTestLoader(): SingleProviderSearchLoader {
        val queryOptions = QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle())
        return SingleProviderSearchLoader(
            activity,
            location,
            null,
            "query",
            queryOptions,
            sortModel,
            mimeTypeLookup,
            contentLock,
            observerManagerFactory = { ctx, userId, observer ->
                ObserverRegistrationManager(ctx, userId, observer).apply {
                    resolverWrapper = fakeResolver
                }
            },
        )
    }
}
