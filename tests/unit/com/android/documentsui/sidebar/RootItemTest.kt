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

package com.android.documentsui.sidebar

import android.content.Context
import android.os.Build
import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.provider.DocumentsContract.Root
import android.provider.Flags.FLAG_ENABLE_FLAG_UNMOUNTABLE
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import com.android.documentsui.R
import com.android.documentsui.base.Providers
import com.android.documentsui.base.RootInfo
import com.android.documentsui.base.UserId
import com.android.documentsui.flags.Flags
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.testing.TestActionHandler
import com.android.documentsui.util.Material3Config.Companion.getRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SmallTest
class RootItemTest {
    @get:Rule val setFlags = OverrideFlagsRule()
    @get:Rule val checkFlags: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    private lateinit var context: Context
    private val actionHandler = TestActionHandler()

    @Before
    fun setUp() {
        context =
            ContextThemeWrapper(
                ApplicationProvider.getApplicationContext(),
                getRes(R.style.DocumentsDefaultTheme),
            )
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
    @RequiresFlagsEnabled(FLAG_ENABLE_FLAG_UNMOUNTABLE)
    @EnableFlags(Flags.FLAG_USE_MATERIAL3, Flags.FLAG_ENABLE_FLAG_UNMOUNTABLE)
    fun testBindView_unmountableRoot_setsTooltip() {
        val rootInfo =
            RootInfo().apply {
                userId = UserId.of(100)
                authority = Providers.AUTHORITY_STORAGE
                rootId = "root"
                flags = Root.FLAG_UNMOUNTABLE
            }
        val rootItem = RootItem(rootInfo, actionHandler, false)
        val view = LayoutInflater.from(context).inflate(getRes(R.layout.item_root), null)

        rootItem.bindView(view)

        val summaryView = view.findViewById<TextView>(android.R.id.summary)
        val expectedSummary = context.getString(getRes(R.string.unmountable_root_summary))
        assertEquals(expectedSummary, summaryView.tooltipText?.toString())
    }

    @Test
    fun testBindView_mountableRoot_clearsTooltip() {
        val rootInfo =
            RootInfo().apply {
                userId = UserId.of(100)
                authority = Providers.AUTHORITY_STORAGE
                rootId = "root"
                flags = 0
            }
        val rootItem = RootItem(rootInfo, actionHandler, false)
        val view = LayoutInflater.from(context).inflate(getRes(R.layout.item_root), null)

        val summaryView = view.findViewById<TextView>(android.R.id.summary)
        summaryView.tooltipText = "Previous tooltip from recycled view"

        rootItem.bindView(view)

        assertNull(summaryView.tooltipText)
    }
}
