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

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.android.documentsui.demoapp.DemoAppViewModel
import com.android.documentsui.demoapp.utils.checkAccessIntegrity

/**
 * A reusable base screen that enforces a consistent UI structure and behavior for all provider
 * tabs.
 *
 * It handles common concerns:
 * - MIME Type Filtering
 * - displaying the currently selected file [DetailedFileView]
 * - Persistence management (Saved Files list)
 *
 * @param tabKey The unique key for the tab (see [DemoAppViewModel] keys).
 * @param viewModel The shared [DemoAppViewModel].
 * @param showMimeTypeFilter Whether to show the global MIME type filter. Defaults to true.
 * @param note A composable slot for an optional note to display at the top of the screen.
 * @param actions A composable slot for provider-specific actions (e.g., "Open", "Create" buttons).
 */
@Composable
fun BaseProviderScreen(
    tabKey: String,
    viewModel: DemoAppViewModel,
    showMimeTypeFilter: Boolean = true,
    note: @Composable () -> Unit = {},
    actions: @Composable ColumnScope.() -> Unit,
) {
    val context = LocalContext.current
    val tabState = viewModel.getTabState(tabKey)

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        // 0. Optional Note Section
        note()

        // 1. Global Filter
        if (showMimeTypeFilter) {
            MimeTypeFilterSection(
                mimeTypeState = viewModel.mimeType,
                customMimeTypeState = viewModel.customMimeType,
            )
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        // 2. Main Content (Either specific file view OR List of actions + saved files)
        if (tabState.currentFile != null) {
            DetailedFileView(
                metadata = tabState.currentFile,
                onClose = { viewModel.updateTabState(tabKey) { it.copy(currentFile = null) } },
                onRename = { newName, newUri ->
                    viewModel.updateTabState(tabKey) { state ->
                        val updatedSavedFiles =
                            state.savedFiles.map { file ->
                                if (file.uri == tabState.currentFile.uri) {
                                    file.copy(name = newName, uri = newUri)
                                } else {
                                    file
                                }
                            }
                        state.copy(savedFiles = updatedSavedFiles)
                    }
                },
                onDelete = {
                    viewModel.updateTabState(tabKey) { state ->
                        val updatedSavedFiles =
                            state.savedFiles.filter { it.uri != tabState.currentFile.uri }
                        state.copy(savedFiles = updatedSavedFiles)
                    }
                },
                onSaveAccess = {
                    try {
                        context.contentResolver.takePersistableUriPermission(
                            tabState.currentFile.uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                        // Add to saved list if not exists
                        if (tabState.savedFiles.none { it.uri == tabState.currentFile.uri }) {
                            viewModel.updateTabState(tabKey) {
                                it.copy(savedFiles = it.savedFiles + tabState.currentFile)
                            }
                        }
                        Toast.makeText(context, "Access Saved!", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        Toast.makeText(context, "Failed to save: ${e.message}", Toast.LENGTH_SHORT)
                            .show()
                    }
                },
            )
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                // 3. Provider Specific Actions
                item {
                    Text("Actions", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))

                    // Render specific actions
                    actions()

                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(16.dp))
                }

                // 4. Persistence Section
                item {
                    Text("Saved Files (Persistence)", style = MaterialTheme.typography.titleMedium)
                    if (tabState.savedFiles.isEmpty()) {
                        Text(
                            "No saved files in this tab.",
                            color = Color.Gray,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }

                items(items = tabState.savedFiles) { savedFile ->
                    SavedFileCard(
                        file = savedFile,
                        onCheckAccess = { checkAccessIntegrity(context, savedFile.uri) },
                        onView = {
                            viewModel.updateTabState(tabKey) { it.copy(currentFile = savedFile) }
                        },
                        onForget = {
                            viewModel.updateTabState(tabKey) {
                                it.copy(savedFiles = it.savedFiles - savedFile)
                            }
                            try {
                                context.contentResolver.releasePersistableUriPermission(
                                    savedFile.uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                                )
                            } catch (e: Exception) {
                                /* Ignore */
                            }
                        },
                    )
                }
            }
        }
    }
}
