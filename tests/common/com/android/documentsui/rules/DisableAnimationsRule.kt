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
package com.android.documentsui.rules

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.io.IOException
import org.junit.rules.ExternalResource

/**
 * Rule that temporarily disables system window and transition animations during test execution to
 * prevent UI Automator click race conditions with window transitions.
 */
class DisableAnimationsRule : ExternalResource() {

    private var initialWindowAnimationScale: String? = null
    private var initialTransitionAnimationScale: String? = null
    private var initialAnimatorDurationScale: String? = null

    override fun before() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        try {
            initialWindowAnimationScale =
                device.executeShellCommand("settings get global window_animation_scale").trimEnd()
            initialTransitionAnimationScale =
                device
                    .executeShellCommand("settings get global transition_animation_scale")
                    .trimEnd()
            initialAnimatorDurationScale =
                device.executeShellCommand("settings get global animator_duration_scale").trimEnd()
            device.executeShellCommand("settings put global window_animation_scale 0")
            device.executeShellCommand("settings put global transition_animation_scale 0")
            device.executeShellCommand("settings put global animator_duration_scale 0")
        } catch (e: IOException) {
            // Ignore if shell command fails
        }
    }

    override fun after() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        try {
            if (initialWindowAnimationScale != null) {
                device.executeShellCommand(
                    "settings put global window_animation_scale $initialWindowAnimationScale"
                )
                initialWindowAnimationScale = null
            }
            if (initialTransitionAnimationScale != null) {
                device.executeShellCommand(
                    "settings put global transition_animation_scale $initialTransitionAnimationScale"
                )
                initialTransitionAnimationScale = null
            }
            if (initialAnimatorDurationScale != null) {
                device.executeShellCommand(
                    "settings put global animator_duration_scale $initialAnimatorDurationScale"
                )
                initialAnimatorDurationScale = null
            }
        } catch (e: IOException) {
            // Ignore if shell command fails
        }
    }
}
