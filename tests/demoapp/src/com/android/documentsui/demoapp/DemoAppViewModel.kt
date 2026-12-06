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

package com.android.documentsui.demoapp

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import com.android.documentsui.demoapp.models.TabState

/**
 * Main ViewModel for the application, managing global state and per-tab navigation state.
 *
 * This ViewModel survives configuration changes and holds the source of truth for:
 * - Global MIME type filtering.
 * - The currently selected tab and its associated [TabState].
 */
class DemoAppViewModel : ViewModel() {
    // Global State
    var mimeType = mutableStateOf("*/*")

    var customMimeType = mutableStateOf("")

    companion object {
        const val KEY_GENERIC = "generic"
        const val KEY_ESP = "esp"
        const val KEY_DSP = "dsp"
        const val KEY_MDP = "mdp"
    }

    // Map of Tab Key -> TabState
    private val _tabStates = mutableStateMapOf<String, TabState>()

    /** Retrieves the state for a specific tab key. */
    fun getTabState(key: String): TabState {
        return _tabStates[key] ?: TabState()
    }

    /** Updates the state of a specific tab. */
    fun updateTabState(key: String, transform: (TabState) -> TabState) {
        val current = getTabState(key)
        _tabStates[key] = transform(current)
    }
}
