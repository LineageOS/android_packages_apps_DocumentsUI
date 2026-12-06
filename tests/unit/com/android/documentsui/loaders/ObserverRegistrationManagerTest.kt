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

package com.android.documentsui.loaders

import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.documentsui.ContentLock
import com.android.documentsui.LockingContentObserver
import com.android.documentsui.base.ContentResolverWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@RunWith(AndroidJUnit4::class)
@SmallTest
class ObserverRegistrationManagerTest {

    private val testUri1 = Uri.parse("content://com.android.test/folder1")
    private val testUri2 = Uri.parse("content://com.android.test/folder2")

    private fun withObserverManager(
        block: (ObserverRegistrationManager, ContentResolverWrapper, LockingContentObserver) -> Unit
    ) {
        val mockResolverWrapper: ContentResolverWrapper = mock()
        val lock = ContentLock()
        val observer = LockingContentObserver(lock) {}
        val manager = ObserverRegistrationManager(observer, mockResolverWrapper)
        try {
            block(manager, mockResolverWrapper, observer)
        } finally {
            manager.stopObservingAll()
        }
    }

    private fun createMockCursor(notificationUri: Uri? = null): Cursor {
        val mockCursor = mock<Cursor>()
        val extras = notificationUri?.let {
            Bundle().apply { putParcelable(ObserverRegistrationManager.EXTRA_NOTIFICATION_URI, it) }
        }
        whenever(mockCursor.extras).thenReturn(extras)
        return mockCursor
    }

    /**
     * Verifies that an [ObserverProxy] was registered on [mockResolverWrapper] for the given [uri],
     * asserts that the captured proxy wraps [observer], and returns the registered [ObserverProxy].
     */
    private fun verifyResolverRegistration(
        mockResolverWrapper: ContentResolverWrapper,
        observer: LockingContentObserver,
        uri: Uri,
        times: Int = 1,
    ): ObserverProxy {
        val captor = argumentCaptor<ContentObserver>()
        verify(mockResolverWrapper, times(times))
            .registerContentObserver(eq(uri), eq(true), captor.capture())
        val proxyObserver = captor.lastValue as ObserverProxy
        assertEquals(observer, proxyObserver.target)
        return proxyObserver
    }

    /**
     * Verifies that an [ObserverProxy] was registered on [cursor], asserts that the captured proxy
     * wraps [observer], and returns the registered [ObserverProxy].
     */
    private fun verifyCursorRegistration(
        cursor: Cursor,
        observer: LockingContentObserver,
        times: Int = 1,
    ): ObserverProxy {
        val captor = argumentCaptor<ContentObserver>()
        verify(cursor, times(times)).registerContentObserver(captor.capture())
        val proxyObserver = captor.lastValue as ObserverProxy
        assertEquals(observer, proxyObserver.target)
        return proxyObserver
    }

    @Test
    fun onInFlight_withNotificationUri_registersOnContentResolver() =
        withObserverManager { manager, mockResolver, observer ->
            val mockCursor = createMockCursor(testUri1)

            manager.onInFlight(mockCursor)

            verifyResolverRegistration(mockResolver, observer, testUri1)
            verify(mockCursor, never()).registerContentObserver(any())
        }

    @Test
    fun onInFlight_withoutNotificationUri_registersOnCursor() =
        withObserverManager { manager, mockResolver, observer ->
            val mockCursor = createMockCursor(null)

            manager.onInFlight(mockCursor)

            verifyCursorRegistration(mockCursor, observer)
            verify(mockResolver, never()).registerContentObserver(any(), anyBoolean(), any())
        }

    @Test
    fun onInFlight_nullCursor_doesNotCrash() = withObserverManager { manager, mockResolver, _ ->
        // Verify that passing a null cursor succeeds without throwing an exception.
        val result = runCatching { manager.onInFlight(null) }

        assertTrue(result.isSuccess)
        verify(mockResolver, never()).registerContentObserver(any(), anyBoolean(), any())
    }

    @Test
    fun onInFlight_cursorExtrasThrowsException_skipsObserverRegistration() =
        withObserverManager { manager, mockResolver, _ ->
            val mockCursor = mock<Cursor>()
            whenever(mockCursor.extras).thenThrow(RuntimeException("DeadObjectException"))

            manager.onInFlight(mockCursor)

            verify(mockResolver, never()).registerContentObserver(any(), any(), any())
            verify(mockCursor, never()).registerContentObserver(any())
        }

    @Test
    fun onInFlight_sameCursor_createsDistinctProxyObservers() =
        withObserverManager { manager, mockResolver, observer ->
            val mockCursor = createMockCursor(testUri1)

            manager.onInFlight(mockCursor)
            val proxyObserver1 =
                verifyResolverRegistration(mockResolver, observer, testUri1, times = 1)

            manager.onInFlight(mockCursor)
            val proxyObserver2 =
                verifyResolverRegistration(mockResolver, observer, testUri1, times = 2)

            // Each call to onInFlight creates a separate proxy observer instance even for the same
            // cursor.
            assertNotEquals(proxyObserver1, proxyObserver2)
        }

    @Test
    fun onInFlight_multipleCalls_unregistersPreviousInFlightObserver() =
        withObserverManager { manager, mockResolver, observer ->
            val mockCursor1 = createMockCursor(testUri1)
            val mockCursor2 = createMockCursor(testUri2)

            manager.onInFlight(mockCursor1)
            val proxyObserver1 = verifyResolverRegistration(mockResolver, observer, testUri1)

            // Next onInFlight call should unregister the previous one.
            manager.onInFlight(mockCursor2)
            val proxyObserver2 = verifyResolverRegistration(mockResolver, observer, testUri2)

            verify(mockResolver).unregisterContentObserver(proxyObserver1)
            verify(mockResolver, never()).unregisterContentObserver(proxyObserver2)
        }

    @Test
    fun onInFlight_multipleCalls_withoutNotificationUri_unregistersPreviousInFlightObserver() =
        withObserverManager { manager, _, observer ->
            val mockCursor1 = createMockCursor(null)
            val mockCursor2 = createMockCursor(null)

            manager.onInFlight(mockCursor1)
            val proxyObserver1 = verifyCursorRegistration(mockCursor1, observer)

            // Next onInFlight call should unregister the previous one.
            manager.onInFlight(mockCursor2)
            val proxyObserver2 = verifyCursorRegistration(mockCursor2, observer)

            verify(mockCursor1).unregisterContentObserver(proxyObserver1)
            verify(mockCursor2, never()).unregisterContentObserver(proxyObserver2)
        }

    @Test
    fun onDelivered_unregistersPreviousObserver() =
        withObserverManager { manager, mockResolver, observer ->
            val mockCursor1 = createMockCursor(testUri1)
            val mockCursor2 = createMockCursor(testUri2)

            // Deliver cursor 1.
            manager.onInFlight(mockCursor1)
            manager.onDelivered()
            val proxyObserver1 = verifyResolverRegistration(mockResolver, observer, testUri1)

            // Deliver cursor 2.
            manager.onInFlight(mockCursor2)
            val proxyObserver2 =
                verifyResolverRegistration(mockResolver, observer, testUri2, times = 1)
            manager.onDelivered()

            // Unregisters the previous delivered observer while keeping the new observer
            // registered.
            verify(mockResolver).unregisterContentObserver(proxyObserver1)
            verify(mockResolver, never()).unregisterContentObserver(proxyObserver2)
        }

    @Test
    fun onDelivered_withoutNotificationUri_unregistersPreviousObserver() =
        withObserverManager { manager, _, observer ->
            val mockCursor1 = createMockCursor(null)
            val mockCursor2 = createMockCursor(testUri1)

            // Deliver cursor 1 without a notification URI.
            manager.onInFlight(mockCursor1)
            val proxyObserver1 = verifyCursorRegistration(mockCursor1, observer)
            manager.onDelivered()

            // Deliver cursor 2.
            manager.onInFlight(mockCursor2)
            manager.onDelivered()

            // Unregisters the previous observer directly from the cursor.
            verify(mockCursor1).unregisterContentObserver(proxyObserver1)
        }

    @Test
    fun onDelivered_withoutInFlight_keepsPreviousObserverRegistered() =
        withObserverManager { manager, _, observer ->
            val mockCursor1 = createMockCursor(null)

            // Deliver cursor 1 without a notification URI.
            manager.onInFlight(mockCursor1)
            verifyCursorRegistration(mockCursor1, observer)
            manager.onDelivered()

            // Calling onDelivered without a new in-flight query keeps the previous observer
            // registered.
            manager.onDelivered()

            verify(mockCursor1, never()).unregisterContentObserver(any())
        }

    @Test
    fun onCanceled_unregistersInFlightObserver_keepsPreviousObserverRegistered() =
        withObserverManager { manager, mockResolver, observer ->
            val mockCursor1 = createMockCursor(testUri1)
            val mockCursor2 = createMockCursor(testUri2)

            // Deliver cursor 1.
            manager.onInFlight(mockCursor1)
            manager.onDelivered()
            val proxyObserver1 = verifyResolverRegistration(mockResolver, observer, testUri1)

            // Start in-flight query for cursor 2.
            manager.onInFlight(mockCursor2)
            val proxyObserver2 =
                verifyResolverRegistration(mockResolver, observer, testUri2, times = 1)

            // Cancel the in-flight query.
            manager.onCanceled()

            // In-flight observer is unregistered, delivered observer remains registered.
            verify(mockResolver).unregisterContentObserver(proxyObserver2)
            verify(mockResolver, never()).unregisterContentObserver(proxyObserver1)
        }

    @Test
    fun onDelivered_afterCancellation_keepsPreviousObserverRegistered() =
        withObserverManager { manager, mockResolver, observer ->
            val mockCursor1 = createMockCursor(testUri1)
            val mockCursor2 = createMockCursor(testUri2)

            // Deliver cursor 1.
            manager.onInFlight(mockCursor1)
            manager.onDelivered()
            val proxyObserver1 = verifyResolverRegistration(mockResolver, observer, testUri1)

            // Start in-flight query for cursor 2.
            manager.onInFlight(mockCursor2)
            val proxyObserver2 =
                verifyResolverRegistration(mockResolver, observer, testUri2, times = 1)

            // Cancel the in-flight query.
            manager.onCanceled()
            verify(mockResolver).unregisterContentObserver(proxyObserver2)

            // Calling onDelivered after cancellation (e.g. re-delivering cached results on
            // startLoading()) does not unregister the delivered observer.
            manager.onDelivered()

            verify(mockResolver, never()).unregisterContentObserver(proxyObserver1)
        }

    @Test
    fun stopObservingAll_clearsAllRegistrations() =
        withObserverManager { manager, mockResolver, observer ->
            val mockUriCursor = createMockCursor(testUri1)
            val mockDirectCursor = createMockCursor(null)

            manager.onInFlight(mockUriCursor)
            val proxyObserver1 = verifyResolverRegistration(mockResolver, observer, testUri1)
            manager.onDelivered()

            manager.onInFlight(mockDirectCursor)
            val proxyObserver2 = verifyCursorRegistration(mockDirectCursor, observer)

            manager.stopObservingAll()

            // Unregisters all active observers across ContentResolver and direct cursors.
            verify(mockResolver).unregisterContentObserver(proxyObserver1)
            verify(mockDirectCursor).unregisterContentObserver(proxyObserver2)
        }

    @Test
    fun isObserving_tracksActiveInFlightAndDeliveredCursors() =
        withObserverManager { manager, _, _ ->
            val mockCursor1 = createMockCursor(null)
            val mockCursor2 = createMockCursor(null)

            assertTrue(!manager.isObserving(mockCursor1))
            assertTrue(!manager.isObserving(mockCursor2))

            // First pass: cursor 1 in flight -> delivered.
            manager.onInFlight(mockCursor1)
            assertTrue(manager.isObserving(mockCursor1))

            manager.onDelivered()
            assertTrue(manager.isObserving(mockCursor1))

            // Second pass: cursor 2 in flight (both active during overlap).
            manager.onInFlight(mockCursor2)
            assertTrue(manager.isObserving(mockCursor1))
            assertTrue(manager.isObserving(mockCursor2))

            // Second onDelivered: cursor 1 unobserved, cursor 2 promoted to delivered.
            manager.onDelivered()
            assertTrue(!manager.isObserving(mockCursor1))
            assertTrue(manager.isObserving(mockCursor2))

            // Loader reset: all unobserved.
            manager.stopObservingAll()
            assertTrue(!manager.isObserving(mockCursor1))
            assertTrue(!manager.isObserving(mockCursor2))
        }

    @Test
    fun observerProxy_forwardsOnChangeWithAndWithoutUri() = withObserverManager { _, _, _ ->
        val mockObserver = mock<LockingContentObserver>()
        val proxy = ObserverProxy(mockObserver)

        proxy.onChange(true)
        verify(mockObserver).onChange(true)

        val uri = Uri.parse("content://test")
        proxy.onChange(false, uri)
        verify(mockObserver).onChange(false, uri)
    }
}
