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

package com.android.documentsui.services

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.DocumentStack
import com.android.documentsui.base.Features
import com.android.documentsui.clipping.UrisSupplier
import com.android.documentsui.util.FlagUtils
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock

@RunWith(AndroidJUnit4::class)
@SmallTest
class JobTest {

    @Test
    fun testJobProgress_truncatedLimit() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val urisSupplier = mock(UrisSupplier::class.java)

        val job =
            TestJob(
                /* service= */ context,
                /* listener= */ mock(Job.Listener::class.java),
                /* id= */ "id",
                /* opType= */ FileOperationService.OPERATION_COPY,
                /* stack= */ mock(DocumentStack::class.java),
                /* srcs= */ urisSupplier,
                /* startRunnable= */ {},
                /* features= */ mock(Features::class.java),
            )

        for (i in 0 until 105) {
            val src = Uri.parse("content://source/$i")
            val dst = Uri.parse("content://dest/$i")
            val doc = mock(DocumentInfo::class.java)

            job.onFileSucceeded(src, dst)
            job.onFileFailed(doc)
            job.onFileSkipped(doc)
            job.onResolveFailed(src)
            job.onPathFailed("path/$i")
        }

        val progress = job.jobProgressWithCounts
        val expectedSize = if (FlagUtils.isUseMaterial3FlagEnabled()) 100 else 105

        assertThat(progress.createdSourceUris).hasSize(expectedSize)
        assertThat(progress.createdSourceUrisCount).isEqualTo(105)

        assertThat(progress.createdUris).hasSize(expectedSize)
        assertThat(progress.createdUrisCount).isEqualTo(105)

        assertThat(progress.failedDocs).hasSize(expectedSize)
        assertThat(progress.failedDocsCount).isEqualTo(105)

        assertThat(progress.failedUris).hasSize(expectedSize)
        assertThat(progress.failedUrisCount).isEqualTo(105)

        assertThat(progress.failedPaths).hasSize(expectedSize)
        assertThat(progress.failedPathsCount).isEqualTo(105)

        assertThat(progress.skippedFilesCount).isEqualTo(105)
    }
}
