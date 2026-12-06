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
import android.content.Context
import android.os.Bundle
import android.platform.test.annotations.EnableFlags
import android.provider.DocumentsContract
import androidx.test.filters.SmallTest
import com.android.documentsui.ContentLock
import com.android.documentsui.DirectoryResult
import com.android.documentsui.LockingContentObserver
import com.android.documentsui.base.Lookup
import com.android.documentsui.base.RootInfo
import com.android.documentsui.flags.Flags.FLAG_CONTINUOUS_SEARCH
import com.android.documentsui.flags.Flags.FLAG_IN_MEMORY_SORTING
import com.android.documentsui.flags.Flags.FLAG_OBSERVE_URI
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.flags.Flags.FLAG_USE_SEARCH_V2_READ_ONLY
import com.android.documentsui.queries.SearchableLocation
import com.android.documentsui.sorting.SortModel
import com.android.documentsui.testing.TestContentResolverWrapper
import com.android.documentsui.testing.TestCursor
import com.android.documentsui.testing.TestProvidersAccess
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import org.junit.Test
import org.junit.experimental.runners.Enclosed
import org.junit.runner.RunWith
import org.mockito.Mockito

private fun createContinuousLoader(
    context: Context,
    contentLock: ContentLock,
    searchLocations: Collection<SearchableLocation>,
    queryOptions: QueryOptions,
    query: String,
    mimeLookup: Lookup<String, String>,
    sortModel: SortModel,
    semanticSearchRootInfo: RootInfo?,
    fakeResolver: TestContentResolverWrapper = TestContentResolverWrapper(),
): ContinuousSearchLoader {
    return ContinuousSearchLoader(
        context,
        searchLocations,
        semanticSearchRootInfo,
        mimeLookup,
        contentLock,
        query,
        queryOptions,
        sortModel,
        observerManagerFactory = { ctx, userId, observer ->
            ObserverRegistrationManager(ctx, userId, observer).apply {
                resolverWrapper = fakeResolver
            }
        },
    )
}

@RunWith(Enclosed::class)
class ContinuousSearchLoaderTest {
    @SmallTest
    @EnableFlags(FLAG_CONTINUOUS_SEARCH, FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
    class ParametrizedTests(testParams: LoaderTestParams) :
        SearchLoaderTest.ParametrizedTests(testParams) {
        override fun createLoader(
            context: Context,
            contentLock: ContentLock,
            contentObserver: LockingContentObserver,
            executorService: ExecutorService,
            searchLocations: Collection<SearchableLocation>,
            queryOptions: QueryOptions,
            query: String,
            mimeLookup: Lookup<String, String>,
            sortModel: SortModel,
            semanticSearchRootInfo: RootInfo?,
        ) =
            createContinuousLoader(
                context,
                contentLock,
                searchLocations,
                queryOptions,
                query,
                mimeLookup,
                sortModel,
                semanticSearchRootInfo,
            )
    }

    @SmallTest
    @EnableFlags(FLAG_CONTINUOUS_SEARCH, FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
    class SemanticSearchProviderTests(testParams: SemanticSearchProviderTestParams) :
        SearchLoaderTest.SemanticSearchProviderTests(testParams) {

        override fun createLoader(
            context: Context,
            contentLock: ContentLock,
            contentObserver: LockingContentObserver,
            executorService: ExecutorService,
            searchLocations: Collection<SearchableLocation>,
            queryOptions: QueryOptions,
            query: String,
            mimeLookup: Lookup<String, String>,
            sortModel: SortModel,
            semanticSearchRootInfo: RootInfo?,
        ) =
            createContinuousLoader(
                context,
                contentLock,
                searchLocations,
                queryOptions,
                query,
                mimeLookup,
                sortModel,
                semanticSearchRootInfo,
            )
    }

    @SmallTest
    class SemanticSearchSubtreeTests(testParams: SubtreeTestParams) :
        SearchLoaderTest.SemanticSearchSubtreeTests(testParams) {
        override fun createLoader(
            context: Context,
            contentLock: ContentLock,
            contentObserver: LockingContentObserver,
            executorService: ExecutorService,
            searchLocations: Collection<SearchableLocation>,
            queryOptions: QueryOptions,
            query: String,
            mimeLookup: Lookup<String, String>,
            sortModel: SortModel,
            semanticSearchRootInfo: RootInfo?,
        ) =
            createContinuousLoader(
                context,
                contentLock,
                searchLocations,
                queryOptions,
                query,
                mimeLookup,
                sortModel,
                semanticSearchRootInfo,
            )
    }

    @SmallTest
    @EnableFlags(FLAG_CONTINUOUS_SEARCH, FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
    class PlainTests : SearchLoaderTest.PlainTests() {
        override fun createLoader(
            context: Context,
            contentLock: ContentLock,
            contentObserver: LockingContentObserver,
            executorService: ExecutorService,
            searchLocations: Collection<SearchableLocation>,
            queryOptions: QueryOptions,
            query: String,
            mimeLookup: Lookup<String, String>,
            sortModel: SortModel,
            semanticSearchRootInfo: RootInfo?,
        ) =
            createContinuousLoader(
                context,
                contentLock,
                searchLocations,
                queryOptions,
                query,
                mimeLookup,
                sortModel,
                semanticSearchRootInfo,
            )

        override fun getExpectedCount(maxPerRoot: Int, rootCount: Int) = maxPerRoot * rootCount

        @Test
        fun testExecutorServiceIsShutDownWhenLoaderIsRecreated() {
            val loader =
                createLoader(
                    activity,
                    ContentLock(),
                    LockingContentObserver(ContentLock()) {},
                    Executors.newSingleThreadExecutor(),
                    emptyList(),
                    QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle()),
                    "",
                    { null },
                    environment.state.sortModel,
                    null,
                )
            expect.that(loader.isExecutorShutDown()).isFalse()
            loader.reset()
            expect.that(loader.isExecutorShutDown()).isTrue()
        }

        @Test
        fun testResetWithoutStartLoading() {
            val loader =
                createLoader(
                    activity,
                    ContentLock(),
                    LockingContentObserver(ContentLock()) {},
                    Executors.newSingleThreadExecutor(),
                    emptyList(),
                    QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle()),
                    "",
                    { null },
                    environment.state.sortModel,
                    null,
                )
            // Should not throw any exception.
            loader.reset()
        }

        @Test
        @EnableFlags(FLAG_IN_MEMORY_SORTING)
        fun testLoadInBackground_usesInMemorySort_whenOneSourceSorted_andFlagEnabled() {
            val root = TestProvidersAccess.DOWNLOADS
            val location = SearchableLocation(root)
            val spySortModel = Mockito.spy(environment.state.sortModel)

            val loader =
                createLoader(
                    activity,
                    ContentLock(),
                    LockingContentObserver(ContentLock()) {},
                    Executors.newSingleThreadExecutor(),
                    listOf(location),
                    QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle()),
                    "query",
                    { null },
                    spySortModel,
                    null,
                )

            // Set up a cursor that reports it is already sorted.
            val sortedCursor =
                TestCursor(arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID)).apply {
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

        @Test
        @EnableFlags(
            FLAG_CONTINUOUS_SEARCH,
            FLAG_USE_SEARCH_V2_READ_ONLY,
            FLAG_USE_MATERIAL3,
            FLAG_IN_MEMORY_SORTING,
        )
        fun testLoadingCompleteEvenWithLoaderFailing() {
            val doc = environment.model.createFile("found-me.txt")
            environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]?.apply {
                setNextChildDocumentsReturns(doc)
            }
            environment.mockProviders[TestProvidersAccess.HOME.authority]?.apply {
                setThrownRuntimeMessage("Testing exception throwing")
            }

            val searchableLocations =
                listOf(
                    SearchableLocation(TestProvidersAccess.DOWNLOADS),
                    SearchableLocation(TestProvidersAccess.HOME),
                )

            val callbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    executorService,
                    searchableLocations,
                    QueryOptions(10, ALL_RESULTS, null, null, true, null, Bundle()),
                    query = "found-me",
                ) { result ->
                    expect.that(getFileCount(result)).isEqualTo(1)

                    val cursor = result?.cursor
                    expect.that(cursor).isNotNull()
                    expect
                        .that(cursor!!.extras?.getBoolean(DocumentsContract.EXTRA_LOADING))
                        .isFalse()
                }

            startLoadingAndAwaitResult(callbacks)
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

            // Stop the loader; this should pause the observers
            loader.stopLoading()

            // Restarting should unpause the observers
            loader.startLoading()
            listener.await()
            listener.reset()

            // Trigger change; if unpaused, it should trigger another load
            environment.mockProviders.values.forEach { it.dispatchContentChanged() }

            listener.await()
            assertThat(listener.loadCount).isAtLeast(3)
        }

        @Test
        fun testDeliverResultUnpausesMultipleObservers() {
            val loader = createTestLoader()

            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // Initial load
            loader.startLoading()
            listener.await()
            listener.reset()

            // deliverResult should unpause the observers
            loader.deliverResult(DirectoryResult())

            // Trigger change
            environment.mockProviders.values.forEach { it.dispatchContentChanged() }

            listener.await()
            assertThat(listener.loadCount).isAtLeast(2)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
        override fun testObservesAfterLoadFinished_withNotificationUri() {
            val provider = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            provider.enableNotificationUriOnCursors(fakeResolver)
            val loader = createTestLoader()
            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // Initial load registers the observer.
            loader.startLoading()
            listener.await()
            listener.reset()

            provider.dispatchContentChanged()

            // Verify that content changes after load finished trigger a reload.
            listener.await()
            assertThat(listener.loadCount).isEqualTo(2)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
        override fun testObservesAfterLoadFinished_withoutNotificationUri() {
            val provider = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            provider.disableNotificationUriOnCursors()
            val loader = createTestLoader()
            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // Initial load registers the observer.
            loader.startLoading()
            listener.await()
            listener.reset()

            provider.dispatchContentChanged()

            // Verify that content changes after load finished trigger a reload.
            listener.await()
            assertThat(listener.loadCount).isEqualTo(2)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
        override fun testStopsObservingAfterReset_withNotificationUri() {
            val provider = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            provider.enableNotificationUriOnCursors(fakeResolver)
            val loader = createTestLoader()
            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // Initial load registers the observer.
            loader.startLoading()
            listener.await()
            listener.reset()

            // Calling reset unregisters the observer.
            loader.reset()
            provider.dispatchContentChanged()

            // Verify that content changes after reset do not trigger a reload.
            assertThat(listener.loadCount).isEqualTo(1)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
        override fun testStopsObservingAfterReset_withoutNotificationUri() {
            val provider = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            provider.disableNotificationUriOnCursors()
            val loader = createTestLoader()
            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // Initial load registers the observer.
            loader.startLoading()
            listener.await()
            listener.reset()

            // Calling reset unregisters the observer.
            loader.reset()
            provider.dispatchContentChanged()

            // Verify that content changes after reset do not trigger a reload.
            assertThat(listener.loadCount).isEqualTo(1)
        }

        private fun createTestLoader(): ContinuousSearchLoader {
            val loader =
                createContinuousLoader(
                    activity,
                    ContentLock(),
                    listOf(SearchableLocation(TestProvidersAccess.DOWNLOADS)),
                    QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle()),
                    "query",
                    { null },
                    environment.state.sortModel,
                    null,
                    fakeResolver,
                )
            return loader
        }
    }
}
