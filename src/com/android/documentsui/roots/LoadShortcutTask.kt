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

package com.android.documentsui.roots

import android.app.Activity
import android.net.Uri
import com.android.documentsui.AbstractActionHandler.CommonAddons
import com.android.documentsui.base.PairedTask
import com.android.documentsui.base.ShortcutInfo
import com.android.documentsui.base.UserId

/** Task that loads a shortcut for a given URI. */
class LoadShortcutTask<T>(
    activity: T,
    private val providers: ProvidersAccess,
    private val shortcutUri: Uri,
    private val userId: UserId,
    private val callback: LoadShortcutCallback,
) : PairedTask<T, Void, ShortcutInfo>(activity) where T : Activity, T : CommonAddons {

    override fun run(vararg params: Void?): ShortcutInfo? {
        val shortcuts = providers.getShortcutsForUser(userId)
        if (shortcuts != null) {
            for (shortcut in shortcuts) {
                if (shortcutUri == shortcut.uri) {
                    return shortcut
                }
            }
        }
        return null
    }

    override fun finish(shortcut: ShortcutInfo?) {
        callback.onShortcutLoaded(shortcut)
    }

    /** Callback for [LoadShortcutTask]. */
    fun interface LoadShortcutCallback {
        fun onShortcutLoaded(shortcut: ShortcutInfo?)
    }
}
