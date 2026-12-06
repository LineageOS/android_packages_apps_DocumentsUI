/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (new "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, embodiment or technical
 * specifications, subject to standard licensing terms.
 */

package com.android.documentsui.loaders

import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.util.Log
import androidx.core.os.BundleCompat
import com.android.documentsui.LockingContentObserver
import com.android.documentsui.base.ContentResolverWrapper
import com.android.documentsui.base.SharedMinimal.DEBUG
import com.android.documentsui.base.UserId

/**
 * Encapsulates the state and logic for registering and unregistering a ContentObserver. It supports
 * overlapping registrations (observing both the old active cursor and a new pending cursor
 * concurrently) to prevent update gaps during reloading, and to ensure observation on the active
 * cursor is never interrupted if a new load is cancelled. All public lifecycle methods are
 * synchronized under an internal lock because different threads invoke them concurrently:
 * [onInFlight] is invoked on a background query worker thread, while [onDelivered], [onCanceled]
 * and [stopObservingAll] are invoked on the main UI thread.
 */
open class ObserverRegistrationManager(
    val observer: LockingContentObserver,
    var resolverWrapper: ContentResolverWrapper,
) {
    constructor(
        context: Context,
        userId: UserId,
        observer: LockingContentObserver,
    ) : this(observer, ContentResolverWrapper(userId.getContentResolver(context)))

    private val lock = Any()

    private var delivered: ObservationTarget? = null
    private var inFlight: ObservationTarget? = null

    /**
     * Called on a background query worker thread during loadInBackground when a new query produces
     * a cursor. Starts observing [cursor] and tracks it as the in-flight cursor.
     *
     * By default, we register a ContentObserver directly on [cursor]. If the provider supplies a
     * notification URI in cursor extras ([EXTRA_NOTIFICATION_URI]), we instead register on
     * ContentResolver to avoid ContentService's 10-second background notification delay penalty.
     * When DocsUI runs in the foreground, registering our observer directly on ContentResolver
     * guarantees immediate notification delivery.
     */
    open fun onInFlight(cursor: Cursor?) {
        if (cursor == null) {
            Log.w(TAG, "onInFlight: cursor is null.")
            return
        }
        val extras =
            try {
                cursor.extras
            } catch (e: Exception) {
                Log.e(TAG, "Failed to retrieve cursor extras; skipping observer registration.", e)
                return
            }

        synchronized(lock) {
            unobserve(inFlight)

            val uri = extras?.let {
                BundleCompat.getParcelable(it, EXTRA_NOTIFICATION_URI, Uri::class.java)
            }
            val proxy = ObserverProxy(observer)
            val target = ObservationTarget(cursor, uri, proxy)
            inFlight = target

            if (uri == null) {
                // By default, no URI is supplied in extras, so observe the cursor directly.
                debugLog(
                    "Registering observer directly on Cursor because no URI is supplied in extras"
                )
                cursor.registerContentObserver(proxy)
            } else {
                debugLog("Registering observer on ContentResolver specifically for: $uri")
                resolverWrapper.registerContentObserver(uri, true, proxy)
            }
        }
    }

    /**
     * Called on the main UI thread in deliverResult after UI receives the new result. Stops
     * observing the previous delivered cursor and promotes the in-flight cursor.
     */
    open fun onDelivered() {
        synchronized(lock) {
            // If there is no in-flight query (e.g. after a load was cancelled or when re-delivering
            // a cached cursor), delivered remains actively observed.
            if (inFlight == null) return
            debugLog("Unobserving previous delivered cursor")
            unobserve(delivered)

            delivered = inFlight
            inFlight = null
        }
    }

    /**
     * Called on the main UI thread when a load is cancelled. Unobserves the in-flight cursor while
     * keeping the previous delivered cursor observed.
     */
    open fun onCanceled() {
        synchronized(lock) {
            unobserve(inFlight)
            inFlight = null
        }
    }

    /** Returns true if [cursor] is currently being observed. */
    open fun isObserving(cursor: Cursor?): Boolean {
        if (cursor == null) return false
        synchronized(lock) {
            return delivered?.cursor == cursor || inFlight?.cursor == cursor
        }
    }

    /** Unregisters all active observers. Called on the main UI thread when the loader is reset. */
    open fun stopObservingAll() {
        synchronized(lock) {
            unobserve(delivered)
            unobserve(inFlight)

            delivered = null
            inFlight = null
        }
    }

    /** Unobserves [targetToUnobserve] if active. */
    private fun unobserve(targetToUnobserve: ObservationTarget?) {
        targetToUnobserve?.let {
            if (it.uri == null) {
                // Unregister observer directly from Cursor if no notification URI was present.
                it.cursor.tryUnregisterContentObserver(it.proxy)
            } else {
                resolverWrapper.unregisterContentObserver(it.proxy)
            }
        }
    }

    /**
     * Attempts to unregister [observer] from the cursor, catching [IllegalStateException] if it is
     * no longer registered.
     *
     * This is required because during `Loader.onReset()` (which calls [stopObservingAll]), the
     * loader closes its previous cursors before or while stopping observation. Closing an
     * `AbstractCursor` automatically clears all registered observers, so calling
     * `unregisterContentObserver` on an already-closed cursor throws [IllegalStateException].
     */
    private fun Cursor.tryUnregisterContentObserver(observer: ContentObserver) {
        try {
            unregisterContentObserver(observer)
        } catch (_: IllegalStateException) {
            // Expected during Loader.onReset().
        }
    }

    /**
     * Holds the observation state for an active target cursor and its optional notification URI,
     * along with the unique [ObserverProxy] instance registered to observe them.
     */
    private data class ObservationTarget(
        val cursor: Cursor,
        val uri: Uri?,
        val proxy: ContentObserver,
    )

    private fun myInstance(): String {
        return if (observer.tag != null && observer.tag.isNotEmpty()) " [${observer.tag}]"
        else " -no-tag- "
    }

    protected fun debugLog(message: String, e: Exception? = null) {
        if (DEBUG) {
            Log.d(TAG, "#${myInstance()}: $message", e)
        }
    }

    companion object {
        private const val TAG = "ObserverRegManager"
        // There is a copy of this constant in other providers that want to supply the URI. In
        // practice only the Drive provider supplies it.
        const val EXTRA_NOTIFICATION_URI = "com.android.documentsui.extra.NOTIFICATION_URI"
    }
}
