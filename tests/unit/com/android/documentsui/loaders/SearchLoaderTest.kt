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

import android.database.Cursor
import android.database.CursorWrapper
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.provider.DocumentsContract
import android.provider.Flags.FLAG_ENABLE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API
import androidx.core.os.BundleCompat
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import com.android.documentsui.ContentLock
import com.android.documentsui.DirectoryResult
import com.android.documentsui.LockingContentObserver
import com.android.documentsui.Model
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.RootInfo
import com.android.documentsui.flags.Flags.FLAG_CLOUD_FEATURES
import com.android.documentsui.flags.Flags.FLAG_IN_MEMORY_SORTING
import com.android.documentsui.flags.Flags.FLAG_OBSERVE_URI
import com.android.documentsui.flags.Flags.FLAG_USE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API
import com.android.documentsui.flags.Flags.FLAG_USE_LOCAL_SEARCH_PROVIDER
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.flags.Flags.FLAG_USE_SEARCH_V2_READ_ONLY
import com.android.documentsui.prefs.LocalPreferences
import com.android.documentsui.queries.LastModifiedOption
import com.android.documentsui.queries.SearchableLocation
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.sorting.SortModel
import com.android.documentsui.testing.TestContentResolverWrapper
import com.android.documentsui.testing.TestFeatures
import com.android.documentsui.testing.TestFileTypeLookup
import com.android.documentsui.testing.TestProvidersAccess
import com.android.documentsui.util.FlagUtils
import com.google.common.truth.Expect
import com.google.common.truth.Truth.assertThat
import java.time.Duration
import java.util.Locale
import java.util.UUID
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlin.time.measureTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.runners.Enclosed
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.junit.runners.Parameterized.Parameters
import org.mockito.Mockito
import org.mockito.Mockito.`when` as whenever
import org.mockito.stubbing.Answer

private const val TOTAL_FILE_COUNT = 8

private fun BaseLoaderTest.getQueryArgsExtraUri(): Uri? =
    environment.mockProviders[TestProvidersAccess.LOCAL_SEARCH.authority]?.lastQueryArgs?.let {
        BundleCompat.getParcelable(it, EXTRA_URI, Uri::class.java)
    }

data class SemanticSearchProviderTestParams(
    val testName: String,
    val flagEnabled: Boolean = true,
    val consentStatus: Int = LocalPreferences.CONSENT_ACCEPTED,
    val searchedRoot: RootInfo = TestProvidersAccess.HOME,
    val flagsToAdd: Int = 0,
    val flagsToRemove: Int = 0,
    val semanticSearchError: Boolean = false,
    val expectedSemanticSearch: Boolean,
) {
    val expectedDisplayName: String =
        if (expectedSemanticSearch) {
            "found-me-on-semantic-search"
        } else {
            "found-me-on-${searchedRoot.title}"
        }

    override fun toString(): String = testName
}

@RunWith(Enclosed::class)
class SearchLoaderTest {

    // Collection of tests that are parametrized by query, duration, and MIME type.
    @RunWith(Parameterized::class)
    @SmallTest
    open class ParametrizedTests(private val testParams: LoaderTestParams) :
        BaseSearchLoaderTest() {
        val contentLock = ContentLock()
        val contentObserver = LockingContentObserver(contentLock) {}
        val executorService: ExecutorService = Executors.newSingleThreadExecutor()

        companion object {
            @JvmStatic
            @Parameters(name = "with parameters {0}")
            fun data() =
                listOf(
                    // Specifying ALL_RESULTS as the limit should return as many results as the root
                    // allows,
                    // for TestDocumentsProvider this is 23 (to match FileSystemProvider's legacy
                    // default),
                    // which our TOTAL_FILE_COUNT is well below (so expect all files to be
                    // returned).
                    LoaderTestParams(
                        TOTAL_FILE_COUNT,
                        "sample",
                        null,
                        ALL_RESULTS,
                        Bundle(),
                        TOTAL_FILE_COUNT,
                    ),
                    // Specifying a positive, non-zero search result limit should work.
                    LoaderTestParams(TOTAL_FILE_COUNT, "sample", null, 2, Bundle(), 2),
                    // Specifying a zero search results limit should return zero files.
                    LoaderTestParams(TOTAL_FILE_COUNT, "sample", null, 0, Bundle(), 0),
                    LoaderTestParams(TOTAL_FILE_COUNT, "txt", null, ALL_RESULTS, Bundle(), 2),
                    LoaderTestParams(TOTAL_FILE_COUNT, "foozig", null, ALL_RESULTS, Bundle(), 0),
                    // The first file is at NOW, the second at NOW - 1h; expect 2.
                    LoaderTestParams(
                        TOTAL_FILE_COUNT,
                        "sample",
                        Duration.ofMinutes(60 + 1),
                        ALL_RESULTS,
                        Bundle(),
                        2,
                    ),
                    LoaderTestParams(
                        TOTAL_FILE_COUNT,
                        "sample",
                        null,
                        ALL_RESULTS,
                        createQueryArgs("image/*"),
                        2,
                    ),
                    LoaderTestParams(
                        TOTAL_FILE_COUNT,
                        "sample",
                        null,
                        ALL_RESULTS,
                        createQueryArgs("image/*", "video/*"),
                        6,
                    ),
                    LoaderTestParams(
                        TOTAL_FILE_COUNT,
                        "sample",
                        null,
                        ALL_RESULTS,
                        createQueryArgs("application/pdf"),
                        0,
                    ),
                )
        }

        @get:Rule val setFlags = OverrideFlagsRule()

        @get:Rule val checkFlags: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

        @get:Rule val expect: Expect = Expect.create()

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testLoadInBackground() {
            val mockProvider = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]
            val docs = createDocuments(testParams.fakeFileCount)
            mockProvider!!.setNextChildDocumentsReturns(*docs)
            val callbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    executorService,
                    listOf(SearchableLocation(TestProvidersAccess.DOWNLOADS)),
                    QueryOptions(
                        testParams.fakeFileCount + 1,
                        testParams.maxResultsPerRoot,
                        testParams.lastModifiedDelta,
                        null,
                        true,
                        arrayOf("*/*"),
                        testParams.otherArgs,
                    ),
                    query = testParams.query,
                ) { result ->
                    expect.that(getFileCount(result)).isEqualTo(testParams.expectedCount)
                }
            startLoadingAndAwaitResult(callbacks)
        }

        @Test
        @EnableFlags(
            FLAG_USE_SEARCH_V2_READ_ONLY,
            FLAG_USE_MATERIAL3,
            FLAG_USE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API,
        )
        @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
        @RequiresFlagsEnabled(FLAG_ENABLE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API)
        fun testLoadInBackground_withSubtreeSearch() {
            val root = TestProvidersAccess.HOME
            val mockProvider = environment.mockProviders[root.authority]!!

            val flags =
                (DocumentsContract.Document.FLAG_SUPPORTS_WRITE or
                    DocumentsContract.Document.FLAG_SUPPORTS_DELETE or
                    DocumentsContract.Document.FLAG_SUPPORTS_RENAME or
                    DocumentInfo.FLAG_SUPPORTS_SUBTREE_SEARCH)
            val folder = environment.model.createFolder("subtree-folder", flags)
            mockProvider.setNextExpectedQueryDocumentCall(folder)

            val docs = createDocuments(1)
            mockProvider.setNextChildDocumentsReturns(*docs)

            val callbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    executorService,
                    listOf(SearchableLocation(root, folder)),
                    QueryOptions(10, ALL_RESULTS, null, null, true, arrayOf("*/*"), Bundle()),
                    query = "sample",
                ) {
                    // Verify that the provider was queried with the correct folder ID
                    val lastParentId = mockProvider.lastSubtreeSearchParentDocumentId
                    assertThat(lastParentId).isEqualTo(folder.documentId)
                }
            startLoadingAndAwaitResult(callbacks)
        }
    }

    // Collection of semantic search provider tests.
    @RunWith(Parameterized::class)
    @SmallTest
    open class SemanticSearchProviderTests(
        private val testParams: SemanticSearchProviderTestParams
    ) : BaseSearchLoaderTest() {
        @get:Rule val setFlags = OverrideFlagsRule()

        @get:Rule val expect: Expect = Expect.create()

        val contentLock = ContentLock()
        val contentObserver = LockingContentObserver(contentLock) {}
        val executorService: ExecutorService = Executors.newSingleThreadExecutor()

        companion object {
            private val SEMANTIC_SEARCH_PROVIDER: RootInfo = TestProvidersAccess.LOCAL_SEARCH

            @JvmStatic
            @Parameters(name = "{0}")
            fun data(): Collection<SemanticSearchProviderTestParams> =
                listOf(
                    SemanticSearchProviderTestParams(
                        testName = "happy_path_should_use_semantic_search_provider",
                        expectedSemanticSearch = true,
                    ),
                    SemanticSearchProviderTestParams(
                        testName = "recents_should_use_semantic_search_provider",
                        searchedRoot = TestProvidersAccess.DOWNLOADS,
                        expectedSemanticSearch = true,
                    ),
                    SemanticSearchProviderTestParams(
                        testName = "consent_rejected_should_fall_back_to_default",
                        consentStatus = LocalPreferences.CONSENT_REJECTED,
                        expectedSemanticSearch = false,
                    ),
                    SemanticSearchProviderTestParams(
                        testName = "flag_disabled_should_fall_back_to_default",
                        flagEnabled = false,
                        expectedSemanticSearch = false,
                    ),
                    SemanticSearchProviderTestParams(
                        testName = "semantic_search_unsupported_should_fall_back_to_default",
                        flagsToRemove = DocumentsContract.Root.FLAG_SUPPORTS_SEARCH,
                        expectedSemanticSearch = false,
                    ),
                    // USB/SDCard roots aren't index, thus the semantic search shouldn't be used.
                    SemanticSearchProviderTestParams(
                        testName = "semantic_search_on_sdcard_fall_back_to_default",
                        searchedRoot = TestProvidersAccess.SD_CARD,
                        expectedSemanticSearch = false,
                    ),
                    SemanticSearchProviderTestParams(
                        testName = "semantic_search_fails_should_fall_back_to_default",
                        semanticSearchError = true,
                        expectedSemanticSearch = false,
                    ),
                )
        }

        private var originalFlags: Int = 0

        @Before
        fun setUpTest() {
            originalFlags = SEMANTIC_SEARCH_PROVIDER.flags
        }

        @After
        fun tearDownTest() {
            SEMANTIC_SEARCH_PROVIDER.flags = originalFlags
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testSemanticSearchProvider() {
            // OverrideFlagsRule will restore the flag to its original state after the test.
            FlagUtils.getInstance()
                .setOverride(FLAG_USE_LOCAL_SEARCH_PROVIDER, testParams.flagEnabled)

            val mockPrefs = activity.getSharedPreferences("any", 0)
            whenever(mockPrefs.getBoolean(LocalPreferences.KEY_SUMMARY_ENABLED, false))
                .thenReturn(testParams.consentStatus == LocalPreferences.CONSENT_ACCEPTED)

            // Set up a document to be returned by the SEMANTIC_SEARCH provider when it is used,
            // or an error if it should fail.
            if (testParams.semanticSearchError) {
                environment.mockProviders[SEMANTIC_SEARCH_PROVIDER.authority]
                    ?.setThrownRuntimeMessage("Semantic search failed!")
            } else {
                val semanticSearchDoc = environment.model.createFile("found-me-on-semantic-search")
                environment.mockProviders[SEMANTIC_SEARCH_PROVIDER.authority]
                    ?.setNextChildDocumentsReturns(semanticSearchDoc)
            }
            // Set up a document to be returned by the HOME provider which acts as the fallback
            // result when the LOCAL_SEARCH provider is unused.
            val documentName = "found-me-on-${testParams.searchedRoot.title}"
            val downloadedDoc = environment.model.createFile(documentName)
            environment.mockProviders[testParams.searchedRoot.authority]?.apply {
                setNextChildDocumentsReturns(downloadedDoc)
            }

            if (testParams.flagsToAdd != 0) {
                SEMANTIC_SEARCH_PROVIDER.flags =
                    SEMANTIC_SEARCH_PROVIDER.flags or testParams.flagsToAdd
            }
            if (testParams.flagsToRemove != 0) {
                SEMANTIC_SEARCH_PROVIDER.flags =
                    SEMANTIC_SEARCH_PROVIDER.flags and testParams.flagsToRemove.inv()
            }

            val searchableLocations = listOf(SearchableLocation(testParams.searchedRoot))

            val callbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    executorService,
                    searchableLocations,
                    QueryOptions(
                        maxResults = 10,
                        maxResultsPerRoot = ALL_RESULTS,
                        maxLastModifiedDelta = null,
                        maxQueryTime = null,
                        showHidden = false,
                        acceptableMimeTypes = null,
                        otherQueryArgs = Bundle(),
                    ),
                    query = "found-me",
                    semanticSearchRootInfo = SEMANTIC_SEARCH_PROVIDER,
                ) { result ->
                    expect.that(getFileCount(result)).isEqualTo(1)

                    val document = getDocuments(result)[0]
                    expect.that(document.authority).isEqualTo(testParams.searchedRoot.authority)
                    expect.that(document.displayName).isEqualTo(testParams.expectedDisplayName)

                    if (testParams.expectedSemanticSearch) {
                        val expectedExtraUri =
                            DocumentsContract.buildDocumentUri(
                                testParams.searchedRoot.authority,
                                testParams.searchedRoot.documentId,
                            )
                        expect.that(getQueryArgsExtraUri()).isEqualTo(expectedExtraUri)
                    }
                }
            startLoadingAndAwaitResult(callbacks)
        }
    }

    // Collection of semantic search subtree tests.
    @RunWith(Parameterized::class)
    @SmallTest
    open class SemanticSearchSubtreeTests(private val testParams: SubtreeTestParams) :
        BaseSearchLoaderTest() {
        @get:Rule val setFlags = OverrideFlagsRule()
        @get:Rule val checkFlags = DeviceFlagsValueProvider.createCheckFlagsRule()
        @get:Rule val expect: Expect = Expect.create()

        val contentLock = ContentLock()
        val contentObserver = LockingContentObserver(contentLock) {}
        val executorService: ExecutorService = Executors.newSingleThreadExecutor()

        companion object {
            private val SEMANTIC_SEARCH_PROVIDER: RootInfo = TestProvidersAccess.LOCAL_SEARCH

            @JvmStatic
            @Parameters(name = "{0}")
            fun data(): Collection<SubtreeTestParams> =
                listOf(
                    SubtreeTestParams(
                        testName = "subtree_search_supported_uses_folder_id",
                        supportsSubtreeSearch = true,
                    ),
                    SubtreeTestParams(
                        testName = "subtree_search_unsupported_uses_root_id",
                        supportsSubtreeSearch = false,
                    ),
                )
        }

        data class SubtreeTestParams(val testName: String, val supportsSubtreeSearch: Boolean) {
            override fun toString(): String = testName

            fun getExpectedExtraUri(location: SearchableLocation): Uri? {
                val documentId =
                    if (supportsSubtreeSearch) {
                        location.documentInfoForSubtree?.documentId
                    } else {
                        location.rootInfo.documentId
                    }
                return DocumentsContract.buildDocumentUri(location.rootInfo.authority, documentId)
            }
        }

        @Test
        @EnableFlags(
            FLAG_USE_SEARCH_V2_READ_ONLY,
            FLAG_USE_MATERIAL3,
            FLAG_USE_LOCAL_SEARCH_PROVIDER,
            FLAG_USE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API,
        )
        @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
        @RequiresFlagsEnabled(FLAG_ENABLE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API)
        fun testSemanticSearch_withSubtree() {
            val mockPrefs = activity.getSharedPreferences("any", 0)
            whenever(mockPrefs.getBoolean(LocalPreferences.KEY_SUMMARY_ENABLED, false))
                .thenReturn(true)
            val root = TestProvidersAccess.HOME
            val flags =
                if (testParams.supportsSubtreeSearch) {
                    DocumentInfo.FLAG_SUPPORTS_SUBTREE_SEARCH
                } else {
                    0
                }
            val folder = environment.model.createFolder("subtree-folder", flags)
            val location = SearchableLocation(root, folder)

            val callbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    executorService,
                    listOf(location),
                    QueryOptions(10, ALL_RESULTS, null, null, true, null, Bundle()),
                    query = "query",
                    semanticSearchRootInfo = SEMANTIC_SEARCH_PROVIDER,
                ) {
                    expect
                        .that(location.supportsSubtreeSearch)
                        .isEqualTo(testParams.supportsSubtreeSearch)
                    expect
                        .that(getQueryArgsExtraUri())
                        .isEqualTo(testParams.getExpectedExtraUri(location))
                }
            startLoadingAndAwaitResult(callbacks)
        }
    }

    // Collection of plain tests that do not use parameters.
    @SmallTest
    open class PlainTests : BaseSearchLoaderTest() {
        @get:Rule val checkFlags: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()
        @get:Rule val setFlags = OverrideFlagsRule()

        @get:Rule val expect: Expect = Expect.create()

        val contentLock = ContentLock()
        var contentObserverCallback: Runnable = Runnable {}
        val contentObserver =
            LockingContentObserver(null, contentLock) { contentObserverCallback.run() }
        val executorService: ExecutorService = Executors.newSingleThreadExecutor()

        @After
        fun tearDownTest() {
            for (provider in environment.mockProviders) {
                provider.value.setQueryDelay(0)
            }
        }

        /**
         * Returns the expected total number of results, to allow for continuous search loader,
         * which changes this, to have a test passing without rewriting the whole test.
         */
        protected open fun getExpectedCount(maxPerRoot: Int, rootCount: Int) = maxPerRoot

        val fakeResolver = TestContentResolverWrapper()

        fun generateDocuments(
            count: Int,
            suffixOffset: Int,
            extensions: Array<String>,
        ): Array<DocumentInfo> {
            return Array(count) { i ->
                val suffix = String.format(Locale.US, "%05d", 2 * i + suffixOffset)
                val ext = extensions[i % extensions.size]
                environment.model.createFile("document-$suffix.$ext")
            }
        }

        /**
         * Mocks [SortModel.sortCursor] so that only the initial loaded cursor ([firstCursor]) uses
         * [fakeCount] for its row count, allowing tests to fake cursor staleness. Any subsequent
         * query cursor is returned unmodified, preventing [fakeCount] from polluting new cursors
         * across synchronous or concurrent test reloads.
         */
        private fun mockFirstCursorWithFakeCount(
            mockSortModel: SortModel,
            fakeCount: AtomicReference<Int?>,
        ) {
            // Records the initial cursor passed to sortCursor so we only override getCount on that
            // target.
            var firstCursor: Cursor? = null
            val answer = Answer { invocation ->
                val cursor = invocation.getArgument<Cursor>(0)
                if (firstCursor == null) {
                    // Record the initial cursor on its first invocation.
                    firstCursor = cursor
                }
                // Wrap cursor so we can fake getCount.
                object : CursorWrapper(cursor) {
                    override fun getCount(): Int {
                        val fake = fakeCount.get()
                        return if (fake != null && cursor == firstCursor) {
                            // Only use the fake count on the first cursor, when it exists.
                            fake
                        } else {
                            cursor.count
                        }
                    }
                }
            }
            // Mocks the two-argument sortCursor overload when required by tests disabling
            // in-memory sort.
            whenever(mockSortModel.sortCursor(Mockito.any(Cursor::class.java), Mockito.any()))
                .thenAnswer(answer)
            // Mocks the three-argument sortCursor overload invoked when in-memory sort is enabled.
            whenever(
                    mockSortModel.sortCursor(
                        Mockito.any(Cursor::class.java),
                        Mockito.any(),
                        Mockito.anyBoolean(),
                    )
                )
                .thenAnswer(answer)
        }

        private fun createLoader(
            sortModel: SortModel,
            queryDelayMs: Long = 100L,
            firstPassWaitMs: Long = 200L,
            closeLatch: CountDownLatch? = null,
            initialFile: String = "file-01.txt",
        ): SearchLoader {
            val downloads = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            downloads.apply {
                setNextChildDocumentsReturns(environment.model.createFile(initialFile))
                setQueryDelay(queryDelayMs)
                setCloseLatch(closeLatch)
            }
            val searchableLocations = listOf(SearchableLocation(TestProvidersAccess.DOWNLOADS))
            val loader =
                SearchLoader(
                    activity,
                    searchableLocations,
                    null,
                    TestFileTypeLookup(),
                    contentObserver,
                    "file",
                    QueryOptions(
                        10,
                        ALL_RESULTS,
                        null,
                        Duration.ofMillis(firstPassWaitMs),
                        false,
                        null,
                        Bundle(),
                    ),
                    sortModel,
                    Executors.newFixedThreadPool(3),
                    observerManagerFactory = { ctx, userId, observer ->
                        ObserverRegistrationManager(ctx, userId, observer).apply {
                            resolverWrapper = fakeResolver
                        }
                    },
                )
            contentObserverCallback = Runnable { loader.onContentChanged() }
            return loader
        }

        /**
         * Checks that the merging, filtering and sorting of results works correctly. We set up two
         * providers: home and pickles storage. They get files with names that have a zipper like
         * pattern, when sorted. Here we are checking if merging two cursors, with filtering
         * produces the expected result.
         */
        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testValidateMergeFilterSort() {
            val fileCount = 200
            val maxCount = fileCount / 4
            environment.mockProviders.apply {
                // Pickles documents have IDs 0, 2, 4, .., 398. Half of the documents are images,
                // the other half are documents (PDFs).
                get(TestProvidersAccess.PICKLES.authority)!!.setNextChildDocumentsReturns(
                    *generateDocuments(fileCount, 0, arrayOf("png", "pdf"))
                )
                // Home documents have IDs 1, 3, 5, ... 399. Half of the documents are images,
                // the other half are videos.
                get(TestProvidersAccess.HOME.authority)!!.setNextChildDocumentsReturns(
                    *generateDocuments(fileCount, 1, arrayOf("png", "avi"))
                )
            }

            // Set up the sort model so that results are sorted by their name.
            val sortModel = SortModel.createModel()
            sortModel.setDefaultDimension(SortModel.SORT_DIMENSION_ID_TITLE)
            val searchableLocations =
                listOf(
                    SearchableLocation(TestProvidersAccess.PICKLES),
                    SearchableLocation(TestProvidersAccess.HOME),
                )
            val expectedCount = getExpectedCount(maxCount, searchableLocations.size)
            val callbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    executorService,
                    searchableLocations,
                    QueryOptions(
                        maxCount,
                        ALL_RESULTS,
                        null,
                        null,
                        false,
                        arrayOf("image/png"),
                        Bundle(),
                    ),
                    query = "document-",
                    sortModel = sortModel,
                ) { result ->
                    expect.that(result?.cursor?.getCount()).isEqualTo(expectedCount)
                    // We expect a perfect mix of documents from PICKLES and HOME. Pickles has
                    // odd indices Home has even indices. However, the filtering cursor should
                    // take out all non-images leaving us with 0, 4, 8, ..., from PICKLES and
                    // 1, 5, 9, ... from HOME.
                    val model = Model(TestFeatures())
                    model.update(result)
                    val names = model.modelIds.map { model.getDocument(it)!!.displayName }
                    expect
                        .that(names)
                        .isEqualTo(
                            (0 until expectedCount).map {
                                val index =
                                    String.format(Locale.US, "%05d", 4 * (it / 2) + (it % 2))
                                "document-$index.png"
                            }
                        )
                }
            startLoadingAndAwaitResult(callbacks)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testExtraArgs() {
            environment.mockProviders.apply {
                get(TestProvidersAccess.PICKLES.authority)!!.setNextChildDocumentsReturns(
                    *generateDocuments(2, 1, arrayOf("png", "avi"))
                )
            }
            val searchableLocations =
                listOf(
                    SearchableLocation(TestProvidersAccess.PICKLES),
                    SearchableLocation(TestProvidersAccess.HOME),
                )
            val callbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    executorService,
                    searchableLocations,
                    QueryOptions(
                        10,
                        ALL_RESULTS,
                        null,
                        null,
                        false,
                        arrayOf("image/png"),
                        Bundle(),
                    ),
                    query = "document",
                ) { result ->
                    expect.that(result!!.cursor).isNotNull()
                    val extras = result.cursor?.extras
                    expect.that(extras).isNotNull()
                    expect.that(extras?.containsKey(DocumentsContract.EXTRA_LOADING)).isTrue()
                    expect.that(extras?.getBoolean(DocumentsContract.EXTRA_LOADING)).isFalse()
                }
            startLoadingAndAwaitResult(callbacks)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testShowOrHideHiddenFiles() {
            val commonSearchString = "verdant"
            val doc1 = environment.model.createFile(".test$commonSearchString")
            val doc2 = environment.model.createFile("test$commonSearchString")
            doc1.documentId = ".test"
            doc2.documentId = "parent_folder/.hidden_folder/test"
            environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]?.apply {
                setNextChildDocumentsReturns(doc1, doc2)
            }
            val searchableLocations = listOf(SearchableLocation(TestProvidersAccess.DOWNLOADS))

            val hiddenResultCallbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    executorService,
                    searchableLocations,
                    QueryOptions(10, ALL_RESULTS, null, null, false, null, Bundle()),
                    query = commonSearchString,
                ) { result ->
                    assertEquals(0, result?.cursor?.count)
                }
            startLoadingAndAwaitResult(hiddenResultCallbacks)

            val visibleResultCallbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    executorService,
                    searchableLocations,
                    QueryOptions(10, ALL_RESULTS, null, null, true, null, Bundle()),
                    query = commonSearchString,
                ) { result ->
                    assertEquals(2, result?.cursor?.count)
                }
            startLoadingAndAwaitResult(visibleResultCallbacks)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testCompletesInPresenceOfExceptions() {
            environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]?.apply {
                setThrownRuntimeMessage("Testing exception throwing")
            }

            val startMark = TimeSource.Monotonic.markNow()
            val searchableLocations = listOf(SearchableLocation(TestProvidersAccess.DOWNLOADS))
            val callbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    executorService,
                    searchableLocations,
                    QueryOptions(10, ALL_RESULTS, null, null, true, null, Bundle()),
                    query = "query",
                ) { result ->
                    val queryDuration = startMark.elapsedNow()
                    val cursor = result?.cursor
                    expect.that(cursor).isNotNull()
                    expect.that(cursor!!.count).isEqualTo(0)
                    // Expect that no cursor is still loading.
                    expect
                        .that(cursor.extras?.getBoolean(DocumentsContract.EXTRA_LOADING))
                        .isFalse()
                    // The lack of results should be due to the task terminating immediately,
                    // not because it timed out. We give it 100 milliseconds.
                    expect.that(queryDuration).isLessThan(100.milliseconds)
                }
            startLoadingAndAwaitResult(callbacks)
        }

        @Test
        fun testDeliversFastAndSlowResults() {
            val commonSearchString = UUID.randomUUID().toString()
            val doc1 = environment.model.createFile("downloads$commonSearchString")
            val doc2 = environment.model.createFile("pickles$commonSearchString")
            val doc3 = environment.model.createFile("home$commonSearchString")
            val firstPassWaitMs = 500L
            val passDeltaMs = 200L

            // Wait times for the above firstPassWaitMs and passDeltaMs are going to be:
            //  DOWNLOADS: 300ms
            //  PICKLES:   700ms
            //  HOME:     1400ms
            environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]?.apply {
                setQueryDelay(firstPassWaitMs - passDeltaMs)
                setNextChildDocumentsReturns(doc1)
            }
            environment.mockProviders[TestProvidersAccess.PICKLES.authority]?.apply {
                setQueryDelay(firstPassWaitMs + passDeltaMs)
                setNextChildDocumentsReturns(doc2)
            }
            environment.mockProviders[TestProvidersAccess.HOME.authority]?.apply {
                setQueryDelay(2 * firstPassWaitMs + 2 * passDeltaMs)
                setNextChildDocumentsReturns(doc3)
            }

            var callNumber = 0
            val callbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    Executors.newFixedThreadPool(3),
                    listOf(
                        SearchableLocation(TestProvidersAccess.DOWNLOADS),
                        SearchableLocation(TestProvidersAccess.PICKLES),
                        SearchableLocation(TestProvidersAccess.HOME),
                    ),
                    QueryOptions(
                        10,
                        ALL_RESULTS,
                        null,
                        Duration.ofMillis(firstPassWaitMs),
                        false,
                        null,
                        Bundle(),
                    ),
                    query = commonSearchString,
                    callCount = 3,
                ) { result ->
                    when (++callNumber) {
                        // First time we get Downloads result.
                        1 -> expect.that(getFileCount(result)).isEqualTo(1)
                        // Second time we get Downloads and PICKLES.
                        2 -> expect.that(getFileCount(result)).isEqualTo(2)
                        // Third time we get Downloads, PICKLES, and HOME.
                        3 -> expect.that(getFileCount(result)).isEqualTo(3)
                        // Fail if we get too many calls.
                        else -> fail("Unexpected loader callback invocation count: $callNumber")
                    }
                }
            startLoadingAndAwaitResult(callbacks)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testConcurrentTaskCompletion_doesNotCrash() {
            // This test simulates the exact race condition described in b/527045034.
            // When multiple background search tasks finish at exactly the same time, they all
            // try to invoke maybeRefreshContent() -> onContentChanged() concurrently.
            // Without the main thread handler post fix, this triggers illegal state exceptions
            // inside AsyncTaskLoader (Cannot execute task: the task is already running).

            val capturedTasks = CopyOnWriteArrayList<Runnable>()

            // Custom executor that just traps the tasks instead of running them immediately.
            val trappingExecutor =
                object : AbstractExecutorService() {
                    override fun execute(command: Runnable) {
                        capturedTasks.add(command)
                    }

                    override fun shutdown() {}

                    override fun shutdownNow(): List<Runnable> = emptyList()

                    override fun isShutdown(): Boolean = false

                    override fun isTerminated(): Boolean = false

                    override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
                }

            // Setup searchable locations: duplicates of DOWNLOADS to simulate 10 roots.
            val searchableLocations = List(10) { SearchableLocation(TestProvidersAccess.DOWNLOADS) }

            // We supply our trappingExecutor.
            val loader =
                SearchLoader(
                    activity,
                    searchableLocations,
                    null,
                    TestFileTypeLookup(),
                    contentObserver,
                    "file",
                    QueryOptions(
                        10,
                        ALL_RESULTS,
                        null,
                        Duration.ofMillis(10), // Small wait time for first pass
                        false,
                        null,
                        Bundle(),
                    ),
                    environment.state.sortModel,
                    trappingExecutor, // Traps tasks
                    observerManagerFactory = { ctx, userId, observer ->
                        ObserverRegistrationManager(ctx, userId, observer).apply {
                            resolverWrapper = fakeResolver
                        }
                    },
                )

            val downloads = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            downloads.setNextChildDocumentsReturns(environment.model.createFile("file-01.txt"))
            downloads.setQueryDelay(0L) // Execute immediately when run

            loader.startLoading()

            // Wait for first pass deadline (10ms) to hit so firstPassDone becomes true.
            // Wait an arbitrary generous amount to guarantee firstPassRun is completely over.
            Thread.sleep(100)

            val capturedCount = capturedTasks.size
            val raceThreadPool = Executors.newFixedThreadPool(capturedCount)
            val barrier = CyclicBarrier(capturedCount)
            val exceptions = CopyOnWriteArrayList<Throwable>()

            // Now, release all tasks to run concurrently at the exact same microsecond.
            for (task in capturedTasks) {
                raceThreadPool.execute {
                    try {
                        // Force every single thread to pause indefinitely until all threads have
                        // successfully arrived at the line.
                        barrier.await(2, TimeUnit.SECONDS)
                        task.run()
                    } catch (t: Throwable) {
                        exceptions.add(t)
                    }
                }
            }

            // Wait for all the concurrent tasks to complete.
            raceThreadPool.shutdown()
            // Set a timeout a bit longer than the CyclicBarrier (2s).
            raceThreadPool.awaitTermination(3, TimeUnit.SECONDS)

            // If there were any unhandled exceptions like IllegalStateException out of
            // AsyncTaskLoader during the race condition, they will be captured here!
            // The handler.post { } fix ensures no exceptions occur.
            expect.that(exceptions).isEmpty()
        }

        @Test
        @DisableFlags(FLAG_IN_MEMORY_SORTING)
        fun testForceReload() {
            // Mock SortModel to return a cursor with a controllable getCount().
            val mockSortModel = Mockito.mock(SortModel::class.java)
            val fakeCount = AtomicReference<Int?>(null)
            mockFirstCursorWithFakeCount(mockSortModel, fakeCount)

            val loader = createLoader(mockSortModel)
            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // First load.
            loader.startLoading()
            listener.await()
            val firstResult = listener.result!!
            expect.that(firstResult.fileNames?.toTypedArray()).isEqualTo(arrayOf("file-01.txt"))

            // Simulate app suspension.
            loader.stopLoading()

            val downloads = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            downloads.setNextChildDocumentsReturns(environment.model.createFile("file-02.txt"))
            listener.reset()

            // Set fake count to make the loader think the cursor is stale.
            fakeCount.set(5)

            // Simulate app restoration.
            loader.startLoading()

            // Traverse old cursor; this should still work.
            var count = 0
            firstResult.cursor!!.moveToPosition(-1)
            while (firstResult.cursor!!.moveToNext()) {
                count++
            }
            expect.that(count).isEqualTo(1)
            fakeCount.set(null) // Restore getCount() behavior.

            listener.await()
            expect
                .that(listener.result?.fileNames?.toTypedArray())
                .isEqualTo(arrayOf("file-02.txt"))
        }

        @Test
        @EnableFlags(FLAG_IN_MEMORY_SORTING, FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testForceReload_flagEnabled() {
            // Mock SortModel to return a cursor with a controllable getCount().
            val mockSortModel = Mockito.mock(SortModel::class.java)
            val fakeCount = AtomicReference<Int?>(null)
            mockFirstCursorWithFakeCount(mockSortModel, fakeCount)

            val loader = createLoader(mockSortModel)
            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // First load.
            loader.startLoading()
            listener.await()
            val firstResult = listener.result!!
            expect.that(firstResult.fileNames?.toTypedArray()).isEqualTo(arrayOf("file-01.txt"))

            // Simulate app suspension.
            loader.stopLoading()

            val downloads = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            downloads.setNextChildDocumentsReturns(environment.model.createFile("file-02.txt"))
            listener.reset()

            // Set fake count to make the loader think the cursor is stale.
            fakeCount.set(5)

            // Simulate app restoration.
            loader.startLoading()

            // Traverse old cursor; this should still work.
            var count = 0
            firstResult.cursor!!.moveToPosition(-1)
            while (firstResult.cursor!!.moveToNext()) {
                count++
            }
            expect.that(count).isEqualTo(1)
            fakeCount.set(null) // Restore getCount() behavior.

            listener.await()
            expect
                .that(listener.result?.fileNames?.toTypedArray())
                .isEqualTo(arrayOf("file-02.txt"))
        }

        @Test
        fun testOnReset() {
            val resultsDelayMs = 100L
            val loader =
                createLoader(
                    environment.state.sortModel,
                    queryDelayMs = resultsDelayMs,
                    firstPassWaitMs = 2 * resultsDelayMs,
                )
            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // Start loading and ensure a result is delivered.
            loader.startLoading()
            listener.await()

            expect.that(listener.loadCount).isEqualTo(1)
            expect.that(listener.result).isNotNull()
            expect
                .that(listener.result?.fileNames?.toTypedArray())
                .isEqualTo(arrayOf("file-01.txt"))

            // Reset the loader.
            loader.reset()

            // After reset, force a load again.
            val downloads = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            downloads.setNextChildDocumentsReturns(environment.model.createFile("file-01.txt"))
            loader.startLoading()
            Thread.sleep(2 * resultsDelayMs + 50)

            // The load count should be 2 because we started loading again after reset.
            expect.that(listener.loadCount).isEqualTo(2)
            expect.that(listener.result).isNotNull()
            expect
                .that(listener.result?.fileNames?.toTypedArray())
                .isEqualTo(arrayOf("file-01.txt"))
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        @Ignore("b/474184546: Currently failing, re-enable")
        fun testCancelLoad() {
            val queryDelayMs = 200L
            // shorter than query delay
            val firstPassWaitMs = 100L
            val loader =
                createLoader(
                    environment.state.sortModel,
                    queryDelayMs = queryDelayMs,
                    firstPassWaitMs = firstPassWaitMs,
                )
            // Expect only one task to deliver results. AsyncTaskLoader cancels the other task.
            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            loader.startLoading()

            // Immediately cancel the task. This must result in the first search task never
            // delivering results.
            val wasCancelled = loader.cancelLoad()
            expect.that(wasCancelled).isTrue()

            // Check if the results are delivered.
            try {
                listener.await(queryDelayMs + 50, TimeUnit.MILLISECONDS)
                // Should never come here; fail if we do.
                fail("Results must not be delivered after cancellation")
            } catch (e: InterruptedException) {
                // As expected.
            }

            expect.that(listener.result).isNull()
        }

        @Test
        @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
        @EnableFlags(FLAG_CLOUD_FEATURES, FLAG_USE_MATERIAL3)
        fun testHasLimitedFunctionalityWhenOffline_isSet_whenOnlyRootIsCloud_andNoDocs() {
            val searchableLocations = listOf(SearchableLocation(TestProvidersAccess.getCloudRoot()))
            val callbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    executorService,
                    searchableLocations,
                    QueryOptions(
                        10,
                        ALL_RESULTS,
                        null,
                        null,
                        false,
                        arrayOf("image/png"),
                        Bundle(),
                    ),
                    query = "document",
                ) { result ->
                    expect.that(result!!.cursor).isNotNull()
                    expect.that(result.cursor?.count).isEqualTo(0)
                    // The cloud root has limited functionality when offline.
                    expect.that(result.hasLimitedFunctionalityWhenOffline).isTrue()
                }
            startLoadingAndAwaitResult(callbacks)
        }

        @Test
        @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
        @EnableFlags(FLAG_CLOUD_FEATURES, FLAG_USE_MATERIAL3)
        fun testHasLimitedFunctionalityWhenOffline_isSet_whenOnlyRootIsCloud_andDocsReturned() {
            // Have the cloud root return documents.
            environment.mockProviders.apply {
                get(TestProvidersAccess.getCloudRoot().authority)!!.setNextChildDocumentsReturns(
                    *generateDocuments(2, 1, arrayOf("png"))
                )
            }
            val searchableLocations = listOf(SearchableLocation(TestProvidersAccess.getCloudRoot()))
            val callbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    executorService,
                    searchableLocations,
                    QueryOptions(
                        10,
                        ALL_RESULTS,
                        null,
                        null,
                        false,
                        arrayOf("image/png"),
                        Bundle(),
                    ),
                    query = "document",
                ) { result ->
                    expect.that(result!!.cursor).isNotNull()
                    expect.that(result.cursor?.count).isEqualTo(2)
                    // The cloud root has limited functionality when offline.
                    expect.that(result.hasLimitedFunctionalityWhenOffline).isTrue()
                }
            startLoadingAndAwaitResult(callbacks)
        }

        @Test
        @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
        @EnableFlags(FLAG_CLOUD_FEATURES, FLAG_USE_MATERIAL3)
        fun testHasLimitedFunctionalityWhenOffline_isNotSet_whenMultipleRoots_butNoCloudDocs() {
            // Have only the Downloads root return documents.
            environment.mockProviders.apply {
                get(TestProvidersAccess.DOWNLOADS.authority)!!.setNextChildDocumentsReturns(
                    *generateDocuments(2, 1, arrayOf("png"))
                )
            }
            val searchableLocations =
                listOf(
                    SearchableLocation(TestProvidersAccess.getCloudRoot()),
                    SearchableLocation(TestProvidersAccess.DOWNLOADS),
                )
            val callbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    executorService,
                    searchableLocations,
                    QueryOptions(
                        10,
                        ALL_RESULTS,
                        null,
                        null,
                        false,
                        arrayOf("image/png"),
                        Bundle(),
                    ),
                    query = "document",
                ) { result ->
                    expect.that(result!!.cursor).isNotNull()
                    expect.that(result.cursor?.count).isEqualTo(2)
                    // No cloud files present.
                    expect.that(result.hasLimitedFunctionalityWhenOffline).isFalse()
                }
            startLoadingAndAwaitResult(callbacks)
        }

        @Test
        @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
        @EnableFlags(FLAG_CLOUD_FEATURES, FLAG_USE_MATERIAL3)
        fun testHasLimitedFunctionalityWhenOffline_isSet_whenMultipleRoots_andCloudDocs() {
            // Have the cloud root return docs.
            environment.mockProviders.apply {
                get(TestProvidersAccess.getCloudRoot().authority)!!.setNextChildDocumentsReturns(
                    *generateDocuments(1, 1, arrayOf("png"))
                )
                get(TestProvidersAccess.DOWNLOADS.authority)!!.setNextChildDocumentsReturns(
                    *generateDocuments(2, 1, arrayOf("png"))
                )
            }
            val searchableLocations =
                listOf(
                    SearchableLocation(TestProvidersAccess.getCloudRoot()),
                    SearchableLocation(TestProvidersAccess.DOWNLOADS),
                )
            val callbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    executorService,
                    searchableLocations,
                    QueryOptions(
                        10,
                        ALL_RESULTS,
                        null,
                        null,
                        false,
                        arrayOf("image/png"),
                        Bundle(),
                    ),
                    query = "document",
                ) { result ->
                    expect.that(result!!.cursor).isNotNull()
                    expect.that(result.cursor?.count).isEqualTo(3)
                    // No cloud files present.
                    expect.that(result.hasLimitedFunctionalityWhenOffline).isTrue()
                }
            startLoadingAndAwaitResult(callbacks)
        }

        /**
         * Verifies that the SearchLoader manually filters results when a provider is "lazy" and
         * ignores the query arguments (specifically last modified).
         */
        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testManualFallbackForLazyProvider() {
            val now = System.currentTimeMillis()
            val recentDoc =
                environment.model.createFile("recent.txt").apply {
                    lastModified = now - 1000 // 1 second ago
                }
            val oldDoc =
                environment.model.createFile("old.txt").apply {
                    lastModified = now - 2 * 24 * 3600 * 1000L // 2 days ago
                }

            val mockProvider = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            // Provider returns BOTH files, ignoring any filter we might send
            mockProvider.setNextChildDocumentsReturns(recentDoc, oldDoc)

            // User selects "Today"
            val oneDayAgo = now - LastModifiedOption.LAST_DAY.millis
            val bundle =
                Bundle().apply {
                    putLong(DocumentsContract.QUERY_ARG_LAST_MODIFIED_AFTER, oneDayAgo)
                }

            val queryOptions =
                QueryOptions(
                    maxResults = 10,
                    maxResultsPerRoot = ALL_RESULTS,
                    maxLastModifiedDelta = null,
                    maxQueryTime = null,
                    showHidden = false,
                    acceptableMimeTypes = null,
                    otherQueryArgs = bundle,
                )

            val callbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    executorService,
                    listOf(SearchableLocation(TestProvidersAccess.DOWNLOADS)),
                    queryOptions,
                ) { result ->
                    // Result should only contain the recent file because of manual fallback
                    // filtering
                    expect.that(getFileCount(result)).isEqualTo(1)
                    val docs = getDocuments(result)
                    expect.that(docs[0].displayName).isEqualTo("recent.txt")
                }
            startLoadingAndAwaitResult(callbacks)
        }

        @Test
        @EnableFlags(FLAG_USE_MATERIAL3, FLAG_USE_SEARCH_V2_READ_ONLY)
        fun testLockedCursorLockDoesNotStopLoaderReset() {
            val closeLatch = CountDownLatch(1)
            val loader =
                createLoader(
                    environment.state.sortModel,
                    queryDelayMs = 0L,
                    firstPassWaitMs = 100L,
                    closeLatch = closeLatch,
                )
            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // Start loading and ensure a result is delivered.
            loader.startLoading()
            listener.await()

            expect.that(listener.loadCount).isEqualTo(1)
            expect.that(listener.result).isNotNull()
            expect
                .that(listener.result?.fileNames?.toTypedArray())
                .isEqualTo(arrayOf("file-01.txt"))

            // Reset the loader. This is called on the main test thread just like reset is called on
            // the main UI thread. It must be quick even if the loader closes slowly.
            val totalLoadTime = measureTime { loader.reset() }

            // We expect this operation to take around 10 or fewer milliseconds. For example, on
            // Intel i3 12th Gen, the operation takes less than 0.2ms. However, we give it full 5s,
            // similar to the timeout used by bots.
            expect.that(totalLoadTime).isLessThan(5000.milliseconds)
            closeLatch.countDown()
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testResultsUpdateBySlowCursorDoesNotCloseFastCursor() {
            val commonSearchString = UUID.randomUUID().toString()
            val doc1 = environment.model.createFile("downloads-$commonSearchString")
            val doc2 = environment.model.createFile("pickles-$commonSearchString")

            val firstPassWaitMs = 500L
            val passDeltaMs = 200L

            // DOWNLOADS: 300ms (Fast, before firstPassWaitMs)
            environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]?.apply {
                setQueryDelay(firstPassWaitMs - passDeltaMs)
                setNextChildDocumentsReturns(doc1)
            }
            // PICKLES: 700ms (Slow, after firstPassWaitMs)
            environment.mockProviders[TestProvidersAccess.PICKLES.authority]?.apply {
                setQueryDelay(firstPassWaitMs + passDeltaMs)
                setNextChildDocumentsReturns(doc2)
            }

            val firstModel = Model(TestFeatures())
            val secondModel = Model(TestFeatures())
            var callNumber = 0
            val callbacks =
                createLoaderCallbacks(
                    activity,
                    contentLock,
                    contentObserver,
                    Executors.newFixedThreadPool(2),
                    listOf(
                        SearchableLocation(TestProvidersAccess.DOWNLOADS),
                        SearchableLocation(TestProvidersAccess.PICKLES),
                    ),
                    QueryOptions(
                        10,
                        ALL_RESULTS,
                        null,
                        Duration.ofMillis(firstPassWaitMs),
                        false,
                        null,
                        Bundle(),
                    ),
                    query = commonSearchString,
                    sortModel = environment.state.sortModel,
                    callCount = 2,
                ) { result ->
                    when (++callNumber) {
                        1 -> firstModel.update(result)
                        2 -> {
                            secondModel.update(result)
                            // Traverse the old model before using the new one.
                            for (id in firstModel.modelIds) {
                                assertNotNull(firstModel.getDocument(id)?.documentId)
                            }
                        }
                        else -> fail("Unexpected result delivery #$callNumber")
                    }
                }

            startLoadingAndAwaitResult(callbacks)

            // Try collecting names. If one of the cursors is closed, this would fail (see
            // TestCursor.getString method).
            val displayNames = secondModel.modelIds.map { secondModel.getDocument(it)?.displayName }
            expect.that(displayNames).containsExactly(doc1.displayName, doc2.displayName)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testDeliverResultUnpausesObserver() {
            val searchableLocations = listOf(SearchableLocation(TestProvidersAccess.DOWNLOADS))
            lateinit var loader: SearchLoader
            contentObserverCallback = Runnable { loader.onContentChanged() }
            loader = createTestSearchLoader(contentObserverCallback, searchableLocations)

            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // The observer is paused during loadInBackground to prevent content change
            // notifications from firing while the results are actively being built.
            loader.startLoading()
            listener.await()
            listener.reset()

            // Delivering the result marks the end of the background load. The observer
            // must be unpaused here so that subsequent content changes can trigger a reload.
            loader.deliverResult(DirectoryResult())

            // Trigger a change to verify the observer is unpaused and processes the notification.
            environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]
                ?.dispatchContentChanged()

            listener.await()
            assertThat(listener.loadCount).isAtLeast(2)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testOnStartLoadingUnpausesObserver() {
            val searchableLocations = listOf(SearchableLocation(TestProvidersAccess.DOWNLOADS))
            lateinit var loader: SearchLoader
            contentObserverCallback = Runnable { loader.onContentChanged() }
            loader = createTestSearchLoader(contentObserverCallback, searchableLocations)

            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)
            loader.registerOnLoadCanceledListener(listener)

            // The observer is unpaused when loading starts to ensure we receive notifications.
            loader.startLoading()
            listener.await()
            listener.reset()

            // Stopping the loader pauses the observer. This prevents redundant processing
            // of content change events while the loader is inactive. Instead, the observer
            // coalesces any changes and delivers a single notification when it is unpaused.
            loader.stopLoading()

            // Starting the loader again unpauses the observer, allowing it to process
            // the coalesced events or listen for new ones.
            loader.startLoading()
            listener.await()
            listener.reset()

            // Trigger a change to verify the observer is indeed unpaused and responsive.
            environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]
                ?.dispatchContentChanged()

            listener.await()
            assertThat(listener.loadCount + listener.canceledCount).isAtLeast(3)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
        fun testChangeWhileStoppedIsProcessedOnStart() {
            val searchableLocations = listOf(SearchableLocation(TestProvidersAccess.DOWNLOADS))
            lateinit var loader: SearchLoader
            contentObserverCallback = Runnable { loader.onContentChanged() }
            loader = createTestSearchLoader(contentObserverCallback, searchableLocations)

            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            // Initial load
            loader.startLoading()
            listener.await()
            listener.reset()

            // Stop the loader. The observer is now paused.
            loader.stopLoading()

            // Dispatch a content change. Since the observer is paused, it will not call
            // onContentChanged immediately, but will remember that a change occurred.
            environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]
                ?.dispatchContentChanged()

            // No load should have been triggered since the loader is stopped.
            assertThat(listener.loadCount).isEqualTo(1)

            // Restarting the loader unpauses the observer. The observer will immediately
            // trigger the pending onContentChanged, causing a new load to start.
            loader.startLoading()

            // Wait for the triggered load to complete.
            listener.await()
            assertThat(listener.loadCount).isAtLeast(2)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
        open fun testObservesAfterLoadFinished_withNotificationUri() {
            val provider = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            provider.enableNotificationUriOnCursors(fakeResolver)
            lateinit var loader: SearchLoader
            loader = createTestSearchLoader({ loader.onContentChanged() })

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
        open fun testObservesAfterLoadFinished_withoutNotificationUri() {
            val provider = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            provider.disableNotificationUriOnCursors()
            lateinit var loader: SearchLoader
            loader = createTestSearchLoader({ loader.onContentChanged() })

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
        fun testOnCanceled_unobservesInFlightAcrossAllManagers() {
            lateinit var loader: SearchLoader
            loader = createTestSearchLoader({ loader.onContentChanged() })
            val manager = loader.observerRegistrationManagers[0]

            // Deliver the initial cursor and register active observation.
            val cursor1 = MatrixCursor(arrayOf("doc_id"))
            manager.onInFlight(cursor1)
            manager.onDelivered()

            // Start a new query pass that puts a second cursor in flight.
            val cursor2 = MatrixCursor(arrayOf("doc_id"))
            manager.onInFlight(cursor2)

            assertThat(manager.isObserving(cursor1)).isTrue()
            assertThat(manager.isObserving(cursor2)).isTrue()

            // Canceling the loader should unregister the in-flight observer across all managers.
            loader.onCanceled(null)

            // Verify that the delivered cursor remains observed while the in-flight cursor is
            // unobserved.
            assertThat(manager.isObserving(cursor1)).isTrue()
            assertThat(manager.isObserving(cursor2)).isFalse()
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
        open fun testStopsObservingAfterReset_withNotificationUri() {
            val provider = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            provider.enableNotificationUriOnCursors(fakeResolver)
            lateinit var loader: SearchLoader
            loader = createTestSearchLoader({ loader.onContentChanged() })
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
        open fun testStopsObservingAfterReset_withoutNotificationUri() {
            val provider = environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            provider.disableNotificationUriOnCursors()
            lateinit var loader: SearchLoader
            loader = createTestSearchLoader({ loader.onContentChanged() })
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
        open fun testObservesMultipleSearchLocations_withNotificationUri() {
            val searchableLocations =
                listOf(
                    SearchableLocation(TestProvidersAccess.DOWNLOADS),
                    SearchableLocation(TestProvidersAccess.HOME),
                )
            lateinit var loader: SearchLoader
            loader = createTestSearchLoader({ loader.onContentChanged() }, searchableLocations)

            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            val downloadsProvider =
                environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            val homeProvider = environment.mockProviders[TestProvidersAccess.HOME.authority]!!
            downloadsProvider.enableNotificationUriOnCursors(fakeResolver)
            homeProvider.enableNotificationUriOnCursors(fakeResolver)

            // Initial load registers an observer on each provider's cursor.
            loader.startLoading()
            listener.await()
            listener.reset()

            // Both observers should receive notifications and trigger reloads.
            downloadsProvider.dispatchContentChanged()

            listener.await()
            assertThat(listener.loadCount).isAtLeast(1)
            listener.reset()

            homeProvider.dispatchContentChanged()

            listener.await()
            assertThat(listener.loadCount).isAtLeast(1)
        }

        @Test
        @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3, FLAG_OBSERVE_URI)
        open fun testObservesMultipleSearchLocations_withoutNotificationUri() {
            val searchableLocations =
                listOf(
                    SearchableLocation(TestProvidersAccess.DOWNLOADS),
                    SearchableLocation(TestProvidersAccess.HOME),
                )
            lateinit var loader: SearchLoader
            loader = createTestSearchLoader({ loader.onContentChanged() }, searchableLocations)

            val listener = TestLoadCompletedOrCanceledListener(1)
            loader.registerListener(1, listener)

            val downloadsProvider =
                environment.mockProviders[TestProvidersAccess.DOWNLOADS.authority]!!
            val homeProvider = environment.mockProviders[TestProvidersAccess.HOME.authority]!!
            downloadsProvider.disableNotificationUriOnCursors()
            homeProvider.disableNotificationUriOnCursors()

            // Initial load registers an observer on each provider's cursor.
            loader.startLoading()
            listener.await()
            listener.reset()

            // Both observers should receive notifications and trigger reloads.
            downloadsProvider.dispatchContentChanged()

            listener.await()
            assertThat(listener.loadCount).isAtLeast(1)
            listener.reset()

            homeProvider.dispatchContentChanged()

            listener.await()
            assertThat(listener.loadCount).isAtLeast(1)
        }

        private fun createTestSearchLoader(
            callback: Runnable,
            searchLocations: Collection<SearchableLocation> =
                listOf(SearchableLocation(TestProvidersAccess.DOWNLOADS)),
        ): SearchLoader {
            contentObserverCallback = callback
            return SearchLoader(
                activity,
                searchLocations,
                null,
                TestFileTypeLookup(),
                contentObserver,
                "query",
                QueryOptions(10, ALL_RESULTS, null, null, true, null, Bundle()),
                environment.state.sortModel,
                executorService,
                observerManagerFactory = { ctx, userId, observer ->
                    ObserverRegistrationManager(ctx, userId, observer).apply {
                        resolverWrapper = fakeResolver
                    }
                },
            )
        }
    }
}
