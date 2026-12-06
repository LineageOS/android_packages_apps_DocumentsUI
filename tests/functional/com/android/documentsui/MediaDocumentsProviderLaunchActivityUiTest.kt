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

import android.os.Build
import android.platform.test.annotations.EnableFlags
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import com.android.documentsui.base.Providers
import com.android.documentsui.base.Providers.ROOT_ID_DEVICE
import com.android.documentsui.base.RootInfo
import com.android.documentsui.files.FilesActivity
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.testing.TestProvidersAccess
import org.junit.Rule
import org.junit.Test

@LargeTest
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
class MediaDocumentsProviderLaunchActivityUiTest : ActivityTestJunit4<FilesActivity>() {
    private var primaryRoot: RootInfo? = null

    @get:Rule val overrideFlagsRule: OverrideFlagsRule = OverrideFlagsRule()

    override val testingProviderAuthority: String
        get() = Providers.AUTHORITY_STORAGE

    override fun setupTestingRoots() {
        primaryRoot = mDocsHelper!!.getRoot(ROOT_ID_DEVICE)
        initialRoot = TestProvidersAccess.DOCUMENT
        // Don't assert initial window test because it will be tested in the below test method.
        initialWindowTitle = null
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    @Throws(Exception::class)
    fun testLaunchViaActionViewMediaDocumentsProviderRoot() {
        val showMediaRoots = context!!.resources.getBoolean(R.bool.show_media_roots)
        if (!showMediaRoots) {
            // Under material3, if show_media_roots is false, we should be redirected to the device
            // storage root.
            bots.main.waitForWindowTitle(primaryRoot!!.title)
            bots.roots.assertItemSelected(primaryRoot!!.title)
        } else {
            // Otherwise, we should open the documents_root itself.
            bots.main.waitForWindowTitle(initialRoot!!.title)
            bots.roots.assertItemSelected(initialRoot!!.title)
        }
    }
}
