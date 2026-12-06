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

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.ResultReceiver
import android.platform.test.annotations.EnableFlags
import androidx.core.content.IntentCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.base.RootInfo
import com.android.documentsui.flags.Flags.FLAG_ENABLE_EJECT_CONFIRMATION
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.services.FileOperationService.EXTRA_CANCEL
import com.android.documentsui.services.FileOperationService.EXTRA_RESULT_RECEIVER
import com.android.documentsui.services.FileOperationService.EXTRA_ROOT
import com.android.documentsui.testing.Roots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class FileOperationsTest {

    private val startedServices = mutableListOf<Intent>()
    private lateinit var context: Context

    @Before
    fun setUp() {
        val realContext = InstrumentationRegistry.getInstrumentation().targetContext
        // Use a ContextWrapper to intercept startService calls.
        context =
            object : ContextWrapper(realContext) {
                override fun startService(service: Intent): ComponentName {
                    startedServices.add(service)
                    // Return a dummy ComponentName as required by the API.
                    return ComponentName(this, FileOperationService::class.java)
                }
            }
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3, FLAG_ENABLE_EJECT_CONFIRMATION)
    fun testCancelJobsForRoot_withReceiver() {
        val root = Roots.create("test-root-456")
        val receiver = object : ResultReceiver(null) {}
        FileOperations.cancelJobsForRoot(context, root, receiver)

        assertEquals(1, startedServices.size)
        val intent = startedServices[0]

        assertTrue(intent.getBooleanExtra(EXTRA_CANCEL, false))
        assertEquals(
            root,
            IntentCompat.getParcelableExtra(intent, EXTRA_ROOT, RootInfo::class.java),
        )
        assertEquals(
            receiver,
            IntentCompat.getParcelableExtra(
                intent,
                EXTRA_RESULT_RECEIVER,
                ResultReceiver::class.java,
            ),
        )
    }
}
