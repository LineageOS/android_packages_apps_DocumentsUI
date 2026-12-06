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

package com.android.documentsui.actions

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.test.espresso.PerformException
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.util.HumanReadables
import java.util.concurrent.TimeoutException
import org.hamcrest.Matcher

/** An action that waits until the RecyclerView's ItemAnimator finishes running all animations. */
class WaitForRecyclerViewAnimation(private val timeoutMs: Long = 2000L) : ViewAction {
    override fun getConstraints(): Matcher<View> {
        return isAssignableFrom(RecyclerView::class.java)
    }

    override fun getDescription(): String {
        return "wait up to ${timeoutMs}ms for RecyclerView ItemAnimator to finish"
    }

    override fun perform(uiController: UiController, view: View) {
        val recyclerView = view as RecyclerView
        val endTime = System.currentTimeMillis() + timeoutMs
        do {
            if (!recyclerView.isAnimating) {
                return
            }
            uiController.loopMainThreadForAtLeast(100L)
        } while (System.currentTimeMillis() < endTime)

        throw PerformException.Builder()
            .withActionDescription(description)
            .withCause(TimeoutException("Waited ${timeoutMs}ms for RecyclerView animation to end"))
            .withViewDescription(HumanReadables.describe(view))
            .build()
    }
}
