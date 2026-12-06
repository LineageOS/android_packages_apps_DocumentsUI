/*
 * Copyright (C) 2013 The Android Open Source Project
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

import static android.provider.DocumentsContract.QUERY_ARG_MIME_TYPES;
import static android.provider.Flags.enableFlagUnmountable;

import static com.android.documentsui.base.DocumentInfo.getCursorInt;
import static com.android.documentsui.base.DocumentInfo.getCursorLong;
import static com.android.documentsui.base.DocumentInfo.getCursorString;
import static com.android.documentsui.base.Shared.compareToIgnoreCaseNullable;
import static com.android.documentsui.base.SharedMinimal.VERBOSE;
import static com.android.documentsui.util.FlagUtils.isEnableFlagUnmountable;
import static com.android.documentsui.util.FlagUtils.isSyncStateEnabled;
import static com.android.documentsui.util.FlagUtils.isTrashFlowEnabled;
import static com.android.documentsui.util.Material3Config.getRes;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Parcel;
import android.os.Parcelable;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Root;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.documentsui.IconUtils;
import com.android.documentsui.R;
import com.android.documentsui.util.VersionUtils;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.ProtocolException;
import java.util.Objects;

/**
 * Representation of a {@link Root}.
 */
public class RootInfo implements Durable, Parcelable, SidebarEntryItemInfo {

    private static final String TAG = "RootInfo";
    public static final int LOAD_FROM_CONTENT_RESOLVER = -1;

    // TODO(b/522075975): Update this to the Root.FLAG_UNMOUNTABLE when the API has rolled out.
    public static final int FLAG_UNMOUNTABLE = 1 << 22;

    // private static final int VERSION_INIT = 1; // Not used anymore
    private static final int VERSION_DROP_TYPE = 2;
    private static final int VERSION_SEARCH_TYPE = 3;
    private static final int VERSION_USER_ID = 4;

    public UserId userId;
    public String authority;
    public String rootId;
    public int flags;
    public int icon;
    public String title;
    public String summary;
    public String documentId;
    public long availableBytes;
    public String mimeTypes;
    public String queryArgs;

    /** Derived fields that aren't persisted */
    public String[] derivedMimeTypes;
    public int derivedIcon;
    public @SidebarEntryItemType int derivedType;
    // Currently, we are not persisting this and we should be asking Provider whether a Root
    // is in the process of eject. Provider does not have this available yet.
    public transient boolean ejecting;

    public RootInfo() {
        reset();
    }

    @Override
    public void reset() {
        userId = UserId.UNSPECIFIED_USER;
        authority = null;
        rootId = null;
        flags = 0;
        icon = 0;
        title = null;
        summary = null;
        documentId = null;
        availableBytes = -1;
        mimeTypes = null;
        ejecting = false;
        queryArgs = null;

        derivedMimeTypes = null;
        derivedIcon = 0;
        derivedType = TYPE_UNSET;
    }

    @Override
    public void read(DataInputStream in) throws IOException {
        final int version = in.readInt();
        switch (version) {
            case VERSION_USER_ID:
                userId = UserId.read(in);
            case VERSION_SEARCH_TYPE:
                if (version < VERSION_USER_ID) {
                    userId = UserId.CURRENT_USER;
                }
                queryArgs = DurableUtils.readNullableString(in);
            case VERSION_DROP_TYPE:
                authority = DurableUtils.readNullableString(in);
                rootId = DurableUtils.readNullableString(in);
                flags = in.readInt();
                icon = in.readInt();
                title = DurableUtils.readNullableString(in);
                summary = DurableUtils.readNullableString(in);
                documentId = DurableUtils.readNullableString(in);
                availableBytes = in.readLong();
                mimeTypes = DurableUtils.readNullableString(in);
                deriveFields();
                break;
            default:
                throw new ProtocolException("Unknown version " + version);
        }
    }

    @Override
    public void write(DataOutputStream out) throws IOException {
        out.writeInt(VERSION_USER_ID);
        UserId.write(out, userId);
        DurableUtils.writeNullableString(out, queryArgs);
        DurableUtils.writeNullableString(out, authority);
        DurableUtils.writeNullableString(out, rootId);
        out.writeInt(flags);
        out.writeInt(icon);
        DurableUtils.writeNullableString(out, title);
        DurableUtils.writeNullableString(out, summary);
        DurableUtils.writeNullableString(out, documentId);
        out.writeLong(availableBytes);
        DurableUtils.writeNullableString(out, mimeTypes);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        DurableUtils.writeToParcel(dest, this);
    }

    public static final Creator<RootInfo> CREATOR = new Creator<RootInfo>() {
        @Override
        public RootInfo createFromParcel(Parcel in) {
            final RootInfo root = new RootInfo();
            DurableUtils.readFromParcel(in, root);
            return root;
        }

        @Override
        public RootInfo[] newArray(int size) {
            return new RootInfo[size];
        }
    };

    /**
     * Returns a new root info copied from the provided root info.
     */
    public static RootInfo copyRootInfo(RootInfo root) {
        final RootInfo newRoot = new RootInfo();
        newRoot.userId = root.userId;
        newRoot.authority = root.authority;
        newRoot.rootId = root.rootId;
        newRoot.flags = root.flags;
        newRoot.icon = root.icon;
        newRoot.title = root.title;
        newRoot.summary = root.summary;
        newRoot.documentId = root.documentId;
        newRoot.availableBytes = root.availableBytes;
        newRoot.mimeTypes = root.mimeTypes;
        newRoot.queryArgs = root.queryArgs;

        // derived fields
        newRoot.derivedType = root.derivedType;
        newRoot.derivedIcon = root.derivedIcon;
        newRoot.derivedMimeTypes = root.derivedMimeTypes;
        return newRoot;
    }

    public static RootInfo fromRootsCursor(UserId userId, String authority, Cursor cursor) {
        final RootInfo root = new RootInfo();
        root.userId = userId;
        root.authority = authority;
        root.rootId = getCursorString(cursor, Root.COLUMN_ROOT_ID);
        root.flags = getCursorInt(cursor, Root.COLUMN_FLAGS);
        root.icon = getCursorInt(cursor, Root.COLUMN_ICON);
        root.title = getCursorString(cursor, Root.COLUMN_TITLE);
        root.summary = getCursorString(cursor, Root.COLUMN_SUMMARY);
        root.documentId = getCursorString(cursor, Root.COLUMN_DOCUMENT_ID);
        root.availableBytes = getCursorLong(cursor, Root.COLUMN_AVAILABLE_BYTES);
        root.mimeTypes = getCursorString(cursor, Root.COLUMN_MIME_TYPES);
        root.queryArgs = getCursorString(cursor, Root.COLUMN_QUERY_ARGS);
        root.deriveFields();
        return root;
    }

    private void deriveFields() {
        derivedMimeTypes = (mimeTypes != null) ? mimeTypes.split("\n") : null;

        if (isMtp()) {
            derivedType = TYPE_MTP;
            derivedIcon = getRes(R.drawable.ic_usb_storage);
        } else if (isUsb()) {
            derivedType = TYPE_USB;
            derivedIcon = getRes(R.drawable.ic_usb_storage);
        } else if (isSd()) {
            derivedType = TYPE_SD;
            derivedIcon = getRes(R.drawable.ic_sd_storage);
        } else if (isExternalStorage()) {
            derivedType = TYPE_LOCAL;
            derivedIcon = getRes(R.drawable.ic_root_smartphone);
        } else if (isDownloads()) {
            derivedType = TYPE_DOWNLOADS;
            derivedIcon = getRes(R.drawable.ic_root_download);
        } else if (isLinuxVm()) {
            derivedType = TYPE_LINUX_VM;
            derivedIcon = 0; // 0 means load the icon from its package (GuestDocumentsProvider)
        } else if (isImages()) {
            derivedType = TYPE_IMAGES;
            derivedIcon = LOAD_FROM_CONTENT_RESOLVER;
        } else if (isVideos()) {
            derivedType = TYPE_VIDEO;
            derivedIcon = LOAD_FROM_CONTENT_RESOLVER;
        } else if (isAudio()) {
            derivedType = TYPE_AUDIO;
            derivedIcon = LOAD_FROM_CONTENT_RESOLVER;
        } else if (isDocuments()) {
            derivedType = TYPE_DOCUMENTS;
            derivedIcon = LOAD_FROM_CONTENT_RESOLVER;
            // The mime type of Documents root from MediaProvider is "*/*" for performance concern.
            // Align the supported mime types with document search chip
            derivedMimeTypes = MimeTypes.getDocumentMimeTypeArray();
        } else if (isRecents()) {
            derivedType = TYPE_RECENTS;
        } else if (isTrash()) {
            derivedType = TYPE_TRASH;
        } else if (isBugReport()) {
            derivedType = TYPE_ROOT_OTHER;
            derivedIcon = getRes(R.drawable.ic_root_bugreport);
        } else if (isFiles()) {
            derivedType = TYPE_FILES;
            derivedIcon = LOAD_FROM_CONTENT_RESOLVER;
        } else {
            derivedType = TYPE_ROOT_OTHER;
        }

        if (VERBOSE) Log.v(TAG, "Derived fields: " + this);
    }

    @Override
    @NonNull
    public String getDocumentId() {
        return documentId;
    }

    @Override
    @NonNull
    public Uri getUri() {
        return DocumentsContract.buildRootUri(authority, rootId);
    }

    public Uri getDocumentUri() {
        return DocumentsContract.buildDocumentUri(authority, documentId);
    }

    @Override
    @Nullable
    public String getTitle() {
        return title;
    }

    @Override
    @NonNull
    public RootInfo getRoot() {
        return this;
    }

    @Override
    public int getDerivedType() {
        return derivedType;
    }

    public boolean isBugReport() {
        return Providers.AUTHORITY_BUGREPORT.equals(authority);
    }

    public boolean isRecents() {
        return authority == null && rootId == null;
    }

    /**
     * Checks if this root represents the Trash.
     *
     * @return {@code true} if the root is Trash, {@code false} otherwise.
     */
    public boolean isTrash() {
        if (!isTrashFlowEnabled()) {
            return false;
        }
        return authority == null && Providers.TRASH_ROOT_ID.equals(rootId);
    }

    /**
     * Return true, if the root is from ExternalStorage and the id is home. Otherwise, return false.
     */
    public boolean isExternalStorageHome() {
        // Note that "home" is the expected root id for the auto-created
        // user home directory on external storage. The "home" value should
        // match ExternalStorageProvider.ROOT_ID_HOME.
        return isExternalStorage() && "home".equals(rootId);
    }

    public boolean isExternalStorage() {
        return Providers.AUTHORITY_STORAGE.equals(authority);
    }

    public boolean isDownloads() {
        return Providers.AUTHORITY_DOWNLOADS.equals(authority);
    }

    public boolean isLinuxVm() {
        return Providers.AUTHORITY_VM.equals(authority);
    }

    public boolean isImages() {
        return Providers.AUTHORITY_MEDIA.equals(authority)
                && Providers.ROOT_ID_IMAGES.equals(rootId);
    }

    public boolean isVideos() {
        return Providers.AUTHORITY_MEDIA.equals(authority)
                && Providers.ROOT_ID_VIDEOS.equals(rootId);
    }

    public boolean isAudio() {
        return Providers.AUTHORITY_MEDIA.equals(authority)
                && Providers.ROOT_ID_AUDIO.equals(rootId);
    }

    public boolean isDocuments() {
        return Providers.AUTHORITY_MEDIA.equals(authority)
                && Providers.ROOT_ID_DOCUMENTS.equals(rootId);
    }

    public boolean isFiles() {
        return Providers.AUTHORITY_MEDIA.equals(authority)
                && Providers.ROOT_ID_FILES.equals(rootId);
    }

    public boolean isMtp() {
        return Providers.AUTHORITY_MTP.equals(authority);
    }

    /** Return true if the root is configured as local search. Otherwise, return false. */
    public boolean isLocalSearch(Context context) {
        String provider = context.getString(R.string.local_search_provider);
        return provider != null && Uri.parse(provider).equals(getUri());
    }

    /*
     * Return true, if the derivedType of this root is library type. Otherwise, return false.
     */
    public boolean isLibrary() {
        return derivedType == TYPE_IMAGES
                || derivedType == TYPE_VIDEO
                || derivedType == TYPE_AUDIO
                || derivedType == TYPE_RECENTS
                || derivedType == TYPE_DOCUMENTS
                || derivedType == TYPE_FILES;
    }

    /*
     * Return true, if the derivedType of this root is storage type. Otherwise, return false.
     */
    public boolean isStorage() {
        return derivedType == TYPE_LOCAL
                || derivedType == TYPE_MTP
                || derivedType == TYPE_USB
                || derivedType == TYPE_SD;
    }

    public boolean isInternalStorage() {
        return derivedType == TYPE_LOCAL;
    }

    public boolean hasSettings() {
        return (flags & Root.FLAG_HAS_SETTINGS) != 0;
    }

    public boolean supportsChildren() {
        return (flags & Root.FLAG_SUPPORTS_IS_CHILD) != 0;
    }

    public boolean supportsCreate() {
        return (flags & Root.FLAG_SUPPORTS_CREATE) != 0;
    }

    public boolean supportsRecents() {
        return (flags & Root.FLAG_SUPPORTS_RECENTS) != 0;
    }

    /**
     * Returns true if the DocumentsProvider supports querying trashed files.
     *
     * @return {@code true} if the provider supports querying trashed files, {@code false}
     *     otherwise.
     */
    public boolean supportsQueryTrash() {
        return (flags & Root.FLAG_SUPPORTS_QUERY_TRASH) != 0;
    }

    public boolean supportsSearch() {
        return (flags & Root.FLAG_SUPPORTS_SEARCH) != 0;
    }

    public boolean supportsMimeTypesSearch() {
        return queryArgs != null && queryArgs.contains(QUERY_ARG_MIME_TYPES);
    }

    /**
     * Returns true if the DocumentsProvider hosting this root supports us specifying a limit for
     * the maximum number of search results it should return.
     */
    public boolean supportsSearchResultLimit() {
        return queryArgs != null && queryArgs.contains(ContentResolver.QUERY_ARG_LIMIT);
    }

    public boolean supportsEject() {
        return (flags & Root.FLAG_SUPPORTS_EJECT) != 0;
    }

    @Override
    public boolean isEjecting() {
        return ejecting;
    }

    public boolean isAdvanced() {
        return (flags & Root.FLAG_ADVANCED) != 0;
    }

    public boolean isLocalOnly() {
        return (flags & Root.FLAG_LOCAL_ONLY) != 0;
    }

    /** Returns true for the `DocumentsProvider`s that have limited functionality when offline. */
    public boolean hasLimitedFunctionalityWhenOffline() {
        if (!isSyncStateEnabled()) {
            return false;
        }
        return (flags & Root.FLAG_LIMITED_FUNCTIONALITY_WHEN_OFFLINE) != 0;
    }

    /** Return true if the root is one of the local providers. */
    public boolean isLocalProvider() {
        return isInternalStorage()
                || isDownloads()
                || isImages()
                || isVideos()
                || isAudio()
                || isDocuments()
                || isFiles();
    }

    public boolean isEmpty() {
        return (flags & Root.FLAG_EMPTY) != 0;
    }

    public boolean isSd() {
        return (flags & Root.FLAG_REMOVABLE_SD) != 0;
    }

    public boolean isUsb() {
        return (flags & Root.FLAG_REMOVABLE_USB) != 0;
    }

    /** Returns true if this root is unmountable. */
    public boolean isUnmountable() {
        if (!VersionUtils.isAtLeastC()) {
            return false;
        }
        if (enableFlagUnmountable()) {
            return (flags & Root.FLAG_UNMOUNTABLE) != 0;
        }
        if (isEnableFlagUnmountable() && Providers.isSystemProvider(authority)) {
            return (flags & FLAG_UNMOUNTABLE) != 0;
        }
        return false;
    }

    /**
     * Returns true if this root supports cross profile.
     */
    public boolean supportsCrossProfile() {
        return isLibrary() || isDownloads() || isInternalStorage();
    }

    private Drawable loadMimeTypeIcon(Context context) {
        switch (derivedType) {
            case TYPE_IMAGES:
                return IconUtils.loadMimeIcon(context, MimeTypes.IMAGE_MIME);
            case TYPE_AUDIO:
                return IconUtils.loadMimeIcon(context, MimeTypes.AUDIO_MIME);
            case TYPE_VIDEO:
                return IconUtils.loadMimeIcon(context, MimeTypes.VIDEO_MIME);
            default:
                return IconUtils.loadMimeIcon(context, MimeTypes.GENERIC_TYPE);
        }
    }

    public Drawable loadIcon(Context context, boolean maybeShowBadge) {
        if (derivedIcon == LOAD_FROM_CONTENT_RESOLVER) {
            return loadMimeTypeIcon(context);
        } else if (derivedIcon != 0) {
            // derivedIcon is set with the resources of the current user.
            return context.getDrawable(derivedIcon);
        } else {
            return IconUtils.loadPackageIcon(context, userId, authority, icon, maybeShowBadge);
        }
    }

    public Drawable loadDrawerIcon(Context context, boolean maybeShowBadge) {
        if (derivedIcon == LOAD_FROM_CONTENT_RESOLVER) {
            return IconUtils.applyTintColor(
                context, loadMimeTypeIcon(context), getRes(R.color.item_root_icon));
        } else if (derivedIcon != 0) {
            return IconUtils.applyTintColor(context, derivedIcon, getRes(R.color.item_root_icon));
        } else {
            return IconUtils.loadPackageIcon(
                    context,
                    userId,
                    authority,
                    icon,
                    maybeShowBadge,
                    getRes(R.color.item_root_icon));
        }
    }

    public Drawable loadEjectIcon(Context context) {
        return IconUtils.applyTintColor(
                context, getRes(R.drawable.ic_eject), getRes(R.color.item_action_icon));
    }

    @Override
    public boolean equals(Object o) {
        if (o == null) {
            return false;
        }

        if (this == o) {
            return true;
        }

        if (o instanceof RootInfo) {
            RootInfo other = (RootInfo) o;
            return Objects.equals(userId, other.userId)
                    && Objects.equals(authority, other.authority)
                    && Objects.equals(rootId, other.rootId);
        }

        return false;
    }

    @Override
    public int hashCode() {
        return Objects.hash(userId, authority, rootId);
    }

    @Override
    public int compareTo(SidebarEntryItemInfo other) {
        // Sort by root type, then title, then summary.
        int score = derivedType - other.getDerivedType();
        if (score != 0) {
            return score;
        }

        // If comparing a shortcut info with a root info, the score should have already been
        // returned since the derived types would be different.
        RootInfo o = (RootInfo) other;
        score = compareToIgnoreCaseNullable(title, o.title);
        if (score != 0) {
            return score;
        }

        return compareToIgnoreCaseNullable(summary, o.summary);
    }

    @Override
    public String toString() {
        return "Root{"
                + "userId=" + userId
                + ", authority=" + authority
                + ", rootId=" + rootId
                + ", title=" + title
                + ", isUsb=" + isUsb()
                + ", isSd=" + isSd()
                + ", isMtp=" + isMtp()
                + "} @ "
                + getUri();
    }

    public String toDebugString() {
        return (TextUtils.isEmpty(summary))
                ? "\"" + title + "\" @ " + getUri()
                : "\"" + title + " (" + summary + ")\" @ " + getUri();
    }

    public String getDirectoryString() {
        return !TextUtils.isEmpty(summary) ? summary : title;
    }

    @Override
    public void setTitle(String s) {
        title = s;
    }

    @Override
    public boolean supportsInspect() {
        return false;
    }

    @Override
    public boolean isValidDropTarget() {
        // A root is considered a valid drop target if it supports creating new files or if it
        // is the trash root.
        return supportsCreate() || isTrash();
    }
}
