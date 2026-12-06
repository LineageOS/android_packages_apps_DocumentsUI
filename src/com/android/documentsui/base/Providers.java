/*
 * Copyright (C) 2016 The Android Open Source Project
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
package com.android.documentsui.base;

import android.content.ContentResolver;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import androidx.annotation.Nullable;

import com.android.documentsui.archives.ArchivesProvider;

import java.util.Set;

/**
 * Details about various system providers. These all need to be in sync with the
 * resources in their respective packages.
 */
public final class Providers {

    public static final String AUTHORITY_STORAGE = "com.android.externalstorage.documents";
    public static final String ROOT_ID_DEVICE = "primary";
    public static final String ROOT_ID_HOME = "home";

    public static final String AUTHORITY_DOWNLOADS = "com.android.providers.downloads.documents";
    public static final String ROOT_ID_DOWNLOADS = "downloads";

    public static final String AUTHORITY_MEDIA = "com.android.providers.media.documents";
    public static final String ROOT_ID_IMAGES = "images_root";
    public static final String ROOT_ID_VIDEOS = "videos_root";
    public static final String ROOT_ID_AUDIO = "audio_root";
    public static final String ROOT_ID_DOCUMENTS = "documents_root";
    public static final String ROOT_ID_FILES = "files_root";
    public static final String ROOT_ID_OTHERS = "others_root";

    public static final String AUTHORITY_MTP = "com.android.mtp.documents";
    public static final String AUTHORITY_BUGREPORT = "com.android.shell.documents";
    public static final String AUTHORITY_VM = "com.android.virtualization.terminal.guestdocuments";

    public static final String TRASH_ROOT_ID = "trash_root";
    public static final String HOME_SCREEN_SHORTCUT_TITLE = "Home screen";
    public static final String DOWNLOAD_SHORTCUT_TITLE = "Download";
    public static final String DOWNLOAD_DOCUMENT_ID = "primary:Download";
    public static final String HOME_SCREEN_DOCUMENT_ID = "primary:Home screen";
    public static final String SCREENSHOTS_SHORTCUT_TITLE = "Screenshots";
    public static final String RECENTS_ROOT_URI = "content://com.android.documentsui/recents";
    public static final String SCREENSHOTS_URI =
            "content://com.android.externalstorage.documents"
                    + "/document/primary%3APictures%2FScreenshots";

    private static final String DOCSUI_PACKAGE = "com.android.documentsui";
    private static final Set<String> SYSTEM_AUTHORITIES = Set.of(
            AUTHORITY_STORAGE,
            AUTHORITY_DOWNLOADS,
            AUTHORITY_MEDIA,
            AUTHORITY_MTP);

    public static boolean isArchiveUri(Uri uri) {
        return uri != null && ArchivesProvider.AUTHORITY.equals(uri.getAuthority());
    }

    public static boolean isMediaStoreUri(Uri uri) {
        return uri != null
                && ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())
                && MediaStore.AUTHORITY.equals(uri.getAuthority());
    }

    public static boolean isSameProvider(@Nullable Uri a, @Nullable Uri b) {
        return a != null
                && b != null
                && a.getScheme().equals(b.getScheme())
                && a.getAuthority().equals(b.getAuthority());
    }

    public static boolean isSystemProvider(String authority) {
        return authority == null // Recents
                || SYSTEM_AUTHORITIES.contains(authority)
                || authority.startsWith(DOCSUI_PACKAGE); // covers internal and test providers
    }

    public static boolean isRecentsRootUri(@Nullable Uri uri) {
        return uri != null && RECENTS_ROOT_URI.equals(uri.toString());
    }

    public static boolean isMediaDocumentsProviderUri(@Nullable Uri uri) {
        return uri != null && AUTHORITY_MEDIA.equals(uri.getAuthority());
    }

    public static boolean isPrimaryStorageUri(@Nullable Uri uri) {
        if (uri == null) {
            return false;
        }

        if (!AUTHORITY_STORAGE.equals(uri.getAuthority())) {
            return false;
        }

        try {
            String docId = DocumentsContract.getDocumentId(uri);
            return docId != null && docId.startsWith(ROOT_ID_DEVICE + ":");
        } catch (IllegalArgumentException e) {
            // Not a document URI
            return false;
        }
    }
}
