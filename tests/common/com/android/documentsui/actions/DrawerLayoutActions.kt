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
import androidx.drawerlayout.widget.DrawerLayout
import androidx.drawerlayout.widget.DrawerLayout.SimpleDrawerListener
import androidx.test.espresso.IdlingRegistry
import androidx.test.espresso.IdlingResource
import androidx.test.espresso.IdlingResource.ResourceCallback
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.contrib.DrawerActions
import androidx.test.espresso.matcher.ViewMatchers
import org.hamcrest.Matcher

/** Opens the drawer and waits for it to be fully open. */
class OpenDrawer : ViewAction {
    override fun getDescription(): String {
        return "opening drawer and waiting for it to be open"
    }

    override fun getConstraints(): Matcher<View> {
        return ViewMatchers.isAssignableFrom(DrawerLayout::class.java)
    }

    override fun perform(uiController: UiController, view: View) {
        DrawerActions.open().perform(uiController, view)
        WaitForDrawerOpen().perform(uiController, view)
    }
}

/**
 * DrawerActions has no waitForOpen so we have to make our own.
 *
 * <p>Registers a drawer listener as an IdlingResource and waits for the onDrawerOpened event. If
 * the drawer is already open, it bypasses the listener and returns.
 */
class WaitForDrawerOpen : ViewAction {
    override fun getDescription(): String {
        return "waiting for drawer to open"
    }

    override fun getConstraints(): Matcher<View> {
        return ViewMatchers.isAssignableFrom(DrawerLayout::class.java)
    }

    override fun perform(uiController: UiController, view: View) {
        val drawer = view as DrawerLayout
        if (drawer.isOpen()) {
            return
        }

        val idlingRes = DrawerOpenedIdlingResource()
        drawer.addDrawerListener(idlingRes)
        IdlingRegistry.getInstance().register(idlingRes)
        uiController.loopMainThreadUntilIdle()
        drawer.removeDrawerListener(idlingRes)
        IdlingRegistry.getInstance().unregister(idlingRes)
    }
}

/** Espresso IdlingResource for to listen for onDrawerOpened event. */
internal class DrawerOpenedIdlingResource : SimpleDrawerListener(), IdlingResource {
    private var callback: ResourceCallback? = null
    private var isOpen = false

    override fun onDrawerOpened(view: View) {
        isOpen = true
        callback?.onTransitionToIdle()
    }

    override fun getName(): String {
        return "DrawerOpenedIdlingResource"
    }

    override fun isIdleNow(): Boolean {
        return isOpen
    }

    override fun registerIdleTransitionCallback(callback: ResourceCallback) {
        this.callback = callback
    }
}
