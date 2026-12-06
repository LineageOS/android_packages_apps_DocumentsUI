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
package com.android.documentsui

import android.os.Parcelable
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.android.documentsui.base.RootInfo
import com.android.documentsui.base.SharedMinimal.DEBUG
import com.android.documentsui.services.JobProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Manages the UI state for the [JobPanelController].
 *
 * @param scopeOverride An optional CoroutineScope to be used instead of the default viewModelScope,
 *   for use in tests.
 */
class JobPanelViewModel(scopeOverride: CoroutineScope? = null) : ViewModel() {
    companion object {
        private const val TAG = "JobPanelViewModel"
    }

    /** The various states of "Show in folder" support for a provider. */
    enum class ShowInFolderState {
        /** Support status is unknown and has not been checked yet. */
        UNKNOWN,
        /** Support status is currently being checked asynchronously. */
        CHECKING,
        /** Provider is confirmed to support "Show in folder". */
        SUPPORTED,
        /** Provider is confirmed to NOT support "Show in folder". */
        UNSUPPORTED,
    }

    /**
     * The UI state representation of a single progress item.
     *
     * @property jobProgress The progress shown by this item.
     * @property expanded Whether the UI card for this item is expanded or not.
     * @property showInFolderState The current "Show in folder" support state.
     */
    data class ProgressViewModel(
        val jobProgress: JobProgress,
        val expanded: Boolean = false,
        val showInFolderState: ShowInFolderState = ShowInFolderState.UNKNOWN,
    )

    /** The UI state representation of the toolbar progress icon. */
    sealed class MenuIconState {
        abstract val hasFailures: Boolean

        data object INVISIBLE : MenuIconState() {
            override val hasFailures
                get() = false
        }

        data class INDETERMINATE(override val hasFailures: Boolean) : MenuIconState()

        data class VISIBLE(val totalProgress: Int, override val hasFailures: Boolean) :
            MenuIconState()
    }

    private val scope = scopeOverride ?: viewModelScope

    /** List of jobs currently tracked. */
    private val _currentJobs = LinkedHashMap<String, ProgressViewModel>()
    val currentJobs: Map<String, ProgressViewModel>
        get() = _currentJobs

    /** Cache of "Show in folder" support status for destination authorities. */
    private val showInFolderSupportCache = mutableMapOf<String, ShowInFolderState>()

    /** Tracks jobs that will be auto dismissed. */
    private val pendingRemoves = HashSet<String>()

    /** Signaled whenever there is an update to the jobs tracked. */
    private val _jobUpdateEvent =
        MutableSharedFlow<Unit>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val jobUpdateEvent: SharedFlow<Unit>
        get() = _jobUpdateEvent

    /** Keeps track of the current menu icon state. */
    private val _menuIconState = MutableStateFlow<MenuIconState>(MenuIconState.INVISIBLE)
    val menuIconState: StateFlow<MenuIconState>
        get() = _menuIconState

    private var dismissibleCount = 0
    private val _anyDismissible = MutableStateFlow(false)
    val anyDismissible: StateFlow<Boolean>
        get() = _anyDismissible

    var listState: Parcelable? = null

    /** Gets the state of the toolbar progress icon based off the current jobs tracked. */
    fun getMenuState(): MenuIconState {
        var currentPercent = 0f
        var allIndeterminate = true
        var hasFailures = false

        for ((jobProgress, _) in currentJobs.values) {
            if (!jobProgress.isIndeterminate) {
                allIndeterminate = false
                currentPercent += jobProgress.toPercent()
            }
            if (jobProgress.hasFailures) {
                hasFailures = true
            }
        }

        var state: MenuIconState
        if (currentJobs.isEmpty()) {
            state = MenuIconState.INVISIBLE
        } else if (allIndeterminate) {
            state = MenuIconState.INDETERMINATE(hasFailures)
        } else {
            state = MenuIconState.VISIBLE((currentPercent / currentJobs.size).toInt(), hasFailures)
        }
        return state
    }

    /**
     * Updates the list of progresses managed by this class. This function will add and update all
     * given items, while removing any queued/in progress items not in [progresses]. Completed items
     * are kept.
     */
    fun updateProgress(progresses: List<JobProgress>) {
        val seenIds = hashSetOf<String>()
        for (jobProgress in progresses) {
            if (DEBUG) Log.d(TAG, "Received $jobProgress")
            seenIds.add(jobProgress.id)

            // When a new progress update arrives, we check if we already have a cached "Show in
            // folder" support result for its destination authority.
            val authority = jobProgress.destination?.root?.authority
            val state =
                (if (authority != null) showInFolderSupportCache[authority] else null)
                    ?: ShowInFolderState.UNKNOWN

            _currentJobs.merge(
                jobProgress.id,
                ProgressViewModel(jobProgress, showInFolderState = state),
            ) { oldModel, newModel ->
                val finalState =
                    if (state != ShowInFolderState.UNKNOWN) state else oldModel.showInFolderState
                // Preserve the existing expansion state and only update support if we have a fresh
                // cached result. If the state is still UNKNOWN, we keep the current state (which
                // might be CHECKING or a previous value).
                ProgressViewModel(newModel.jobProgress, oldModel.expanded, finalState)
            }
        }
        _currentJobs.entries.removeAll { (id, model) ->
            !model.jobProgress.isFinal && id !in seenIds
        }

        dismissibleCount = _currentJobs.count { (_, value) -> value.jobProgress.isFinal }
        _anyDismissible.value = dismissibleCount > 0

        _menuIconState.value = getMenuState()
        _jobUpdateEvent.tryEmit(Unit)
    }

    /**
     * Checks if there are any active file operations currently targeting the provided root.
     *
     * @param root The root to check for activity.
     * @return True if there are non-finalized jobs targeting this root, false otherwise.
     */
    fun isRootBusy(root: RootInfo): Boolean {
        return currentJobs.values.any { jobViewModel ->
            val progress = jobViewModel.jobProgress

            // Busy if job is not in final state and equals target
            !progress.isFinal && root.equals(progress.destination?.root)
        }
    }

    /**
     * Updates the "Show in folder" support state for a given authority and refreshes all active
     * jobs associated with it. This is typically called after an asynchronous check (e.g.,
     * LoadDocStackTask) has confirmed whether a provider reliably supports findDocumentPath.
     */
    fun setShowInFolderState(authority: String, state: ShowInFolderState) {
        showInFolderSupportCache[authority] = state
        var hasStateChanged = false

        // Update all existing job models that match this authority so the UI can react immediately.
        // We iterate through current jobs to find those belonging to this provider.
        for (jobId in _currentJobs.keys) {
            val model = _currentJobs[jobId]!!
            if (model.jobProgress.destination?.root?.authority == authority) {
                if (model.showInFolderState != state) {
                    _currentJobs[jobId] = model.copy(showInFolderState = state)
                    hasStateChanged = true
                }
            }
        }

        // Notify listener of state change for test synchronization.
        if (state == ShowInFolderState.CHECKING) {
            supportCheckListener?.onCheckStarted(authority)
        } else if (state == ShowInFolderState.SUPPORTED || state == ShowInFolderState.UNSUPPORTED) {
            supportCheckListener?.onCheckFinished(authority)
        }

        // Emit an update event if any job models were modified, triggering a UI refresh in the
        // controller.
        if (hasStateChanged) {
            _jobUpdateEvent.tryEmit(Unit)
        }
    }

    /** Returns the current "Show in folder" support state for a given authority. */
    fun getShowInFolderState(authority: String): ShowInFolderState {
        return showInFolderSupportCache[authority] ?: ShowInFolderState.UNKNOWN
    }

    /** Removes a specific progress item from the list managed by this class. */
    fun dismissProgress(id: String) {
        val entry = _currentJobs.remove(id)
        if (entry != null && entry.jobProgress.isFinal) {
            dismissibleCount--
            _anyDismissible.value = dismissibleCount > 0
        }

        _menuIconState.value = getMenuState()
        _jobUpdateEvent.tryEmit(Unit)
    }

    /** Dismisses all completed progresses. */
    fun dismissCompleted() {
        _currentJobs.entries.removeAll { (_, v) -> v.jobProgress.isFinal }
        dismissibleCount = 0
        _anyDismissible.value = false

        _menuIconState.value = getMenuState()
        _jobUpdateEvent.tryEmit(Unit)
    }

    /** Toggles the expanded state of a specific progress item. */
    fun toggleExpanded(id: String) {
        _currentJobs.computeIfPresent(id) { _, oldModel ->
            oldModel.copy(expanded = !oldModel.expanded)
        }

        _jobUpdateEvent.tryEmit(Unit)
    }

    /** Listener for "Show in folder" support check lifecycle, used for test synchronization. */
    interface SupportCheckListener {
        fun onCheckStarted(authority: String)

        fun onCheckFinished(authority: String)
    }

    @VisibleForTesting var supportCheckListener: SupportCheckListener? = null
}
