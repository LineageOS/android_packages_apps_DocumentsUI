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

import androidx.annotation.StringRes
import com.android.documentsui.R
import com.android.documentsui.util.FlagUtils.Companion.isUseUpdatedLastModifiedFilters
import com.android.documentsui.util.Material3Config.Companion.getRes
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Duration.Companion.days

/**
 * Enumerates possible options for the last modified filters. These values correspond directly to
 * the values of the search_last_modified_menu.
 */
enum class LastModifiedOption(val value: Int, val millis: Long, @param:StringRes val textId: Int) {
    ANY_TIME(getRes(R.id.last_modified_any_time_option), 0, R.string.search_last_modified_any_time),
    LAST_DAY(
        getRes(R.id.last_modified_1_day_option),
        1.days.inWholeMilliseconds,
        R.string.search_last_modified_1_day,
    ),
    LAST_2_DAYS(
        getRes(R.id.last_modified_2_days_option),
        2.days.inWholeMilliseconds,
        R.string.search_last_modified_2_days,
    ),
    LAST_7_DAYS(
        getRes(R.id.last_modified_7_days_option),
        7.days.inWholeMilliseconds,
        R.string.search_last_modified_7_days,
    ),
    LAST_WEEK(
        getRes(R.id.last_modified_week_option),
        7.days.inWholeMilliseconds,
        R.string.search_last_modified_last_week,
    ),
    LAST_30_DAYS(
        getRes(R.id.last_modified_30_days_option),
        30.days.inWholeMilliseconds,
        R.string.search_last_modified_30_days,
    ),
    LAST_MONTH(
        getRes(R.id.last_modified_month_option),
        30.days.inWholeMilliseconds,
        R.string.search_last_modified_last_month,
    ),
    THIS_YEAR(
        getRes(R.id.last_modified_this_year_option),
        0, // Handled specifically in the controller
        R.string.search_last_modified_this_year,
    ),
    LAST_365_DAYS(
        getRes(R.id.last_modified_365_days_option),
        365.days.inWholeMilliseconds,
        R.string.search_last_modified_365_days,
    ),
}

/** Returns the start of the time range for this option. */
fun LastModifiedOption.getRangeStart(zone: ZoneId): Long {
    if (this == LastModifiedOption.ANY_TIME) {
        return 0L
    }

    val now = LocalDate.now(zone)
    val todayStart = now.atStartOfDay(zone).toInstant().toEpochMilli()

    if (isUseUpdatedLastModifiedFilters()) {
        when (this) {
            LastModifiedOption.THIS_YEAR -> {
                // "This Year" filter: range starts at Jan 1st of the current year.
                return now.withDayOfYear(1).atStartOfDay(zone).toInstant().toEpochMilli()
            }
            LastModifiedOption.LAST_365_DAYS -> {
                // "Last Year" filter: range starts at Jan 1st of the previous year.
                return now.minusYears(1)
                    .withDayOfYear(1)
                    .atStartOfDay(zone)
                    .toInstant()
                    .toEpochMilli()
            }
            else -> {} // Fall through to rolling window logic
        }
    }

    // Rolling window: (N - 1) days back from 12 AM today.
    val offset = millis - 1.days.inWholeMilliseconds
    return todayStart - offset
}

/** Returns the end of the time range for this option, if applicable. */
fun LastModifiedOption.getRangeEnd(zone: ZoneId): Long? {
    if (!isUseUpdatedLastModifiedFilters()) {
        return null
    }

    val now = LocalDate.now(zone)
    return when (this) {
        LastModifiedOption.LAST_2_DAYS -> {
            // "Yesterday" filter: range is [Yesterday 12AM, Today 12AM).
            // The range ends at the start of today, making it exclusive of documents modified
            // today.
            now.atStartOfDay(zone).toInstant().toEpochMilli()
        }
        LastModifiedOption.LAST_365_DAYS -> {
            // "Last Year" filter: range is [Jan 1 Last Year, Jan 1 This Year).
            // The range ends at the start of the current calendar year.
            now.withDayOfYear(1).atStartOfDay(zone).toInstant().toEpochMilli()
        }
        else -> null
    }
}

/** For the given integer value, attempts to return the corresponding LastModifiedOption enum. */
fun lastModifiedOptionFor(value: Int): LastModifiedOption? =
    enumValues<LastModifiedOption>().firstOrNull { it.value == value }
