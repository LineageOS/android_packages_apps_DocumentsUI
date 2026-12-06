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

package com.android.documentsui.sorting

import android.database.Cursor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ColumnStorageTest {

    @Test
    fun testColumnStorageDefaultMethods() {
        // BlobColumn does not override getLong and getDouble, testing default implementation on
        // interface.
        val column = BlobColumn(5)
        assertThat(column.getLong(0)).isEqualTo(-1L)
        assertThat(column.getDouble(0)).isEqualTo(0.0)

        // LongColumn does not override getBlob, testing default implementation on interface.
        val longColumn = LongColumn(5)
        assertThat(longColumn.getBlob(0)).isNull()

        // DoubleColumn does not override getBlob, testing default implementation on interface.
        val doubleColumn = DoubleColumn(5)
        assertThat(doubleColumn.getBlob(0)).isNull()

        // StringColumn does not override getBlob, testing default implementation on interface.
        val stringColumn = StringColumn(5)
        assertThat(stringColumn.getBlob(0)).isNull()
    }

    @Test
    fun testLongColumn_initialization() {
        val column = LongColumn(5)
        for (i in 0 until 5) {
            assertThat(column.isNull(i)).isTrue()
            assertThat(column.getType(i)).isEqualTo(Cursor.FIELD_TYPE_NULL)
            assertThat(column.getLong(i)).isEqualTo(-1L)
            assertThat(column.getDouble(i)).isEqualTo(0.0)
            assertThat(column.getString(i)).isNull()
            assertThat(column.getBlob(i)).isNull()
        }
    }

    @Test
    fun testLongColumn_setAndGet() {
        val column = LongColumn(5)
        column.set(2, 12345L)

        // Verify set row.
        assertThat(column.isNull(2)).isFalse()
        assertThat(column.getType(2)).isEqualTo(Cursor.FIELD_TYPE_INTEGER)
        assertThat(column.getLong(2)).isEqualTo(12345L)
        assertThat(column.getDouble(2)).isEqualTo(12345.0)
        assertThat(column.getString(2)).isEqualTo("12345")

        // Verify other rows remain untouched.
        assertThat(column.isNull(0)).isTrue()
        assertThat(column.getType(0)).isEqualTo(Cursor.FIELD_TYPE_NULL)
    }

    @Test
    fun testLongColumn_outOfBounds() {
        val column = LongColumn(5)
        assertThrows(ArrayIndexOutOfBoundsException::class.java) { column.set(-1, 10L) }
        assertThrows(ArrayIndexOutOfBoundsException::class.java) { column.set(5, 10L) }
        assertThrows(ArrayIndexOutOfBoundsException::class.java) { column.getLong(-1) }
        assertThrows(ArrayIndexOutOfBoundsException::class.java) { column.getLong(5) }
    }

    @Test
    fun testDoubleColumn_initialization() {
        val column = DoubleColumn(5)
        for (i in 0 until 5) {
            assertThat(column.isNull(i)).isTrue()
            assertThat(column.getType(i)).isEqualTo(Cursor.FIELD_TYPE_NULL)
            assertThat(column.getDouble(i)).isEqualTo(0.0)
            assertThat(column.getLong(i)).isEqualTo(-1L)
            assertThat(column.getString(i)).isNull()
            assertThat(column.getBlob(i)).isNull()
        }
    }

    @Test
    fun testDoubleColumn_setAndGet() {
        val column = DoubleColumn(5)
        column.set(2, 123.45)

        // Verify set row.
        assertThat(column.isNull(2)).isFalse()
        assertThat(column.getType(2)).isEqualTo(Cursor.FIELD_TYPE_FLOAT)
        assertThat(column.getDouble(2)).isEqualTo(123.45)
        assertThat(column.getLong(2)).isEqualTo(123L)
        assertThat(column.getString(2)).isEqualTo("123.45")

        // Verify other rows remain untouched.
        assertThat(column.isNull(0)).isTrue()
        assertThat(column.getType(0)).isEqualTo(Cursor.FIELD_TYPE_NULL)
    }

    @Test
    fun testDoubleColumn_typeCoercionEdgeCases() {
        val column = DoubleColumn(5)

        // Testing Double.NaN coercion to Long. Double.NaN in a Cursor defaults to 0 so instead
        // of observing the -1L behaviour that happens with a Long field we observe the default
        // Double behaviour instead.
        column.set(0, Double.NaN)
        assertThat(column.getLong(0)).isEqualTo(0L)

        // Testing Double.POSITIVE_INFINITY coercion to Long.
        column.set(1, Double.POSITIVE_INFINITY)
        assertThat(column.getLong(1)).isEqualTo(Long.MAX_VALUE)

        // Testing Double.NEGATIVE_INFINITY coercion to Long.
        column.set(2, Double.NEGATIVE_INFINITY)
        assertThat(column.getLong(2)).isEqualTo(Long.MIN_VALUE)
    }

    @Test
    fun testDoubleColumn_outOfBounds() {
        val column = DoubleColumn(5)
        assertThrows(ArrayIndexOutOfBoundsException::class.java) { column.set(-1, 10.0) }
        assertThrows(ArrayIndexOutOfBoundsException::class.java) { column.set(5, 10.0) }
        assertThrows(ArrayIndexOutOfBoundsException::class.java) { column.getDouble(-1) }
        assertThrows(ArrayIndexOutOfBoundsException::class.java) { column.getDouble(5) }
    }

    @Test
    fun testStringColumn_initialization() {
        val column = StringColumn(5)
        for (i in 0 until 5) {
            assertThat(column.isNull(i)).isTrue()
            assertThat(column.getType(i)).isEqualTo(Cursor.FIELD_TYPE_NULL)
            assertThat(column.getString(i)).isNull()
            assertThat(column.getLong(i)).isEqualTo(-1L)
            assertThat(column.getDouble(i)).isEqualTo(0.0)
            assertThat(column.getBlob(i)).isNull()
        }
    }

    @Test
    fun testStringColumn_setAndGet_nonNull() {
        val column = StringColumn(5)
        column.set(1, "hello")

        assertThat(column.isNull(1)).isFalse()
        assertThat(column.getType(1)).isEqualTo(Cursor.FIELD_TYPE_STRING)
        assertThat(column.getString(1)).isEqualTo("hello")
        assertThat(column.getLong(1)).isEqualTo(-1L)
        assertThat(column.getDouble(1)).isEqualTo(0.0)
    }

    @Test
    fun testStringColumn_setAndGet_null() {
        val column = StringColumn(5)
        column.set(1, "hello")
        column.set(1, null)

        assertThat(column.isNull(1)).isTrue()
        assertThat(column.getType(1)).isEqualTo(Cursor.FIELD_TYPE_NULL)
        assertThat(column.getString(1)).isNull()
    }

    @Test
    fun testStringColumn_typeCoercion_validNumbers() {
        val column = StringColumn(5)

        // Testing representation of integer in String.
        column.set(0, "123")
        assertThat(column.getLong(0)).isEqualTo(123L)
        assertThat(column.getDouble(0)).isEqualTo(123.0)

        // Testing representation of float in String.
        column.set(1, "123.45")
        assertThat(column.getDouble(1)).isEqualTo(123.45)
    }

    @Test
    fun testStringColumn_typeCoercion_invalidNumbers() {
        val column = StringColumn(5)

        // Testing text string that cannot be parsed as number.
        column.set(0, "abc")
        assertThat(column.getLong(0)).isEqualTo(-1L)
        assertThat(column.getDouble(0)).isEqualTo(0.0)

        // Testing float string that cannot be parsed as long directly.
        column.set(1, "123.45")
        assertThat(column.getLong(1)).isEqualTo(-1L)
    }

    @Test
    fun testStringColumn_outOfBounds() {
        val column = StringColumn(5)
        assertThrows(ArrayIndexOutOfBoundsException::class.java) { column.set(-1, "hello") }
        assertThrows(ArrayIndexOutOfBoundsException::class.java) { column.set(5, "hello") }
        assertThrows(ArrayIndexOutOfBoundsException::class.java) { column.getString(-1) }
        assertThrows(ArrayIndexOutOfBoundsException::class.java) { column.getString(5) }
    }

    @Test
    fun testBlobColumn_initialization() {
        val column = BlobColumn(5)
        for (i in 0 until 5) {
            assertThat(column.isNull(i)).isTrue()
            assertThat(column.getType(i)).isEqualTo(Cursor.FIELD_TYPE_NULL)
            assertThat(column.getBlob(i)).isNull()
            assertThat(column.getString(i)).isNull()
            assertThat(column.getLong(i)).isEqualTo(-1L)
            assertThat(column.getDouble(i)).isEqualTo(0.0)
        }
    }

    @Test
    fun testBlobColumn_setAndGet_nonNull() {
        val column = BlobColumn(5)
        val bytes = byteArrayOf(1, 2, 3)
        column.set(1, bytes)

        assertThat(column.isNull(1)).isFalse()
        assertThat(column.getType(1)).isEqualTo(Cursor.FIELD_TYPE_BLOB)
        assertThat(column.getBlob(1)).isEqualTo(bytes)

        // Verify current implementation detail where BlobColumn.getString returns JVM
        // representation starting with '[B'.
        assertThat(column.getString(1)).isNotNull()
        assertThat(column.getString(1)).startsWith("[B")
    }

    @Test
    fun testBlobColumn_setAndGet_null() {
        val column = BlobColumn(5)
        column.set(1, byteArrayOf(1))
        column.set(1, null)

        assertThat(column.isNull(1)).isTrue()
        assertThat(column.getType(1)).isEqualTo(Cursor.FIELD_TYPE_NULL)
        assertThat(column.getBlob(1)).isNull()
        assertThat(column.getString(1)).isNull()
    }

    @Test
    fun testBlobColumn_outOfBounds() {
        val column = BlobColumn(5)
        assertThrows(ArrayIndexOutOfBoundsException::class.java) { column.set(-1, byteArrayOf(1)) }
        assertThrows(ArrayIndexOutOfBoundsException::class.java) { column.set(5, byteArrayOf(1)) }
        assertThrows(ArrayIndexOutOfBoundsException::class.java) { column.getBlob(-1) }
        assertThrows(ArrayIndexOutOfBoundsException::class.java) { column.getBlob(5) }
    }
}
