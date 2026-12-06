/*
 * Copyright (C) 2025 The Android Open Source Project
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
package com.android.documentsui.peek

import android.content.Context
import android.platform.test.annotations.EnableFlags
import android.view.ContextThemeWrapper
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.R
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.util.FlagUtils
import com.android.documentsui.util.Material3Config.Companion.getRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@EnableFlags(FLAG_USE_MATERIAL3)
@RunWith(AndroidJUnit4::class)
class MetadataViewTest {
    @get:Rule val setFlags = OverrideFlagsRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        assumeTrue(
            "Skipping test because FLAG_USE_PEEK_PREVIEW_RO is disabled",
            FlagUtils.isUsePeekPreviewFlagEnabled(),
        )
        // Material design theme attributes are required to inflate the MetadataView contents.
        context =
            ContextThemeWrapper(
                InstrumentationRegistry.getInstrumentation().targetContext,
                getRes(R.style.DocumentsDefaultTheme),
            )
    }

    @Test
    fun testAcceptValidMetadata() {
        val metadataView = MetadataView(context, PeekViewModel())
        val baseMetadata =
            mapOf(
                context.getString(R.string.peek_metadata_type) to "JPEG image",
                context.getString(R.string.peek_metadata_size) to "757 kB",
                context.getString(R.string.peek_metadata_date_modified) to "September 15, 2024",
            )
        val extraMetadata = mapOf(context.getString(R.string.metadata_dimensions) to "1920 x 1080")
        var metadataItemCount = 0
        val metadataContentView =
            metadataView.findViewById<LinearLayout>(R.id.peek_metadata_content)

        metadataView.accept(
            generalInfo = baseMetadata,
            extraTitle = context.getString(R.string.peek_metadata_image_info_title),
            extraInfo = extraMetadata,
            debugInfo = emptyMap(),
        )
        for (i in 0 until metadataContentView.childCount) {
            val child = metadataContentView.getChildAt(i)
            if (child is MetadataItemView) {
                ++metadataItemCount
                val titleView = child.findViewById<TextView>(R.id.peek_item_title)
                val valueView = child.findViewById<TextView>(R.id.peek_item_value)
                when (titleView.text) {
                    context.resources.getString(R.string.peek_metadata_size) ->
                        assertEquals("757 kB", valueView.text)
                    context.resources.getString(R.string.peek_metadata_type) ->
                        assertEquals("JPEG image", valueView.text)
                    context.resources.getString(R.string.peek_metadata_date_modified) ->
                        assertEquals("September 15, 2024", valueView.text)
                    context.resources.getString(R.string.metadata_dimensions) ->
                        assertEquals("1920 x 1080", valueView.text)
                    else -> error("Unexpected metadata item title: ${titleView.text}")
                }
            }
        }
        assertEquals(4, metadataItemCount)
    }

    @Test
    fun testClearMetadata() {
        val metadataView = MetadataView(context, PeekViewModel())
        val baseMetadata =
            mapOf(
                context.getString(R.string.peek_metadata_description) to
                    "This is a test file summary."
            )
        val extraMetadata = mapOf(context.getString(R.string.metadata_dimensions) to "1920 x 1080")
        val debugMetadata =
            mapOf(
                context.getString(R.string.debug_content_uri) to
                    "content://com.android.documentsui.testing/document/1"
            )

        val metadataContentView =
            metadataView.findViewById<LinearLayout>(R.id.peek_metadata_content)

        metadataView.accept(
            generalInfo = baseMetadata,
            extraTitle = context.getString(R.string.peek_metadata_image_info_title),
            extraInfo = extraMetadata,
            debugInfo = debugMetadata,
        )

        assertTrue(metadataContentView.childCount > 0)

        metadataView.clear()

        assertEquals(0, metadataContentView.childCount)
    }

    @Test
    fun testAcceptWithSummary() {
        val metadataView = MetadataView(context, PeekViewModel())
        val baseMetadata =
            mapOf(
                context.getString(R.string.peek_metadata_description) to
                    "This is a test file summary."
            )

        val metadataContentView =
            metadataView.findViewById<LinearLayout>(R.id.peek_metadata_content)

        metadataView.accept(
            generalInfo = baseMetadata,
            extraTitle = null,
            extraInfo = emptyMap(),
            debugInfo = emptyMap(),
        )

        var metadataItemCount = 0
        val itemsMap = mutableMapOf<String, String>()
        for (i in 0 until metadataContentView.childCount) {
            val child = metadataContentView.getChildAt(i)
            if (child is MetadataItemView) {
                ++metadataItemCount
                val titleView = child.findViewById<TextView>(R.id.peek_item_title)
                val valueView = child.findViewById<TextView>(R.id.peek_item_value)
                itemsMap[titleView.text.toString()] = valueView.text.toString()
            }
        }
        assertEquals(1, metadataItemCount)
        assertEquals(
            "This is a test file summary.",
            itemsMap[context.resources.getString(R.string.peek_metadata_description)],
        )
    }

    @Test
    fun testAcceptWithDebugMetadata() {
        val metadataView = MetadataView(context, PeekViewModel())
        val generalMetadata = mapOf(context.getString(R.string.peek_metadata_type) to "JPEG image")
        val debugMetadata = mapOf(context.getString(R.string.debug_document_id) to "doc_123")
        val metadataContentView =
            metadataView.findViewById<LinearLayout>(R.id.peek_metadata_content)

        metadataView.accept(
            generalInfo = generalMetadata,
            extraTitle = null,
            extraInfo = emptyMap(),
            debugInfo = debugMetadata,
        )

        var metadataItemCount = 0
        var generalHeaderCount = 0
        var debugHeaderCount = 0
        val itemsMap = mutableMapOf<String, String>()

        for (i in 0 until metadataContentView.childCount) {
            val child = metadataContentView.getChildAt(i)
            if (child is MetadataItemView) {
                ++metadataItemCount
                val titleView = child.findViewById<TextView>(R.id.peek_item_title)
                val valueView = child.findViewById<TextView>(R.id.peek_item_value)
                itemsMap[titleView.text.toString()] = valueView.text.toString()
            } else if (child is TextView) {
                if (child.text == context.getString(R.string.peek_metadata_general_info_title)) {
                    ++generalHeaderCount
                } else if (child.text == context.getString(R.string.inspector_debug_section)) {
                    ++debugHeaderCount
                }
            }
        }
        assertEquals(2, metadataItemCount)
        assertEquals(1, generalHeaderCount)
        assertEquals(1, debugHeaderCount)
        assertEquals("JPEG image", itemsMap[context.getString(R.string.peek_metadata_type)])
        assertEquals("doc_123", itemsMap[context.getString(R.string.debug_document_id)])
    }

    @Test
    fun testAcceptWithoutDebugMetadata() {
        val metadataView = MetadataView(context, PeekViewModel())
        val generalMetadata = mapOf(context.getString(R.string.peek_metadata_type) to "JPEG image")
        val metadataContentView =
            metadataView.findViewById<LinearLayout>(R.id.peek_metadata_content)

        metadataView.accept(
            generalInfo = generalMetadata,
            extraTitle = null,
            extraInfo = emptyMap(),
            debugInfo = emptyMap(),
        )

        var metadataItemCount = 0
        var generalHeaderCount = 0
        var debugHeaderCount = 0

        for (i in 0 until metadataContentView.childCount) {
            val child = metadataContentView.getChildAt(i)
            if (child is MetadataItemView) {
                ++metadataItemCount
            } else if (child is TextView) {
                if (child.text == context.getString(R.string.peek_metadata_general_info_title)) {
                    ++generalHeaderCount
                } else if (child.text == context.getString(R.string.inspector_debug_section)) {
                    ++debugHeaderCount
                }
            }
        }
        assertEquals(1, metadataItemCount)
        assertEquals(1, generalHeaderCount)
        assertEquals(0, debugHeaderCount)
    }

    @Test
    fun testSingleItemUsesSingleCardLayout() {
        val metadataView = MetadataView(context, PeekViewModel())
        val singleItem = mapOf("Label" to "Value")
        val metadataContentView =
            metadataView.findViewById<LinearLayout>(R.id.peek_metadata_content)

        metadataView.accept(
            generalInfo = singleItem,
            extraTitle = null,
            extraInfo = emptyMap(),
            debugInfo = emptyMap(),
        )

        val child = metadataContentView.getChildAt(1) // index 0 is Section Header
        assertTrue(child is MetadataItemView)
        assertEquals(
            MetadataItemView.LayoutType.SINGLE_CARD,
            (child as MetadataItemView).layoutType,
        )
    }

    @Test
    fun testMultipleItemsUseCardLayoutSequence() {
        val metadataView = MetadataView(context, PeekViewModel())
        val threeItems = linkedMapOf("Key1" to "Val1", "Key2" to "Val2", "Key3" to "Val3")
        val metadataContentView =
            metadataView.findViewById<LinearLayout>(R.id.peek_metadata_content)

        metadataView.accept(
            generalInfo = threeItems,
            extraTitle = null,
            extraInfo = emptyMap(),
            debugInfo = emptyMap(),
        )

        val item1 = metadataContentView.getChildAt(1) as MetadataItemView // Header is at index 0
        val item2 = metadataContentView.getChildAt(2) as MetadataItemView
        val item3 = metadataContentView.getChildAt(3) as MetadataItemView

        assertEquals(MetadataItemView.LayoutType.TOP_CARD, item1.layoutType)
        assertEquals(MetadataItemView.LayoutType.MIDDLE_CARD, item2.layoutType)
        assertEquals(MetadataItemView.LayoutType.BOTTOM_CARD, item3.layoutType)
    }
}
