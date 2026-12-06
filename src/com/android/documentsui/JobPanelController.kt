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

import android.animation.Animator
import android.animation.AnimatorInflater
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.text.format.Formatter
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.PopupWindow
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.VisibleForTesting
import androidx.core.content.IntentCompat
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.android.documentsui.JobPanelViewModel.MenuIconState
import com.android.documentsui.JobPanelViewModel.ProgressViewModel
import com.android.documentsui.OperationDialogFragment.DIALOG_TYPE_FAILURE
import com.android.documentsui.OperationDialogFragment.DialogType
import com.android.documentsui.base.Menus
import com.android.documentsui.base.UserId
import com.android.documentsui.services.FileOperationService
import com.android.documentsui.services.FileOperations
import com.android.documentsui.services.Job
import com.android.documentsui.services.JobProgress
import com.android.documentsui.util.FlagUtils
import com.android.documentsui.util.FormatUtils
import com.android.documentsui.util.Material3Config.Companion.getRes
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.shape.ShapeAppearanceModel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Adds a gap between items in a vertical Recycler View. */
private class VerticalMarginItemDecoration(private val marginSize: Int) :
    RecyclerView.ItemDecoration() {
    override fun getItemOffsets(
        outRect: Rect,
        view: View,
        parent: RecyclerView,
        state: RecyclerView.State,
    ) {
        if (parent.getChildAdapterPosition(view) > 0) {
            outRect.top = marginSize
        }
    }
}

/**
 * JobPanelController is responsible for receiving broadcast updates from the [FileOperationService]
 * and updating a given menu item to reflect the current progress.
 *
 * @param activityContext Context used to receive broadcasts and access resources for UI.
 * @param viewModel View model containing the state of the job panel.
 */
class JobPanelController(
    private val activityContext: Context,
    private val actions: ActionHandler,
    private val viewModel: JobPanelViewModel,
) : BroadcastReceiver(), DefaultLifecycleObserver {
    companion object {
        private const val TAG = "JobPanelController"

        fun getCompletionAnnouncementString(
            context: Context,
            @FileOperationService.OpType opType: Int,
        ): String {
            return when (opType) {
                FileOperationService.OPERATION_COPY ->
                    context.getString(R.string.pasted_announcement)
                FileOperationService.OPERATION_MOVE ->
                    context.getString(R.string.moved_announcement)
                FileOperationService.OPERATION_DELETE ->
                    context.getString(R.string.deleted_announcement)
                FileOperationService.OPERATION_COMPRESS ->
                    context.getString(R.string.zipped_announcement)
                FileOperationService.OPERATION_EXTRACT,
                FileOperationService.OPERATION_UNPACK ->
                    context.getString(R.string.extracted_announcement)
                else -> ""
            }
        }

        fun getFailedAnnouncementString(
            context: Context,
            @FileOperationService.OpType opType: Int,
        ): String {
            return when (opType) {
                FileOperationService.OPERATION_COPY ->
                    context.getString(R.string.paste_failed_announcement)
                FileOperationService.OPERATION_MOVE ->
                    context.getString(R.string.move_failed_announcement)
                FileOperationService.OPERATION_DELETE ->
                    context.getString(R.string.delete_failed_announcement)
                FileOperationService.OPERATION_COMPRESS ->
                    context.getString(R.string.zip_failed_announcement)
                FileOperationService.OPERATION_EXTRACT,
                FileOperationService.OPERATION_UNPACK ->
                    context.getString(R.string.extract_failed_announcement)
                else -> ""
            }
        }
    }

    private class ProgressItemHolder(
        private val controller: JobPanelController,
        private val cardView: View,
    ) : RecyclerView.ViewHolder(cardView) {

        private val context = cardView.context

        // Header elements.
        private val titleView =
            cardView.findViewById<TextView>(getRes(R.id.job_progress_item_title))
        private val toggleExpandButton =
            cardView.findViewById<MaterialButton>(getRes(R.id.job_progress_item_expand))

        // Body elements.
        private val progressView =
            cardView.findViewById<LinearProgressIndicator>(getRes(R.id.job_progress_item_progress))
        private val primaryStatusView =
            cardView.findViewById<TextView>(getRes(R.id.job_progress_item_primary_status))
        private val statusSeparator =
            cardView.findViewById<TextView>(getRes(R.id.job_progress_item_status_separator))
        private val secondaryStatusView =
            cardView.findViewById<TextView>(getRes(R.id.job_progress_item_secondary_status))

        // Buttons
        private val cancelButton =
            cardView.findViewById<Button>(getRes(R.id.job_progress_item_cancel))
        private val showInFolderButton =
            cardView.findViewById<Button>(getRes(R.id.job_progress_item_show_in_folder))
        private val seeDetailsButton =
            cardView.findViewById<Button>(getRes(R.id.job_progress_item_see_details))
        private val dismissButton =
            cardView.findViewById<Button>(getRes(R.id.job_progress_item_dismiss))

        private val openTrashButton =
            cardView.findViewById<Button>(getRes(R.id.job_progress_item_open_trash))

        fun setJobProgress(model: ProgressViewModel) {
            val jobProgress = model.jobProgress
            val expanded = model.expanded
            val showInFolderState = model.showInFolderState

            titleView.text = jobProgress.getProgressMessage(context)
            if (expanded) {
                titleView.isSingleLine = false
                toggleExpandButton.icon =
                    context.getDrawable(getRes(R.drawable.ic_job_progress_collapse))
                toggleExpandButton.contentDescription =
                    context.getString(getRes(R.string.collapse_label))
            } else {
                titleView.isSingleLine = true
                toggleExpandButton.icon =
                    context.getDrawable(getRes(R.drawable.ic_job_progress_expand))
                toggleExpandButton.contentDescription =
                    context.getString(getRes(R.string.expand_label))
            }

            updateProgressBar(jobProgress)
            setStatusText(jobProgress, expanded)

            // We set the current state as a tag on the card view to allow tests to synchronize
            // with the asynchronous support check.
            cardView.tag = showInFolderState
            cardView.setOnClickListener { controller.toggleExpanded(jobProgress.id) }
            toggleExpandButton.setOnClickListener { controller.toggleExpanded(jobProgress.id) }

            cancelButton.isVisible = expanded && !jobProgress.isFinal
            if (cancelButton.isVisible) {
                cancelButton.setOnClickListener { FileOperations.cancel(context, jobProgress.id) }
            }

            seeDetailsButton.isVisible =
                expanded && jobProgress.state == Job.STATE_COMPLETED && jobProgress.hasFailures
            if (seeDetailsButton.isVisible) {
                seeDetailsButton.setOnClickListener {
                    controller.showDetailsDialog(DIALOG_TYPE_FAILURE, jobProgress)
                }
            }

            dismissButton.isVisible = expanded && jobProgress.isFinal
            if (dismissButton.isVisible) {
                dismissButton.setOnClickListener { controller.dismissProgress(jobProgress.id) }
            }

            openTrashButton.isVisible = false
            showInFolderButton.isVisible = false
            if (expanded && jobProgress.isFinal && !jobProgress.hasFailures) {
                val isTrashOperation =
                    jobProgress.operationType == FileOperationService.OPERATION_TRASH
                val hasDestination = jobProgress.destination != null

                if (isTrashOperation) {
                    openTrashButton.isVisible = true
                    openTrashButton.setOnClickListener { controller.openTrash() }
                } else if (hasDestination || jobProgress.homescreenDestination != null) {
                    // Check if we already have a cached result for "Show in folder" support. If
                    // unknown, we trigger an asynchronous check.
                    if (showInFolderState == JobPanelViewModel.ShowInFolderState.UNKNOWN) {
                        controller.checkShowInFolderSupport(jobProgress)
                    }

                    showInFolderButton.isVisible =
                        showInFolderState == JobPanelViewModel.ShowInFolderState.SUPPORTED

                    if (showInFolderButton.isVisible) {
                        showInFolderButton.setOnClickListener {
                            controller.showInFolder(jobProgress)
                        }
                    }
                }
            }
        }

        private fun updateProgressBar(jobProgress: JobProgress) {
            progressView.let {
                it.isGone = jobProgress.isFinal
                it.isIndeterminate = jobProgress.isIndeterminate
                if (!it.isIndeterminate) {
                    it.progress = jobProgress.toPercent().toInt()
                }
            }
        }

        private fun setStatusText(jobProgress: JobProgress, expanded: Boolean) {
            primaryStatusView.isGone = false
            secondaryStatusView.isGone = false
            if (FlagUtils.isEnableEjectConfirmation() && jobProgress.isEjectionFailure) {
                primaryStatusView.setTextAppearance(
                    getRes(R.style.JobProgressItemStatusText_Failure)
                )
                primaryStatusView.text =
                    context.getString(getRes(R.string.job_progress_item_failed))
                secondaryStatusView.text =
                    context.getString(getRes(R.string.storage_device_disconnected))
                secondaryStatusView.isGone = false
            } else if (jobProgress.state == Job.STATE_COMPLETED) {
                if (jobProgress.hasFailures) {
                    primaryStatusView.setTextAppearance(
                        getRes(R.style.JobProgressItemStatusText_Failure)
                    )
                    primaryStatusView.text = getFailedStatusString(jobProgress.operationType)
                    secondaryStatusView.isGone = expanded
                    secondaryStatusView.text =
                        context.getString(getRes(R.string.job_progress_item_see_details))
                } else {
                    primaryStatusView.setTextAppearance(
                        getRes(R.style.JobProgressItemStatusText_Success)
                    )
                    primaryStatusView.text =
                        context.getString(getRes(R.string.job_progress_item_completed))
                    secondaryStatusView.text = getCompletionStatusString(jobProgress.operationType)
                }
            } else if (jobProgress.state == Job.STATE_CANCELED) {
                primaryStatusView.setTextAppearance(
                    getRes(R.style.JobProgressItemStatusText_Warning)
                )
                primaryStatusView.text =
                    context.getString(getRes(R.string.job_progress_item_canceled))
                secondaryStatusView.isGone = true
            } else if (
                expanded &&
                    jobProgress.state == Job.STATE_SET_UP &&
                    !(jobProgress.currentBytes < 0 || jobProgress.requiredBytes <= 0)
            ) {
                primaryStatusView.setTextAppearance(getRes(R.style.JobProgressItemStatusText))
                primaryStatusView.text =
                    context.getString(
                        getRes(R.string.job_progress_item_byte_progress),
                        Formatter.formatFileSize(context, jobProgress.currentBytes),
                        Formatter.formatFileSize(context, jobProgress.requiredBytes),
                    )
                if (FlagUtils.isSpeedometerEnabled() && jobProgress.msRemaining < 0) {
                    secondaryStatusView.isGone = true
                } else {
                    secondaryStatusView.isGone = false
                    secondaryStatusView.text =
                        context.getString(
                            getRes(R.string.copy_remaining),
                            FormatUtils.formatDuration(jobProgress.msRemaining),
                        )
                }
            } else {
                primaryStatusView.isGone = true
                secondaryStatusView.isGone = true
            }
            statusSeparator.isGone = primaryStatusView.isGone || secondaryStatusView.isGone
        }

        private fun getCompletionStatusString(@FileOperationService.OpType opType: Int): String {
            return when (opType) {
                FileOperationService.OPERATION_COPY ->
                    context.getString(getRes(R.string.copy_completed))
                FileOperationService.OPERATION_MOVE ->
                    context.getString(getRes(R.string.move_completed))
                FileOperationService.OPERATION_DELETE ->
                    context.getString(getRes(R.string.delete_completed))
                FileOperationService.OPERATION_COMPRESS ->
                    context.getString(getRes(R.string.compress_completed))
                FileOperationService.OPERATION_EXTRACT,
                FileOperationService.OPERATION_UNPACK ->
                    context.getString(getRes(R.string.extract_completed))
                FileOperationService.OPERATION_TRASH ->
                    context.getString(getRes(R.string.trash_completed))
                FileOperationService.OPERATION_RESTORE ->
                    context.getString(getRes(R.string.restore_completed))
                else -> ""
            }
        }

        private fun getFailedStatusString(@FileOperationService.OpType opType: Int): String {
            return when (opType) {
                FileOperationService.OPERATION_COPY ->
                    context.getString(getRes(R.string.copy_failed))
                FileOperationService.OPERATION_MOVE ->
                    context.getString(getRes(R.string.move_failed))
                FileOperationService.OPERATION_DELETE ->
                    context.getString(getRes(R.string.delete_failed))
                FileOperationService.OPERATION_COMPRESS ->
                    context.getString(getRes(R.string.compress_failed))
                FileOperationService.OPERATION_EXTRACT,
                FileOperationService.OPERATION_UNPACK ->
                    context.getString(getRes(R.string.extract_failed))
                FileOperationService.OPERATION_TRASH ->
                    context.getString(getRes(R.string.trash_failed))
                FileOperationService.OPERATION_RESTORE ->
                    context.getString(getRes(R.string.restore_failed))
                else -> ""
            }
        }
    }

    private class ProgressListAdapter(private val controller: JobPanelController) :
        ListAdapter<ProgressViewModel, ProgressItemHolder>(JobDiffCallback) {

        companion object {
            // Constants for the different view types created by this adapter. The type depends on
            // the position of the item in the list.
            private const val VIEW_MIDDLE = 0
            private const val VIEW_TOP = 1
            private const val VIEW_BOTTOM = 2
            private const val VIEW_TOP_BOTTOM = 3
        }

        override fun getItemViewType(position: Int): Int {
            if (itemCount == 1) return VIEW_TOP_BOTTOM
            if (position == 0) return VIEW_TOP
            if (position == itemCount - 1) return VIEW_BOTTOM
            return VIEW_MIDDLE
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ProgressItemHolder {
            val context = parent.context
            val view =
                LayoutInflater.from(context)
                    .inflate(getRes(R.layout.job_progress_item), parent, false) as MaterialCardView
            if (viewType != 0) {
                val outerRadius =
                    context.resources.getDimension(getRes(R.dimen.job_progress_list_corner_radius))
                view.shapeAppearanceModel =
                    ShapeAppearanceModel.builder(
                            context,
                            getRes(R.style.JobProgressItemCardBaseShape),
                            0,
                        )
                        .apply {
                            if (viewType == VIEW_TOP_BOTTOM || viewType == VIEW_TOP) {
                                setTopLeftCornerSize(outerRadius)
                                setTopRightCornerSize(outerRadius)
                            }
                            if (viewType == VIEW_TOP_BOTTOM || viewType == VIEW_BOTTOM) {
                                setBottomLeftCornerSize(outerRadius)
                                setBottomRightCornerSize(outerRadius)
                            }
                        }
                        .build()
            }
            return ProgressItemHolder(controller, view)
        }

        override fun onBindViewHolder(holder: ProgressItemHolder, position: Int) {
            holder.setJobProgress(getItem(position))
        }

        object JobDiffCallback : DiffUtil.ItemCallback<ProgressViewModel>() {
            override fun areItemsTheSame(oldModel: ProgressViewModel, newModel: ProgressViewModel) =
                oldModel.jobProgress.id == newModel.jobProgress.id

            override fun areContentsTheSame(
                oldModel: ProgressViewModel,
                newModel: ProgressViewModel,
            ) = oldModel == newModel
        }
    }

    /** Current menu item being controlled by this class. */
    private var optionsMenuItem: MenuItem? = null
    private var actionMenuItem: MenuItem? = null

    /** Current panel popup shown if any. */
    private var popup: PopupWindow? = null

    /** Adapter used to display JobProgresses in the recycler list. */
    private var progressListAdapter: ProgressListAdapter? = null

    /** Whether the menu icon was showing. Used to know when the icon is entering/exiting. */
    private var menuIconWasShowing = false

    /** Disable animation for tests. */
    @VisibleForTesting var disableAnimation = false

    /** Set of completed job IDs to prevent duplicate accessibility live region announcements. */
    private val completedJobIds = hashSetOf<String>()

    init {
        val filter = IntentFilter(FileOperationService.ACTION_PROGRESS)
        activityContext.registerReceiver(this, filter, Context.RECEIVER_NOT_EXPORTED)
    }

    private fun createEnterAnim(view: View) {
        (AnimatorInflater.loadAnimator(view.context, R.animator.job_progress_toolbar_icon_enter)
                as AnimatorSet)
            .apply {
                setTarget(view)
                start()
            }
    }

    private fun createExitAnim(view: View, callback: () -> Unit) {
        (AnimatorInflater.loadAnimator(view.context, R.animator.job_progress_toolbar_icon_exit)
                as AnimatorSet)
            .apply {
                setTarget(view)
                addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            callback()
                        }
                    }
                )
                start()
            }
    }

    private fun updateMenuItem(menuIconState: MenuIconState, animate: Boolean) {
        val shouldAnimate = animate && !disableAnimation
        if (menuIconState is MenuIconState.INVISIBLE) {
            popup?.dismiss()
        }

        val showing = menuIconState !is MenuIconState.INVISIBLE
        listOfNotNull(optionsMenuItem, actionMenuItem).forEach {
            val applyMenuItemChange = {
                Menus.setEnabledAndVisible(it, showing)
                val icon =
                    it.actionView!!.findViewById<ProgressBar>(R.id.job_progress_toolbar_indicator)
                when (menuIconState) {
                    is MenuIconState.INDETERMINATE -> icon.isIndeterminate = true
                    is MenuIconState.VISIBLE ->
                        icon.apply {
                            isIndeterminate = false
                            setProgress(menuIconState.totalProgress, shouldAnimate)
                        }
                    is MenuIconState.INVISIBLE -> {}
                }
                val badge = it.actionView!!.findViewById<ImageView>(R.id.job_progress_toolbar_badge)
                badge.isVisible = menuIconState.hasFailures
            }
            if (shouldAnimate) {
                if (!menuIconWasShowing && showing) {
                    createEnterAnim(it.actionView!!)
                } else if (menuIconWasShowing && !showing) {
                    it.setEnabled(false)
                    createExitAnim(it.actionView!!, applyMenuItemChange)
                    return@forEach
                }
            }
            applyMenuItemChange()
        }
        menuIconWasShowing = showing
    }

    fun setOptionsMenuItem(newMenuItem: MenuItem?) {
        optionsMenuItem = newMenuItem
        if (newMenuItem != null) {
            prepareMenuItem(newMenuItem)
        }
    }

    fun setActionMenuItem(newMenuItem: MenuItem?) {
        actionMenuItem = newMenuItem
        if (newMenuItem != null) {
            prepareMenuItem(newMenuItem)
        }
    }

    /**
     * Sets the menu item controlled by this class. The item's actionView must be a [ProgressBar].
     */
    @Suppress("ktlint:standard:comment-wrapping")
    private fun prepareMenuItem(newMenuItem: MenuItem) {
        val progressIcon =
            newMenuItem.actionView!!.findViewById<View>(R.id.job_progress_toolbar_container)
        ViewCompat.setAccessibilityDelegate(
            progressIcon,
            object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(
                    host: View,
                    info: AccessibilityNodeInfoCompat,
                ) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = Button::class.java.name
                }
            },
        )
        progressIcon.setOnClickListener { view ->
            val panel =
                LayoutInflater.from(activityContext)
                    .inflate(getRes(R.layout.job_progress_panel), /* root= */ null)

            panel.findViewById<Button>(R.id.job_progress_panel_dismiss_all).apply {
                isVisible = viewModel.anyDismissible.value
                setOnClickListener { viewModel.dismissCompleted() }
            }

            val listAdapter = ProgressListAdapter(this)
            listAdapter.submitList(ArrayList(viewModel.currentJobs.values))
            panel.findViewById<RecyclerView>(getRes(R.id.job_progress_list)).apply {
                layoutManager = LinearLayoutManager(context)
                addItemDecoration(
                    VerticalMarginItemDecoration(
                        context.resources.getDimensionPixelSize(
                            getRes(R.dimen.job_progress_list_gap)
                        )
                    )
                )
                itemAnimator = null
                adapter = listAdapter
                if (viewModel.listState != null) {
                    layoutManager?.onRestoreInstanceState(viewModel.listState)
                    viewModel.listState = null
                }
            }
            progressListAdapter = listAdapter
            val popupWidth =
                activityContext.resources.getDimension(getRes(R.dimen.job_progress_panel_width)) +
                    activityContext.resources.getDimension(
                        getRes(R.dimen.job_progress_panel_margin)
                    )
            popup =
                PopupWindow(
                        /* contentView= */ panel,
                        /* width= */ popupWidth.toInt(),
                        /* height= */ ViewGroup.LayoutParams.WRAP_CONTENT,
                        /* focusable= */ true,
                    )
                    .apply {
                        setBackgroundDrawable(
                            android.graphics.drawable.ColorDrawable(
                                android.graphics.Color.TRANSPARENT
                            )
                        )
                        setOnDismissListener {
                            progressListAdapter = null
                            popup = null
                        }
                        showAsDropDown(
                            /* anchor= */ view,
                            /* xoff= */ 0,
                            /* yoff= */ 0,
                            /* gravity= */ Gravity.TOP or Gravity.END,
                        )
                    }
        }
        // Don't animate for the initial state update.
        updateMenuItem(viewModel.menuIconState.value, animate = false)
        // Restore the popup if we had saved state.
        if (viewModel.listState != null && progressIcon.isVisible) {
            progressIcon.callOnClick()
        }
    }

    override fun onCreate(owner: LifecycleOwner) {
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) { observeViewModel() }
        }
    }

    // Exposed so unit tests can run this in a test scope.
    @VisibleForTesting
    suspend fun observeViewModel() = coroutineScope {
        launch {
            viewModel.jobUpdateEvent.collect {
                completedJobIds.retainAll(viewModel.currentJobs.keys)
                progressListAdapter?.submitList(ArrayList(viewModel.currentJobs.values))
            }
        }
        launch {
            viewModel.menuIconState.collect { menuIconState ->
                updateMenuItem(menuIconState, animate = true)
            }
        }
        launch {
            viewModel.anyDismissible.collect { dismissible ->
                popup
                    ?.contentView
                    ?.findViewById<Button>(R.id.job_progress_panel_dismiss_all)
                    ?.isVisible = dismissible
            }
        }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        activityContext.unregisterReceiver(this)
        // We need to save the popup's UI state and manually dismiss the popup, as it somehow
        // stays alive even if the activity is destroyed due to a configuration change.
        viewModel.listState =
            popup
                ?.contentView
                ?.findViewById<RecyclerView>(R.id.job_progress_list)
                ?.layoutManager
                ?.onSaveInstanceState()
        popup?.dismiss()
    }

    override fun onReceive(context: Context?, intent: Intent) {
        val progresses =
            IntentCompat.getParcelableArrayListExtra(
                intent,
                FileOperationService.EXTRA_PROGRESS,
                JobProgress::class.java,
            )
        viewModel.updateProgress(progresses!!)

        if (FlagUtils.isHomeScreenFileOperationsContentProviderEnabled()) {
            progresses.forEach { jobProgress ->
                if (
                    jobProgress.state == Job.STATE_COMPLETED &&
                        jobProgress.skippedFilesCount > 0 &&
                        !jobProgress.isHomescreenFileOperation
                ) {
                    actions.showFilesSkipped(
                        jobProgress.operationType,
                        jobProgress.skippedFilesCount,
                    )
                }
            }
        }

        progresses.forEach { jobProgress ->
            if (
                jobProgress.state == Job.STATE_COMPLETED && !jobProgress.isHomescreenFileOperation
            ) {
                if (completedJobIds.add(jobProgress.id)) {
                    val statusString =
                        if (jobProgress.hasFailures) {
                            getFailedAnnouncementString(activityContext, jobProgress.operationType)
                        } else {
                            getCompletionAnnouncementString(
                                activityContext,
                                jobProgress.operationType,
                            )
                        }
                    if (statusString.isNotEmpty()) {
                        val announcer =
                            optionsMenuItem
                                ?.actionView
                                ?.findViewById<View>(R.id.job_progress_accessibility_announcer)
                                ?: actionMenuItem
                                    ?.actionView
                                    ?.findViewById<View>(R.id.job_progress_accessibility_announcer)
                        if (announcer != null) {
                            announcer.contentDescription = ""
                            announcer.contentDescription = statusString
                        }
                    }
                }
            }
        }
    }

    private fun dismissProgress(id: String) {
        completedJobIds.remove(id)
        viewModel.dismissProgress(id)
    }

    private fun toggleExpanded(id: String) {
        viewModel.toggleExpanded(id)
    }

    private fun showInFolder(jobProgress: JobProgress) {
        actions.jumpToDirectory(jobProgress.destinationForJump)
        popup?.dismiss()
    }

    private fun showDetailsDialog(@DialogType dialogType: Int, jobProgress: JobProgress) {
        actions.showFileOperationDetailsDialog(dialogType, jobProgress)
    }

    private fun openTrash() {
        val providers = DocumentsApplication.getProvidersCache(activityContext)
        val root = providers.getTrashRoot(UserId.CURRENT_USER)
        actions.openRoot(root)
        popup?.dismiss()
    }

    /** Checks if the destination provider supports "Show in folder" and updates the cache. */
    private fun checkShowInFolderSupport(jobProgress: JobProgress) {
        val destination = jobProgress.destinationForJump ?: return
        val root = destination.root ?: return
        val authority = root.authority ?: return
        val userId = root.userId ?: UserId.CURRENT_USER

        // Double check the global cache to ensure we don't kick off multiple checks for the same
        // authority (e.g. if multiple jobs share the same destination).
        if (
            viewModel.getShowInFolderState(authority) != JobPanelViewModel.ShowInFolderState.UNKNOWN
        ) {
            return
        }

        // Set the state to CHECKING immediately to prevent redundant asynchronous checks while
        // the result is being fetched.
        viewModel.setShowInFolderState(authority, JobPanelViewModel.ShowInFolderState.CHECKING)

        // We use the existing loadDocument method in ActionHandler to verify support. This
        // confirms if the provider reliably supports findDocumentPath.
        actions.loadDocument(destination.peek().derivedUri, userId) { stack ->
            // Update the cache with the definitive result (SUPPORTED or UNSUPPORTED), which
            // will refresh all associated jobs in the UI.
            val finalState =
                if (stack != null) JobPanelViewModel.ShowInFolderState.SUPPORTED
                else JobPanelViewModel.ShowInFolderState.UNSUPPORTED
            viewModel.setShowInFolderState(authority, finalState)
        }
    }
}
