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

package com.android.documentsui.peek

import android.content.Context
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Log
import android.widget.FrameLayout
import android.widget.FrameLayout.LayoutParams
import android.widget.ImageView
import com.android.documentsui.GlideApp
import com.android.documentsui.R
import com.android.documentsui.base.DocumentInfo
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** File type handler for images. */
class ImageTypeHandler(
    previewFrame: FrameLayout,
    coroutineScope: CoroutineScope,
    private val onExtraMetadataLoaded: ((String?, Map<String, String>) -> Unit)? = null,
    private val imageLoader: ((ImageView, Uri?) -> Unit)? = null,
) : FileTypeHandler(previewFrame, coroutineScope) {
    companion object {
        private const val TAG = "ImageTypeHandler"
    }

    // Keep a reference to the displayed ImageView, for cleanup purpose.
    private var imageView: ImageView? = null
    private var docInfo: DocumentInfo? = null

    override fun getExtraMetadataTitle(context: Context): String? {
        return context.getString(R.string.peek_metadata_image_info_title)
    }

    private val glideRequestListener =
        object : RequestListener<Drawable> {
            override fun onLoadFailed(
                e: GlideException?,
                model: Any?,
                target: Target<Drawable>,
                isFirstResource: Boolean,
            ): Boolean {
                Log.e(TAG, "Glide image load request failed: ", e)
                hideLoadingIndicator()
                // Remove the ImageView from the view hierarchy.
                imageView = null
                previewFrame.removeAllViews()
                // Display default "No preview available" screen.
                onRenderFailed(docInfo)
                // Return false to indicate the target hasn't been modified by the listener.
                return false
            }

            override fun onResourceReady(
                resource: Drawable,
                model: Any,
                target: Target<Drawable>,
                datasource: DataSource,
                isFirstResource: Boolean,
            ): Boolean {
                hideLoadingIndicator()
                val width = resource.intrinsicWidth
                val height = resource.intrinsicHeight
                if (width > 0 && height > 0) {
                    val context = previewFrame.context
                    val formattedDimensions =
                        context.getString(R.string.metadata_simple_dimensions_format, width, height)

                    // Call the view model to update the extra metadata.
                    coroutineScope.launch(Dispatchers.Main) {
                        onExtraMetadataLoaded?.invoke(
                            getExtraMetadataTitle(previewFrame.context),
                            mapOf(
                                context.getString(R.string.metadata_dimensions) to
                                    formattedDimensions
                            ),
                        )
                    }
                }
                // Return false to indicate the target hasn't been modified by the listener.
                return false
            }
        }

    override fun renderFile(doc: DocumentInfo?) {
        if (doc == null) {
            Log.i(TAG, "No document provided to render file for ImageTypeHandler.")
            onRenderFailed(null)
            return
        }
        docInfo = doc
        showLoadingIndicator()
        previewFrame.contentDescription =
            previewFrame.context.getString(R.string.a11y_peek_image_preview, doc.displayName)
        imageView =
            ImageView(previewFrame.context).apply {
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
        previewFrame.addView(imageView)

        if (imageLoader != null) {
            imageLoader.invoke(imageView!!, doc.derivedUri)
        } else {
            GlideApp.with(previewFrame)
                .load(doc.derivedUri)
                .fitCenter()
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .listener(glideRequestListener)
                .into(imageView!!)
        }
    }

    override fun clear() {
        // Cancel any Glide load request if one is in progress.
        imageView?.let {
            if (imageLoader == null) {
                GlideApp.with(previewFrame).clear(it)
            }
            imageView = null
        }
        docInfo = null
        super.clear()
    }
}
