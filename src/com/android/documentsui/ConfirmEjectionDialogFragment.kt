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

package com.android.documentsui

import android.app.Dialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.util.Log
import androidx.core.os.BundleCompat
import androidx.fragment.app.FragmentManager
import com.android.documentsui.base.RootInfo
import com.android.documentsui.services.FileOperations
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Dialog shown to users to confirm ejection of a removable storage device during an active
 * operation *
 */
class ConfirmEjectionDialogFragment : DocumentsUIDialogFragment() {
    companion object {
        private const val TAG = "ConfirmEjectionDialog"
        private const val ARG_ROOT = "root"

        private var sOnConfirm: Runnable? = null

        /** Created the dialog and insert other info here. */
        @JvmStatic
        fun show(fm: FragmentManager, root: RootInfo, onConfirm: Runnable) {
            if (fm.isStateSaved) {
                Log.w(TAG, "Skip showing confirm ejection dialog because state saved.")
                return
            }

            if (fm.findFragmentByTag(TAG) != null) {
                Log.w(TAG, "Skip showing confirm ejection dialog because it's already showing.")
                return
            }
            sOnConfirm = onConfirm
            val dialog = ConfirmEjectionDialogFragment()
            val args = Bundle()
            args.putParcelable(ARG_ROOT, root)
            dialog.arguments = args
            dialog.show(fm, TAG)
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val root = BundleCompat.getParcelable(requireArguments(), ARG_ROOT, RootInfo::class.java)
        val builder =
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.confirm_eject_title)
                .setMessage(getString(R.string.confirm_eject_body))
                .setPositiveButton(getString(R.string.menu_eject_root)) { _, _ ->
                    val activity = activity as? BaseActivity
                    activity?.let { baseActivity ->
                        root?.let { targetRoot ->
                            // We MUST wait for the Service to confirm that all background threads
                            // have physically exited before proceeding with the hardware unmount.
                            //
                            // Rationale:
                            // During ejection, we must ensure the hardware is no longer being
                            // accessed by our application before signaling to proceed with
                            // the ejectRoot command. If we signal too early, the unmount will
                            // collide with an active background thread (e.g., stuck in a native
                            // fdatasync call), resulting in a circular deadlock where the kernel
                            // waits for the file to close and the thread waits for the kernel to
                            // finish I/O. This results in a kernel timeout and a broken
                            // recovery state.
                            val receiver =
                                object : ResultReceiver(Handler(Looper.getMainLooper())) {
                                    override fun onReceiveResult(
                                        resultCode: Int,
                                        resultData: Bundle?,
                                    ) {
                                        sOnConfirm?.run()
                                    }
                                }
                            FileOperations.cancelJobsForRoot(baseActivity, targetRoot, receiver)
                        }
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)

        return builder.create()
    }
}
