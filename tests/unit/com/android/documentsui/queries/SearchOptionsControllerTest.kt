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

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.provider.DocumentsContract
import android.provider.Flags.FLAG_ENABLE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API
import android.widget.LinearLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.documentsui.MetricConsts
import com.android.documentsui.R
import com.android.documentsui.base.DocumentInfo
import com.android.documentsui.base.RootInfo
import com.android.documentsui.base.UserId
import com.android.documentsui.flags.Flags.FLAG_USE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API
import com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3
import com.android.documentsui.flags.Flags.FLAG_USE_SEARCH_V2_READ_ONLY
import com.android.documentsui.flags.Flags.FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS
import com.android.documentsui.loaders.QUERY_ARG_LAST_MODIFIED_BEFORE
import com.android.documentsui.rules.OverrideFlagsRule
import com.android.documentsui.testing.TestMenu
import com.android.documentsui.util.Material3Config.Companion.getRes
import com.google.android.material.chip.Chip
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.spy

class TestSearchOptionsListener : SearchOptionsListener {
    var optionsState: SearchOptionsState? = null

    override fun onOptionsChanged(options: SearchOptionsState) {
        optionsState = options
    }
}

@EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY)
@RunWith(AndroidJUnit4::class)
@SmallTest
class SearchOptionsControllerTest {
    @get:Rule val setFlags = OverrideFlagsRule()

    @get:Rule val checkFlags = DeviceFlagsValueProvider.createCheckFlagsRule()

    lateinit var context: Context
    lateinit var controller: SearchOptionsController
    lateinit var container: LinearLayout
    val optionsListener = TestSearchOptionsListener()

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        container = spy(LinearLayout(context))
        controller = SearchOptionsController(container)
        controller.setOptionChangeListener(optionsListener)
    }

    @Test
    @DisableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    fun testOptionsUpdateWorks() {
        for (e in enumValues<SearchLocationOption>()) {
            controller.onLocationSelected(e.value)
            controller.notifyOptionsChangeListener()
            assertEquals(optionsListener.optionsState!!.location, e)
        }
        for (e in enumValues<LastModifiedOption>()) {
            controller.onLastModifiedSelected(e.value)
            controller.notifyOptionsChangeListener()
            assertEquals(optionsListener.optionsState!!.lastModified, e)
        }
        for (e in enumValues<FileTypeOption>()) {
            controller.onFileTypeSelected(e.value)
            controller.notifyOptionsChangeListener()
            assertEquals(optionsListener.optionsState!!.fileType, e)
        }
    }

    @Test
    @DisableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    fun testGetOptionsQueryArgs() {
        // Reset the options to minimum filtering state.
        controller.onLocationSelected(SearchLocationOption.EVERYWHERE.ordinal)
        controller.onLastModifiedSelected(LastModifiedOption.ANY_TIME.ordinal)
        controller.onFileTypeSelected(FileTypeOption.ANY_TYPE.ordinal)

        val queryArgs = controller.getOptionsQueryArgs()
        // Expect no query args with the default (no limits) settings.
        assertEquals(queryArgs.size, 0)
    }

    @Test
    @DisableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    fun testSetSelectedFileType() {
        controller.setSelectedFileType(MetricConsts.TYPE_CHIP_AUDIOS)
        controller.notifyOptionsChangeListener()
        assertEquals(optionsListener.optionsState!!.fileType, FileTypeOption.AUDIO)

        controller.setSelectedFileType(MetricConsts.TYPE_CHIP_VIDEOS)
        controller.notifyOptionsChangeListener()
        assertEquals(optionsListener.optionsState!!.fileType, FileTypeOption.VIDEO)

        controller.setSelectedFileType(MetricConsts.TYPE_CHIP_IMAGES)
        controller.notifyOptionsChangeListener()
        assertEquals(optionsListener.optionsState!!.fileType, FileTypeOption.IMAGES)

        controller.setSelectedFileType(MetricConsts.TYPE_CHIP_DOCS)
        controller.notifyOptionsChangeListener()
        assertEquals(optionsListener.optionsState!!.fileType, FileTypeOption.DOCUMENTS)
    }

    @Test(expected = IllegalArgumentException::class)
    @DisableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    fun testSetSelectedInvalidFileType() {
        controller.setSelectedFileType(MetricConsts.TYPE_CHIP_FROM_THIS_WEEK)
    }

    @Test
    @DisableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    fun testStateSaving() {
        val expectedTypeOption = FileTypeOption.IMAGES
        val expectedLocationOption = SearchLocationOption.EVERYWHERE
        val expectedModifiedOption = LastModifiedOption.LAST_30_DAYS

        val root =
            RootInfo().apply {
                userId = UserId.of(101)
                authority = "root-authority"
                rootId = "root-123"
            }

        controller.setSearchableLocation(root, null)
        controller.onFileTypeSelected(expectedTypeOption.value)
        controller.onLocationSelected(expectedLocationOption.value)
        controller.onLastModifiedSelected(expectedModifiedOption.value)

        val bundle = Bundle()
        controller.saveState(bundle)

        // Change options to different values. When changing root, expect the default location for
        // a new root to be expected. For other values, expect the on..Selected() method to return
        // true, indicating that the value supplied is different than the value set.
        assertThat(controller.onFileTypeSelected(FileTypeOption.AUDIO.value)).isTrue()
        assertThat(controller.onLocationSelected(SearchLocationOption.ROOT_FOLDER.value)).isTrue()
        assertThat(controller.onLastModifiedSelected(LastModifiedOption.LAST_7_DAYS.value)).isTrue()
        assertThat(
                controller.setSearchableLocation(
                    RootInfo().apply {
                        userId = UserId.of(102)
                        authority = "another-root-authority"
                        rootId = "root-456"
                    },
                    null,
                )
            )
            .isEqualTo(SearchLocationOption.ROOT_FOLDER)

        controller.restoreState(bundle)

        val listener =
            object : SearchOptionsListener {
                override fun onOptionsChanged(options: SearchOptionsState) {
                    assertThat(options.fileType).isEqualTo(expectedTypeOption)
                    assertThat(options.location).isEqualTo(expectedLocationOption)
                    assertThat(options.lastModified).isEqualTo(expectedModifiedOption)
                }
            }
        controller.setOptionChangeListener(listener)
        controller.notifyOptionsChangeListener()
        // Setting root back to the current root does not modify the location.
        assertThat(controller.setSearchableLocation(root, null))
            .isEqualTo(SearchLocationOption.EVERYWHERE)

        // However, if we set to a different root, the location goes back to ROOT_FOLDER.
        assertThat(
                controller.setSearchableLocation(
                    RootInfo().apply {
                        userId = UserId.of(102)
                        authority = "some-other-authority"
                        rootId = "root-789"
                    },
                    null,
                )
            )
            .isEqualTo(SearchLocationOption.ROOT_FOLDER)
    }

    @Test
    @DisableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    fun testLastModifiedAccuracy() {
        controller.onLastModifiedSelected(LastModifiedOption.LAST_DAY.value)
        val queryArgs = controller.getOptionsQueryArgs()
        val threshold = queryArgs.getLong(DocumentsContract.QUERY_ARG_LAST_MODIFIED_AFTER)

        val zone = ZoneId.systemDefault()
        val expected = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()

        assertThat(threshold).isEqualTo(expected)
    }

    @Test
    @EnableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    fun testLastModifiedAccuracy_updated() {
        controller.onLastModifiedSelected(LastModifiedOption.LAST_DAY.value)
        val queryArgs = controller.getOptionsQueryArgs()
        val threshold = queryArgs.getLong(DocumentsContract.QUERY_ARG_LAST_MODIFIED_AFTER)

        val zone = ZoneId.systemDefault()
        val expected = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()

        assertThat(threshold).isEqualTo(expected)
    }

    @Test
    @EnableFlags(
        FLAG_USE_SEARCH_V2_READ_ONLY,
        FLAG_USE_MATERIAL3,
        FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS,
    )
    fun testLastModifiedBefore() {
        val zone = ZoneId.systemDefault()
        val todayStart = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()

        // Yesterday (LAST_2_DAYS) should have todayStart as upper bound
        controller.onLastModifiedSelected(LastModifiedOption.LAST_2_DAYS.value)
        val queryArgs = controller.getOptionsQueryArgs()
        assertEquals(todayStart, queryArgs.getLong(QUERY_ARG_LAST_MODIFIED_BEFORE))
    }

    @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
    @DisableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    @Test
    fun testLastModifiedBefore_flagDisabled() {
        // Last Year (LAST_365_DAYS) when flag is OFF should NOT have an upper bound
        controller.onLastModifiedSelected(LastModifiedOption.LAST_365_DAYS.value)
        val queryArgs = controller.getOptionsQueryArgs()
        assertEquals(0L, queryArgs.getLong(QUERY_ARG_LAST_MODIFIED_BEFORE))
    }

    @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
    @DisableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    @Test
    fun testAllLastModifiedOptions() {
        val zone = ZoneId.systemDefault()

        for (option in enumValues<LastModifiedOption>()) {
            if (option == LastModifiedOption.ANY_TIME) continue

            controller.onLastModifiedSelected(option.value)
            val queryArgs = controller.getOptionsQueryArgs()
            val threshold = queryArgs.getLong(DocumentsContract.QUERY_ARG_LAST_MODIFIED_AFTER)

            val expectedThreshold = option.getRangeStart(zone)
            assertThat(threshold).isEqualTo(expectedThreshold)
        }
    }

    @EnableFlags(
        FLAG_USE_SEARCH_V2_READ_ONLY,
        FLAG_USE_MATERIAL3,
        FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS,
    )
    @Test
    fun testAllLastModifiedOptions_updatedLastModifiedFilters() {
        val zone = ZoneId.systemDefault()

        for (option in enumValues<LastModifiedOption>()) {
            if (option == LastModifiedOption.ANY_TIME) continue

            controller.onLastModifiedSelected(option.value)
            val queryArgs = controller.getOptionsQueryArgs()
            val threshold = queryArgs.getLong(DocumentsContract.QUERY_ARG_LAST_MODIFIED_AFTER)

            val expectedThreshold = option.getRangeStart(zone)

            assertThat(threshold).isEqualTo(expectedThreshold)
        }
    }

    @Test
    @EnableFlags(
        FLAG_USE_SEARCH_V2_READ_ONLY,
        FLAG_USE_MATERIAL3,
        FLAG_USE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API,
    )
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
    @RequiresFlagsEnabled(FLAG_ENABLE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API)
    fun testSetSearchableLocation_defaultsToThisFolder() {
        val root =
            RootInfo().apply {
                authority = "root-authority"
                rootId = "root-123"
            }
        val folder =
            DocumentInfo().apply {
                authority = "root-authority"
                documentId = "folder-123"
                flags = DocumentInfo.FLAG_SUPPORTS_SUBTREE_SEARCH
            }

        val location = controller.setSearchableLocation(root, folder)

        assertEquals(SearchLocationOption.THIS_FOLDER, location)
    }

    @Test
    @EnableFlags(
        FLAG_USE_SEARCH_V2_READ_ONLY,
        FLAG_USE_MATERIAL3,
        FLAG_USE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API,
    )
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
    @RequiresFlagsEnabled(FLAG_ENABLE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API)
    fun testSetSearchableLocation_defaultsToRootFolder_whenNoSubtreeSearchSupport() {
        val root =
            RootInfo().apply {
                authority = "root-authority"
                rootId = "root-123"
            }
        val folder =
            DocumentInfo().apply {
                authority = "root-authority"
                documentId = "folder-123"
                flags = 0 // No search support
            }

        val location = controller.setSearchableLocation(root, folder)

        assertEquals(SearchLocationOption.ROOT_FOLDER, location)
    }

    @Test
    @EnableFlags(
        FLAG_USE_SEARCH_V2_READ_ONLY,
        FLAG_USE_MATERIAL3,
        FLAG_USE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API,
    )
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
    @RequiresFlagsEnabled(FLAG_ENABLE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API)
    fun testSetSearchableLocation_sameLocation_doesNotChangeOptions() {
        val root =
            RootInfo().apply {
                authority = "root-authority"
                rootId = "root-123"
            }
        val folder =
            DocumentInfo().apply {
                authority = "root-authority"
                documentId = "folder-123"
                flags = DocumentInfo.FLAG_SUPPORTS_SUBTREE_SEARCH
            }

        controller.setSearchableLocation(root, folder)
        controller.onLocationSelected(SearchLocationOption.EVERYWHERE.value)
        controller.onLastModifiedSelected(LastModifiedOption.LAST_7_DAYS.value)

        val location = controller.setSearchableLocation(root, folder)
        controller.notifyOptionsChangeListener()

        // Check the search options won't change based on the root/folder.
        assertEquals(SearchLocationOption.EVERYWHERE, location)
        assertEquals(SearchLocationOption.EVERYWHERE, optionsListener.optionsState!!.location)
        assertEquals(LastModifiedOption.LAST_7_DAYS, optionsListener.optionsState!!.lastModified)
    }

    @Test
    @EnableFlags(
        FLAG_USE_SEARCH_V2_READ_ONLY,
        FLAG_USE_MATERIAL3,
        FLAG_USE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API,
    )
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
    @RequiresFlagsEnabled(FLAG_ENABLE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API)
    fun testUpdateMenu_hidesThisFolder_whenAtRoot() {
        val root =
            RootInfo().apply {
                authority = "root-authority"
                rootId = "root-123"
                documentId = "doc-root"
            }
        val folder =
            DocumentInfo().apply {
                authority = "root-authority"
                documentId = "doc-root"
                flags = DocumentInfo.FLAG_SUPPORTS_SUBTREE_SEARCH
            }

        controller.setSearchableLocation(root, folder)

        val menu = TestMenu.create(R.id.root_folder_option, R.id.this_folder_option)
        controller.updateMenu(menu, SearchLocationOption.ROOT_FOLDER.value, context)

        val thisFolderItem = menu.findItem(R.id.this_folder_option)
        assertEquals(false, thisFolderItem.isVisible)
    }

    @Test
    @EnableFlags(
        FLAG_USE_SEARCH_V2_READ_ONLY,
        FLAG_USE_MATERIAL3,
        FLAG_USE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API,
    )
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
    @RequiresFlagsEnabled(FLAG_ENABLE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API)
    fun testUpdateMenu_showsThisFolder_whenInSubfolder() {
        val root =
            RootInfo().apply {
                authority = "root-authority"
                rootId = "root-123"
                documentId = "doc-root"
            }
        val folder =
            DocumentInfo().apply {
                authority = "root-authority"
                documentId = "folder-456"
                flags = DocumentInfo.FLAG_SUPPORTS_SUBTREE_SEARCH
            }

        controller.setSearchableLocation(root, folder)

        val menu = TestMenu.create(R.id.root_folder_option, R.id.this_folder_option)
        controller.updateMenu(menu, SearchLocationOption.THIS_FOLDER.value, context)

        val thisFolderItem = menu.findItem(R.id.this_folder_option)
        assertEquals(true, thisFolderItem.isVisible)
    }

    @Test
    @EnableFlags(
        FLAG_USE_SEARCH_V2_READ_ONLY,
        FLAG_USE_MATERIAL3,
        FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS,
    )
    fun testUpdateMenu_displays_updated_last_modified_filters() {
        val menu =
            TestMenu.create(
                R.id.last_modified_7_days_option,
                R.id.last_modified_week_option,
                R.id.last_modified_30_days_option,
                R.id.last_modified_month_option,
                R.id.last_modified_this_year_option,
            )
        controller.updateMenu(menu, LastModifiedOption.ANY_TIME.value, context)

        val days7Item = menu.findItem(R.id.last_modified_7_days_option)
        val weekItem = menu.findItem(R.id.last_modified_week_option)
        val days30Item = menu.findItem(R.id.last_modified_30_days_option)
        val monthItem = menu.findItem(R.id.last_modified_month_option)
        val thisYearOption = menu.findItem(R.id.last_modified_this_year_option)

        assertEquals(true, days7Item.isVisible)
        assertEquals(false, weekItem.isVisible)
        assertEquals(true, days30Item.isVisible)
        assertEquals(false, monthItem.isVisible)
        assertEquals(true, thisYearOption.isVisible)
    }

    @Test
    @EnableFlags(FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3)
    @DisableFlags(FLAG_USE_UPDATED_LAST_MODIFIED_FILTERS)
    fun testUpdateMenu_hides_updated_last_modified_filters() {
        val menu =
            TestMenu.create(
                R.id.last_modified_7_days_option,
                R.id.last_modified_week_option,
                R.id.last_modified_30_days_option,
                R.id.last_modified_month_option,
                R.id.last_modified_this_year_option,
            )
        controller.updateMenu(menu, LastModifiedOption.ANY_TIME.value, context)

        val days7Item = menu.findItem(R.id.last_modified_7_days_option)
        val weekItem = menu.findItem(R.id.last_modified_week_option)
        val days30Item = menu.findItem(R.id.last_modified_30_days_option)
        val monthItem = menu.findItem(R.id.last_modified_month_option)
        val thisYearOption = menu.findItem(R.id.last_modified_this_year_option)

        assertEquals(false, days7Item.isVisible)
        assertEquals(true, weekItem.isVisible)
        assertEquals(false, days30Item.isVisible)
        assertEquals(true, monthItem.isVisible)
        assertEquals(false, thisYearOption.isVisible)
    }

    @Test
    fun testComputeChipTextForLocation() {
        // Required by the Chip component below.
        context.setTheme(getRes(R.style.DocumentsTheme))
        context.theme.applyStyle(getRes(R.style.DocumentsDefaultTheme), false)

        val locationChip = Chip(context)
        locationChip.id = getRes(R.id.search_location_trigger)
        container.addView(locationChip)

        // 1. ROOT_FOLDER (fallback when currentRoot is null).
        controller.onLocationSelected(SearchLocationOption.ROOT_FOLDER.value)
        controller.show()
        assertEquals(
            context.getString(R.string.search_location_root_folder),
            locationChip.text.toString(),
        )

        // 2. ROOT_FOLDER (with RootInfo title).
        val root =
            RootInfo().apply {
                authority = "root-authority"
                rootId = "root-123"
                title = "Root Title"
            }
        controller.setSearchableLocation(root, null)
        controller.onLocationSelected(SearchLocationOption.ROOT_FOLDER.value)
        controller.show()
        assertEquals("Root Title", locationChip.text.toString())

        // 3. THIS_FOLDER (fallback when currentFolder is null).
        controller.setSearchableLocation(root, null)
        controller.onLocationSelected(SearchLocationOption.THIS_FOLDER.value)
        controller.show()
        assertEquals(
            context.getString(R.string.search_location_this_folder),
            locationChip.text.toString(),
        )

        // 4. THIS_FOLDER (with DocumentInfo displayName).
        val folder =
            DocumentInfo().apply {
                authority = "root-authority"
                documentId = "folder-123"
                displayName = "Folder Display Name"
            }
        controller.setSearchableLocation(root, folder)
        controller.onLocationSelected(SearchLocationOption.THIS_FOLDER.value)
        controller.show()
        assertEquals("Folder Display Name", locationChip.text.toString())

        // 5. EVERYWHERE.
        controller.onLocationSelected(SearchLocationOption.EVERYWHERE.value)
        controller.show()
        assertEquals(
            context.getString(R.string.search_location_everywhere),
            locationChip.text.toString(),
        )
    }
}
