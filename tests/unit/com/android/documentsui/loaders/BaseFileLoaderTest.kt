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
import android.database.MatrixCursor
import android.os.Bundle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SmallTest
import com.android.documentsui.DirectoryResult
import com.android.documentsui.base.Providers
import com.android.documentsui.base.Shared
import com.android.documentsui.flags.Flags.FLAG_DOCUMENTSPROVIDER_ASYNC_SEQUENCE_NUMBER
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.flags.Flags.FLAG_USE_SEARCH_V2_READ_ONLY
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.testing.TestFileTypeLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@SmallTest
@EnableFlags(FLAG_USE_MATERIAL3, FLAG_USE_SEARCH_V2_READ_ONLY)
class BaseFileLoaderTest {

    @get:Rule val setFlags = OverrideFlagsRule()

    private fun withTestLoader(block: (TestFileLoader) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val loader = TestFileLoader(context)
        loader.startLoading()
        block(loader)
    }

    @Test
    @DisableFlags(FLAG_DOCUMENTSPROVIDER_ASYNC_SEQUENCE_NUMBER)
    fun testApplyAsyncQueryArgs_DisabledFlag() = withTestLoader { loader ->
        val args = Bundle()
        loader.testApplyAsyncQueryArgs(Providers.AUTHORITY_STORAGE, args)

        // Verify that we should never send the keys if the flag is off.
        assertFalse(args.containsKey(Shared.QUERY_ARG_USE_ASYNC))
        assertFalse(args.containsKey(Shared.QUERY_ARG_REQUERY_SEQUENCE))
    }

    @Test
    @EnableFlags(FLAG_DOCUMENTSPROVIDER_ASYNC_SEQUENCE_NUMBER)
    fun testApplyAsyncQueryArgs_SystemProvider() = withTestLoader { loader ->
        val args = Bundle()
        loader.testApplyAsyncQueryArgs(Providers.AUTHORITY_STORAGE, args)

        // Verify that we always signal async support for system providers.
        assertTrue(args.getBoolean(Shared.QUERY_ARG_USE_ASYNC))
        // Verify no sequence number is sent on the initial query.
        assertFalse(args.containsKey(Shared.QUERY_ARG_REQUERY_SEQUENCE))
    }

    @Test
    @EnableFlags(FLAG_DOCUMENTSPROVIDER_ASYNC_SEQUENCE_NUMBER)
    fun testDeliverResult_CapturesAndAppliesSequence() = withTestLoader { loader ->
        // Deliver a result that indicates it is still loading and provides a sequence.
        val extras =
            Bundle().apply {
                putBoolean(DocumentsContract.EXTRA_LOADING, true)
                putInt(Shared.QUERY_ARG_REQUERY_SEQUENCE, 456)
            }
        val result =
            DirectoryResult().apply {
                setCursor(MatrixCursor(arrayOf("col")).apply { setExtras(extras) })
            }
        loader.deliverResult(result)

        // Verify the sequence number is captured and used for subsequent queries.
        val args = Bundle()
        loader.testApplyAsyncQueryArgs(Providers.AUTHORITY_STORAGE, args)
        assertEquals(456, args.getInt(Shared.QUERY_ARG_REQUERY_SEQUENCE))
    }

    @Test
    @EnableFlags(FLAG_DOCUMENTSPROVIDER_ASYNC_SEQUENCE_NUMBER)
    fun testDeliverResult_ResetsSequenceWhenLoadingFinished() = withTestLoader { loader ->
        // Manually set an initial sequence by delivering a partial result.
        val initialExtras =
            Bundle().apply {
                putBoolean(DocumentsContract.EXTRA_LOADING, true)
                putInt(Shared.QUERY_ARG_REQUERY_SEQUENCE, 123)
            }
        loader.deliverResult(
            DirectoryResult().apply {
                setCursor(MatrixCursor(arrayOf("col")).apply { setExtras(initialExtras) })
            }
        )

        // Deliver a result that indicates loading is now complete.
        val extras =
            Bundle().apply {
                putBoolean(DocumentsContract.EXTRA_LOADING, false)
                putInt(Shared.QUERY_ARG_REQUERY_SEQUENCE, 456) // Should be ignored
            }
        val result =
            DirectoryResult().apply {
                setCursor(MatrixCursor(arrayOf("col")).apply { setExtras(extras) })
            }
        loader.deliverResult(result)

        // Verify the sequence number is reset to empty.
        val args = Bundle()
        loader.testApplyAsyncQueryArgs(Providers.AUTHORITY_STORAGE, args)
        assertFalse(args.containsKey(Shared.QUERY_ARG_REQUERY_SEQUENCE))
    }

    @Test
    @EnableFlags(FLAG_DOCUMENTSPROVIDER_ASYNC_SEQUENCE_NUMBER)
    fun testApplyAsyncQueryArgs_NonSystemProvider() = withTestLoader { loader ->
        // Manually set an initial sequence by delivering a partial result.
        val initialExtras =
            Bundle().apply {
                putBoolean(DocumentsContract.EXTRA_LOADING, true)
                putInt(Shared.QUERY_ARG_REQUERY_SEQUENCE, 123)
            }
        loader.deliverResult(
            DirectoryResult().apply {
                setCursor(MatrixCursor(arrayOf("col")).apply { setExtras(initialExtras) })
            }
        )

        val args = Bundle()
        loader.testApplyAsyncQueryArgs("com.random.provider", args)

        // Verify that async arguments are never applied to non-system providers.
        assertFalse(args.containsKey(Shared.QUERY_ARG_USE_ASYNC))
        assertFalse(args.containsKey(Shared.QUERY_ARG_REQUERY_SEQUENCE))
    }

    private class TestFileLoader(context: Context) : BaseFileLoader(context, TestFileTypeLookup()) {
        override fun loadInBackground(): DirectoryResult? = null

        fun testApplyAsyncQueryArgs(authority: String?, args: Bundle) {
            applyAsyncQueryArgs(authority, args)
        }
    }
}
