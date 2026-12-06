/*
 * Copyright (C) 2018 The Android Open Source Project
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

package com.android.documentsui.util;

import static org.junit.Assert.assertEquals;

import android.icu.text.MeasureFormat;
import android.icu.text.MeasureFormat.FormatWidth;
import android.icu.util.Measure;
import android.icu.util.MeasureUnit;

import androidx.test.filters.SmallTest;

import org.junit.Test;

import java.util.Locale;

@SmallTest
public class FormatUtilsTest {

    /**
     * Helper to dynamically format values under the current default locale. This is used so that
     * the tests work regardless of the active locale (language/location), avoiding the failure of
     * hardcoded English assertions under non-English locales, while still validating that the
     * branching / selection logic works correctly.
     */
    private String getExpected(int value, MeasureUnit unit) {
        return MeasureFormat.getInstance(Locale.getDefault(), FormatWidth.WIDE)
                .format(new Measure(value, unit));
    }

    @Test
    public void testFormatDuration_seconds() {
        assertEquals(getExpected(0, MeasureUnit.SECOND), FormatUtils.formatDuration(0));
        assertEquals(getExpected(0, MeasureUnit.SECOND), FormatUtils.formatDuration(1));
        assertEquals(getExpected(0, MeasureUnit.SECOND), FormatUtils.formatDuration(499));
        assertEquals(getExpected(1, MeasureUnit.SECOND), FormatUtils.formatDuration(500));
        assertEquals(getExpected(1, MeasureUnit.SECOND), FormatUtils.formatDuration(1000));
        assertEquals(getExpected(2, MeasureUnit.SECOND), FormatUtils.formatDuration(1500));
    }

    @Test
    public void testFormatDuration_Minutes() {
        assertEquals(getExpected(59, MeasureUnit.SECOND), FormatUtils.formatDuration(59000));
        assertEquals(getExpected(60, MeasureUnit.SECOND), FormatUtils.formatDuration(59500));
        assertEquals(getExpected(1, MeasureUnit.MINUTE), FormatUtils.formatDuration(60000));
        assertEquals(getExpected(1, MeasureUnit.MINUTE), FormatUtils.formatDuration(65000));
        assertEquals(getExpected(2, MeasureUnit.MINUTE), FormatUtils.formatDuration(90000));
        assertEquals(getExpected(2, MeasureUnit.MINUTE), FormatUtils.formatDuration(120000));
    }

    @Test
    public void testFormatDuration_Hours() {
        assertEquals(getExpected(59, MeasureUnit.MINUTE), FormatUtils.formatDuration(3540000));
        assertEquals(getExpected(1, MeasureUnit.HOUR), FormatUtils.formatDuration(3600000));
        assertEquals(getExpected(1, MeasureUnit.HOUR), FormatUtils.formatDuration(3660000));
        assertEquals(getExpected(2, MeasureUnit.HOUR), FormatUtils.formatDuration(5400000));
        assertEquals(getExpected(48, MeasureUnit.HOUR), FormatUtils.formatDuration(172800000));
    }

}
