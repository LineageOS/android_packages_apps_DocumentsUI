/*
 * Copyright (C) 2017 The Android Open Source Project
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

package com.android.documentsui.clipping;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.recyclerview.selection.Selection;

import com.android.documentsui.DocumentsAccess;
import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.base.DocumentStack;
import com.android.documentsui.services.FileOperationService.OpType;
import com.android.documentsui.services.FileOperations;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Function;

public interface DocumentClipper {

    // A clip is the list of files passed to the FileOperationService when starting a file
    // operation. A "jumbo clip" is when this list is too big to pass via IPC, so the URIs are
    // written to a temp file on disk and this file is read by the FileOperationService instead.

    static final String OP_JUMBO_SELECTION_SIZE = "jumboSelection-size";
    static final String OP_JUMBO_SELECTION_TAG = "jumboSelection-tag";

    /**
     * Creates a new DocumentClipper.
     *
     * @param context the context to use.
     * @param clipStore the clip store to use.
     * @param bgExecutor the background executor to use for asynchronous operations.
     * @param mainExecutor the main executor to use for UI callbacks.
     * @return a new DocumentClipper.
     */
    static DocumentClipper create(
            Context context, ClipStore clipStore, Executor bgExecutor, Executor mainExecutor) {
        return new RuntimeDocumentClipper(context, clipStore, bgExecutor, mainExecutor);
    }

    boolean hasItemsToPaste();

    /**
     * Returns {@link ClipData} representing the selection, or null if selection is empty,
     * or cannot be converted.
     */
    ClipData getClipDataForDocuments(Function<String, Uri> uriBuilder, Selection<String> selection,
            @OpType int opType);

    /**
     * Returns {@link ClipData} representing the list of {@link Uri}, or null if the list is empty.
     */
    ClipData getClipDataForDocuments(List<Uri> uris, @OpType int opType, DocumentInfo parent);

    /**
     * Returns {@link ClipData} representing the list of {@link Uri}, or null if the list is empty.
     */
    ClipData getClipDataForDocuments(List<Uri> uris, @OpType int opType);

    /** Puts {@code ClipData} in a primary clipboard, describing a copy operation */
    void clipDocumentsForCopy(
            Function<String, Uri> uriBuilder,
            Selection<String> selection,
            String supportedDestinationAuthority);

    /** Puts {@code ClipData} in a primary clipboard, describing a cut operation */
    void clipDocumentsForCut(
            Function<String, Uri> uriBuilder,
            Selection<String> selection,
            @Nullable DocumentInfo parent,
            boolean isFromRecents,
            String supportedDestinationAuthority);

    /**
     * Copies documents from clipboard. It's the same as {@link #copyFromClipData} with clipData
     * returned from {@link ClipboardManager#getPrimaryClip()}.
     *
     * @param destination destination document.
     * @param docStack the document stack to the destination folder (not including the destination
     *     folder)
     * @param docsAccess the document access object used to resolve URIs.
     * @param callback callback to notify when operation is scheduled or rejected.
     */
    void copyFromClipboard(
            DocumentInfo destination,
            DocumentStack docStack,
            DocumentsAccess docsAccess,
            FileOperations.Callback callback);

    /**
     * Copies documents from clipboard. It's the same as {@link #copyFromClipData} with clipData
     * returned from {@link ClipboardManager#getPrimaryClip()}.
     *
     * @param docStack the document stack to the destination folder,
     * @param docsAccess the document access object used to resolve URIs.
     * @param callback callback to notify when operation is scheduled or rejected.
     */
    void copyFromClipboard(
            DocumentStack docStack, DocumentsAccess docsAccess, FileOperations.Callback callback);

    /**
     * Copies documents from given clip data to a folder.
     *
     * @param destination destination folder
     * @param docStack the document stack to the destination folder (not including the destination
     *     folder)
     * @param clipData the clipData to copy from
     * @param docsAccess the document access object used to resolve URIs.
     * @param callback callback to notify when operation is scheduled or rejected.
     */
    void copyFromClipData(
            DocumentInfo destination,
            DocumentStack docStack,
            ClipData clipData,
            DocumentsAccess docsAccess,
            FileOperations.Callback callback);

    /**
     * Copies documents from given clip data to a folder, ignoring the op type in clip data.
     *
     * @param dstStack the document stack to the destination folder, including the destination
     *     folder.
     * @param clipData the clipData to copy from
     * @param opType the operation type
     * @param docsAccess the document access object used to resolve URIs.
     * @param callback callback to notify when operation is scheduled or rejected.
     */
    void copyFromClipData(
            DocumentStack dstStack,
            ClipData clipData,
            @OpType int opType,
            DocumentsAccess docsAccess,
            FileOperations.Callback callback);

    /**
     * Copies documents from given clip data to a folder.
     *
     * @param dstStack the document stack to the destination folder, including the destination
     *     folder.
     * @param clipData the clipData to copy from
     * @param docsAccess the document access object used to resolve URIs.
     * @param callback callback to notify when operation is scheduled or rejected.
     */
    void copyFromClipData(
            DocumentStack dstStack,
            ClipData clipData,
            DocumentsAccess docsAccess,
            FileOperations.Callback callback);

    /**
     * Trashes documents from a given clip data.
     *
     * @param dstStack the document stack to the destination.
     * @param clipData the clipData to trash from.
     * @param callback callback to notify when operation is scheduled or rejected.
     */
    void trashFromClipData(
            DocumentStack dstStack, ClipData clipData, FileOperations.Callback callback);

    /**
     * Restores the trashed documents from a given clip data.
     *
     * @param dstStack the document stack to the destination.
     * @param clipData the clipData to trash from
     * @param callback callback to notify when operation is scheduled or rejected.
     */
    void restoreFromTrashClipData(
            DocumentStack dstStack, ClipData clipData, FileOperations.Callback callback);
}
