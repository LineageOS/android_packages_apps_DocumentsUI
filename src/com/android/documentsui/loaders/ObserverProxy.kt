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

package com.android.documentsui.loaders

import android.database.ContentObserver
import android.net.Uri
import com.android.documentsui.LockingContentObserver

/**
 * A proxy [ContentObserver] that wraps a target observer.
 *
 * In Android, `ContentResolver.unregisterContentObserver` unregisters the passed [ContentObserver]
 * instance across all URIs it is registered to. If delivered and in-flight cursors shared the exact
 * same observer instance while registered on different URIs, unregistering the delivered cursor
 * would also strip the observer from the active in-flight URI. By wrapping each target in a unique
 * [ObserverProxy] instance, we can unregister one target without affecting any others.
 *
 * We must use the same Handler as the target [LockingContentObserver] in order to keep the same
 * sequence of notification events. When [ContentService] delivers a change notification across IPC
 * on a Binder thread, [ContentObserver.dispatchChange] posts the callback to the Handler passed to
 * [super]. By passing [target.handler] to [ContentObserver], this proxy posts notifications to the
 * main UI thread before invoking [onChange], ensuring that loader restarts occur safely on the main
 * thread.
 */
class ObserverProxy(val target: LockingContentObserver) : ContentObserver(target.handler) {
    override fun onChange(selfChange: Boolean) {
        target.onChange(selfChange)
    }

    override fun onChange(selfChange: Boolean, uri: Uri?) {
        target.onChange(selfChange, uri)
    }
}
