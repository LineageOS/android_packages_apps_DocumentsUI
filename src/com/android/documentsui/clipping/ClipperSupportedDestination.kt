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

package com.android.documentsui.clipping

import android.content.ClipData
import android.os.PersistableBundle
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.util.FlagUtils

/**
 * Utility class to help the UI detect when a drag/copy+paste operation includes virtual files being
 * copied/moved to a different authority. FileOperationService already skips these files, but we
 * stop these operations in UI and display a toast to the user.
 *
 * <p>Virtual files are usually converted to different file type when copied to another authority.
 * This is confusing for users when they expect a copy, and for a move, deleting the original would
 * potentially cause data loss. So we skip them.
 */
object ClipperSupportedDestination {

    /** The extra Bundle key to add/retrieve supported destination authority. */
    const val EXTRA_SUPPORTED_DESTINATION_AUTHORITY = "clipper:supportedDestinationAuthority"

    /**
     * The special string used when there are virtual files from multiple authorities. The intent is
     * having a string that won't match any authorities in isDestinationValid.
     */
    const val NO_SUPPORTED_AUTHORITY_FOR_VIRTUAL_FILES = "NO_SUPPORTED_AUTHORITY_FOR_VIRTUAL_FILES"

    /**
     * Calculates the supported destination authority for a list of documents. If there are no
     * virtual files, any destination is supported (returns null). If virtual files from exactly one
     * authority are present, only that authority is supported (returns authority). If virtual files
     * from multiple authorities are present, no destination is supported (returns empty string).
     */
    @JvmStatic
    fun getSupportedDestinationAuthority(docs: List<DocumentInfo?>): String? {
        var supportedDestinationAuthority: String? = null
        for (doc in docs) {
            if (doc != null && doc.isVirtual) {
                if (supportedDestinationAuthority == null) {
                    supportedDestinationAuthority = doc.authority
                } else if (supportedDestinationAuthority != doc.authority) {
                    return NO_SUPPORTED_AUTHORITY_FOR_VIRTUAL_FILES
                }
            }
        }
        return supportedDestinationAuthority
    }

    /** Puts the supported destination authority into the clip data if the feature is enabled. */
    @JvmStatic
    fun setSupportedDestinationAuthority(data: ClipData, supportedDestinationAuthority: String?) {
        if (
            FlagUtils.isHomeScreenFileOperationsContentProviderEnabled() &&
                supportedDestinationAuthority != null
        ) {
            val description = data.description ?: return
            val bundle = description.extras ?: PersistableBundle()
            bundle.putString(EXTRA_SUPPORTED_DESTINATION_AUTHORITY, supportedDestinationAuthority)
            if (description.extras == null) {
                description.extras = bundle
            }
        }
    }

    /**
     * Validates whether the destination authority is supported by the clip data.
     *
     * @return true if the destination is valid or if the check doesn't apply.
     */
    @JvmStatic
    fun isDestinationValid(clipData: ClipData?, dstAuthority: String?): Boolean {
        if (
            !FlagUtils.isHomeScreenFileOperationsContentProviderEnabled() ||
                clipData?.description?.extras == null
        ) {
            return true
        }

        val extras = clipData.description.extras
        if (extras != null && extras.containsKey(EXTRA_SUPPORTED_DESTINATION_AUTHORITY)) {
            val supportedDestinationAuthority =
                extras.getString(EXTRA_SUPPORTED_DESTINATION_AUTHORITY)
            if (
                supportedDestinationAuthority == null ||
                    supportedDestinationAuthority != dstAuthority
            ) {
                return false
            }
        }
        return true
    }
}
