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

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Messenger
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.base.DocumentStack
import com.android.documentsui.base.Features
import com.android.documentsui.clipping.UrisSupplier
import com.android.documentsui.flags.Flags.FLAG_HOMESCREEN_FILE_OPERATIONS_CONTENTPROVIDER
import com.android.documentsui.flags.Flags.FLAG_STOP_COPY_ON_EXCEPTION
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.testing.TestFeatures
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.Mockito

@SmallTest
@RunWith(JUnit4::class)
class CopyJobTestKt {
    @get:Rule val overrideFlagsRule: OverrideFlagsRule = OverrideFlagsRule()

    private lateinit var context: Context
    private lateinit var listener: Job.Listener
    private lateinit var stack: DocumentStack
    private lateinit var srcs: UrisSupplier
    private lateinit var messenger: Messenger
    private lateinit var features: Features

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        listener = Mockito.mock(Job.Listener::class.java)
        stack = Mockito.mock(DocumentStack::class.java)
        srcs = Mockito.mock(UrisSupplier::class.java)
        messenger = Messenger(Handler(Looper.getMainLooper()))
        features = TestFeatures()

        Mockito.`when`(srcs.itemCount).thenReturn(1)
    }

    @Test
    @DisableFlags(FLAG_STOP_COPY_ON_EXCEPTION)
    fun testIsFatalException_defaultsToFalse() {
        val job = CopyJob(context, listener, "test-id", stack, null, srcs, messenger, features)
        assertThat(job.isFatalException(Exception())).isFalse()
    }

    @Test
    @EnableFlags(FLAG_STOP_COPY_ON_EXCEPTION)
    fun testIsFatalException_defaultsToTrue() {
        val job = CopyJob(context, listener, "test-id", stack, null, srcs, messenger, features)
        assertThat(job.isFatalException(Exception())).isTrue()
    }

    @Test
    @EnableFlags(FLAG_HOMESCREEN_FILE_OPERATIONS_CONTENTPROVIDER)
    fun testProgressNotification_homescreenDestinationIsInitialized() {
        val homescreenStack = Mockito.mock(DocumentStack::class.java)
        val job =
            CopyJob(context, listener, "test-id", stack, homescreenStack, srcs, messenger, features)
        val notification = job.setupNotification

        assertThat(notification.channelId)
            .isEqualTo(FileOperationService.HOMESCREEN_NOTIFICATION_CHANNEL_ID)
    }
}
