/*
 * Copyright (C) 2025 The Android Open Source Project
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

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import com.android.documentsui.flags.Flags
import com.android.documentsui.rules.OverrideFlagsRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Captor
import org.mockito.Mock
import org.mockito.Mockito.reset
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule

@RunWith(AndroidJUnit4::class)
@SmallTest
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
@EnableFlags(Flags.FLAG_CLOUD_FEATURES, Flags.FLAG_USE_MATERIAL3)
class NetworkMonitorTest {

    @get:Rule val checkFlags = DeviceFlagsValueProvider.createCheckFlagsRule()
    @get:Rule val overrideFlagsRule = OverrideFlagsRule()
    @get:Rule val mockitoRule: MockitoRule = MockitoJUnit.rule()

    @Mock private lateinit var context: Context
    @Mock private lateinit var applicationContext: Context
    @Mock private lateinit var connectivityManager: ConnectivityManager
    @Mock private lateinit var activeNetwork: android.net.Network
    @Mock private lateinit var handler: HandlerWrapper
    @Mock private lateinit var listener: NetworkMonitor.NetworkListener

    @Captor private lateinit var captor: ArgumentCaptor<Runnable>

    // Use an empty NetworkCapabilities because we can't mock NetworkCapabilities. It will be
    // ignored as the test isCurrentlyConnectedFunction is used instead.
    private val capabilities = NetworkCapabilities()

    @Before
    fun setUp() {
        reset(applicationContext) // Reset the mock
        `when`(context.applicationContext).thenReturn(applicationContext)
        `when`(applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE))
            .thenReturn(connectivityManager)
        `when`(connectivityManager.activeNetwork).thenReturn(activeNetwork)
        `when`(connectivityManager.getNetworkCapabilities(any())).thenReturn(capabilities)
    }

    @Test
    fun testCreate_connectivityManager_isNull() {
        // Return null instead of a ConnectivityManager.
        `when`(applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE)).thenReturn(null)
        // There should be no crash.
        val networkMonitor = NetworkMonitor.create(context)
        assertFalse(networkMonitor.isOnline)
    }

    @Test
    fun testCreate_network_isNull() {
        // Return null instead of a Network.
        `when`(connectivityManager.activeNetwork).thenReturn(null)
        // There should be no crash.
        val networkMonitor = NetworkMonitor.create(context)
        assertFalse(networkMonitor.isOnline)
    }

    @Test
    fun testCreate_registersCallbackAndGetsOnlineStatus() {
        // Set online.
        val isCurrentlyConnectedFunction: (NetworkCapabilities) -> Boolean = { _ -> true }

        val networkMonitor =
            NetworkMonitor.create(context, isCurrentlyConnectedFunction) as NetworkMonitorImpl
        verify(connectivityManager).registerDefaultNetworkCallback(networkMonitor.networkCallback)
        assertTrue(networkMonitor.isOnline)
    }

    @Test
    fun testCreate_registersCallbackAndGetsOfflineStatus() {
        // Set offline.
        val isCurrentlyConnectedFunction: (NetworkCapabilities) -> Boolean = { _ -> false }

        val networkMonitor =
            NetworkMonitor.create(context, isCurrentlyConnectedFunction) as NetworkMonitorImpl

        verify(connectivityManager).registerDefaultNetworkCallback(networkMonitor.networkCallback)
        assertFalse(networkMonitor.isOnline)
    }

    @Test
    fun testTeardown_unregistersCallback() {
        val networkMonitor = NetworkMonitor.create(context, { _ -> true }) as NetworkMonitorImpl
        networkMonitor.teardown()
        verify(connectivityManager).unregisterNetworkCallback(networkMonitor.networkCallback)
    }

    @Test
    fun testAddNetworkListener_callsListener() {
        // Set online.
        val networkMonitor = NetworkMonitorImpl(context, { _ -> true }, handler = handler)
        networkMonitor.isOnline = true

        // Register listener and release initial posted notification.
        networkMonitor.addNetworkListener(listener)
        assertAndRunPostedRunnable()

        // Ensure that the listener is called with the current state (true).
        verify(listener).onNetworkStateChanged(true)
    }

    @Test
    fun testCallback_onCapabilitiesChanged_callsListeners() {
        // Set offline initially.
        var isOnline = false
        val isCurrentlyConnectedFunction: (NetworkCapabilities) -> Boolean = { _ -> isOnline }

        val networkMonitor =
            NetworkMonitorImpl(context, isCurrentlyConnectedFunction, handler = handler)

        // Register listener and release initial posted notification.
        networkMonitor.addNetworkListener(listener)
        assertAndRunPostedRunnable()

        // Verify initial sync notification (offline).
        verify(listener).onNetworkStateChanged(false)

        // Set online.
        isOnline = true

        // Call onCapabilitiesChanged method.
        networkMonitor.networkCallback.onCapabilitiesChanged(activeNetwork, capabilities)
        assertAndRunPostedRunnable()

        // Check that that status is online.
        assertTrue(networkMonitor.isOnline)
        // Ensure that the listener is notified of the change.
        verify(listener).onNetworkStateChanged(true)
    }

    @Test
    fun testCallback_onLost_callsListeners() {
        // Set online.
        val networkMonitor = NetworkMonitorImpl(context, { _ -> true }, handler = handler)
        networkMonitor.isOnline = true

        // Register listener and release initial posted notification.
        networkMonitor.addNetworkListener(listener)
        assertAndRunPostedRunnable()

        // Verify initial sync notification (online).
        verify(listener).onNetworkStateChanged(true)

        // Call onLost method.
        networkMonitor.networkCallback.onLost(activeNetwork)
        assertAndRunPostedRunnable()

        // Check that that status is offline.
        assertFalse(networkMonitor.isOnline)
        // Ensure that the listener is notified of the change.
        verify(listener).onNetworkStateChanged(false)
    }

    @Test
    fun testOnStateChanged_ignoresUnchangedState() {
        // Set offline.
        val networkMonitor = NetworkMonitorImpl(context, { _ -> false }, handler = handler)
        networkMonitor.isOnline = false

        // Register listener and release initial posted notification.
        networkMonitor.addNetworkListener(listener)
        assertAndRunPostedRunnable()

        // Verify initial sync notification (offline).
        verify(listener).onNetworkStateChanged(false)

        // Call onStateChanged with same state (false).
        networkMonitor.onStateChanged(false)
        assertAndRunPostedRunnable()

        // Check that the status is still offline.
        assertFalse(networkMonitor.isOnline)

        // Ensure that the listener was only called once (the initial registration call).
        verify(listener, times(1)).onNetworkStateChanged(any(Boolean::class.java))
    }

    /** Captures and synchronously runs a [Runnable] posted to the [handler]. */
    private fun assertAndRunPostedRunnable() {
        verify(handler).post(captor.capture())
        val r = captor.value
        reset(handler)
        r.run()
    }
}
