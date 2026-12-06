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

import android.util.Log
import java.util.LinkedList
import java.util.function.LongSupplier
import kotlin.math.max

/**
 * Calculates the remaining time for a file operation using simple linear regression. Ported from
 * Chrome OS Speedometer (chromeos/ash/components/file_manager/speedometer.cc).
 */
class Speedometer
@JvmOverloads
constructor(
    private var totalBytes: Long,
    private val timeSupplier: LongSupplier,
    private val sampleCapacity: Int = 20,
    private val minimumSampleIntervalMs: Long = 3000L,
) {
    companion object {
        private const val TAG = "Speedometer"
    }

    private data class Sample(val timeMs: Long, val processedBytes: Long)

    private data class LinearRegression(
        val speedBps: Double,
        val averageBytes: Double,
        val averageTime: Double,
    )

    private val samples = LinkedList<Sample>()

    @Synchronized
    fun setTotalBytes(total: Long) {
        if (total != totalBytes) {
            Log.w(TAG, "Total bytes changed from $totalBytes to $total. Clearing samples.")
            samples.clear()
            totalBytes = total
        }
    }

    @Synchronized fun getSampleCount(): Int = samples.size

    @Synchronized
    fun update(processedBytes: Long): Boolean {
        var currentTotalBytes = totalBytes
        if (currentTotalBytes < processedBytes) {
            currentTotalBytes = processedBytes
            totalBytes = processedBytes
        }

        val nowMs = timeSupplier.asLong
        if (samples.isNotEmpty()) {
            val last = samples.last()
            if (nowMs - last.timeMs < minimumSampleIntervalMs) {
                return false
            }
            if (processedBytes < last.processedBytes) {
                Log.w(
                    TAG,
                    "Progress went backwards: bytes=$processedBytes, last.bytes=${last.processedBytes}. Ignoring update.",
                )
                return false
            }
            if (processedBytes == last.processedBytes) {
                return false
            }
        }

        if (samples.size >= sampleCapacity) {
            samples.removeFirst()
        }
        samples.addLast(Sample(nowMs, processedBytes))
        return true
    }

    /**
     * Computes linear regression over the recorded samples.
     *
     * The regression line is:
     * ```
     * y = a + b * x
     * ```
     *
     * Where:
     * * `y` is the processed bytes (relative to the first sample)
     * * `x` is the time in seconds (relative to the first sample)
     * * `b` is the speed (slope) in bytes/second
     * * `a` is the intercept
     *
     * We use the least squares method to estimate b:
     * ```
     * b = Cov(X, Y) / Var(X)
     *   = sum((x_i - mean_x) * (y_i - mean_y)) / sum((x_i - mean_x)^2)
     * ```
     */
    private fun computeLinearRegression(): LinearRegression? {
        if (samples.size < 2) {
            return null
        }

        val first = samples.first()
        var averageBytes = 0.0
        var averageTime = 0.0
        val n = samples.size

        for (sample in samples) {
            averageBytes += (sample.processedBytes - first.processedBytes).toDouble()
            averageTime += (sample.timeMs - first.timeMs).toDouble() / 1000.0
        }

        averageBytes /= n
        averageTime /= n

        var varianceTime = 0.0
        var covarianceTimeBytes = 0.0

        for (sample in samples) {
            val timeDiff = ((sample.timeMs - first.timeMs).toDouble() / 1000.0) - averageTime
            varianceTime += timeDiff * timeDiff
            covarianceTimeBytes +=
                timeDiff *
                    ((sample.processedBytes - first.processedBytes).toDouble() - averageBytes)
        }

        val speed = if (varianceTime == 0.0) 0.0 else covarianceTimeBytes / varianceTime
        return LinearRegression(speed, averageBytes, averageTime)
    }

    /**
     * Estimates the remaining time in milliseconds.
     *
     * Using the regression line `y = a + b * x` where:
     * * `y` is target bytes relative to first sample: `totalBytes - first.processedBytes`
     * * `b` is speed: `regression.speedBps`
     * * `a` is intercept: `regression.averageBytes - b * regression.averageTime` (since line passes
     *   through mean)
     *
     * We solve for target time x (relative to first sample):
     * ```
     * x = (y - a) / b
     *   = (y - regression.averageBytes) / b + regression.averageTime
     * ```
     *
     * The remaining time is then: `x - (now - first.time)`
     */
    @Synchronized
    fun getRemainingTimeEstimate(): Long {
        val regression = computeLinearRegression() ?: return -1L

        if (regression.speedBps <= 0.0) {
            return -1L
        }

        val first = samples.first()
        val endTimeSeconds =
            ((totalBytes - first.processedBytes).toDouble() - regression.averageBytes) /
                regression.speedBps + regression.averageTime
        val remainingSeconds =
            endTimeSeconds - ((timeSupplier.asLong - first.timeMs).toDouble() / 1000.0)

        return max(0L, (remainingSeconds * 1000.0).toLong())
    }

    @Synchronized
    fun getSpeedBps(): Double {
        return computeLinearRegression()?.speedBps ?: -1.0
    }
}
