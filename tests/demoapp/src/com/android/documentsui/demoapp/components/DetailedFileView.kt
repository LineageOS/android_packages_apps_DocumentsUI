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

import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.android.documentsui.demoapp.model.FileMetadata

/**
 * A comprehensive view for displaying file details and performing actions.
 *
 * Capabilities include:
 * - Displaying thumbnail, name, size, and MIME type.
 * - Listing supported capabilities (flags).
 * - "Save Access" to persist permissions.
 * - Reading file content (first 1KB) for verification.
 * - Inspecting raw cursor columns.
 * - Renaming and Deleting the file (if supported by provider).
 *
 * @param metadata The metadata of the file to display.
 * @param onClose Callback to close this view.
 * @param onSaveAccess Callback to trigger the permission persistence logic.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailedFileView(
    metadata: FileMetadata,
    onClose: () -> Unit,
    onSaveAccess: () -> Unit,
    onRename: (String, Uri) -> Unit = { _, _ -> },
    onDelete: () -> Unit = {},
) {
    val context = LocalContext.current
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf(metadata.name) }
    var showContentDialog by remember { mutableStateOf(false) }
    var contentPreview by remember { mutableStateOf("") }
    var showColumnsDialog by remember { mutableStateOf(false) }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename File") },
            text = {
                TextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("New Name") },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        try {
                            val newUri =
                                DocumentsContract.renameDocument(
                                    context.contentResolver,
                                    metadata.uri,
                                    renameText,
                                ) ?: metadata.uri
                            showRenameDialog = false
                            onRename(renameText, newUri)
                            onClose()
                            Toast.makeText(context, "Renamed successfully", Toast.LENGTH_SHORT)
                                .show()
                        } catch (e: Exception) {
                            Toast.makeText(
                                    context,
                                    "Rename failed: ${e.message}",
                                    Toast.LENGTH_LONG,
                                )
                                .show()
                        }
                    }
                ) {
                    Text("Rename")
                }
            },
            dismissButton = { Button(onClick = { showRenameDialog = false }) { Text("Cancel") } },
        )
    }

    if (showContentDialog) {
        AlertDialog(
            onDismissRequest = { showContentDialog = false },
            title = { Text("Content Preview (First 1KB)") },
            text = {
                Box(modifier = Modifier.height(300.dp).verticalScroll(rememberScrollState())) {
                    Text(contentPreview, style = TextStyle(fontFamily = FontFamily.Monospace))
                }
            },
            confirmButton = { Button(onClick = { showContentDialog = false }) { Text("Close") } },
        )
    }

    if (showColumnsDialog) {
        AlertDialog(
            onDismissRequest = { showColumnsDialog = false },
            title = { Text("Raw Cursor Columns") },
            text = {
                Column(modifier = Modifier.height(300.dp).verticalScroll(rememberScrollState())) {
                    metadata.rawColumns.forEach { (col, _) ->
                        Text(col, style = MaterialTheme.typography.titleSmall)
                        Text(
                            metadata.rawColumns[col] ?: "null",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = { Button(onClick = { showColumnsDialog = false }) { Text("Close") } },
        )
    }

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (metadata.thumbnail != null) {
            Image(
                bitmap = metadata.thumbnail.asImageBitmap(),
                contentDescription = "Thumbnail",
                modifier = Modifier.fillMaxWidth().height(200.dp).padding(bottom = 16.dp),
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Info,
                contentDescription = null,
                modifier = Modifier.size(100.dp).padding(bottom = 16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }

        Text(text = metadata.name, style = MaterialTheme.typography.headlineSmall)
        Text(
            text =
                "${metadata.mimeType} • ${android.text.format.Formatter.formatFileSize(LocalContext.current, metadata.size)}",
            style = MaterialTheme.typography.bodyMedium,
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Action to Save Access
        Button(
            onClick = onSaveAccess,
            colors =
                ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
        ) {
            Text("Save Access (Persist)")
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text("Capabilities", style = MaterialTheme.typography.labelLarge)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                metadata.capabilities.forEach { cap ->
                    SuggestionChip(onClick = {}, label = { Text(cap) })
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(16.dp))

        InfoRow("Provider", metadata.providerName)
        InfoRow("Authority", metadata.authority)
        InfoRow(
            "Last Modified",
            java.text.SimpleDateFormat.getDateTimeInstance()
                .format(java.util.Date(metadata.lastModified)),
        )
        InfoRow("URI", metadata.uri.toString())

        Spacer(modifier = Modifier.height(24.dp))

        // Tester Actions
        Text("Tester Actions", style = MaterialTheme.typography.labelLarge)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        ) {
            Button(
                onClick = {
                    try {
                        context.contentResolver.openInputStream(metadata.uri)?.use { stream ->
                            val buffer = ByteArray(1024)
                            val read = stream.read(buffer)
                            contentPreview = if (read > 0) String(buffer, 0, read) else "Empty file"
                            showContentDialog = true
                        }
                    } catch (e: Exception) {
                        Toast.makeText(context, "Read failed: ${e.message}", Toast.LENGTH_SHORT)
                            .show()
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                Text("Read Content")
            }

            Button(onClick = { showColumnsDialog = true }, modifier = Modifier.weight(1f)) {
                Text("Inspect Cursor")
            }
        }

        HorizontalDivider()
        Spacer(modifier = Modifier.height(16.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (metadata.flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME != 0) {
                Button(
                    onClick = {
                        renameText = metadata.name
                        showRenameDialog = true
                    }
                ) {
                    Text("Rename")
                }
            }

            if (metadata.flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE != 0) {
                Button(
                    onClick = {
                        try {
                            if (
                                DocumentsContract.deleteDocument(
                                    context.contentResolver,
                                    metadata.uri,
                                )
                            ) {
                                onDelete()
                                onClose()
                                Toast.makeText(context, "Deleted successfully", Toast.LENGTH_SHORT)
                                    .show()
                            } else {
                                Toast.makeText(context, "Delete failed", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            Toast.makeText(
                                    context,
                                    "Delete failed: ${e.message}",
                                    Toast.LENGTH_LONG,
                                )
                                .show()
                        }
                    },
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        ),
                ) {
                    Text("Delete")
                }
            }

            Button(onClick = onClose) { Text("Close") }
        }
    }
}
