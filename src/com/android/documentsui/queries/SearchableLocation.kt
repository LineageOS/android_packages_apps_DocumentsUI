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

package com.android.documentsui.queries

import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.RootInfo
import com.android.documentsui.util.FlagUtils.Companion.isSubtreeSearchEnabled

/**
 * Represents a location that can be searched. It consists of a [RootInfo] and an optional
 * [DocumentInfo] that defines a scope within that root.
 */
data class SearchableLocation
@JvmOverloads
constructor(val rootInfo: RootInfo, val documentInfoForSubtree: DocumentInfo? = null) {
    /** Whether this location supports subtree search. */
    val supportsSubtreeSearch: Boolean
        get() =
            isSubtreeSearchEnabled() &&
                documentInfoForSubtree != null &&
                documentInfoForSubtree.authority == rootInfo.authority &&
                documentInfoForSubtree.supportsSubtreeSearch()
}
