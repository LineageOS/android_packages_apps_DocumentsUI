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
package com.android.documentsui.rules

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.DocumentsProviderHelper
import com.android.documentsui.base.Providers
import com.android.documentsui.base.UserId

/**
 * Rule that uses the DocumentsProvider interface to interact with ExternalStorageProvider to create
 * test files for a test.
 *
 * All test files are cleaned up at the end of the Rule's lifetime unless the caller explicitly
 * created them outside TEMPORARY_FILES_DIR_NAME (eg. via createTestFiles()).
 */
class ExternalStorageProviderTestFilesRule(private val skipCreation: Boolean = false) :
    TestFilesRule(skipCreation) {
    override fun createDocumentsProviderHelper(): DocumentsProviderHelper {
        return DocumentsProviderHelper(
            UserId.DEFAULT_USER,
            Providers.AUTHORITY_STORAGE,
            InstrumentationRegistry.getInstrumentation().context,
            Providers.AUTHORITY_STORAGE,
        )
    }

    fun interface CreateTestFilesWithRuleFunction {
        @Throws(Exception::class) fun apply(rule: ExternalStorageProviderTestFilesRule)
    }

    fun createTestFilesWithRule(
        createFilesCallback: CreateTestFilesWithRuleFunction
    ): ExternalStorageProviderTestFilesRule {
        super.createTestFiles { createFilesCallback.apply(this) }
        return this
    }

    fun createTemporaryDirectory(): Uri {
        val deviceRoot = docsHelper.getRoot(Providers.ROOT_ID_DEVICE)
        val existing = docsHelper.findFile(deviceRoot.documentId, TEMPORARY_FILES_DIR_NAME)
        if (existing != null) {
            return existing.derivedUri
        }
        return docsHelper.createFolder(deviceRoot, TEMPORARY_FILES_DIR_NAME)
    }

    override fun createDefault() {
        // Cleanup the folder before creation.
        cleanupTemporaryFiles()
        // All files are stored under a single directory to make it easier to have a known starting
        // state (by deleting that directory).
        val temporaryDirectoryUri = createTemporaryDirectory()
        docsHelper.createDocument(temporaryDirectoryUri, "image/png", FILE_NAME_2)
        docsHelper.createDocument(temporaryDirectoryUri, "text/plain", FILE_NAME_4)
        docsHelper.createDocument(temporaryDirectoryUri, "audio/mpeg", FILE_NAME_5)
        docsHelper.createDocument(temporaryDirectoryUri, "video/mp4", FILE_NAME_6)
        docsHelper.createDocument(temporaryDirectoryUri, "application/octet-stream", FILE_NAME_7)
        docsHelper.createDocument(temporaryDirectoryUri, "application/zip", FILE_NAME_8)
    }

    override fun cleanupTemporaryFiles() {
        val deviceRoot = docsHelper.getRoot(Providers.ROOT_ID_DEVICE)
        val testFolder = docsHelper.findFile(deviceRoot.documentId, TEMPORARY_FILES_DIR_NAME)

        if (testFolder != null) {
            docsHelper.deleteDocument(testFolder.derivedUri)
        }
    }

    @JvmOverloads
    fun createRandomFile(
        mimeType: String,
        parentDirectory: String? = TEMPORARY_FILES_DIR_NAME,
        extension: String? = null,
        namePrefix: String? = null,
    ): String {
        val prefix = namePrefix ?: "file"
        val ext =
            if (!extension.isNullOrEmpty()) {
                if (extension.startsWith(".")) extension else ".$extension"
            } else ""

        val randomFileName = "${prefix}_${System.currentTimeMillis()}_${(1000..9999).random()}$ext"

        val targetFolderUri: Uri =
            if (parentDirectory == TEMPORARY_FILES_DIR_NAME || parentDirectory == null) {
                createTemporaryDirectory()
            } else {
                val root = docsHelper.getRoot(Providers.ROOT_ID_DEVICE)
                val folder = docsHelper.findFile(root.documentId, parentDirectory)
                folder?.derivedUri ?: docsHelper.createFolder(root, parentDirectory)
            }

        docsHelper.createDocument(targetFolderUri, mimeType, randomFileName)
        return randomFileName
    }

    companion object {
        @JvmField val TEMPORARY_FILES_DIR_NAME: String = "ESP_TEST_DIR"
    }
}
