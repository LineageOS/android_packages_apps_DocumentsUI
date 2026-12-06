/*
 * Copyright (C) 2024 The Android Open Source Project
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
import android.database.Cursor
import android.os.Build
import android.os.Bundle
import android.os.DeadObjectException
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.provider.DocumentsContract
import androidx.loader.app.LoaderManager
import androidx.loader.content.Loader
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.ContentLock
import com.android.documentsui.CrossProfileNoPermissionException
import com.android.documentsui.DirectoryResult
import com.android.documentsui.archives.ArchivesProvider
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.RootInfo
import com.android.documentsui.base.Shared
import com.android.documentsui.flags.Flags.FLAG_CLOUD_FEATURES
import com.android.documentsui.flags.Flags.FLAG_DOCUMENTSPROVIDER_ASYNC_SEQUENCE_NUMBER
import com.android.documentsui.flags.Flags.FLAG_IN_MEMORY_SORTING
import com.android.documentsui.flags.Flags.FLAG_OBSERVE_URI
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.flags.Flags.FLAG_USE_SEARCH_V2_READ_ONLY
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.sorting.SortDimension
import com.android.documentsui.sorting.SortModel
import com.android.documentsui.testing.TestContentResolverWrapper
import com.android.documentsui.testing.TestCursor
import com.android.documentsui.testing.TestDocumentsProvider
import com.android.documentsui.testing.TestFileTypeLookup
import com.android.documentsui.testing.TestProvidersAccess
import com.google.common.truth.Truth.assertThat
import java.time.Duration
import java.util.concurrent.CountDownLatch
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.runners.Enclosed
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.junit.runners.Parameterized.Parameters
import org.mockito.Mockito

private const val TOTAL_FILE_COUNT = 10

@RunWith(Enclosed::class)
class FolderLoaderTest {

    @RunWith(Parameterized::class)
    @SmallTest
    class ParametrizedTests(private val testParams: LoaderTestParams) : BaseLoaderTest() {
        companion object {
            @JvmStatic
            @Parameters(name = "with parameters {0}")
            fun data() =
                listOf(
                    LoaderTestParams(
                        TOTAL_FILE_COUNT,
                        "",
                        null,
                        ALL_RESULTS,
                        Bundle(),
                        TOTAL_FILE_COUNT,
                    ),
                    // Result limiting only works for search, not folder navigation, expect limit to
                    // be ignored.
                    LoaderTestParams(TOTAL_FILE_COUNT, "", null, 2, Bundle(), TOTAL_FILE_COUNT),
                    // The first file is at NOW, the second at NOW - 1h, etc.
                    LoaderTestParams(
                        TOTAL_FILE_COUNT,
                        "",
                        Duration.ofMinutes(1L),
                        ALL_RESULTS,
                        Bundle(),
                        1,
                    ),
                    LoaderTestParams(
                        TOTAL_FILE_COUNT,
                        "",
                        Duration.ofMinutes(60L + 1),
                        ALL_RESULTS,
                        Bundle(),
                        2,
                    ),
                    LoaderTestParams(
                        TOTAL_FILE_COUNT,
                        "",
                        Duration.ofMinutes(TOTAL_FILE_COUNT * 60L + 1),
                        ALL_RESULTS,
                        Bundle(),
                        TOTAL_FILE_COUNT,
                    ),
                )
        }

        @get:Rule val setFlags = OverrideFlagsRule()

        val contentLock = ContentLock()
        lateinit var mockProvider: TestDocumentsProvider
        lateinit var queryOptions: QueryOptions
        val fakeResolver = TestContentResolverWrapper()

        @Before
        fun setUpTest() {
            queryOptions =
                QueryOptions(
                    testParams.fakeFileCount + 1,
                    testParams.maxResultsPerRoot,
                    testParams.lastModifiedDelta,
                    null,
                    true,
                    arrayOf("*/*"),
                    testParams.otherArgs,
                )
            // Set up sample files using Downloads provider.
            mockProvider = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            val docs = createDocuments(TOTAL_FILE_COUNT)
            mockProvider.setNextChildDocumentsReturns(*docs)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testLoadInBackground() {
            // TODO(majewski): Is there a better way to create Downloads root folder DocumentInfo?
            val rootFolderInfo = DocumentInfo()
            rootFolderInfo.authority = TestProvidersAccess.DOWNLOADS.authority
            rootFolderInfo.userId = TestProvidersAccess.DOWNLOADS.userId

            val loader = createTestLoader(rootFolderInfo)
            val directoryResult = loader.loadInBackground()
            assertEquals(testParams.expectedCount, getFileCount(directoryResult))
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testListRootIfNullFolder() {
            val loader = createTestLoader()
            val directoryResult = loader.loadInBackground()
            assertEquals(testParams.expectedCount, getFileCount(directoryResult))
        }

        private fun createTestLoader(
            listedDir: DocumentInfo? = null,
            root: RootInfo = TestProvidersAccess.DOWNLOADS,
        ): FolderLoader {
            return FolderLoader(
                activity,
                TestFileTypeLookup(),
                contentLock,
                root,
                listedDir,
                queryOptions,
                environment.state,
                observerManagerFactory = { ctx, userId, observer ->
                    ObserverRegistrationManager(ctx, userId, observer).apply {
                        resolverWrapper = fakeResolver
                    }
                },
            )
        }
    }

    @SmallTest
    class PlainTests : BaseLoaderTest() {
        @get:Rule val checkFlags = DeviceFlagsValueProvider.createCheckFlagsRule()
        @get:Rule val setFlags = OverrideFlagsRule()

        val contentLock = ContentLock()
        lateinit var mockProvider: TestDocumentsProvider
        lateinit var queryOptions: QueryOptions
        lateinit var context: Context
        val fakeResolver = TestContentResolverWrapper()

        @Before
        fun setUpTest() {
            queryOptions =
                QueryOptions(
                    TOTAL_FILE_COUNT,
                    TOTAL_FILE_COUNT,
                    null,
                    null,
                    true,
                    arrayOf("*/*"),
                    Bundle(),
                )
            // Set up sample files using Downloads provider.
            mockProvider = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            val docs = createDocuments(TOTAL_FILE_COUNT)
            mockProvider.setNextChildDocumentsReturns(*docs)
            context = Mockito.mock(Context::class.java)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testThrownExceptions() {
            val message = "Testing exception throwing"
            mockProvider.setThrownRuntimeMessage(message)

            val loader = createTestLoader()
            val result = loader.loadInBackground()
            assertEquals(0, result?.cursor?.count)
            assertEquals(message, result?.exception?.message)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testLoadInBackground_archiveUri_hasCorrectAuthority() {
            val provider = TestDocumentsProvider(context, ArchivesProvider.AUTHORITY)
            activity.contentResolver.addProvider(ArchivesProvider.AUTHORITY, provider)

            val archiveFile = environment.archiveModel.createFile("whatsinthere.zip", 0)
            val docs = createDocuments(1)
            provider.setNextChildDocumentsReturns(*docs)

            val loader =
                FolderLoader(
                    context = activity,
                    mimeTypeLookup = TestFileTypeLookup(),
                    contentLock = contentLock,
                    // Try listing an archive file inside the external storage.
                    root = TestProvidersAccess.EXTERNALSTORAGE,
                    listedDir = archiveFile,
                    options = queryOptions,
                    state = environment.state,
                )

            val result = loader.loadInBackground()
            assertEquals(1, getFileCount(result))

            val document = getDocuments(result)[0]
            assertEquals(ArchivesProvider.AUTHORITY, document.authority)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
        fun testObservesAfterLoadFinished_withNotificationUri() {
            mockProvider.enableNotificationUriOnCursors(fakeResolver)
            mockProvider.setNextChildDocumentsReturns(DocumentInfo())
            val loader = createTestLoader()
            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // Initial load registers the observer.
            loader.startLoading()
            listener.await()
            listener.reset()

            mockProvider.dispatchContentChanged()

            // Verify that content changes after load finished trigger a reload.
            listener.await()
            assertThat(listener.loadCount).isEqualTo(2)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
        fun testObservesAfterLoadFinished_withoutNotificationUri() {
            mockProvider.disableNotificationUriOnCursors()
            mockProvider.setNextChildDocumentsReturns(DocumentInfo())
            val loader = createTestLoader()
            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // Initial load registers the observer.
            loader.startLoading()
            listener.await()
            listener.reset()

            mockProvider.dispatchContentChanged()

            // Verify that content changes after load finished trigger a reload.
            listener.await()
            assertThat(listener.loadCount).isEqualTo(2)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
        fun testObserves_afterCancellationAndStartLoading_withNotificationUri() {
            mockProvider.enableNotificationUriOnCursors(fakeResolver)
            mockProvider.setNextChildDocumentsReturns(DocumentInfo())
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

            // Trigger content change notification to verify the unpaused observer triggers a
            // reload.
            mockProvider.dispatchContentChanged()

            // Verify that content changes trigger a reload.
            listener.await()
            assertThat(listener.loadCount).isEqualTo(3)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
        fun testObserves_afterCancellationAndStartLoading_withoutNotificationUri() {
            mockProvider.disableNotificationUriOnCursors()
            mockProvider.setNextChildDocumentsReturns(DocumentInfo())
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
            // Update the mock provider's active cursor back to the delivered cursor.
            mockProvider.cancelLastCursor()

            // Starting the loader again unpauses the observer and re-delivers the cached result.
            loader.startLoading()
            listener.await()
            // Verify that the loader re-delivers the cached result upon starting.
            assertThat(listener.loadCount).isEqualTo(2)
            listener.reset()

            // Trigger content change notification to verify the unpaused observer triggers a
            // reload.
            mockProvider.dispatchContentChanged()

            // Verify that content changes trigger a reload.
            listener.await()
            assertThat(listener.loadCount).isEqualTo(3)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
        fun testObserves_afterCancellation_withNotificationUri() {
            mockProvider.enableNotificationUriOnCursors(fakeResolver)
            mockProvider.setNextChildDocumentsReturns(DocumentInfo())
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

            // Trigger content change notification to verify the unpaused observer triggers a
            // reload.
            mockProvider.dispatchContentChanged()

            // Verify that content changes trigger a reload.
            listener.await()
            assertThat(listener.loadCount).isEqualTo(3)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
        fun testObserves_afterCancellation_withoutNotificationUri() {
            mockProvider.disableNotificationUriOnCursors()
            mockProvider.setNextChildDocumentsReturns(DocumentInfo())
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

            // Trigger content change notification to verify the unpaused observer triggers a
            // reload.
            mockProvider.dispatchContentChanged()

            // Verify that content changes trigger a reload.
            listener.await()
            assertThat(listener.loadCount).isEqualTo(3)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
        fun testStopsObservingAfterReset_withNotificationUri() {
            mockProvider.enableNotificationUriOnCursors(fakeResolver)
            val loader = createTestLoader()
            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // Initial load registers the observer.
            loader.startLoading()
            listener.await()
            listener.reset()

            // Calling reset unregisters the observer.
            loader.reset()
            mockProvider.dispatchContentChanged()

            // Verify that content changes after reset do not trigger a reload.
            assertThat(listener.loadCount).isEqualTo(1)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
        fun testStopsObservingAfterReset_withoutNotificationUri() {
            mockProvider.disableNotificationUriOnCursors()
            val loader = createTestLoader()
            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // Initial load registers the observer.
            loader.startLoading()
            listener.await()
            listener.reset()

            // Calling reset unregisters the observer.
            loader.reset()
            mockProvider.dispatchContentChanged()

            // Verify that content changes after reset do not trigger a reload.
            assertThat(listener.loadCount).isEqualTo(1)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testCancelWhileLoading() {
            val doc1 = environment.model.createFile("downloads-file.txt")
            val doc2 = environment.model.createFile("pickles-file-1.txt")
            val doc3 = environment.model.createFile("pickles-file-2.txt")
            var result: DirectoryResult? = null

            // The latch that is released once the downloads provider starts its query.
            val downloadsStartedLoading = CountDownLatch(1)

            environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]?.apply {
                // Setting the latch that will be unlocked once the Downloads provider start
                // loading.
                setQueryDelayLatch(downloadsStartedLoading)
                // Setting the delay that ensures that the downloads provider still is loading
                // while we trigger a new loader creation and thus cancellation of the old one.
                setQueryDelay(500L)
                setNextChildDocumentsReturns(doc1)
            }
            environment.mockProviders[TestProvidersAccess.PICKLES.authority]?.apply {
                setNextChildDocumentsReturns(doc2, doc3)
            }
            // This latch is released once the results are delivered to the loader.
            val resultsDelivered = CountDownLatch(1)

            val loaderCallbacks: LoaderManager.LoaderCallbacks<DirectoryResult> =
                object : LoaderManager.LoaderCallbacks<DirectoryResult> {
                    var runCount = 0

                    override fun onCreateLoader(id: Int, args: Bundle?): Loader<DirectoryResult?> {
                        val rootInfo =
                            if (++runCount == 1) {
                                TestProvidersAccess.DOWNLOADS
                            } else {
                                TestProvidersAccess.PICKLES
                            }
                        val rootFolderInfo = DocumentInfo()
                        rootFolderInfo.authority = rootInfo.authority
                        rootFolderInfo.userId = rootInfo.userId

                        return FolderLoader(
                            activity,
                            TestFileTypeLookup(),
                            contentLock,
                            rootInfo,
                            rootFolderInfo,
                            queryOptions,
                            environment.state,
                        )
                    }

                    override fun onLoadFinished(
                        loader: Loader<DirectoryResult>,
                        data: DirectoryResult?,
                    ) {
                        result = data
                        resultsDelivered.countDown()
                    }

                    override fun onLoaderReset(loader: Loader<DirectoryResult>) {
                        loader.reset()
                    }
                }

            // Effectively calls `onCreateLoader` and then runs it by calling `startLoading()`.
            activity.supportLoaderManager
                .restartLoader(LoaderIds.TEST, null, loaderCallbacks)
                .startLoading()
            downloadsStartedLoading.await()
            // Effectively calls `onCreateLoader` the second time, causing the first loader to
            // be cancelled. Then runs the new loader by calling `startLoading()`.
            activity.supportLoaderManager
                .restartLoader(LoaderIds.TEST, null, loaderCallbacks)
                .startLoading()
            resultsDelivered.await()
            // We use the fact that pickles returns 2 returns to verify we only got pickles results.
            assertNotNull(result)
            assertEquals(2, getFileCount(result))
            val resultSet = getDocuments(result).map { it.displayName }.toSet()
            assertEquals(setOf(doc2.displayName, doc3.displayName), resultSet)
        }

        @Test
        @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
        @EnableFlags(FLAG_CLOUD_FEATURES, FLAG_USE_MATERIAL3)
        fun testHasLimitedFunctionalityWhenOffline_isSet_whenRootIsCloud() {
            val rootFolderInfo = DocumentInfo()
            // The Cloud root has limited functionality when offline.
            rootFolderInfo.authority = TestProvidersAccess.getCloudRoot().authority
            rootFolderInfo.userId = TestProvidersAccess.getCloudRoot().userId

            val loader =
                FolderLoader(
                    activity,
                    TestFileTypeLookup(),
                    contentLock,
                    TestProvidersAccess.getCloudRoot(),
                    rootFolderInfo,
                    queryOptions,
                    environment.state,
                )
            val directoryResult = loader.loadInBackground()
            assertNotNull(directoryResult)
            assertTrue(directoryResult!!.hasLimitedFunctionalityWhenOffline)
        }

        @Test
        @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
        @EnableFlags(FLAG_CLOUD_FEATURES, FLAG_USE_MATERIAL3)
        fun testHasLimitedFunctionalityWhenOffline_isNotSet_whenRootIsDownloads() {
            val rootFolderInfo = DocumentInfo()
            // The Downloads root does not have limited functionality when offline.
            rootFolderInfo.authority = TestProvidersAccess.DOWNLOADS.authority
            rootFolderInfo.userId = TestProvidersAccess.DOWNLOADS.userId

            val loader =
                FolderLoader(
                    activity,
                    TestFileTypeLookup(),
                    contentLock,
                    TestProvidersAccess.DOWNLOADS,
                    rootFolderInfo,
                    queryOptions,
                    environment.state,
                )
            val directoryResult = loader.loadInBackground()
            assertNotNull(directoryResult)
            assertFalse(directoryResult!!.hasLimitedFunctionalityWhenOffline)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testLoadInBackground_passesMergedQueryArgs() {
            val rootFolderInfo = DocumentInfo()
            rootFolderInfo.authority = TestProvidersAccess.DOWNLOADS.authority
            rootFolderInfo.userId = TestProvidersAccess.DOWNLOADS.userId

            // Set the sort options.
            val sortModel = SortModel.createModel()
            sortModel.sortByUser(
                SortModel.SORT_DIMENSION_ID_TITLE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )
            environment.state.sortModel = sortModel
            // Add other query args to verify that they are preserved.
            queryOptions.otherQueryArgs.putString("test_arg_1", "value_1")

            // Setup provider to capture queryArgs
            var capturedQueryArgs: Bundle? = null
            val targetContext = InstrumentationRegistry.getInstrumentation().getTargetContext()
            val provider =
                object :
                    TestDocumentsProvider(targetContext, TestProvidersAccess.DOWNLOADS.authority) {
                    override fun queryChildDocuments(
                        parentDocumentId: String?,
                        projection: Array<out String>?,
                        queryArgs: Bundle?,
                    ): android.database.Cursor {
                        capturedQueryArgs = queryArgs
                        return super.queryChildDocuments(parentDocumentId, projection, queryArgs)
                    }
                }
            provider.setNextChildDocumentsReturns(*createDocuments(1))
            environment.contentResolver.addProvider(
                TestProvidersAccess.DOWNLOADS.authority,
                provider,
            )

            val loader =
                FolderLoader(
                    activity,
                    TestFileTypeLookup(),
                    contentLock,
                    TestProvidersAccess.DOWNLOADS,
                    rootFolderInfo,
                    queryOptions,
                    environment.state,
                )

            loader.loadInBackground()

            // Verify merged args
            assertNotNull(capturedQueryArgs)
            assertEquals("value_1", capturedQueryArgs!!.getString("test_arg_1"))
            assertEquals(
                ContentResolver.QUERY_SORT_DIRECTION_ASCENDING,
                capturedQueryArgs!!.getInt(ContentResolver.QUERY_ARG_SORT_DIRECTION),
            )
            assertArrayEquals(
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                capturedQueryArgs!!.getStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS),
            )
        }

        @Test
        @EnableFlags(
            FLAG_USE_SEARCH_V2_READ_ONLY,
            FLAG_USE_MATERIAL3,
            FLAG_DOCUMENTSPROVIDER_ASYNC_SEQUENCE_NUMBER,
        )
        fun testLoadInBackground_applyAsyncQueryArgs() {
            val loader =
                FolderLoader(
                    activity,
                    TestFileTypeLookup(),
                    contentLock,
                    TestProvidersAccess.DOWNLOADS, // System provider
                    null,
                    queryOptions,
                    environment.state,
                )
            loader.loadInBackground()

            val lastArgs = mockProvider.lastQueryArgs
            assertNotNull(lastArgs)
            assertTrue(lastArgs!!.getBoolean(Shared.QUERY_ARG_USE_ASYNC))
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testLoadInBackground_skipsLocalSort_whenProviderReportsSorted() {
            val rootFolderInfo = DocumentInfo()
            rootFolderInfo.authority = TestProvidersAccess.DOWNLOADS.authority
            rootFolderInfo.userId = TestProvidersAccess.DOWNLOADS.userId

            // Setup a cursor that reports it is already sorted.
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val cursor = TestCursor(columns)
            val extras = Bundle()
            extras.putStringArray(
                ContentResolver.EXTRA_HONORED_ARGS,
                arrayOf(
                    ContentResolver.QUERY_ARG_SORT_COLUMNS,
                    ContentResolver.QUERY_ARG_SORT_DIRECTION,
                ),
            )
            cursor.extras = extras

            val targetContext = InstrumentationRegistry.getInstrumentation().targetContext

            // Setup the mock provider to return this cursor.
            val provider =
                object :
                    TestDocumentsProvider(targetContext, TestProvidersAccess.DOWNLOADS.authority) {
                    override fun queryChildDocuments(
                        parentDocumentId: String?,
                        projection: Array<out String>?,
                        queryArgs: Bundle?,
                    ): android.database.Cursor {
                        return cursor
                    }
                }
            environment.contentResolver.addProvider(
                TestProvidersAccess.DOWNLOADS.authority,
                provider,
            )

            val spySortModel = Mockito.spy(environment.state.sortModel)
            environment.state.sortModel = spySortModel

            val loader =
                FolderLoader(
                    activity,
                    TestFileTypeLookup(),
                    contentLock,
                    TestProvidersAccess.DOWNLOADS,
                    rootFolderInfo,
                    queryOptions,
                    environment.state,
                )

            val result = loader.loadInBackground()
            assertNotNull(result)
            // Verify that sortCursor was NOT called.
            Mockito.verify(spySortModel, Mockito.never()).sortCursor(Mockito.any(), Mockito.any())
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_IN_MEMORY_SORTING)
        fun testLoadInBackground_usesInMemorySort_whenProviderReportsSorted_andFlagEnabled() {
            val rootFolderInfo = DocumentInfo()
            rootFolderInfo.authority = TestProvidersAccess.DOWNLOADS.authority
            rootFolderInfo.userId = TestProvidersAccess.DOWNLOADS.userId

            // Setup a cursor that reports it is already sorted.
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val cursor = TestCursor(columns)
            val extras = Bundle()
            extras.putStringArray(
                ContentResolver.EXTRA_HONORED_ARGS,
                arrayOf(
                    ContentResolver.QUERY_ARG_SORT_COLUMNS,
                    ContentResolver.QUERY_ARG_SORT_DIRECTION,
                ),
            )
            cursor.extras = extras

            val targetContext = InstrumentationRegistry.getInstrumentation().targetContext

            // Setup the mock provider to return this cursor.
            val provider =
                object :
                    TestDocumentsProvider(targetContext, TestProvidersAccess.DOWNLOADS.authority) {
                    override fun queryChildDocuments(
                        parentDocumentId: String?,
                        projection: Array<out String>?,
                        queryArgs: Bundle?,
                    ): android.database.Cursor {
                        return cursor
                    }
                }
            environment.contentResolver.addProvider(
                TestProvidersAccess.DOWNLOADS.authority,
                provider,
            )

            val spySortModel = Mockito.spy(environment.state.sortModel)
            environment.state.sortModel = spySortModel

            val loader =
                FolderLoader(
                    activity,
                    TestFileTypeLookup(),
                    contentLock,
                    TestProvidersAccess.DOWNLOADS,
                    rootFolderInfo,
                    queryOptions,
                    environment.state,
                )

            val result = loader.loadInBackground()
            assertNotNull(result)
            // Verify that sortCursor WAS called with 3 arguments.
            Mockito.verify(spySortModel, Mockito.atLeastOnce())
                .sortCursor(Mockito.any(), Mockito.any(), Mockito.eq(true))
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        @DisableFlags(FLAG_IN_MEMORY_SORTING)
        fun testLoadInBackground_doesNotSkipLocalSort_whenProviderReportsOnlyPartialSort() {
            val rootFolderInfo = DocumentInfo()
            rootFolderInfo.authority = TestProvidersAccess.DOWNLOADS.authority
            rootFolderInfo.userId = TestProvidersAccess.DOWNLOADS.userId

            // Set up a cursor that reports it is only partially sorted (missing direction).
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val cursor = TestCursor(columns)
            val extras = Bundle()
            extras.putStringArray(
                ContentResolver.EXTRA_HONORED_ARGS,
                arrayOf(ContentResolver.QUERY_ARG_SORT_COLUMNS),
            )
            cursor.extras = extras

            val targetContext = InstrumentationRegistry.getInstrumentation().targetContext

            // Set up the mock provider to return this cursor.
            val provider =
                object :
                    TestDocumentsProvider(targetContext, TestProvidersAccess.DOWNLOADS.authority) {
                    override fun queryChildDocuments(
                        parentDocumentId: String?,
                        projection: Array<out String>?,
                        queryArgs: Bundle?,
                    ): android.database.Cursor {
                        return cursor
                    }
                }
            environment.contentResolver.addProvider(
                TestProvidersAccess.DOWNLOADS.authority,
                provider,
            )

            val spySortModel = Mockito.spy(environment.state.sortModel)
            environment.state.sortModel = spySortModel

            val loader =
                FolderLoader(
                    activity,
                    TestFileTypeLookup(),
                    contentLock,
                    TestProvidersAccess.DOWNLOADS,
                    rootFolderInfo,
                    queryOptions,
                    environment.state,
                )

            val result = loader.loadInBackground()
            assertNotNull(result)
            // Verify that sortCursor was called.
            Mockito.verify(spySortModel, Mockito.atLeastOnce())
                .sortCursor(Mockito.any(), Mockito.any())
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        @DisableFlags(FLAG_IN_MEMORY_SORTING)
        fun testLoadInBackground_doesNotSkipLocalSort_whenHonoredArgsIsMissing() {
            val rootFolderInfo = DocumentInfo()
            rootFolderInfo.authority = TestProvidersAccess.DOWNLOADS.authority
            rootFolderInfo.userId = TestProvidersAccess.DOWNLOADS.userId

            // Set up a cursor with empty extras (no honored args).
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val cursor = TestCursor(columns)
            cursor.extras = Bundle()

            val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
            val provider =
                object :
                    TestDocumentsProvider(targetContext, TestProvidersAccess.DOWNLOADS.authority) {
                    override fun queryChildDocuments(
                        parentDocumentId: String?,
                        projection: Array<out String>?,
                        queryArgs: Bundle?,
                    ): android.database.Cursor {
                        return cursor
                    }
                }
            environment.contentResolver.addProvider(
                TestProvidersAccess.DOWNLOADS.authority,
                provider,
            )

            val spySortModel = Mockito.spy(environment.state.sortModel)
            environment.state.sortModel = spySortModel

            val loader =
                FolderLoader(
                    activity,
                    TestFileTypeLookup(),
                    contentLock,
                    TestProvidersAccess.DOWNLOADS,
                    rootFolderInfo,
                    queryOptions,
                    environment.state,
                )

            val result = loader.loadInBackground()
            assertNotNull(result)
            // Verify that sortCursor was called.
            Mockito.verify(spySortModel, Mockito.atLeastOnce())
                .sortCursor(Mockito.any(), Mockito.any())
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_IN_MEMORY_SORTING)
        fun testLoadInBackground_doesNotSkipLocalSort_whenProviderReportsOnlyPartialSort_flagEnabled() {
            val rootFolderInfo = DocumentInfo()
            rootFolderInfo.authority = TestProvidersAccess.DOWNLOADS.authority
            rootFolderInfo.userId = TestProvidersAccess.DOWNLOADS.userId

            // Set up a cursor that reports it is only partially sorted (missing direction).
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val cursor = TestCursor(columns)
            val extras = Bundle()
            extras.putStringArray(
                ContentResolver.EXTRA_HONORED_ARGS,
                arrayOf(ContentResolver.QUERY_ARG_SORT_COLUMNS),
            )
            cursor.extras = extras

            val targetContext = InstrumentationRegistry.getInstrumentation().targetContext

            // Set up the mock provider to return this cursor.
            val provider =
                object :
                    TestDocumentsProvider(targetContext, TestProvidersAccess.DOWNLOADS.authority) {
                    override fun queryChildDocuments(
                        parentDocumentId: String?,
                        projection: Array<out String>?,
                        queryArgs: Bundle?,
                    ): android.database.Cursor {
                        return cursor
                    }
                }
            environment.contentResolver.addProvider(
                TestProvidersAccess.DOWNLOADS.authority,
                provider,
            )

            val spySortModel = Mockito.spy(environment.state.sortModel)
            environment.state.sortModel = spySortModel

            val loader =
                FolderLoader(
                    activity,
                    TestFileTypeLookup(),
                    contentLock,
                    TestProvidersAccess.DOWNLOADS,
                    rootFolderInfo,
                    queryOptions,
                    environment.state,
                )

            val result = loader.loadInBackground()
            assertNotNull(result)
            // Verify that sortCursor was called with 3 arguments.
            Mockito.verify(spySortModel, Mockito.atLeastOnce())
                .sortCursor(Mockito.any(), Mockito.any(), Mockito.eq(true))
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_IN_MEMORY_SORTING)
        fun testLoadInBackground_doesNotSkipLocalSort_whenHonoredArgsIsMissing_flagEnabled() {
            val rootFolderInfo = DocumentInfo()
            rootFolderInfo.authority = TestProvidersAccess.DOWNLOADS.authority
            rootFolderInfo.userId = TestProvidersAccess.DOWNLOADS.userId

            // Set up a cursor with empty extras (no honored args).
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val cursor = TestCursor(columns)
            cursor.extras = Bundle()

            val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
            val provider =
                object :
                    TestDocumentsProvider(targetContext, TestProvidersAccess.DOWNLOADS.authority) {
                    override fun queryChildDocuments(
                        parentDocumentId: String?,
                        projection: Array<out String>?,
                        queryArgs: Bundle?,
                    ): android.database.Cursor {
                        return cursor
                    }
                }
            environment.contentResolver.addProvider(
                TestProvidersAccess.DOWNLOADS.authority,
                provider,
            )

            val spySortModel = Mockito.spy(environment.state.sortModel)
            environment.state.sortModel = spySortModel

            val loader =
                FolderLoader(
                    activity,
                    TestFileTypeLookup(),
                    contentLock,
                    TestProvidersAccess.DOWNLOADS,
                    rootFolderInfo,
                    queryOptions,
                    environment.state,
                )

            val result = loader.loadInBackground()
            assertNotNull(result)
            // Verify that sortCursor was called with 3 arguments.
            Mockito.verify(spySortModel, Mockito.atLeastOnce())
                .sortCursor(Mockito.any(), Mockito.any(), Mockito.eq(true))
        }

        @Test
        fun testLockedCursorLockDoesNotStopLoaderReset() {
            val closeLatch = CountDownLatch(1)
            val rootFolderInfo = DocumentInfo()
            rootFolderInfo.authority = TestProvidersAccess.DOWNLOADS.authority
            rootFolderInfo.userId = TestProvidersAccess.DOWNLOADS.userId
            mockProvider.setCloseLatch(closeLatch)

            val loader =
                FolderLoader(
                    activity,
                    TestFileTypeLookup(),
                    contentLock,
                    TestProvidersAccess.DOWNLOADS,
                    rootFolderInfo,
                    queryOptions,
                    environment.state,
                )
            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)
            // Must set the loader in the "started" state. This also causes the loader go through
            // the full cycle, including a call to deliverResults.
            loader.startLoading()

            // Wait for the result and check we got them.
            listener.await()
            assertThat(listener.result).isNotNull()
            assertThat(listener.loadCount).isEqualTo(1)

            // Now we are ready with the reset path. The reset calls close, which is held
            // indefinitely by the lock. Yet, as it is run on the background thread, we expect the
            // reset method to complete with no delay.
            loader.reset()
            // Now release the close method of the cursor, which allows it to finally close.
            closeLatch.countDown()
            // While one could expect the cursor to be in the closed state, DirectoryResults not
            // only closes the cursor but also sets it to null. Unfortunately, we have no signal
            // when the background thread is done, so we just sleep for a short time, and expect
            // the closeResult to complete its job.
            Thread.sleep(100)
            assertThat(listener.result?.cursor).isNull()
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testDeadObjectExceptionOnExtras() {
            val rootFolderInfo = DocumentInfo()
            rootFolderInfo.authority = TestProvidersAccess.DOWNLOADS.authority
            rootFolderInfo.userId = TestProvidersAccess.DOWNLOADS.userId

            val mockCursor = Mockito.mock(Cursor::class.java)
            Mockito.`when`(mockCursor.extras).thenThrow(RuntimeException(DeadObjectException()))
            Mockito.`when`(mockCursor.count).thenReturn(1)
            Mockito.`when`(mockCursor.columnNames).thenReturn(emptyArray())
            Mockito.`when`(mockCursor.getColumnIndex(Mockito.anyString())).thenReturn(-1)

            val provider =
                object :
                    TestDocumentsProvider(
                        InstrumentationRegistry.getInstrumentation().targetContext,
                        TestProvidersAccess.DOWNLOADS.authority,
                    ) {
                    override fun queryChildDocuments(
                        parentDocumentId: String?,
                        projection: Array<out String>?,
                        queryArgs: Bundle?,
                    ): Cursor {
                        return mockCursor
                    }
                }
            environment.contentResolver.addProvider(
                TestProvidersAccess.DOWNLOADS.authority,
                provider,
            )

            val loader =
                FolderLoader(
                    activity,
                    TestFileTypeLookup(),
                    contentLock,
                    TestProvidersAccess.DOWNLOADS,
                    rootFolderInfo,
                    queryOptions,
                    environment.state,
                )

            val result = loader.loadInBackground()
            assertNotNull(result?.exception)
            assertTrue(result?.exception is RuntimeException)
            assertTrue(result?.exception?.cause is DeadObjectException)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testOnStartUnpausesObserver() {
            val rootFolderInfo = DocumentInfo()
            rootFolderInfo.authority = TestProvidersAccess.DOWNLOADS.authority
            rootFolderInfo.userId = TestProvidersAccess.DOWNLOADS.userId

            val loader = createTestLoader(rootFolderInfo)

            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // Initial load
            loader.startLoading()
            listener.await()
            listener.reset()

            // Stop the loader; this should pause the observer
            loader.stopLoading()

            // Restarting should unpause the observer
            loader.startLoading()
            listener.await() // Wait for reload triggered by startLoading
            listener.reset()

            // Trigger change; if unpaused, it should trigger another load
            mockProvider.dispatchContentChanged()
            listener.await()
            assertThat(listener.loadCount).isAtLeast(3)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testDeliverResultUnpausesObserver() {
            val rootFolderInfo = DocumentInfo()
            rootFolderInfo.authority = TestProvidersAccess.DOWNLOADS.authority
            rootFolderInfo.userId = TestProvidersAccess.DOWNLOADS.userId

            val loader = createTestLoader(rootFolderInfo)

            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // Initial load
            loader.startLoading()
            listener.await()
            listener.reset()

            // Simulate result delivery, which should unpause the observer
            loader.deliverResult(DirectoryResult())

            // Trigger change; if unpaused, it should trigger another load
            mockProvider.dispatchContentChanged()

            listener.await()
            assertThat(listener.loadCount).isAtLeast(2)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testCrossProfileAccessDenied() {
            // No support for cross profile to guarantee that canInteractWith returns false.
            environment.state.canShareAcrossProfile = false

            val loader = createTestLoader(root = TestProvidersAccess.OtherUser.DOWNLOADS)

            val result = loader.loadInBackground()

            assertNotNull(result)
            assertNotNull(result?.exception)
            assertTrue(result?.exception is CrossProfileNoPermissionException)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testCrossProfileAccessGranted() {
            // Supports cross profile to guarantee that canInteractWith returns true.
            environment.state.canShareAcrossProfile = true

            val loader = createTestLoader(root = TestProvidersAccess.OtherUser.DOWNLOADS)

            val result = loader.loadInBackground()

            assertNotNull(result)
            assertNull(result?.exception)
        }

        private fun createTestLoader(
            listedDir: DocumentInfo? = null,
            root: RootInfo = TestProvidersAccess.DOWNLOADS,
        ): FolderLoader {
            return FolderLoader(
                activity,
                TestFileTypeLookup(),
                contentLock,
                root,
                listedDir,
                queryOptions,
                environment.state,
                observerManagerFactory = { ctx, userId, observer ->
                    ObserverRegistrationManager(ctx, userId, observer).apply {
                        resolverWrapper = fakeResolver
                    }
                },
            )
        }
    }
}
