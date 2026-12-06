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

package com.android.documentsui

import android.net.Uri
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.base.BooleanConsumer
import com.android.documentsui.base.CheckedTask.Check
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.State
import com.android.documentsui.base.UserId
import com.android.documentsui.testing.TestFeatures
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
@SmallTest
class RefreshTaskTest {
    private lateinit var mFeatures: TestFeatures
    private lateinit var mState: State
    private lateinit var mDoc: DocumentInfo
    private lateinit var mCheck: Check

    @Before
    fun setUp() {
        mFeatures = TestFeatures()
        mState = State()

        mDoc = DocumentInfo()
        mDoc.derivedUri = Uri.parse("content://dummy/primary")
        mDoc.userId = UserId.DEFAULT_USER
        mDoc.authority = "dummy"

        // Stack needs to match document for refresh to proceed
        mState.stack.push(mDoc)

        mCheck = Check { true }
    }

    @Test
    fun testNullAuthority_returnsFalse() {
        mDoc.authority = null

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var callbackResult = true
        val callback = BooleanConsumer { result -> callbackResult = result }

        val task = RefreshTask(mFeatures, mState, mDoc, 1000L, context, mCheck, callback)

        val result = task.run()

        assertFalse(result ?: false)
        assertFalse(result ?: false)
    }
}
