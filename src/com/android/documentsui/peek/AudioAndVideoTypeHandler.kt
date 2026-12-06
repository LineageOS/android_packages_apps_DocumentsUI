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
import android.text.format.DateUtils
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.FrameLayout.LayoutParams
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.android.documentsui.R
import com.android.documentsui.base.DocumentInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** File type handler for audio and video contents. */
class AudioAndVideoTypeHandler(
    previewFrame: FrameLayout,
    coroutineScope: CoroutineScope,
    private val onExtraMetadataLoaded: ((String?, Map<String, String>) -> Unit)? = null,
    private val playerFactory: ((Context) -> Player)? = null,
) : FileTypeHandler(previewFrame, coroutineScope) {
    companion object {
        private const val TAG = "AudioVideoTypeHandler"
    }

    var player: Player? = null
    private var docInfo: DocumentInfo? = null

    override fun getExtraMetadataTitle(context: Context): String? {
        val mime = docInfo?.mimeType ?: return null
        return if (mime.startsWith("audio/")) {
            context.getString(R.string.peek_metadata_audio_info_title)
        } else {
            context.getString(R.string.peek_metadata_video_info_title)
        }
    }

    private val playerListener =
        object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Log.e(TAG, "ExoPlayer Error: ${error.message}")
                hideLoadingIndicator()
                clear()
                onRenderFailed(docInfo)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    hideLoadingIndicator()
                    val p = player ?: return
                    val durationMs = p.duration
                    val videoSize = p.videoSize
                    val context = previewFrame.context
                    val metadata = LinkedHashMap<String, String>()

                    if (durationMs > 0) {
                        val durationSeconds = durationMs / 1000
                        metadata[context.getString(R.string.metadata_duration)] =
                            DateUtils.formatElapsedTime(durationSeconds)
                    }

                    if (videoSize.width > 0 && videoSize.height > 0) {
                        metadata[context.getString(R.string.metadata_dimensions)] =
                            context.getString(
                                R.string.metadata_simple_dimensions_format,
                                videoSize.width,
                                videoSize.height,
                            )
                    }

                    if (metadata.isNotEmpty()) {
                        // Call the view model to update the extra metadata.
                        coroutineScope.launch(Dispatchers.Main) {
                            onExtraMetadataLoaded?.invoke(
                                getExtraMetadataTitle(previewFrame.context),
                                metadata,
                            )
                        }
                    }
                }
            }
        }

    override fun renderFile(doc: DocumentInfo?) {
        if (doc == null) {
            Log.i(TAG, "No document provided to render file for AudioAndVideoTypeHandler.")
            onRenderFailed(null)
            return
        }
        docInfo = doc
        showLoadingIndicator()
        previewFrame.contentDescription =
            previewFrame.context.getString(R.string.a11y_peek_video_preview, doc.displayName)
        val playerView =
            PlayerView(previewFrame.context).apply {
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                setControllerVisibilityListener(
                    PlayerView.ControllerVisibilityListener { visibility ->
                        if (visibility == View.VISIBLE) {
                            post {
                                // The preview frame descendant focusability initially blocks all
                                // child views from being focusable. Because of this, the
                                // PlayerView controls will never take focus initially and the
                                // focus will be given to the preview frame as required. However,
                                // the player controls should still be focusable eventually during
                                // tab stops. So restore focusability to the player controls.
                                previewFrame.descendantFocusability =
                                    ViewGroup.FOCUS_BEFORE_DESCENDANTS
                            }
                        }
                    }
                )
            }

        previewFrame.addView(playerView)

        val createdPlayer =
            playerFactory?.invoke(previewFrame.context)
                ?: ExoPlayer.Builder(previewFrame.context).build()
        player = createdPlayer
        createdPlayer.setMediaItem(MediaItem.fromUri(doc.derivedUri))

        createdPlayer.addListener(playerListener)
        playerView.player = createdPlayer
        createdPlayer.prepare()
        createdPlayer.playWhenReady = true
    }

    override fun clear() {
        // Stop the player and release its internal resources.
        player?.let {
            it.release()
            player = null
        }
        docInfo = null
        super.clear()
    }
}
