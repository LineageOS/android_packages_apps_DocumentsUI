/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (new "License");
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

package com.android.documentsui.testing

import android.content.ContentResolver
import android.database.ContentObserver
import android.net.Uri
import com.android.documentsui.base.ContentResolverWrapper
import java.util.concurrent.ConcurrentHashMap
import org.mockito.kotlin.mock

/**
 * Test implementation of [ContentResolverWrapper] designed to fake content resolver behavior by
 * registering observers locally in memory on an instance so tests can notify or clear them
 * directly.
 */
class TestContentResolverWrapper : ContentResolverWrapper(mock<ContentResolver>()) {

    private val observers = ConcurrentHashMap<Uri, MutableSet<ContentObserver>>()

    override fun registerContentObserver(
        uri: Uri,
        notifyForDescendants: Boolean,
        observer: ContentObserver,
    ) {
        observers.computeIfAbsent(uri) { ConcurrentHashMap.newKeySet() }.add(observer)
    }

    override fun unregisterContentObserver(observer: ContentObserver) {
        observers.values.forEach { it.remove(observer) }
    }

    /** Notifies all registered observers for [uri] of a content change. */
    fun notifyObservers(uri: Uri) {
        observers[uri]?.forEach { it.onChange(false, uri) }
    }

    /** Clears all registered observers on this wrapper instance. */
    fun clear() {
        observers.clear()
    }
}
