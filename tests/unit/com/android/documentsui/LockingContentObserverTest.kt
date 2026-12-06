/*
 * Copyright 2026 The Android Open Source Project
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
package com.android.documentsui

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SmallTest
class LockingContentObserverTest {

    private var runCount: Int = 0

    @Test
    fun testPausing() {
        val lock = ContentLock()
        val observer = LockingContentObserver(lock) { ++runCount }

        // Post changes while not paused.
        observer.onChange(false)
        assertThat(runCount).isEqualTo(1)
        observer.onChange(false)
        assertThat(runCount).isEqualTo(2)

        // Pause the observer and verify that pausing it does not trigger extra notification.
        observer.setPaused(true)
        assertThat(runCount).isEqualTo(2)

        // While paused, multiple notifications are noted, but not posted.
        observer.onChange(false)
        observer.onChange(false)
        assertThat(runCount).isEqualTo(2)

        // Unpause the observer, and check that one extra notification has been posted.
        observer.setPaused(false)
        // Unpausing sends one notification for all suppressed notifications (2 above).
        assertThat(runCount).isEqualTo(3)

        // Unpause it again, and check that no extra notifications were generated.
        observer.setPaused(false)
        assertThat(runCount).isEqualTo(3)
    }

    @Test
    fun testLocked() {
        val lock = ContentLock()
        val observer = LockingContentObserver(lock) { ++runCount }

        lock(lock)
        observer.onChange(false)
        // Count should be 0 because lock is active.
        assertThat(runCount).isEqualTo(0)

        unlock(lock)
        // Now it should be 1.
        assertThat(runCount).isEqualTo(1)
    }

    @Test
    fun testMultipleOnChangeWhileLocked() {
        val lock = ContentLock()
        val observer = LockingContentObserver(lock) { ++runCount }

        lock(lock)
        observer.onChange(false)
        observer.onChange(false)
        observer.onChange(false)
        assertThat(runCount).isEqualTo(0)

        unlock(lock)
        // It should still be 1, because ContentLock only remembers the last one.
        assertThat(runCount).isEqualTo(1)
    }

    @Test
    fun testThreadSafety_concurrentChangesWhilePaused_triggersOnceOnUnpause() {
        val lock = ContentLock()
        val callbackCount = AtomicInteger(0)
        val observer = LockingContentObserver(lock) { callbackCount.incrementAndGet() }

        observer.setPaused(true)

        // Fire concurrent onChange events
        val threadCount = 100
        val executor = Executors.newFixedThreadPool(10)
        try {
            val latch = CountDownLatch(threadCount)

            for (i in 0 until threadCount) {
                executor.submit {
                    observer.onChange(false)
                    latch.countDown()
                }
            }

            // Wait for all threads to finish firing
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue()

            // Callbacks should be dropped/queued while paused
            assertThat(callbackCount.get()).isEqualTo(0)

            // Unpausing should trigger the pending requests exactly once
            observer.setPaused(false)
            assertThat(callbackCount.get()).isEqualTo(1)
        } finally {
            executor.shutdown()
        }
    }

    @Test
    fun testThreadSafety_concurrentUnpause_triggersPendingOnlyOnce() {
        val lock = ContentLock()
        val callbackCount = AtomicInteger(0)
        val observer = LockingContentObserver(lock) { callbackCount.incrementAndGet() }

        observer.setPaused(true)
        // State becomes PAUSED_WITH_PENDING
        observer.onChange(false)

        // Fire concurrent setPaused(false)
        runConcurrently(100) { observer.setPaused(false) }

        // The pending request should be triggered exactly once by the first thread that unpaused
        assertThat(callbackCount.get()).isEqualTo(1)
    }

    @Test
    fun testThreadSafety_concurrentPause_maintainsState() {
        val lock = ContentLock()
        val callbackCount = AtomicInteger(0)
        val observer = LockingContentObserver(lock) { callbackCount.incrementAndGet() }

        // Fire concurrent setPaused(true)
        runConcurrently(100) { observer.setPaused(true) }

        // Now fire an onChange, it should be dropped/queued because the observer is paused
        observer.onChange(false)
        assertThat(callbackCount.get()).isEqualTo(0)

        // Unpausing should trigger the pending request
        observer.setPaused(false)
        assertThat(callbackCount.get()).isEqualTo(1)
    }

    private fun runConcurrently(threadCount: Int, action: () -> Unit) {
        val executor = Executors.newFixedThreadPool(10)
        try {
            val latch = CountDownLatch(threadCount)

            for (i in 0 until threadCount) {
                executor.submit {
                    action()
                    latch.countDown()
                }
            }

            // Wait for all threads to finish
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue()
        } finally {
            executor.shutdown()
        }
    }

    private fun lock(lock: ContentLock) {
        val monitor = lock.monitor
        val method = monitor.javaClass.getDeclaredMethod("start")
        method.isAccessible = true
        method.invoke(monitor)
    }

    private fun unlock(lock: ContentLock) {
        val monitor = lock.monitor
        val method = monitor.javaClass.getDeclaredMethod("stop")
        method.isAccessible = true
        method.invoke(monitor)
    }
}
