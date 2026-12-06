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

import android.database.AbstractCursor
import android.database.ContentObserver
import android.database.Cursor
import android.os.Bundle
import android.os.Looper
import android.provider.DocumentsContract.Document
import android.util.Log
import com.android.documentsui.ModelId
import com.android.documentsui.base.Lookup
import com.android.documentsui.base.Shared
import com.android.documentsui.base.UserId
import com.android.documentsui.roots.RootCursorWrapper
import java.util.HashMap

/**
 * Cursor wrapper that performs a single sequential enumeration of the underlying cursor, sorts the
 * results in memory, and acts as a standalone AbstractCursor.
 *
 * This wrapper is an alternative to SortingCursorWrapper and is used when a DocumentsProvider does
 * not sort its Cursor results natively. The traditional SortingCursorWrapper maintains a very low
 * memory footprint by only caching sort keys, but non-contiguous index access when the source
 * cursor is out of sort order causes severe CursorWindow thrashing when the result set exceeds a
 * single CursorWindow.
 *
 * This implementation prevents IPC thrashing by loading the entire dataset into memory. However,
 * creating an object for every row and boxed primitives for every cell would result in massive
 * memory consumption and GC pressure on large directories. To prevent blowing out the heap, it
 * utilizes strictly typed columnar storage to maintain a low memory footprint.
 */
class InMemorySortingCursorWrapper(
    private val cursor: Cursor,
    dimension: SortDimension,
    private val fileTypeLookup: Lookup<String, String>,
) : AbstractCursor() {

    private val columnNames: Array<String>
    private val rowCount: Int
    private var sortedIndices: IntArray
    private val columns: Array<ColumnStorage>

    // We cache the current sort dimension, document IDs, and directory flags to allow for
    // high-performance in-place re-sorting and tie-breaking without re-extracting data from
    // the source cursor.
    private var sortDimension: SortDimension = dimension
    private lateinit var modelIds: Array<String>
    private lateinit var isDirs: BooleanArray

    init {
        require(Looper.myLooper() != Looper.getMainLooper()) {
            "InMemorySortingCursorWrapper must not be initialized on the main thread."
        }

        rowCount = cursor.count

        // Pre-allocate parallel arrays for sorting metadata. Parallel arrays keep the heap
        // flat and clean, reducing GC pressure compared to per-row objects.
        modelIds = Array(rowCount) { "" }
        isDirs = BooleanArray(rowCount)

        // Load all data from the source cursor into our columnar storage.
        extractData().also {
            columnNames = it.keys.toTypedArray()
            columns = it.values.toTypedArray()
        }

        // Perform the initial sort.
        sortedIndices = sortIndices(sortDimension)
    }

    /**
     * Enumerates the underlying cursor once, populating both the columnar storage arrays and the
     * separate metadata arrays required for sorting.
     */
    private fun extractData(): Map<String, ColumnStorage> {
        val columns = HashMap<String, ColumnStorage>()
        val getOrCreateColumn: (String) -> ColumnStorage = { columnName ->
            columns.getOrPut(columnName) {
                when (columnName) {
                    // Numeric columns are stored as longs to avoid per-cell boxing and reduce
                    // memory usage compared to Strings.
                    Document.COLUMN_LAST_MODIFIED,
                    Document.COLUMN_SIZE,
                    Document.COLUMN_FLAGS,
                    Document.COLUMN_ICON,
                    Document.COLUMN_CONTENT_SYNC_STATE_FLAGS,
                    RootCursorWrapper.COLUMN_USER_ID,
                    RootCursorWrapper.COLUMN_LIMITED_FUNCTIONALITY_WHEN_OFFLINE ->
                        LongColumn(rowCount)

                    // Textual columns are stored as String arrays.
                    Document.COLUMN_DOCUMENT_ID,
                    Document.COLUMN_MIME_TYPE,
                    Document.COLUMN_DISPLAY_NAME,
                    Document.COLUMN_SUMMARY,
                    RootCursorWrapper.COLUMN_AUTHORITY,
                    RootCursorWrapper.COLUMN_ROOT_ID -> StringColumn(rowCount)

                    else -> {
                        Log.w(TAG, "Unknown column $columnName, falling back to StringColumn.")
                        StringColumn(rowCount)
                    }
                }
            }
        }

        cursor.moveToPosition(-1)
        var row = 0
        while (cursor.moveToNext()) {
            val idIndex = cursor.getColumnIndex(Document.COLUMN_DOCUMENT_ID)
            val mimeTypeIndex = cursor.getColumnIndex(Document.COLUMN_MIME_TYPE)
            val authorityIndex = cursor.getColumnIndex(RootCursorWrapper.COLUMN_AUTHORITY)
            val userIdIndex = cursor.getColumnIndex(RootCursorWrapper.COLUMN_USER_ID)
            val cursorColumnNames = cursor.columnNames
            val columnCount = cursorColumnNames.size

            val mimeType = if (mimeTypeIndex != -1) cursor.getString(mimeTypeIndex) else null
            isDirs[row] = Document.MIME_TYPE_DIR == mimeType

            val docId = if (idIndex != -1) cursor.getString(idIndex) else null
            val authority = if (authorityIndex != -1) cursor.getString(authorityIndex) else null

            // DocumentsUI uses compound ModelIds (userId|authority|docId) to uniquely identify
            // items and track them across sorts. The SummaryViewModel and SelectionTracker both
            // rely on full ModelIds as keys. We must construct the full ModelId here instead of
            // using the raw docId, so that when Model.java calls getModelIds() after a sort,
            // it updates its internal state with proper ModelIds.
            val modelId =
                if (!docId.isNullOrEmpty() && !authority.isNullOrEmpty()) {
                    val userId = if (userIdIndex != -1) cursor.getInt(userIdIndex) else 0
                    ModelId.build(UserId.of(userId), authority, docId)
                } else {
                    docId
                }
            modelIds[row] = modelId ?: ""

            for (i in 0 until columnCount) {
                if (cursor.isNull(i)) continue

                val name = cursorColumnNames[i]
                val col = getOrCreateColumn(name)

                // Explicitly trap RootCursorWrapper virtual columns to avoid Binder crashes,
                // as RootCursorWrapper may not implement all get* methods for these columns.
                if (handleVirtualColumn(col, name, i, row)) {
                    continue
                }

                // Standard cursor type handling with safe fallback casting to prevent crashes
                // when a column's reported type doesn't match our storage type. This can happen
                // if a DocumentsProvider returns a numeric value as a String or vice versa.
                when (cursor.getType(i)) {
                    Cursor.FIELD_TYPE_STRING -> {
                        val s = cursor.getString(i)
                        if (col is StringColumn) {
                            col.set(row, s)
                        } else if (col is LongColumn) {
                            col.set(row, s?.toLongOrNull() ?: -1L)
                        }
                    }
                    Cursor.FIELD_TYPE_INTEGER -> {
                        val l = cursor.getLong(i)
                        if (col is LongColumn) {
                            col.set(row, l)
                        } else if (col is StringColumn) {
                            col.set(row, l.toString())
                        }
                    }
                    Cursor.FIELD_TYPE_FLOAT ->
                        if (col is DoubleColumn) col.set(row, cursor.getDouble(i))
                    Cursor.FIELD_TYPE_BLOB -> if (col is BlobColumn) col.set(row, cursor.getBlob(i))
                    else -> {
                        Log.w(TAG, "Unhandled field type ${cursor.getType(i)} for column $name")
                        // Fallback to string for unhandled types if possible
                        if (col is StringColumn) col.set(row, cursor.getString(i))
                    }
                }
            }
            row++
        }
        // Do NOT close mCursor here, we need it open for content observer notifications!
        return columns
    }

    /**
     * Checks if the given column name is a RootCursorWrapper virtual column, and if so, safely
     * extracts and stores its value in the columnar storage.
     *
     * @return true if the column was handled as a virtual column, false otherwise.
     */
    private fun handleVirtualColumn(col: ColumnStorage, name: String, i: Int, row: Int): Boolean {
        return when (name) {
            RootCursorWrapper.COLUMN_USER_ID,
            RootCursorWrapper.COLUMN_LIMITED_FUNCTIONALITY_WHEN_OFFLINE -> {
                if (col is LongColumn) {
                    col.set(row, cursor.getInt(i).toLong())
                }
                true
            }
            RootCursorWrapper.COLUMN_AUTHORITY,
            RootCursorWrapper.COLUMN_ROOT_ID -> {
                if (col is StringColumn) {
                    col.set(row, cursor.getString(i))
                }
                true
            }
            else -> false
        }
    }

    /**
     * Generates a sorted array of indices that map to the physical row indexes in the columnar
     * storage arrays. This implementation uses dynamic sort key generation to minimize GC pressure.
     */
    private fun sortIndices(dimension: SortDimension): IntArray {
        val isAscending = dimension.sortDirection == SortDimension.SORT_DIRECTION_ASCENDING
        val sortDimensionId = dimension.id

        // Cache column indices before the sorting loop to avoid O(N log N) map lookups.
        val displayNameIndex = columnNames.indexOf(Document.COLUMN_DISPLAY_NAME)
        val mimeTypeIndex = columnNames.indexOf(Document.COLUMN_MIME_TYPE)
        val lastModifiedIndex = columnNames.indexOf(Document.COLUMN_LAST_MODIFIED)
        val sizeIndex = columnNames.indexOf(Document.COLUMN_SIZE)

        val indicesTyped = Array(rowCount) { it }
        indicesTyped.sortWith(
            Comparator { row1, row2 ->
                var result = 0

                val isDir1 = isDirs[row1]
                val isDir2 = isDirs[row2]

                // Directories always group at the top.
                if (isDir1 != isDir2) {
                    result = if (isDir1) -1 else 1
                } else {
                    val key1 =
                        getSortKey(
                            row1,
                            sortDimensionId,
                            mimeTypeIndex,
                            displayNameIndex,
                            lastModifiedIndex,
                            sizeIndex,
                        )
                    val key2 =
                        getSortKey(
                            row2,
                            sortDimensionId,
                            mimeTypeIndex,
                            displayNameIndex,
                            lastModifiedIndex,
                            sizeIndex,
                        )

                    if (key1 is String && key2 is String) {
                        result = Shared.compareToIgnoreCaseNullable(key1, key2)
                        if (!isAscending) result = -result
                    } else if (key1 is Long && key2 is Long) {
                        result = key1.compareTo(key2)
                        if (!isAscending) result = -result
                    } else if (key1 != null) {
                        result = if (isAscending) 1 else -1
                    } else if (key2 != null) {
                        result = if (isAscending) -1 else 1
                    }
                }

                // Use model ID as a tie breaker to achieve a stable sort.
                if (result == 0) {
                    result = modelIds[row1].compareTo(modelIds[row2])
                }

                result
            }
        )
        return indicesTyped.toIntArray()
    }

    /**
     * Dynamically retrieves the sort key for a given row based on the active dimension. This avoids
     * pre-allocating a large array of Comparable objects.
     */
    private fun getSortKey(
        row: Int,
        sortDimensionId: Int,
        mimeTypeIndex: Int,
        displayNameIndex: Int,
        lastModifiedIndex: Int,
        sizeIndex: Int,
    ): Comparable<*>? {
        return when (sortDimensionId) {
            SortModel.SORT_DIMENSION_ID_TITLE -> {
                if (displayNameIndex != -1) columns[displayNameIndex].getString(row) else null
            }
            SortModel.SORT_DIMENSION_ID_FILE_TYPE -> {
                val mimeType =
                    if (mimeTypeIndex != -1) columns[mimeTypeIndex].getString(row) else null
                if (mimeType != null) fileTypeLookup.lookup(mimeType) else null
            }
            SortModel.SORT_DIMENSION_ID_DATE -> {
                if (lastModifiedIndex != -1 && !columns[lastModifiedIndex].isNull(row)) {
                    columns[lastModifiedIndex].getLong(row)
                } else {
                    Long.MAX_VALUE // Items with null timestamps go to the bottom
                }
            }
            SortModel.SORT_DIMENSION_ID_SIZE -> {
                if (sizeIndex != -1 && !columns[sizeIndex].isNull(row)) {
                    columns[sizeIndex].getLong(row)
                } else {
                    null
                }
            }
            else -> null
        }
    }

    /** Re-sorts the wrapper in-place using the specified dimension. */
    fun reSort(dimension: SortDimension) {
        sortDimension = dimension
        sortedIndices = sortIndices(sortDimension)
    }

    /**
     * Returns the document IDs in the current sorted order.
     *
     * Note: This method generates a new array of strings on each call.
     */
    fun getModelIds(): Array<String> {
        return Array(rowCount) { i -> modelIds[sortedIndices[i]] }
    }

    override fun getCount(): Int = rowCount

    override fun getColumnNames(): Array<String> = columnNames

    // The 'position' property is inherited from AbstractCursor and represents the current row
    // index.
    override fun getString(column: Int): String? =
        columns[column].getString(sortedIndices[position])

    override fun getShort(column: Int): Short =
        columns[column].getLong(sortedIndices[position]).toShort()

    override fun getInt(column: Int): Int = columns[column].getLong(sortedIndices[position]).toInt()

    override fun getLong(column: Int): Long = columns[column].getLong(sortedIndices[position])

    // Float array storage is omitted to keep the ColumnStorage abstraction simple. Instead we cast
    // the double column to float, as DocumentUI rarely uses primitive floats.
    override fun getFloat(column: Int): Float =
        columns[column].getDouble(sortedIndices[position]).toFloat()

    override fun getDouble(column: Int): Double = columns[column].getDouble(sortedIndices[position])

    override fun getBlob(column: Int): ByteArray? = columns[column].getBlob(sortedIndices[position])

    override fun isNull(column: Int): Boolean = columns[column].isNull(sortedIndices[position])

    override fun getType(column: Int): Int = columns[column].getType(sortedIndices[position])

    override fun getExtras(): Bundle = cursor.extras ?: Bundle.EMPTY

    /**
     * Delegate content observation registration to the underlying cursor to ensure we receive
     * updates when the source data changes.
     */
    override fun registerContentObserver(observer: ContentObserver) {
        cursor.registerContentObserver(observer)
    }

    override fun unregisterContentObserver(observer: ContentObserver) {
        cursor.unregisterContentObserver(observer)
    }

    override fun close() {
        super.close()
        cursor.close()
    }

    companion object {
        private const val TAG = "InMemorySortingCursor"
    }
}
