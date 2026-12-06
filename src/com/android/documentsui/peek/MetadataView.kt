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
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.android.documentsui.R
import com.android.documentsui.peek.MetadataItemView.LayoutType

/** Custom view component used to display the metadata in Peek. */
class MetadataView(context: Context, private val viewModel: PeekViewModel) : FrameLayout(context) {

    init {
        @Suppress("ktlint:standard:comment-wrapping")
        val view =
            LayoutInflater.from(context).inflate(R.layout.peek_metadata_layout, /* root= */ this)
        view.findViewById<View>(R.id.peek_side_sheet_close_button).setOnClickListener {
            viewModel.toggleMetadataSheet(false)
        }
    }

    fun accept(
        generalInfo: Map<String, String>,
        extraTitle: String?,
        extraInfo: Map<String, String>,
        debugInfo: Map<String, String>,
    ) {
        val metadataContentView = findViewById<LinearLayout>(R.id.peek_metadata_content)
        metadataContentView.removeAllViews()

        if (generalInfo.isNotEmpty()) {
            addSectionHeader(
                metadataContentView,
                context.getString(R.string.peek_metadata_general_info_title),
            )
            addMetadataItems(metadataContentView, generalInfo)
        }

        if (extraInfo.isNotEmpty() && !extraTitle.isNullOrEmpty()) {
            addSectionHeader(metadataContentView, extraTitle)
            addMetadataItems(metadataContentView, extraInfo)
        }

        if (debugInfo.isNotEmpty()) {
            addSectionHeader(
                metadataContentView,
                context.getString(R.string.inspector_debug_section),
            )
            addMetadataItems(metadataContentView, debugInfo)
        }
    }

    private fun addSectionHeader(container: LinearLayout, title: String) {
        val header =
            LayoutInflater.from(context)
                .inflate(R.layout.peek_metadata_section_subheader, container, false) as TextView
        header.text = title
        container.addView(header)
    }

    private fun addMetadataItems(container: LinearLayout, items: Map<String, String>) {
        if (items.isEmpty()) return
        val count = items.size
        var index = 0
        for ((label, value) in items) {
            val layoutType =
                if (count == 1) {
                    LayoutType.SINGLE_CARD
                } else {
                    when (index) {
                        0 -> LayoutType.TOP_CARD
                        count - 1 -> LayoutType.BOTTOM_CARD
                        else -> LayoutType.MIDDLE_CARD
                    }
                }
            val itemView = MetadataItemView(context, label, layoutType).apply { setValue(value) }
            container.addView(itemView)
            index++
        }
    }

    fun clear() {
        val metadataContentView = findViewById<LinearLayout>(R.id.peek_metadata_content)
        metadataContentView.removeAllViews()
    }
}
