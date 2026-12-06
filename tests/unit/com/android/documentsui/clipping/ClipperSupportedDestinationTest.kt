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

package com.android.documentsui.clipping

import android.content.ClipDescription
import android.os.PersistableBundle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.provider.DocumentsContract.Document.FLAG_VIRTUAL_DOCUMENT
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.flags.Flags
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.testing.ClipDatas
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SmallTest
class ClipperSupportedDestinationTest {

    @get:Rule val overrideFlagsRule = OverrideFlagsRule()

    @Test
    fun getSupportedDestinationAuthority_noVirtualFiles_returnsNull() {
        val doc = DocumentInfo().apply { authority = "auth1" }
        assertThat(ClipperSupportedDestination.getSupportedDestinationAuthority(listOf(doc)))
            .isNull()
    }

    @Test
    fun getSupportedDestinationAuthority_allSameAuthority_returnsAuthority() {
        val doc1 =
            DocumentInfo().apply {
                authority = "auth1"
                flags = FLAG_VIRTUAL_DOCUMENT
            }
        val doc2 =
            DocumentInfo().apply {
                authority = "auth1"
                flags = FLAG_VIRTUAL_DOCUMENT
            }
        assertThat(ClipperSupportedDestination.getSupportedDestinationAuthority(listOf(doc1, doc2)))
            .isEqualTo("auth1")
    }

    @Test
    fun getSupportedDestinationAuthority_mixedAuthorities_returnsEmpty() {
        val doc1 =
            DocumentInfo().apply {
                authority = "auth1"
                flags = FLAG_VIRTUAL_DOCUMENT
            }
        val doc2 =
            DocumentInfo().apply {
                authority = "auth2"
                flags = FLAG_VIRTUAL_DOCUMENT
            }
        assertThat(ClipperSupportedDestination.getSupportedDestinationAuthority(listOf(doc1, doc2)))
            .isEqualTo(ClipperSupportedDestination.NO_SUPPORTED_AUTHORITY_FOR_VIRTUAL_FILES)
    }

    @Test
    @EnableFlags(Flags.FLAG_HOMESCREEN_FILE_OPERATIONS_CONTENTPROVIDER)
    fun setSupportedDestinationAuthority_flagEnabled_setsExtra() {
        val description = ClipDescription("test", arrayOf("text/plain"))
        description.extras = PersistableBundle()
        val clipData = ClipDatas.createTestClipData(description)

        ClipperSupportedDestination.setSupportedDestinationAuthority(clipData, "auth1")

        assertThat(
                clipData.description.extras?.getString(
                    ClipperSupportedDestination.EXTRA_SUPPORTED_DESTINATION_AUTHORITY
                )
            )
            .isEqualTo("auth1")
    }

    @Test
    @EnableFlags(Flags.FLAG_HOMESCREEN_FILE_OPERATIONS_CONTENTPROVIDER)
    fun setSupportedDestinationAuthority_flagEnabled_nullExtras_setsExtra() {
        val description = ClipDescription("test", arrayOf("text/plain"))
        // extras is null by default
        val clipData = ClipDatas.createTestClipData(description)

        ClipperSupportedDestination.setSupportedDestinationAuthority(clipData, "auth1")

        assertThat(
                clipData.description.extras?.getString(
                    ClipperSupportedDestination.EXTRA_SUPPORTED_DESTINATION_AUTHORITY
                )
            )
            .isEqualTo("auth1")
    }

    @Test
    @DisableFlags(Flags.FLAG_HOMESCREEN_FILE_OPERATIONS_CONTENTPROVIDER)
    fun setSupportedDestinationAuthority_flagDisabled_doesNotSetExtra() {
        val description = ClipDescription("test", arrayOf("text/plain"))
        description.extras = PersistableBundle()
        val clipData = ClipDatas.createTestClipData(description)

        ClipperSupportedDestination.setSupportedDestinationAuthority(clipData, "auth1")

        assertThat(
                clipData.description.extras?.containsKey(
                    ClipperSupportedDestination.EXTRA_SUPPORTED_DESTINATION_AUTHORITY
                )
            )
            .isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_HOMESCREEN_FILE_OPERATIONS_CONTENTPROVIDER)
    fun isDestinationValid_flagEnabledAndValid_returnsTrue() {
        val description = ClipDescription("test", arrayOf("text/plain"))
        val extras = PersistableBundle()
        extras.putString(ClipperSupportedDestination.EXTRA_SUPPORTED_DESTINATION_AUTHORITY, "auth1")
        description.extras = extras
        val clipData = ClipDatas.createTestClipData(description)

        assertThat(ClipperSupportedDestination.isDestinationValid(clipData, "auth1")).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_HOMESCREEN_FILE_OPERATIONS_CONTENTPROVIDER)
    fun isDestinationValid_flagEnabledAndInvalid_returnsFalse() {
        val description = ClipDescription("test", arrayOf("text/plain"))
        val extras = PersistableBundle()
        extras.putString(ClipperSupportedDestination.EXTRA_SUPPORTED_DESTINATION_AUTHORITY, "auth1")
        description.extras = extras
        val clipData = ClipDatas.createTestClipData(description)

        assertThat(ClipperSupportedDestination.isDestinationValid(clipData, "auth2")).isFalse()
    }

    @Test
    @DisableFlags(Flags.FLAG_HOMESCREEN_FILE_OPERATIONS_CONTENTPROVIDER)
    fun isDestinationValid_flagDisabled_returnsTrue() {
        val description = ClipDescription("test", arrayOf("text/plain"))
        val extras = PersistableBundle()
        extras.putString(ClipperSupportedDestination.EXTRA_SUPPORTED_DESTINATION_AUTHORITY, "auth1")
        description.extras = extras
        val clipData = ClipDatas.createTestClipData(description)

        assertThat(ClipperSupportedDestination.isDestinationValid(clipData, "auth2")).isTrue()
    }
}
