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

import android.os.Bundle
import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SmallTest
class QueryOptionsTest {

    @Test
    fun testGetRejectBeforeTimestamp_withDeltaOnly() {
        val delta = Duration.ofDays(7)
        val options =
            QueryOptions(
                maxResults = 10,
                maxResultsPerRoot = -1,
                maxLastModifiedDelta = delta,
                maxQueryTime = null,
                showHidden = false,
                acceptableMimeTypes = null,
                otherQueryArgs = Bundle(),
            )

        val expected = System.currentTimeMillis() - delta.toMillis()
        val actual = options.getRejectBeforeTimestamp()

        // Allow for small time difference during execution
        assert(Math.abs(expected - actual) < 1000)
    }

    @Test
    fun testGetRejectBeforeTimestamp_withBundleOnly() {
        val bundleTime = System.currentTimeMillis() - Duration.ofDays(3).toMillis()
        val bundle =
            Bundle().apply { putLong(DocumentsContract.QUERY_ARG_LAST_MODIFIED_AFTER, bundleTime) }
        val options =
            QueryOptions(
                maxResults = 10,
                maxResultsPerRoot = -1,
                maxLastModifiedDelta = null,
                maxQueryTime = null,
                showHidden = false,
                acceptableMimeTypes = null,
                otherQueryArgs = bundle,
            )

        assertEquals(bundleTime, options.getRejectBeforeTimestamp())
    }

    @Test
    fun testGetRejectBeforeTimestamp_withBoth_deltaMoreRestrictive() {
        val delta = Duration.ofDays(1)
        val bundleTime = System.currentTimeMillis() - Duration.ofDays(7).toMillis()
        val bundle =
            Bundle().apply { putLong(DocumentsContract.QUERY_ARG_LAST_MODIFIED_AFTER, bundleTime) }
        val options =
            QueryOptions(
                maxResults = 10,
                maxResultsPerRoot = -1,
                maxLastModifiedDelta = delta,
                maxQueryTime = null,
                showHidden = false,
                acceptableMimeTypes = null,
                otherQueryArgs = bundle,
            )

        val expected = System.currentTimeMillis() - delta.toMillis()
        val actual = options.getRejectBeforeTimestamp()

        assert(Math.abs(expected - actual) < 1000)
    }

    @Test
    fun testGetRejectBeforeTimestamp_withBoth_bundleMoreRestrictive() {
        val delta = Duration.ofDays(7)
        val bundleTime = System.currentTimeMillis() - Duration.ofDays(1).toMillis()
        val bundle =
            Bundle().apply { putLong(DocumentsContract.QUERY_ARG_LAST_MODIFIED_AFTER, bundleTime) }
        val options =
            QueryOptions(
                maxResults = 10,
                maxResultsPerRoot = -1,
                maxLastModifiedDelta = delta,
                maxQueryTime = null,
                showHidden = false,
                acceptableMimeTypes = null,
                otherQueryArgs = bundle,
            )

        assertEquals(bundleTime, options.getRejectBeforeTimestamp())
    }

    @Test
    fun testGetRejectBeforeTimestamp_none() {
        val options =
            QueryOptions(
                maxResults = 10,
                maxResultsPerRoot = -1,
                maxLastModifiedDelta = null,
                maxQueryTime = null,
                showHidden = false,
                acceptableMimeTypes = null,
                otherQueryArgs = Bundle(),
            )

        assertEquals(0L, options.getRejectBeforeTimestamp())
    }
}
