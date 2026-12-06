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

import android.content.Context
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.loader.content.Loader
import com.android.documentsui.ContentLock
import com.android.documentsui.DirectoryResult
import com.android.documentsui.LockingContentObserver
import com.android.documentsui.base.Lookup
import com.android.documentsui.base.RootInfo
import com.android.documentsui.queries.SearchableLocation
import com.android.documentsui.sorting.SortModel
import com.android.documentsui.testing.TestFileTypeLookup
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue

/** Common test functionality for SearchLoader and ContinuousSearchLoader. */
abstract class BaseSearchLoaderTest : BaseLoaderTest() {
    companion object {
        fun createQueryArgs(vararg mimeTypes: String): Bundle {
            val args = Bundle()
            args.putStringArray(DocumentsContract.QUERY_ARG_MIME_TYPES, mimeTypes)
            return args
        }
    }

    open fun createLoader(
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
    ): Loader<DirectoryResult?> {
        return SearchLoader(
            context,
            searchLocations,
            semanticSearchRootInfo,
            mimeLookup,
            contentObserver,
            query,
            queryOptions,
            sortModel,
            executorService,
        )
    }

    open fun createLoaderCallbacks(
        context: Context,
        contentLock: ContentLock,
        contentObserver: LockingContentObserver,
        executorService: ExecutorService,
        searchLocations: Collection<SearchableLocation>,
        queryOptions: QueryOptions,
        query: String = "",
        mimeLookup: Lookup<String, String> = TestFileTypeLookup(),
        sortModel: SortModel = SortModel.createModel(),
        semanticSearchRootInfo: RootInfo? = null,
        callCount: Int = 1,
        callback: (DirectoryResult?) -> Unit,
    ): WaitableLoaderCallbacks {
        return object : WaitableLoaderCallbacks {
            private var latch = CountDownLatch(callCount)

            override fun onCreateLoader(id: Int, args: Bundle?): Loader<DirectoryResult?> {
                return createLoader(
                    context,
                    contentLock,
                    contentObserver,
                    executorService,
                    searchLocations,
                    queryOptions,
                    query,
                    mimeLookup,
                    sortModel,
                    semanticSearchRootInfo,
                )
            }

            override fun onLoadFinished(loader: Loader<DirectoryResult?>, data: DirectoryResult?) {
                try {
                    callback(data)
                } finally {
                    latch.countDown()
                }
            }

            override fun onLoaderReset(loader: Loader<DirectoryResult?>) {}

            override fun awaitResultDelivery() {
                assertTrue("Wait timed out", latch.await(5, TimeUnit.SECONDS))
            }
        }
    }
}
