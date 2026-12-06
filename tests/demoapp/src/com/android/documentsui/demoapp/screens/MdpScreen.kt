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
import com.android.documentsui.base.Providers
import com.android.documentsui.demoapp.DemoAppViewModel
import com.android.documentsui.demoapp.R
import com.android.documentsui.demoapp.components.BaseProviderScreen
import com.android.documentsui.demoapp.components.NoteSection
import com.android.documentsui.demoapp.utils.launchSafely
import com.android.documentsui.demoapp.utils.rememberProviderDocumentLauncher

@Composable
private fun MediaButton(title: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier.fillMaxWidth()) { Text(title) }
}

/**
 * A screen that demonstrates using the Media Documents Provider (MDP) for picking different types
 * of media.
 *
 * This screen provides buttons to launch the system file picker specifically targeting images,
 * audio, and video files using the `com.android.providers.media.documents` authority. It displays
 * the result of the picker operation using [ResultSection].
 *
 * @param modifier Modifier to be applied to the layout.
 * @param viewModel The view model to handle state and logic.
 */
@Composable
fun MdpScreen(modifier: Modifier = Modifier, viewModel: DemoAppViewModel = viewModel()) {
    val context = LocalContext.current
    val openDocumentLauncher =
        rememberProviderDocumentLauncher(tabKey = DemoAppViewModel.KEY_MDP, viewModel = viewModel)

    val launchMediaPicker = { mimeType: String, rootId: String ->
        viewModel.mimeType.value = mimeType
        viewModel.customMimeType.value = ""

        val uri = DocumentsContract.buildRootUri(Providers.AUTHORITY_MEDIA, rootId)
        val intent =
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                setType(mimeType)
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, uri)
            }
        openDocumentLauncher.launchSafely(context, intent)
    }

    BaseProviderScreen(
        tabKey = DemoAppViewModel.KEY_MDP,
        viewModel = viewModel,
        showMimeTypeFilter = false,
        note = { NoteSection(stringResource(R.string.note_mdp)) },
        actions = {
            MediaButton(
                title = stringResource(R.string.btn_pick_mdp_images),
                onClick = { launchMediaPicker("image/*", Providers.ROOT_ID_IMAGES) },
            )
            Spacer(modifier = Modifier.height(8.dp))
            MediaButton(
                title = stringResource(R.string.btn_pick_mdp_audio),
                onClick = { launchMediaPicker("audio/*", Providers.ROOT_ID_AUDIO) },
            )
            Spacer(modifier = Modifier.height(8.dp))
            MediaButton(
                title = stringResource(R.string.btn_pick_mdp_videos),
                onClick = { launchMediaPicker("video/*", Providers.ROOT_ID_VIDEOS) },
            )
        },
    )
}
