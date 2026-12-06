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

package com.android.documentsui.base

import android.os.Handler

/**
 * A thin wrapper around [Handler] to allow for easier testing. [Handler] methods like
 * [Handler.post] are final and cannot be mocked. This can be used in conjunction with an
 * [org.mockito.ArgumentCaptor] to capture and synchronously run tasks that would otherwise be
 * asynchronous.
 */
open class HandlerWrapper(private val handler: Handler) {
    open fun post(r: Runnable?) {
        r?.let { handler.post(it) }
    }

    open fun postDelayed(r: Runnable?, token: Any?, delayMillis: Long?) {
        if (r != null && token != null && delayMillis != null) {
            handler.postDelayed(r, token, delayMillis)
        }
    }

    open fun removeCallbacksAndMessages(token: Any?) {
        token?.let { handler.removeCallbacksAndMessages(it) }
    }
}
