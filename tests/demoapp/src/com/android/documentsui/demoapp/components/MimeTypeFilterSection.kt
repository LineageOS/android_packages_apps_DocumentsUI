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

package com.android.documentsui.demoapp.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * A reusable section for selecting MIME types via chips or custom input.
 *
 * @param mimeTypeState State holding the currently selected MIME type (from chips).
 * @param customMimeTypeState State holding the custom user-entered MIME type.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MimeTypeFilterSection(
    mimeTypeState: MutableState<String>,
    customMimeTypeState: MutableState<String>,
) {
    Text("Global Filter: MIME Type", style = MaterialTheme.typography.labelMedium)

    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val types =
            listOf(
                "*/*" to "All",
                "image/*" to "Img",
                "video/*" to "Vid",
                "audio/*" to "Aud",
                "application/pdf" to "PDF",
                "text/plain" to "Text",
            )
        types.forEach { (type, label) ->
            FilterChip(
                selected = mimeTypeState.value == type && customMimeTypeState.value.isEmpty(),
                onClick = {
                    mimeTypeState.value = type
                    customMimeTypeState.value = ""
                },
                label = { Text(label) },
            )
        }
    }
    TextField(
        value = customMimeTypeState.value,
        onValueChange = { customMimeTypeState.value = it },
        label = { Text("Custom Type") },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
}
