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

package com.android.documentsui.demoapp.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.android.documentsui.demoapp.DemoAppViewModel
import com.android.documentsui.demoapp.R
import com.android.documentsui.demoapp.components.BaseProviderScreen
import com.android.documentsui.demoapp.components.NoteSection
import com.android.documentsui.demoapp.models.PickerState
import com.android.documentsui.demoapp.utils.getFileMetadata
import com.android.documentsui.demoapp.utils.launchSafely
import com.android.documentsui.demoapp.utils.rememberCreateDocumentLauncher
import com.android.documentsui.demoapp.utils.rememberProviderDocumentLauncher

/** A screen that demonstrates generic document picker actions. */
@Composable
fun GenericScreen(modifier: Modifier = Modifier, viewModel: DemoAppViewModel = viewModel()) {
    val context = LocalContext.current

    val openDocumentLauncher =
        rememberProviderDocumentLauncher(
            tabKey = DemoAppViewModel.KEY_GENERIC,
            viewModel = viewModel,
        )

    val createDocumentLauncher = rememberCreateDocumentLauncher { state ->
        if (state is PickerState.Created && state.uri != null) {
            val metadata = getFileMetadata(context, state.uri)
            viewModel.updateTabState(DemoAppViewModel.KEY_GENERIC) {
                it.copy(currentFile = metadata)
            }
            Toast.makeText(context, "File Created", Toast.LENGTH_SHORT).show()
        }
    }

    BaseProviderScreen(
        tabKey = DemoAppViewModel.KEY_GENERIC,
        viewModel = viewModel,
        note = { NoteSection(stringResource(R.string.note_generic)) },
        actions = {
            Button(
                onClick = {
                    val intent =
                        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type =
                                if (viewModel.customMimeType.value.isNotEmpty())
                                    viewModel.customMimeType.value
                                else viewModel.mimeType.value
                        }
                    openDocumentLauncher.launchSafely(context, intent)
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.btn_open_doc_generic))
            }

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = {
                    val intent =
                        Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type =
                                if (viewModel.customMimeType.value.isNotEmpty())
                                    viewModel.customMimeType.value
                                else viewModel.mimeType.value
                            putExtra(Intent.EXTRA_TITLE, "demo_file")
                        }
                    createDocumentLauncher.launchSafely(context, intent)
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.btn_create_doc))
            }
        },
    )
}
