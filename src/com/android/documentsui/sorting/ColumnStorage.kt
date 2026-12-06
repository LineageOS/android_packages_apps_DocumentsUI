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

/**
 * ColumnStorage isolates vertical columns into strictly typed arrays.
 *
 * By using primitive arrays (LongArray, DoubleArray), we store values contiguously in memory,
 * avoiding the 16-24 byte object header overhead per boxed element (e.g. java.lang.Long) that an
 * Array<Long> would incur.
 *
 * Cursors are loosely typed at the read level (a client can call getString() on an integer column).
 * ColumnStorage provides default type-coercion fallbacks to satisfy the AbstractCursor contract
 * without duplicating this logic across the wrapper.
 */
sealed interface ColumnStorage {
    fun isNull(row: Int): Boolean

    fun getType(row: Int): Int

    fun getString(row: Int): String? = null

    fun getLong(row: Int): Long = -1L

    fun getDouble(row: Int): Double = 0.0

    fun getBlob(row: Int): ByteArray? = null
}

class LongColumn(size: Int) : ColumnStorage {
    val data = LongArray(size)
    val nulls = BooleanArray(size) { true }

    fun set(row: Int, value: Long) {
        data[row] = value
        nulls[row] = false
    }

    override fun isNull(row: Int) = nulls[row]

    override fun getType(row: Int) =
        if (nulls[row]) Cursor.FIELD_TYPE_NULL else Cursor.FIELD_TYPE_INTEGER

    override fun getLong(row: Int) = if (nulls[row]) -1L else data[row]

    override fun getDouble(row: Int) = data[row].toDouble()

    override fun getString(row: Int) = if (nulls[row]) null else data[row].toString()
}

class DoubleColumn(size: Int) : ColumnStorage {
    val data = DoubleArray(size)
    val nulls = BooleanArray(size) { true }

    fun set(row: Int, value: Double) {
        data[row] = value
        nulls[row] = false
    }

    override fun isNull(row: Int) = nulls[row]

    override fun getType(row: Int) =
        if (nulls[row]) Cursor.FIELD_TYPE_NULL else Cursor.FIELD_TYPE_FLOAT

    override fun getDouble(row: Int) = data[row]

    override fun getLong(row: Int) = if (nulls[row]) -1L else data[row].toLong()

    override fun getString(row: Int) = if (nulls[row]) null else data[row].toString()
}

class StringColumn(size: Int) : ColumnStorage {
    val data = arrayOfNulls<String>(size)

    fun set(row: Int, value: String?) {
        data[row] = value
    }

    override fun isNull(row: Int) = data[row] == null

    override fun getType(row: Int) =
        if (data[row] == null) Cursor.FIELD_TYPE_NULL else Cursor.FIELD_TYPE_STRING

    override fun getString(row: Int) = data[row]

    override fun getLong(row: Int) = data[row]?.toLongOrNull() ?: -1L

    override fun getDouble(row: Int) =
        try {
            data[row]?.toDouble() ?: 0.0
        } catch (e: NumberFormatException) {
            0.0
        }
}

class BlobColumn(size: Int) : ColumnStorage {
    val data = arrayOfNulls<ByteArray>(size)

    fun set(row: Int, value: ByteArray?) {
        data[row] = value
    }

    override fun isNull(row: Int) = data[row] == null

    override fun getType(row: Int) =
        if (data[row] == null) Cursor.FIELD_TYPE_NULL else Cursor.FIELD_TYPE_BLOB

    override fun getBlob(row: Int) = data[row]

    override fun getString(row: Int) = data[row]?.toString()
}
