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
package com.android.documentsui.peek

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.content.res.AppCompatResources.getDrawable
import androidx.core.os.BundleCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.android.documentsui.BaseActivity
import com.android.documentsui.R
import com.android.documentsui.base.DebugFlags
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.Shared
import com.android.documentsui.base.SharedMinimal
import com.android.documentsui.dirlist.FocusHandler
import com.android.documentsui.files.FilesActivity
import com.android.documentsui.util.Material3Config.Companion.getRes
import com.google.android.material.appbar.MaterialToolbar
import java.io.FileNotFoundException

/** Manages the Peek UI. */
open class PeekFragment : Fragment() {
    companion object {
        private const val TAG = "PeekFragment"

        fun create(doc: DocumentInfo): PeekFragment {
            val fragment = PeekFragment()
            val args = Bundle().apply { putParcelable(Shared.EXTRA_DOC, doc) }
            fragment.arguments = args
            return fragment
        }
    }

    // ViewModel holding the UI state of Peek, scoped to DocumentsUI's activity.
    private lateinit var viewModel: PeekViewModel

    // Top bar view.
    private var toolbar: MaterialToolbar? = null

    // Rendering view.
    private var previewFrame: FrameLayout? = null
    private var fileTypeHandler: FileTypeHandler? = null
    var fileTypeHandlerFactory: FileTypeHandlerFactory = FileTypeHandlerFactory()

    // Metadata view.
    private var metadataSheetController: MetadataSheetController? = null

    open val isOverlayHidden: Boolean
        get() = isHidden

    private fun getFocusHandler(): FocusHandler? {
        val baseActivity = activity as? BaseActivity
        return baseActivity?.getInjector()?.focusManager
    }

    @Suppress("ktlint:standard:comment-wrapping")
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View? {
        val view =
            inflater.inflate(getRes(R.layout.peek_layout), container, /* attachToRoot= */ false)
        viewModel = ViewModelProvider(this)[PeekViewModel::class.java]
        toolbar = view.findViewById(getRes(R.id.peek_toolbar))
        toolbar!!.setNavigationOnClickListener {
            parentFragmentManager.beginTransaction().hide(this).commitAllowingStateLoss()
        }
        val isFilesActivity = requireActivity() is FilesActivity
        toolbar!!.menu.findItem(R.id.peek_open)?.let { it.isVisible = isFilesActivity }
        toolbar!!.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.peek_open -> {
                    val doc = viewModel.docInfo.value
                    if (doc != null) {
                        val intent =
                            Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(doc.derivedUri, doc.mimeType)
                                flags =
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                                if (doc.isWriteSupported) {
                                    flags = flags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                }
                            }
                        try {
                            doc.userId.startActivityAsUser(requireContext(), intent)
                        } catch (e: ActivityNotFoundException) {
                            Log.e(TAG, "No application found to open file", e)
                        }
                    }
                    true
                }
                R.id.peek_info -> {
                    viewModel.metadataSheetExpanded.value?.let {
                        viewModel.toggleMetadataSheet(!it)
                    }
                    true
                }
                else -> false
            }
        }

        previewFrame = view.findViewById(getRes(R.id.peek_preview_frame))

        // The side sheet container is defined in the medium and large layouts (w >= 600dp).
        val sideSheetContainer =
            view.findViewById<FrameLayout>(R.id.peek_side_metadata_sheet_container)
        if (sideSheetContainer != null) {
            metadataSheetController =
                MetadataSideSheetController(requireContext(), viewModel, sideSheetContainer)
        }
        // The bottom sheet container is only defined in the compact screen layout (w < 600dp).
        val bottomSheetContainer =
            view.findViewById<FrameLayout>(R.id.peek_bottom_metadata_sheet_container)
        if (bottomSheetContainer != null) {
            val previewFrame = view.findViewById<FrameLayout>(getRes(R.id.peek_preview_frame))
            metadataSheetController =
                MetadataBottomSheetController(
                    requireContext(),
                    viewModel,
                    bottomSheetContainer,
                    previewFrame!!,
                )
        }

        // Receive the stored document from the view model first if available. This is to restore
        // the current document from cases like layout changes when the Peek fragment is showing.
        val savedDoc =
            viewModel.docInfo.value
                ?: arguments?.let {
                    BundleCompat.getParcelable(it, Shared.EXTRA_DOC, DocumentInfo::class.java)
                }
        if (savedDoc != null) {
            try {
                savedDoc.updateSelf(savedDoc.userId.getContentResolver(context), savedDoc.userId)
                val baseActivity = requireActivity() as? BaseActivity
                val showDebug =
                    baseActivity?.injector?.features?.isDebugSupportEnabled == true &&
                        (SharedMinimal.DEBUG || DebugFlags.getDocumentDetailsEnabled())
                viewModel.setDocInfoAndLoadMetadata(requireContext(), savedDoc, showDebug)
            } catch (e: FileNotFoundException) {
                Log.e(TAG, "Stale document info: $e")
                parentFragmentManager.beginTransaction().hide(this).commitAllowingStateLoss()
            }
        }
        return view
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        // Hide the metadata sheet to override the Material SideSheet state restoration behavior.
        // Details:
        // After `onCreateView`, the expanded state of the sheet is self-restored via
        // `onRestoreInstanceState` (e.g. SideSheetBehavior.onRestoreInstanceState of a coplanar
        // side sheet). However instead, we want to restore this state based on the viewModel, and
        // only after the layout has been fully drawn, in order to trigger an expand animation
        // (addressing b/419446581).
        // To do so, we hide the metadata sheet in `onViewStateRestored` (called after
        // `onRestoreInstanceState`) to override this self-restoration behaviour.
        // `updateView` is then responsible to expanding the sheet based on the view model's state.
        metadataSheetController?.hide()

        // The observer's `onChanged` method is called immediately after the observer is set, if
        // docInfo has a value. Set the observer after `viewModel.docInfo.value` is updated in
        // `onCreateView`.
        viewModel.docInfo.observe(viewLifecycleOwner, Observer { docInfo -> updateView(docInfo) })
        // Observe the metadata so that when the metadata is updated, update the metadata views.
        viewModel.metadata.observe(
            viewLifecycleOwner,
            Observer { payload ->
                val currentDoc = viewModel.docInfo.value
                if (currentDoc != null) {
                    metadataSheetController?.accept(
                        payload.generalInfo,
                        payload.extraTitle,
                        payload.extraInfo,
                        payload.debugInfo,
                    )
                }
            },
        )
        viewModel.metadataSheetExpanded.observe(
            viewLifecycleOwner,
            Observer { expanded ->
                toolbar!!.menu?.findItem(R.id.peek_info)?.let {
                    if (expanded) {
                        it.icon = getDrawable(requireContext(), R.drawable.ic_info_filled)
                        it.title = getString(R.string.a11y_peek_hide_info_button)
                        it.contentDescription = getString(R.string.a11y_peek_hide_info_button)
                    } else {
                        it.icon = getDrawable(requireContext(), R.drawable.ic_info)
                        it.title = getString(R.string.a11y_peek_show_info_button)
                        it.contentDescription = getString(R.string.a11y_peek_show_info_button)
                    }
                }
                // Only update the metadataSheet state if the fragment is shown. If not,
                // the metadata sheet is hidden, and its expanded state is restored in `updateView`
                // once the fragment gets shown.
                if (!isHidden) {
                    if (expanded) {
                        // Expand the metadata sheet in a post task to ensure that if the fragment
                        // is being recreated, it triggers the expand animation.
                        this@PeekFragment.view?.post { metadataSheetController?.show() }
                    } else {
                        metadataSheetController?.hide()
                    }
                }
            },
        )
    }

    private fun updateView(docInfo: DocumentInfo?) {
        if (docInfo == null) {
            return
        }
        if (toolbar == null || previewFrame == null || metadataSheetController == null) {
            // `updateView` will be called again when onCreateView executes.
            return
        }
        // `Expand` needs to be called after the view is visible and fully drawn (see b/419446581).
        // Given the check above, onCreateView has been called.
        if (!isHidden && viewModel.metadataSheetExpanded.value == true) {
            // The `post` task will execute after the current layout pass, ensuring that we can see
            // the "expand" animation.
            view?.post { metadataSheetController?.show() }
        }
        toolbar!!.title = docInfo.displayName
        fileTypeHandler?.clear()
        // File types like images, audios, videos and PDFs will have extra metadata that will be
        // retrieved by the libraries in the individual handlers.
        val onExtraMetadataLoaded = { sectionTitle: String?, extraMetadata: Map<String, String> ->
            viewModel.updateExtraMetadata(sectionTitle, extraMetadata)
        }
        fileTypeHandler =
            fileTypeHandlerFactory
                .createHandler(
                    docInfo,
                    previewFrame!!,
                    childFragmentManager,
                    lifecycleScope,
                    onExtraMetadataLoaded,
                )
                .apply { renderFile(docInfo) }
        // Clear, then request focus so that Talkback will announce the content description.
        previewFrame?.clearFocus()
        previewFrame?.requestFocus()
    }

    override fun onStart() {
        super.onStart()
        updateParentVisibility()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        updateParentVisibility()
        if (hidden) {
            viewModel.clear()
            toolbar?.title = ""
            fileTypeHandler?.clear()
            fileTypeHandler = null
            metadataSheetController?.clear()
            getFocusHandler()?.focusDirectoryList()
        }
    }

    override fun onDestroyView() {
        // Restore accessibility to background views and hide the overlay container.
        updateBackgroundAccessibility(hidden = true)
        (view?.parent as? ViewGroup)?.visibility = View.GONE

        // Release active handlers, loaders, and controllers to prevent memory leaks.
        fileTypeHandler?.clear()
        fileTypeHandler = null
        metadataSheetController?.onDestroyView()
        metadataSheetController = null

        // Clear view references.
        toolbar = null
        previewFrame = null
        super.onDestroyView()
    }

    private fun updateParentVisibility() {
        // Keep the parent overlay container visibility in sync with the fragment's hidden state.
        (view?.parent as? ViewGroup)?.visibility = if (isHidden) View.GONE else View.VISIBLE
        updateBackgroundAccessibility(isHidden)
    }

    private fun updateBackgroundAccessibility(hidden: Boolean) {
        val overlay = view?.parent as? ViewGroup ?: return
        val rootCoordinator = overlay.parent as? ViewGroup ?: return

        // Hide background sibling views (e.g. file list, drawer) from accessibility while Peek
        // is active so TalkBack does not escape the modal overlay. Restore to AUTO when hidden.
        for (i in 0 until rootCoordinator.childCount) {
            val child = rootCoordinator.getChildAt(i)
            if (child !== overlay) {
                child.importantForAccessibility =
                    if (hidden) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                    else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
        }
    }

    open fun updateDocument(doc: DocumentInfo) {
        val baseActivity = requireActivity() as? BaseActivity
        val showDebug =
            baseActivity?.injector?.features?.isDebugSupportEnabled == true &&
                (SharedMinimal.DEBUG || DebugFlags.getDocumentDetailsEnabled())
        viewModel.setDocInfoAndLoadMetadata(requireContext(), doc, showDebug)
    }

    open fun show(doc: DocumentInfo) {
        updateDocument(doc)
        val ft = parentFragmentManager.beginTransaction()
        if (isHidden) {
            ft.show(this)
        }
        ft.commitAllowingStateLoss()
    }

    open fun hide() {
        if (!isHidden) {
            parentFragmentManager.beginTransaction().hide(this).commitAllowingStateLoss()
        }
    }
}
