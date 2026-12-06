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

package com.android.documentsui.queries

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.flags.Flags.FLAG_USE_SEARCH_V2_READ_ONLY
import com.android.documentsui.flags.Flags.FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS
import com.android.documentsui.rules.OverrideFlagsRule
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Duration.Companion.days
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
@RunWith(AndroidJUnit4::class)
@SmallTest
class LastModifiedOptionTest {

    @get:Rule val setFlags = OverrideFlagsRule()

    private val zone = ZoneId.systemDefault()

    @Test
    @EnableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    fun testGetRangeStart_useUpdatedFilters() {
        val todayStart = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        val yesterdayStart = todayStart - 1.days.inWholeMilliseconds
        val thisYearStart =
            LocalDate.now(zone).withDayOfYear(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val lastYearStart =
            LocalDate.now(zone)
                .minusYears(1)
                .withDayOfYear(1)
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli()

        val expectedMap =
            mapOf(
                LastModifiedOption.ANY_TIME to 0L,
                LastModifiedOption.LAST_DAY to todayStart,
                LastModifiedOption.LAST_2_DAYS to yesterdayStart,
                LastModifiedOption.LAST_7_DAYS to todayStart - 6.days.inWholeMilliseconds,
                LastModifiedOption.LAST_WEEK to todayStart - 6.days.inWholeMilliseconds,
                LastModifiedOption.LAST_30_DAYS to todayStart - 29.days.inWholeMilliseconds,
                LastModifiedOption.LAST_MONTH to todayStart - 29.days.inWholeMilliseconds,
                LastModifiedOption.THIS_YEAR to thisYearStart,
                LastModifiedOption.LAST_365_DAYS to lastYearStart,
            )

        for ((option, expectedStart) in expectedMap) {
            val actualStart = option.getRangeStart(zone)
            assertEquals(
                "Option $option failed start: expected $expectedStart but was $actualStart",
                expectedStart,
                actualStart,
            )
        }
    }

    @Test
    @DisableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    fun testGetRangeStart_noUpdatedFilters() {
        val todayStart = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()

        val expectedMap =
            mapOf(
                LastModifiedOption.ANY_TIME to 0L,
                LastModifiedOption.LAST_DAY to todayStart,
                LastModifiedOption.LAST_2_DAYS to todayStart - 1.days.inWholeMilliseconds,
                LastModifiedOption.LAST_7_DAYS to todayStart - 6.days.inWholeMilliseconds,
                LastModifiedOption.LAST_WEEK to todayStart - 6.days.inWholeMilliseconds,
                LastModifiedOption.LAST_30_DAYS to todayStart - 29.days.inWholeMilliseconds,
                LastModifiedOption.LAST_MONTH to todayStart - 29.days.inWholeMilliseconds,
                LastModifiedOption.THIS_YEAR to todayStart + 1.days.inWholeMilliseconds,
                LastModifiedOption.LAST_365_DAYS to todayStart - 364.days.inWholeMilliseconds,
            )

        for ((option, expectedStart) in expectedMap) {
            val actualStart = option.getRangeStart(zone)
            assertEquals(
                "Option $option failed start (no updated filters): expected $expectedStart but was $actualStart",
                expectedStart,
                actualStart,
            )
        }
    }

    @Test
    @EnableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    fun testGetRangeEnd_useUpdatedFilters() {
        val todayStart = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        val thisYearStart =
            LocalDate.now(zone).withDayOfYear(1).atStartOfDay(zone).toInstant().toEpochMilli()

        val expectedMap =
            mapOf(
                LastModifiedOption.ANY_TIME to null,
                LastModifiedOption.LAST_DAY to null,
                LastModifiedOption.LAST_2_DAYS to todayStart,
                LastModifiedOption.LAST_7_DAYS to null,
                LastModifiedOption.LAST_WEEK to null,
                LastModifiedOption.LAST_30_DAYS to null,
                LastModifiedOption.LAST_MONTH to null,
                LastModifiedOption.THIS_YEAR to null,
                LastModifiedOption.LAST_365_DAYS to thisYearStart,
            )

        for ((option, expectedEnd) in expectedMap) {
            val actualEnd = option.getRangeEnd(zone)
            assertEquals(
                "Option $option failed end: expected $expectedEnd but was $actualEnd",
                expectedEnd,
                actualEnd,
            )
        }
    }

    @Test
    @DisableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    fun testGetRangeEnd_noUpdatedFilters() {
        for (option in LastModifiedOption.values()) {
            val actualEnd = option.getRangeEnd(zone)
            assertNull(
                "Option $option failed end (no updated filters): expected null but was $actualEnd",
                actualEnd,
            )
        }
    }

    @Test
    fun testEnumValueMapping() {
        val lastModifiedArray = enumValues<LastModifiedOption>()
        for (lastModified in lastModifiedArray) {
            assertEquals(lastModified, lastModifiedOptionFor(lastModified.value))
        }
    }


    @Test
    fun lastModifiedOptionFor_withInvalidValue_returnsNull() {
        val nonExistentValue = -1
        assertEquals(null, lastModifiedOptionFor(nonExistentValue))
    }

    @Test
    @DisableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    fun getRangeStart_flagOff_returnsRollingWindow() {
        // Arrange
        val zone = ZoneId.systemDefault()
        val now = LocalDate.now(zone)
        val todayStart = now.atStartOfDay(zone).toInstant().toEpochMilli()
        val expectedLast7Days = todayStart - 6.days.inWholeMilliseconds
        val expectedLast365Days = todayStart - 364.days.inWholeMilliseconds

        // Act
        val anyTimeStart = LastModifiedOption.ANY_TIME.getRangeStart(zone)
        val last7DaysStart = LastModifiedOption.LAST_7_DAYS.getRangeStart(zone)
        val last365DaysStart = LastModifiedOption.LAST_365_DAYS.getRangeStart(zone)

        // Assert
        assertEquals(0L, anyTimeStart)
        assertEquals(expectedLast7Days, last7DaysStart)
        assertEquals(expectedLast365Days, last365DaysStart)
    }

    @Test
    @EnableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    fun getRangeStart_flagOn_returnsBoundedRanges() {
        // Arrange
        val zone = ZoneId.systemDefault()
        val now = LocalDate.now(zone)
        val todayStart = now.atStartOfDay(zone).toInstant().toEpochMilli()
        val expectedLastYear =
            now.minusYears(1).withDayOfYear(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val expectedLast7Days = todayStart - 6.days.inWholeMilliseconds

        // Act
        val anyTimeStart = LastModifiedOption.ANY_TIME.getRangeStart(zone)
        val last365DaysStart = LastModifiedOption.LAST_365_DAYS.getRangeStart(zone)
        val last7DaysStart = LastModifiedOption.LAST_7_DAYS.getRangeStart(zone)

        // Assert
        assertEquals(0L, anyTimeStart)
        assertEquals(expectedLastYear, last365DaysStart)
        assertEquals(expectedLast7Days, last7DaysStart)
    }

    @Test
    @DisableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    fun getRangeEnd_flagOff_returnsNull() {
        // Arrange
        val zone = ZoneId.systemDefault()

        // Act
        val last2DaysEnd = LastModifiedOption.LAST_2_DAYS.getRangeEnd(zone)
        val last365DaysEnd = LastModifiedOption.LAST_365_DAYS.getRangeEnd(zone)
        val anyTimeEnd = LastModifiedOption.ANY_TIME.getRangeEnd(zone)

        // Assert
        assertEquals(null, last2DaysEnd)
        assertEquals(null, last365DaysEnd)
        assertEquals(null, anyTimeEnd)
    }

    @Test
    @EnableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    fun getRangeEnd_flagOn_returnsBoundedRanges() {
        // Arrange
        val zone = ZoneId.systemDefault()
        val now = LocalDate.now(zone)
        val expectedYesterdayEnd = now.atStartOfDay(zone).toInstant().toEpochMilli()
        val expectedLastYearEnd = now.withDayOfYear(1).atStartOfDay(zone).toInstant().toEpochMilli()

        // Act
        val last2DaysEnd = LastModifiedOption.LAST_2_DAYS.getRangeEnd(zone)
        val last365DaysEnd = LastModifiedOption.LAST_365_DAYS.getRangeEnd(zone)
        val last7DaysEnd = LastModifiedOption.LAST_7_DAYS.getRangeEnd(zone)
        val anyTimeEnd = LastModifiedOption.ANY_TIME.getRangeEnd(zone)

        // Assert
        assertEquals(expectedYesterdayEnd, last2DaysEnd)
        assertEquals(expectedLastYearEnd, last365DaysEnd)
        assertEquals(null, last7DaysEnd)
        assertEquals(null, anyTimeEnd)
    }
}
