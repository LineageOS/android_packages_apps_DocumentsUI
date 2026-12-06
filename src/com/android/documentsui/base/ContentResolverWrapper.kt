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

package com.android.documentsui.base

import android.content.ContentResolver
import android.database.ContentObserver
import android.net.Uri

/**
 * A thin wrapper around [ContentResolver] to delegate content observer registrations.
 *
 * Because the registration methods on the framework [ContentResolver] class are `final`, they
 * cannot be mocked using Mockito directly during unit tests. Wrapping [ContentResolver] inside this
 * open class allows production loaders and managers to register and unregister observers against
 * the framework resolver while allowing unit tests to inject mock instances or specialized test
 * wrappers, such as [com.android.documentsui.testing.TestContentResolverWrapper], to verify
 * registration calls and simulate provider notifications without invoking the real
 * [ContentResolver].
 *
 * Typical usage in a production manager or loader:
 * ```kotlin
 * class MyLoader(
 *     context: Context,
 *     private val resolverWrapper: ContentResolverWrapper = ContentResolverWrapper(context.contentResolver),
 * ) {
 *     fun register(uri: Uri, observer: ContentObserver) {
 *         resolverWrapper.registerContentObserver(uri, true, observer)
 *     }
 * }
 * ```
 */
open class ContentResolverWrapper(private val resolver: ContentResolver) {
    open fun registerContentObserver(
        uri: Uri,
        notifyForDescendants: Boolean,
        observer: ContentObserver,
    ) {
        resolver.registerContentObserver(uri, notifyForDescendants, observer)
    }

    open fun unregisterContentObserver(observer: ContentObserver) {
        resolver.unregisterContentObserver(observer)
    }
}
