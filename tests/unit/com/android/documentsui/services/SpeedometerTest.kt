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

package com.android.documentsui.services

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import java.util.function.LongSupplier
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class SpeedometerTest {

    private lateinit var timeSupplier: TestTimeSupplier
    private lateinit var speedometer: Speedometer

    @Before
    fun setUp() {
        timeSupplier = TestTimeSupplier()
        // Use a small minimum interval for testing.
        speedometer = Speedometer(1000L, timeSupplier, 20, 100L)
    }

    @Test
    fun testInitialState() {
        assertThat(speedometer.getSampleCount()).isEqualTo(0)
        assertThat(speedometer.getSpeedBps()).isEqualTo(-1.0)
        assertThat(speedometer.getRemainingTimeEstimate()).isEqualTo(-1L)
    }

    @Test
    fun testUpdate_RecordsSamples() {
        timeSupplier.time = 1000L
        assertThat(speedometer.update(100L)).isTrue()
        assertThat(speedometer.getSampleCount()).isEqualTo(1)

        // Too soon, should be ignored.
        timeSupplier.time = 1050L
        assertThat(speedometer.update(200L)).isFalse()
        assertThat(speedometer.getSampleCount()).isEqualTo(1)

        // Enough time passed, should be recorded.
        timeSupplier.time = 1200L
        assertThat(speedometer.update(300L)).isTrue()
        assertThat(speedometer.getSampleCount()).isEqualTo(2)
    }

    @Test
    fun testUpdate_IgnoresBackwardsProgress() {
        timeSupplier.time = 1000L
        speedometer.update(500L)

        timeSupplier.time = 1200L
        // Backwards progress.
        assertThat(speedometer.update(400L)).isFalse()
        assertThat(speedometer.getSampleCount()).isEqualTo(1)

        // Stagnant progress.
        timeSupplier.time = 1400L
        assertThat(speedometer.update(500L)).isFalse()
        assertThat(speedometer.getSampleCount()).isEqualTo(1)
    }

    @Test
    fun testSetTotalBytes_ClearsSamples() {
        timeSupplier.time = 1000L
        speedometer.update(100L)
        assertThat(speedometer.getSampleCount()).isEqualTo(1)

        speedometer.setTotalBytes(2000L)
        assertThat(speedometer.getSampleCount()).isEqualTo(0)
    }

    @Test
    fun testSetTotalBytes_SameValueDoesNotClear() {
        timeSupplier.time = 1000L
        speedometer.update(100L)
        assertThat(speedometer.getSampleCount()).isEqualTo(1)

        speedometer.setTotalBytes(1000L)
        assertThat(speedometer.getSampleCount()).isEqualTo(1)
    }

    @Test
    fun testSpeedAndEta_ConstantSpeed() {
        // 100 bytes per second.
        timeSupplier.time = 1000L
        speedometer.update(100L)

        timeSupplier.time = 2000L
        speedometer.update(200L)

        timeSupplier.time = 3000L
        speedometer.update(300L)

        assertThat(speedometer.getSampleCount()).isEqualTo(3)
        // Use assertThat(Double).isWithin(TOLERANCE).of(EXPECTED) for double comparisons.
        assertThat(speedometer.getSpeedBps()).isWithin(0.01).of(100.0)

        // At 3000ms, we have 700 bytes remaining (1000 - 300).
        // Speed is 100 bytes/sec, so 7 seconds remaining.
        assertThat(speedometer.getRemainingTimeEstimate()).isEqualTo(7000L)
    }

    @Test
    fun testCapacityLimit() {
        val smallSpeedometer = Speedometer(1000L, timeSupplier, 3, 100L)

        timeSupplier.time = 1000L
        smallSpeedometer.update(100L)
        timeSupplier.time = 1200L
        smallSpeedometer.update(200L)
        timeSupplier.time = 1400L
        smallSpeedometer.update(300L)
        assertThat(smallSpeedometer.getSampleCount()).isEqualTo(3)

        // Should drop the first sample.
        timeSupplier.time = 1600L
        smallSpeedometer.update(400L)
        assertThat(smallSpeedometer.getSampleCount()).isEqualTo(3)
    }

    private class TestTimeSupplier : LongSupplier {
        var time = 0L

        override fun getAsLong(): Long {
            return time
        }
    }
}
