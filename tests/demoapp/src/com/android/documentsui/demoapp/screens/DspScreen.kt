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
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import com.android.documentsui.base.Providers
import com.android.documentsui.demoapp.DemoAppViewModel
import com.android.documentsui.demoapp.R
import com.android.documentsui.demoapp.components.BaseProviderScreen
import com.android.documentsui.demoapp.components.NoteSection
import com.android.documentsui.demoapp.utils.launchSafely
import com.android.documentsui.demoapp.utils.rememberProviderDocumentLauncher

/**
 * A screen that demonstrates using the Downloads Storage Provider (DSP).
 *
 * This screen provides options to interact with files in the Downloads directory using
 * `com.android.providers.downloads.documents`.
 *
 * @param modifier Modifier to be applied to the layout.
 * @param viewModel The view model managing the app state.
 */
@Composable
fun DspScreen(modifier: Modifier = Modifier, viewModel: DemoAppViewModel = viewModel()) {
    val context = LocalContext.current

    val openDocumentLauncher =
        rememberProviderDocumentLauncher(tabKey = DemoAppViewModel.KEY_DSP, viewModel = viewModel)

    BaseProviderScreen(
        tabKey = DemoAppViewModel.KEY_DSP,
        viewModel = viewModel,
        note = { NoteSection(stringResource(R.string.note_dsp)) },
        actions = {
            Button(
                onClick = {
                    val uri =
                        DocumentsContract.buildDocumentUri(
                            Providers.AUTHORITY_DOWNLOADS,
                            Providers.ROOT_ID_DOWNLOADS,
                        )
                    val intent =
                        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type =
                                if (viewModel.customMimeType.value.isNotEmpty())
                                    viewModel.customMimeType.value
                                else viewModel.mimeType.value
                            putExtra(DocumentsContract.EXTRA_INITIAL_URI, uri)
                        }
                    openDocumentLauncher.launchSafely(context, intent)
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.btn_pick_dsp_downloads))
            }
        },
    )
}
