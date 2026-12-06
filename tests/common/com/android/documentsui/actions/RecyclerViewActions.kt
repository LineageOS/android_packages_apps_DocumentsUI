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
import android.view.ViewTreeObserver.OnGlobalLayoutListener
import androidx.recyclerview.widget.RecyclerView
import androidx.test.espresso.IdlingRegistry
import androidx.test.espresso.IdlingResource
import androidx.test.espresso.IdlingResource.ResourceCallback
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.contrib.RecyclerViewActions
import org.hamcrest.Matcher

/**
 * A wrapper around RecyclerViewActions.actionOnItem.
 *
 * <p>This registers a RecyclerViewIdlingResource to make sure Espresso waits after
 * RecyclerViewActions.scrollTo() for RecyclerView to finish scrolling and do a layout pass. Without
 * the IdlingResource, Espresso can run into errors when it tries to click on items that don't exist
 * yet.
 */
class ActionOnRecyclerViewItem(itemMatcher: Matcher<View>, action: ViewAction) : ViewAction {
    private val actionOnItem =
        RecyclerViewActions.actionOnItem<RecyclerView.ViewHolder>(itemMatcher, action)

    override fun getConstraints(): Matcher<View> = actionOnItem.constraints

    override fun getDescription(): String = actionOnItem.description

    override fun perform(uiController: UiController, view: View) {
        val recyclerView = view as RecyclerView
        val idlingRes = RecyclerViewIdlingResource(recyclerView)
        IdlingRegistry.getInstance().register(idlingRes)
        try {
            actionOnItem.perform(uiController, view)
        } finally {
            IdlingRegistry.getInstance().unregister(idlingRes)
            idlingRes.unregisterListeners()
        }
    }
}

/**
 * Espresso IdlingResource to wait for RecyclerView to become fully idle.
 *
 * <p>It's important to make sure the RecyclerView is fully idle before trying to click on the
 * items. There are two things to watch out for:
 * * Any scrolling animation: Espresso actions calculate item location then send click events. If
 *   the position of the item is changing, the click is not going to work.
 * * If the item is fully rendered: After scrolling to the item position, RecyclerView does a layout
 *   pass to inflate the ViewHolder. Trying to click before that will get you an error.
 *
 * <p>To make sure we're notified about either property changing, we register both a scroll listener
 * and a global layout listener (triggers when new ViewHolders are rendered).
 */
internal class RecyclerViewIdlingResource(private val recyclerView: RecyclerView) : IdlingResource {
    private var callback: ResourceCallback? = null

    private val scrollListener =
        object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                checkIdle()
            }
        }

    private val layoutListener = OnGlobalLayoutListener { checkIdle() }

    init {
        recyclerView.addOnScrollListener(scrollListener)
        recyclerView.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
    }

    fun unregisterListeners() {
        recyclerView.removeOnScrollListener(scrollListener)
        if (recyclerView.viewTreeObserver.isAlive) {
            recyclerView.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
        }
    }

    override fun getName(): String {
        return "RecyclerViewIdlingResource"
    }

    override fun isIdleNow(): Boolean {
        return checkIdle()
    }

    private fun checkIdle(): Boolean {
        val isIdle =
            !recyclerView.hasPendingAdapterUpdates() &&
                !recyclerView.isAnimating &&
                !recyclerView.isComputingLayout &&
                !recyclerView.isLayoutRequested &&
                recyclerView.scrollState == RecyclerView.SCROLL_STATE_IDLE
        if (isIdle) {
            callback?.onTransitionToIdle()
        }
        return isIdle
    }

    override fun registerIdleTransitionCallback(callback: ResourceCallback) {
        this.callback = callback
    }
}
