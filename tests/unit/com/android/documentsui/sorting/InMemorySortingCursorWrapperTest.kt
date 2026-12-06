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

import android.database.ContentObserver
import android.database.Cursor
import android.database.MatrixCursor
import android.database.MergeCursor
import android.provider.DocumentsContract.Document
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.UserId
import com.android.documentsui.roots.RootCursorWrapper
import com.android.documentsui.testing.SortModels
import com.android.documentsui.testing.TestFileTypeLookup
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * InMemorySortingCursorWrapper has a strict invariant that it must NOT be initialized on the main
 * thread, as the heavy disk I/O and sorting will cause severe UI jank. These tests run on the
 * instrumentation test thread, inherently satisfying this requirement.
 */
@RunWith(AndroidJUnit4::class)
@SmallTest
class InMemorySortingCursorWrapperTest {

    private lateinit var sortModel: SortModel
    private lateinit var fileTypeLookup: TestFileTypeLookup

    private val COLUMNS =
        arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_FLAGS,
        )

    @Before
    fun setUp() {
        sortModel = SortModels.createTestSortModel()
        fileTypeLookup = TestFileTypeLookup()
        // Map common mimes for tests
        fileTypeLookup.fileTypes["image/jpeg"] = "JPEG Image"
        fileTypeLookup.fileTypes["text/plain"] = "Text Document"
        fileTypeLookup.fileTypes[Document.MIME_TYPE_DIR] = "Folder"
    }

    @Test
    fun testObserverDelegation() {
        val cursor = TestMatrixCursor(COLUMNS)
        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_TITLE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )

        var onChangeCalled = false
        val observer =
            object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean) {
                    onChangeCalled = true
                }
            }

        wrapper.registerContentObserver(observer)
        // Trigger a change notification on the underlying cursor to verify delegation.
        cursor.dispatchChange(false)

        assertThat(onChangeCalled).isTrue()

        wrapper.unregisterContentObserver(observer)
        onChangeCalled = false
        cursor.dispatchChange(false)
        assertThat(onChangeCalled).isFalse()
    }

    @Test
    fun testSortTitle_Ascending() {
        val cursor =
            MatrixCursor(COLUMNS).apply {
                addDoc(id = "3", name = "carrot")
                addDoc(id = "2", name = "banana")
                addDoc(id = "1", name = "apple", mimeType = Document.MIME_TYPE_DIR)
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_TITLE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )

        val names = getNames(wrapper)
        // Dirs first, then alphabetical A-Z
        assertThat(names).containsExactly("apple", "banana", "carrot").inOrder()
    }

    @Test
    fun testSortTitle_Descending() {
        val cursor =
            MatrixCursor(COLUMNS).apply {
                addDoc(id = "3", name = "zebra")
                addDoc(id = "2", name = "Apple")
                addDoc(id = "1", name = "Banana", mimeType = Document.MIME_TYPE_DIR)
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_TITLE,
                SortDimension.SORT_DIRECTION_DESCENDING,
            )

        val names = getNames(wrapper)
        // Dirs first, then alphabetical Z-A
        assertThat(names).containsExactly("Banana", "zebra", "Apple").inOrder()
    }

    @Test
    fun testSortSize_Ascending() {
        val cursor =
            MatrixCursor(COLUMNS).apply {
                addDoc(id = "1", name = "date", size = 500)
                addDoc(id = "2", name = "banana", size = 100)
                addDoc(id = "3", name = "carrot", size = 200, mimeType = Document.MIME_TYPE_DIR)
                addDoc(id = "4", name = "apple", size = 50, mimeType = Document.MIME_TYPE_DIR)
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_SIZE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )

        val names = getNames(wrapper)
        // Dirs first (sorted by size ascending), then files (sorted by size ascending)
        assertThat(names).containsExactly("apple", "carrot", "banana", "date").inOrder()
    }

    @Test
    fun testSortSize_Descending() {
        val cursor =
            MatrixCursor(COLUMNS).apply {
                addDoc(id = "1", name = "date", size = 500)
                addDoc(id = "2", name = "banana", size = 100)
                addDoc(id = "3", name = "carrot", size = 200, mimeType = Document.MIME_TYPE_DIR)
                addDoc(id = "4", name = "apple", size = 50, mimeType = Document.MIME_TYPE_DIR)
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_SIZE,
                SortDimension.SORT_DIRECTION_DESCENDING,
            )

        val names = getNames(wrapper)
        // Dirs first (sorted by size descending), then files (sorted by size descending)
        assertThat(names).containsExactly("carrot", "apple", "date", "banana").inOrder()
    }

    @Test
    fun testSortDate_Descending_WithNullTimestamps() {
        val cursor =
            MatrixCursor(COLUMNS).apply {
                addDoc(id = "1", name = "apple", lastModified = 1000L)
                addDoc(id = "2", name = "banana", lastModified = 5000L)
                addDoc(
                    id = "3",
                    name = "carrot",
                    lastModified = null,
                ) // Null timestamp for active downloads
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_DATE,
                SortDimension.SORT_DIRECTION_DESCENDING,
            )

        val names = getNames(wrapper)
        // Active downloads (Long.MAX_VALUE) first in descending, then newest, then oldest.
        assertThat(names).containsExactly("carrot", "banana", "apple").inOrder()
    }

    @Test
    fun testSortDate_Ascending_WithNullTimestamps() {
        val cursor =
            MatrixCursor(COLUMNS).apply {
                addDoc(id = "1", name = "apple", lastModified = 1000L)
                addDoc(id = "2", name = "banana", lastModified = 5000L)
                addDoc(id = "3", name = "carrot", lastModified = null)
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_DATE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )

        val names = getNames(wrapper)
        // Ascending means smallest date first. Downloading has Long.MAX_VALUE so it goes last.
        assertThat(names).containsExactly("apple", "banana", "carrot").inOrder()
    }

    @Test
    fun testSortFileType_Ascending() {
        val cursor =
            MatrixCursor(COLUMNS).apply {
                addDoc(id = "1", name = "apple", mimeType = "text/plain")
                addDoc(id = "2", name = "banana", mimeType = "image/jpeg")
                addDoc(id = "3", name = "carrot", mimeType = Document.MIME_TYPE_DIR)
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_FILE_TYPE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )

        val names = getNames(wrapper)
        // Dirs first. Then JPEG Image vs Text Document
        assertThat(names).containsExactly("carrot", "banana", "apple").inOrder()
    }

    @Test
    fun testDocumentInfoCreation() {
        val cursor =
            MatrixCursor(COLUMNS).apply {
                addDoc(
                    id = "test_id",
                    name = "apple",
                    size = 1024L,
                    lastModified = 5000L,
                    mimeType = "image/jpeg",
                    flags = Document.FLAG_SUPPORTS_DELETE,
                )
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_TITLE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )
        wrapper.moveToFirst()

        // This implicitly tests our columnar getters (getString, getLong, getInt, isNull)
        val docInfo = DocumentInfo.fromCursor(wrapper, UserId.DEFAULT_USER, "test_authority")

        assertThat(docInfo.documentId).isEqualTo("test_id")
        assertThat(docInfo.displayName).isEqualTo("apple")
        assertThat(docInfo.size).isEqualTo(1024L)
        assertThat(docInfo.lastModified).isEqualTo(5000L)
        assertThat(docInfo.mimeType).isEqualTo("image/jpeg")
        assertThat(docInfo.flags).isEqualTo(Document.FLAG_SUPPORTS_DELETE)
        assertThat(docInfo.authority).isEqualTo("test_authority")
    }

    @Test
    fun testReSort() {
        val cursor =
            MatrixCursor(COLUMNS).apply {
                addDoc(id = "1", name = "banana", size = 100)
                addDoc(id = "2", name = "apple", size = 200)
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_TITLE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )

        assertThat(getNames(wrapper)).containsExactly("apple", "banana").inOrder()

        // Re-sort by size descending
        val sizeDimension = sortModel.getDimensionById(SortModel.SORT_DIMENSION_ID_SIZE)!!
        sizeDimension.mSortDirection = SortDimension.SORT_DIRECTION_DESCENDING
        wrapper.reSort(sizeDimension)

        assertThat(getNames(wrapper)).containsExactly("apple", "banana").inOrder() // 200 > 100

        // Re-sort by name descending
        val titleDimension = sortModel.getDimensionById(SortModel.SORT_DIMENSION_ID_TITLE)!!
        titleDimension.mSortDirection = SortDimension.SORT_DIRECTION_DESCENDING
        wrapper.reSort(titleDimension)

        assertThat(getNames(wrapper)).containsExactly("banana", "apple").inOrder()
    }

    @Test
    fun testGetModelIds() {
        val cursor =
            MatrixCursor(COLUMNS).apply {
                addDoc(id = "id_c", name = "carrot")
                addDoc(id = "id_b", name = "banana")
                addDoc(id = "id_a", name = "apple")
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_TITLE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )

        assertThat(wrapper.getModelIds().asList()).containsExactly("id_a", "id_b", "id_c").inOrder()
    }

    @Test
    fun testRootCursorWrapperColumns() {
        val rootColumns =
            COLUMNS +
                arrayOf(
                    RootCursorWrapper.COLUMN_USER_ID,
                    RootCursorWrapper.COLUMN_AUTHORITY,
                    RootCursorWrapper.COLUMN_ROOT_ID,
                    RootCursorWrapper.COLUMN_LIMITED_FUNCTIONALITY_WHEN_OFFLINE,
                )
        val cursor =
            MatrixCursor(rootColumns).apply {
                newRow().apply {
                    add("1") // id
                    add("apple") // name
                    add(10L) // size
                    add(1000L) // lastModified
                    add("text/plain") // mime
                    add(0) // flags
                    add(10) // userId
                    add("auth") // authority
                    add("root") // rootId
                    add(1) // limitedFunctionality
                }
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_TITLE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )
        wrapper.moveToFirst()

        assertThat(wrapper.getLong(wrapper.getColumnIndex(RootCursorWrapper.COLUMN_USER_ID)))
            .isEqualTo(10L)
        assertThat(wrapper.getString(wrapper.getColumnIndex(RootCursorWrapper.COLUMN_AUTHORITY)))
            .isEqualTo("auth")
        assertThat(wrapper.getString(wrapper.getColumnIndex(RootCursorWrapper.COLUMN_ROOT_ID)))
            .isEqualTo("root")
        assertThat(
                wrapper.getLong(
                    wrapper.getColumnIndex(
                        RootCursorWrapper.COLUMN_LIMITED_FUNCTIONALITY_WHEN_OFFLINE
                    )
                )
            )
            .isEqualTo(1L)
    }

    @Test
    fun testFallbackCasting() {
        // This test verifies the fallback code path where source cursor types don't match our
        // expected storage types (e.g. String vs Long).
        val cursor =
            MatrixCursor(COLUMNS).apply {
                // Add a row where size (LongColumn) is a String in the source cursor
                newRow().apply {
                    add("1") // id
                    add("apple") // name
                    add("500") // size as String
                    add(1000L) // lastModified
                    add("text/plain") // mime
                    add(0) // flags
                }
                // Add a row where flags (LongColumn) is an Int
                newRow().apply {
                    add("2") // id
                    add("banana") // name
                    add(100L) // size
                    add(2000L) // lastModified
                    add("text/plain") // mime
                    add(1) // flags as Int
                }
                // Add a row where size (LongColumn) is an unparseable String
                newRow().apply {
                    add("3") // id
                    add("carrot") // name
                    add("unparseable") // size as String
                    add(3000L) // lastModified
                    add("text/plain") // mime
                    add(0) // flags
                }
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_TITLE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )

        wrapper.moveToFirst()
        assertThat(wrapper.getLong(wrapper.getColumnIndex(Document.COLUMN_SIZE))).isEqualTo(500L)

        wrapper.moveToNext()
        assertThat(wrapper.getLong(wrapper.getColumnIndex(Document.COLUMN_FLAGS))).isEqualTo(1L)

        wrapper.moveToNext()
        // Verify that unparseable string falls back to -1L (Unknown)
        assertThat(wrapper.getLong(wrapper.getColumnIndex(Document.COLUMN_SIZE))).isEqualTo(-1L)
    }

    /**
     * Verifies that COLUMN_USER_ID is correctly identified as a virtual column, extracted using
     * getInt(), and stored in the internal LongColumn.
     */
    @Test
    fun testVirtualColumn_UserId() {
        val virtualColumns =
            arrayOf(
                Document.COLUMN_DOCUMENT_ID,
                Document.COLUMN_DISPLAY_NAME,
                RootCursorWrapper.COLUMN_USER_ID,
            )
        val cursor =
            MatrixCursor(virtualColumns).apply {
                newRow().apply {
                    add("1") // ID.
                    add("apple") // Name.
                    add(42) // User ID value.
                }
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_TITLE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )

        wrapper.moveToFirst()
        val index = wrapper.getColumnIndex(RootCursorWrapper.COLUMN_USER_ID)
        assertThat(wrapper.getInt(index)).isEqualTo(42)
    }

    /**
     * Verifies that COLUMN_LIMITED_FUNCTIONALITY_WHEN_OFFLINE is correctly identified as a virtual
     * column, extracted using getInt(), and stored in the internal LongColumn.
     */
    @Test
    fun testVirtualColumn_LimitedFunctionality() {
        val virtualColumns =
            arrayOf(
                Document.COLUMN_DOCUMENT_ID,
                Document.COLUMN_DISPLAY_NAME,
                RootCursorWrapper.COLUMN_LIMITED_FUNCTIONALITY_WHEN_OFFLINE,
            )
        val cursor =
            MatrixCursor(virtualColumns).apply {
                newRow().apply {
                    add("1") // ID.
                    add("apple") // Name.
                    add(1) // Limited functionality offline flag (1 = true).
                }
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_TITLE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )

        wrapper.moveToFirst()
        val index =
            wrapper.getColumnIndex(RootCursorWrapper.COLUMN_LIMITED_FUNCTIONALITY_WHEN_OFFLINE)
        assertThat(wrapper.getInt(index)).isEqualTo(1)
    }

    /**
     * Verifies that COLUMN_AUTHORITY is correctly identified as a virtual column, extracted using
     * getString(), and stored in the internal StringColumn.
     */
    @Test
    fun testVirtualColumn_Authority() {
        val virtualColumns =
            arrayOf(
                Document.COLUMN_DOCUMENT_ID,
                Document.COLUMN_DISPLAY_NAME,
                RootCursorWrapper.COLUMN_AUTHORITY,
            )
        val cursor =
            MatrixCursor(virtualColumns).apply {
                newRow().apply {
                    add("1") // ID.
                    add("apple") // Name.
                    add("com.example.provider") // Authority value.
                }
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_TITLE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )

        wrapper.moveToFirst()
        val index = wrapper.getColumnIndex(RootCursorWrapper.COLUMN_AUTHORITY)
        assertThat(wrapper.getString(index)).isEqualTo("com.example.provider")
    }

    /**
     * Verifies that COLUMN_ROOT_ID is correctly identified as a virtual column, extracted using
     * getString(), and stored in the internal StringColumn.
     */
    @Test
    fun testVirtualColumn_RootId() {
        val virtualColumns =
            arrayOf(
                Document.COLUMN_DOCUMENT_ID,
                Document.COLUMN_DISPLAY_NAME,
                RootCursorWrapper.COLUMN_ROOT_ID,
            )
        val cursor =
            MatrixCursor(virtualColumns).apply {
                newRow().apply {
                    add("1") // ID.
                    add("apple") // Name.
                    add("my-root-id") // Root ID value.
                }
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_TITLE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )

        wrapper.moveToFirst()
        val index = wrapper.getColumnIndex(RootCursorWrapper.COLUMN_ROOT_ID)
        assertThat(wrapper.getString(index)).isEqualTo("my-root-id")
    }

    /**
     * Verifies that Document.COLUMN_ICON and Document.COLUMN_CONTENT_SYNC_STATE_FLAGS are correctly
     * identified as numeric columns and stored in LongColumn.
     */
    @Test
    fun testNumericColumns_IconAndSyncFlags() {
        val columns =
            arrayOf(
                Document.COLUMN_DOCUMENT_ID,
                Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_ICON,
                Document.COLUMN_CONTENT_SYNC_STATE_FLAGS,
            )
        val cursor =
            MatrixCursor(columns).apply {
                newRow().apply {
                    add("1") // ID
                    add("apple") // Name
                    add(123) // Icon
                    add(456) // Sync Flags
                }
            }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_TITLE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )

        wrapper.moveToFirst()
        assertThat(wrapper.getInt(wrapper.getColumnIndex(Document.COLUMN_ICON))).isEqualTo(123)
        assertThat(wrapper.getInt(wrapper.getColumnIndex(Document.COLUMN_CONTENT_SYNC_STATE_FLAGS)))
            .isEqualTo(456)

        // Verify they are actually stored as LongColumn by checking getType
        assertThat(wrapper.getType(wrapper.getColumnIndex(Document.COLUMN_ICON)))
            .isEqualTo(Cursor.FIELD_TYPE_INTEGER)
        assertThat(
                wrapper.getType(wrapper.getColumnIndex(Document.COLUMN_CONTENT_SYNC_STATE_FLAGS))
            )
            .isEqualTo(Cursor.FIELD_TYPE_INTEGER)
    }

    /**
     * Verifies that standard non-virtual columns are not intercepted by the virtual column handler
     * and instead fall back to standard cursor type extraction.
     */
    @Test
    fun testVirtualColumn_StandardColumnNotTrapped() {
        val cursor = MatrixCursor(COLUMNS).apply { addDoc(id = "1", name = "apple", flags = 123) }

        val wrapper =
            createWrapper(
                cursor,
                SortModel.SORT_DIMENSION_ID_TITLE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )

        wrapper.moveToFirst()
        val index = wrapper.getColumnIndex(Document.COLUMN_FLAGS)
        assertThat(wrapper.getInt(index)).isEqualTo(123)
    }

    /**
     * Verifies that MergeCursor with underlying cursors where column order is different are
     * handled.
     */
    @Test
    fun testMergeCursor() {
        // Inverse order of COLUMNS, no MIME type.
        val differentColumns =
            arrayOf(
                Document.COLUMN_FLAGS,
                Document.COLUMN_LAST_MODIFIED,
                Document.COLUMN_SIZE,
                Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_DOCUMENT_ID,
            )
        val cursor1 =
            MatrixCursor(differentColumns).apply {
                newRow().apply {
                    add(0)
                    add(1000L)
                    add(10L)
                    add("pineapple")
                    add("4")
                }
                newRow().apply {
                    add(0)
                    add(1000L)
                    add(10L)
                    add("passionfruit")
                    add("5")
                }
            }
        val cursor2 =
            MatrixCursor(COLUMNS).apply {
                addDoc(id = "3", name = "carrot")
                addDoc(id = "2", name = "banana")
                addDoc(id = "1", name = "apple")
            }

        val wrapper =
            createWrapper(
                MergeCursor(arrayOf(cursor1, cursor2)),
                SortModel.SORT_DIMENSION_ID_TITLE,
                SortDimension.SORT_DIRECTION_ASCENDING,
            )

        val names = getNames(wrapper)
        assertThat(names)
            .containsExactly("apple", "banana", "carrot", "passionfruit", "pineapple")
            .inOrder()
    }

    private fun MatrixCursor.addDoc(
        id: String = "test_id",
        name: String = "apple",
        size: Long = 10L,
        lastModified: Long? = 1000L,
        mimeType: String = "text/plain",
        flags: Int = 0,
    ) {
        newRow().apply {
            add(id)
            add(name)
            add(size)
            add(lastModified)
            add(mimeType)
            add(flags)
        }
    }

    private fun getNames(cursor: Cursor): List<String> {
        val names = mutableListOf<String>()
        val index = cursor.getColumnIndex(Document.COLUMN_DISPLAY_NAME)
        cursor.moveToPosition(-1)
        while (cursor.moveToNext()) {
            names.add(cursor.getString(index))
        }
        return names
    }

    private fun createWrapper(
        cursor: Cursor,
        dimensionId: Int,
        direction: Int,
    ): InMemorySortingCursorWrapper {
        sortModel.sortByUser(dimensionId, direction)
        val dimension = sortModel.getDimensionById(dimensionId)
        return InMemorySortingCursorWrapper(cursor, dimension!!, fileTypeLookup)
    }

    private class TestMatrixCursor(columnNames: Array<String>) : MatrixCursor(columnNames) {
        fun dispatchChange(selfChange: Boolean) {
            super.onChange(selfChange)
        }
    }
}
