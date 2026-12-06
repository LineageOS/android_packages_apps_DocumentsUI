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

package com.android.documentsui.queries;

import static com.android.documentsui.testing.DrawableAsserts.assertDrawablesEqual;
import static com.android.documentsui.util.Material3Config.getRes;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

import static java.util.Objects.requireNonNull;

import android.content.Context;
import android.os.Bundle;
import android.platform.test.annotations.DesktopTest;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.provider.DocumentsContract;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.documentsui.IconUtils;
import com.android.documentsui.R;
import com.android.documentsui.base.MimeTypes;
import com.android.documentsui.base.Shared;
import com.android.documentsui.flags.Flags;
import com.android.documentsui.rules.OverrideFlagsRule;
import com.android.documentsui.util.VersionUtils;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

@RunWith(AndroidJUnit4.class)
@MediumTest
public final class SearchChipViewManagerTest {

    private static final String LARGE_FILES_CHIP_MIME_TYPE = "";
    private static final String FROM_THIS_WEEK_CHIP_MIME_TYPE = "";
    private static final String[] TEST_MIME_TYPES_INCLUDING_DOCUMENT =
            new String[]{"image/*", "video/*", "text/*"};
    private static final String[] TEST_MIME_TYPES =
            new String[]{"image/*", "video/*"};
    private static final String[] TEST_OTHER_TYPES =
            new String[]{LARGE_FILES_CHIP_MIME_TYPE, FROM_THIS_WEEK_CHIP_MIME_TYPE};
    private static int CHIP_TYPE = 1000;

    private Context mContext;
    private SearchChipViewManager mSearchChipViewManager;
    private LinearLayout mChipGroup;

    @Rule
    public final OverrideFlagsRule mOverrideFlagsRule = new OverrideFlagsRule();

    @Before
    public void setUp() {
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mContext.setTheme(com.android.documentsui.R.style.DocumentsTheme);
        mContext.getTheme().applyStyle(R.style.DocumentsDefaultTheme, false);
        mChipGroup = spy(new LinearLayout(mContext));

        mSearchChipViewManager = new SearchChipViewManager(mChipGroup);
        mSearchChipViewManager.initChipSets(new String[] {"*/*"});
    }

    @Test
    @EnableFlags({
        Flags.FLAG_USE_ALLFILES_ROOT_FOR_RECENTS,
        Flags.FLAG_USE_SEARCH_V2_READ_ONLY,
        Flags.FLAG_USE_MATERIAL3
    })
    public void testInitChipSets_hasCorrectChipCount_noOtherChips() throws Exception {
        mSearchChipViewManager.initChipSets(TEST_MIME_TYPES);
        mSearchChipViewManager.updateChips(new String[] {"*/*"});

        assertThat(mChipGroup.getChildCount()).isEqualTo(TEST_MIME_TYPES.length);
    }

    @Test
    @DisableFlags(Flags.FLAG_USE_ALLFILES_ROOT_FOR_RECENTS)
    public void testInitChipSets_hasCorrectChipCount() throws Exception {
        mSearchChipViewManager.initChipSets(TEST_MIME_TYPES);
        mSearchChipViewManager.updateChips(new String[] {"*/*"});

        assertThat(mChipGroup.getChildCount())
                .isEqualTo(TEST_MIME_TYPES.length + TEST_OTHER_TYPES.length);
    }

    @Test
    @EnableFlags({Flags.FLAG_USE_MATERIAL3})
    public void testChipIcon() {
        mSearchChipViewManager.initChipSets(
                new String[] {"image/*", "audio/*", "video/*", "text/*"});
        mSearchChipViewManager.updateChips(new String[] {"*/*"});

        Chip imageChip = (Chip) mChipGroup.getChildAt(0);
        assertDrawablesEqual(
                requireNonNull(imageChip.getChipIcon()),
                requireNonNull(mContext.getDrawable(R.drawable.ic_chip_image)));
        Chip audioChip = (Chip) mChipGroup.getChildAt(1);
        assertDrawablesEqual(
                requireNonNull(audioChip.getChipIcon()),
                requireNonNull(mContext.getDrawable(R.drawable.ic_chip_audio)));
        Chip videoChip = (Chip) mChipGroup.getChildAt(2);
        assertDrawablesEqual(
                requireNonNull(videoChip.getChipIcon()),
                requireNonNull(mContext.getDrawable(R.drawable.ic_chip_video)));
        Chip documentChip = (Chip) mChipGroup.getChildAt(3);
        assertDrawablesEqual(
                requireNonNull(documentChip.getChipIcon()),
                requireNonNull(mContext.getDrawable(R.drawable.ic_chip_document)));
    }

    @Test
    @DisableFlags({Flags.FLAG_USE_MATERIAL3})
    public void testChipIcon_M3Disabled() {
        mSearchChipViewManager.initChipSets(
                new String[] {"image/*", "audio/*", "video/*", "text/*"});
        mSearchChipViewManager.updateChips(new String[] {"*/*"});

        Chip imageChip = (Chip) mChipGroup.getChildAt(0);
        assertDrawablesEqual(
                requireNonNull(imageChip.getChipIcon()),
                requireNonNull(IconUtils.loadMimeIcon(mContext, "image/*")));
        Chip audioChip = (Chip) mChipGroup.getChildAt(1);
        assertDrawablesEqual(
                requireNonNull(audioChip.getChipIcon()),
                requireNonNull(IconUtils.loadMimeIcon(mContext, "audio/*")));
        Chip videoChip = (Chip) mChipGroup.getChildAt(2);
        assertDrawablesEqual(
                requireNonNull(videoChip.getChipIcon()),
                requireNonNull(IconUtils.loadMimeIcon(mContext, "video/*")));
        Chip documentChip = (Chip) mChipGroup.getChildAt(3);
        assertDrawablesEqual(
                requireNonNull(documentChip.getChipIcon()),
                requireNonNull(IconUtils.loadMimeIcon(mContext, MimeTypes.GENERIC_TYPE)));
    }

    @Test
    @EnableFlags({
        Flags.FLAG_USE_ALLFILES_ROOT_FOR_RECENTS,
        Flags.FLAG_USE_SEARCH_V2_READ_ONLY,
        Flags.FLAG_USE_MATERIAL3
    })
    public void testUpdateChips_hasCorrectChipCount_noOtherChips() throws Exception {
        mSearchChipViewManager.updateChips(TEST_MIME_TYPES);

        assertThat(mChipGroup.getChildCount()).isEqualTo(TEST_MIME_TYPES.length);
    }

    @Test
    @DisableFlags(Flags.FLAG_USE_ALLFILES_ROOT_FOR_RECENTS)
    public void testUpdateChips_hasCorrectChipCount() throws Exception {
        mSearchChipViewManager.updateChips(TEST_MIME_TYPES);

        assertThat(mChipGroup.getChildCount())
                .isEqualTo(TEST_MIME_TYPES.length + TEST_OTHER_TYPES.length);
    }

    @Test
    @EnableFlags({
        Flags.FLAG_USE_ALLFILES_ROOT_FOR_RECENTS,
        Flags.FLAG_USE_SEARCH_V2_READ_ONLY,
        Flags.FLAG_USE_MATERIAL3
    })
    public void testUpdateChips_documentsFilterOnlyAvailableAboveR_noOtherChips() throws Exception {
        mSearchChipViewManager.updateChips(TEST_MIME_TYPES_INCLUDING_DOCUMENT);

        final int totalChipLength = TEST_MIME_TYPES_INCLUDING_DOCUMENT.length;
        if (VersionUtils.isAtLeastR()) {
            assertThat(mChipGroup.getChildCount()).isEqualTo(totalChipLength);
        } else {
            assertThat(mChipGroup.getChildCount()).isEqualTo(totalChipLength - 1);
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_USE_ALLFILES_ROOT_FOR_RECENTS)
    public void testUpdateChips_documentsFilterOnlyAvailableAboveR() throws Exception {
        mSearchChipViewManager.updateChips(TEST_MIME_TYPES_INCLUDING_DOCUMENT);

        final int totalChipLength =
                TEST_MIME_TYPES_INCLUDING_DOCUMENT.length + TEST_OTHER_TYPES.length;
        if (VersionUtils.isAtLeastR()) {
            assertThat(mChipGroup.getChildCount()).isEqualTo(totalChipLength);
        } else {
            assertThat(mChipGroup.getChildCount()).isEqualTo(totalChipLength - 1);
        }
    }

    @Test
    @EnableFlags({
        Flags.FLAG_USE_ALLFILES_ROOT_FOR_RECENTS,
        Flags.FLAG_USE_SEARCH_V2_READ_ONLY,
        Flags.FLAG_USE_MATERIAL3
    })
    public void testUpdateChips_withSingleMimeType_hasCorrectChipCount_noOtherChips()
            throws Exception {
        mSearchChipViewManager.updateChips(new String[] {"image/*"});

        assertThat(mChipGroup.getChildCount()).isEqualTo(0);
    }

    @Test
    @DisableFlags(Flags.FLAG_USE_ALLFILES_ROOT_FOR_RECENTS)
    public void testUpdateChips_withSingleMimeType_hasCorrectChipCount() throws Exception {
        mSearchChipViewManager.updateChips(new String[] {"image/*"});

        assertThat(mChipGroup.getChildCount()).isEqualTo(TEST_OTHER_TYPES.length);
    }

    @Test
    public void testGetCheckedChipMimeTypes_hasCorrectValue() throws Exception {
        mSearchChipViewManager.mCheckedChipItems = getFakeSearchChipDataList();

        String[] checkedMimeTypes =
                mSearchChipViewManager.getCheckedChipQueryArgs()
                        .getStringArray(DocumentsContract.QUERY_ARG_MIME_TYPES);

        assertThat(MimeTypes.mimeMatches(TEST_MIME_TYPES, checkedMimeTypes[0])).isTrue();
        assertThat(MimeTypes.mimeMatches(TEST_MIME_TYPES, checkedMimeTypes[1])).isTrue();
    }

    @Test
    public void testRestoreCheckedChipItems_hasCorrectValue() throws Exception {
        Bundle bundle = new Bundle();
        bundle.putIntArray(Shared.EXTRA_QUERY_CHIPS, new int[]{2});

        mSearchChipViewManager.restoreCheckedChipItems(bundle);

        assertThat(mSearchChipViewManager.mCheckedChipItems.size()).isEqualTo(1);
        Iterator<SearchChipData> iterator = mSearchChipViewManager.mCheckedChipItems.iterator();
        assertThat(iterator.next().getChipType()).isEqualTo(2);
    }

    @Test
    public void testSaveInstanceState_hasCorrectValue() throws Exception {
        mSearchChipViewManager.mCheckedChipItems = getFakeSearchChipDataList();
        Bundle bundle = new Bundle();

        mSearchChipViewManager.onSaveInstanceState(bundle);

        final int[] chipTypes = bundle.getIntArray(Shared.EXTRA_QUERY_CHIPS);
        assertThat(chipTypes.length).isEqualTo(1);
        assertThat(chipTypes[0]).isEqualTo(CHIP_TYPE);
    }

    @Test
    public void testBindMirrorGroup_sameValue() throws Exception {
        mSearchChipViewManager.updateChips(new String[] {"*/*"});

        ViewGroup mirror = spy(new LinearLayout(mContext));
        mSearchChipViewManager.bindMirrorGroup(mirror);

        assertThat(View.VISIBLE).isEqualTo(mirror.getVisibility());
        assertThat(mChipGroup.getChildCount()).isEqualTo(mirror.getChildCount());
        assertThat(mChipGroup.getChildAt(0).getTag()).isEqualTo(mirror.getChildAt(0).getTag());
    }

    @Test
    @EnableFlags({
        Flags.FLAG_USE_ALLFILES_ROOT_FOR_RECENTS,
        Flags.FLAG_USE_SEARCH_V2_READ_ONLY,
        Flags.FLAG_USE_MATERIAL3
    })
    public void testBindMirrorGroup_showRow_noOtherChips() throws Exception {
        mSearchChipViewManager.updateChips(new String[] {"image/*"});

        ViewGroup mirror = spy(new LinearLayout(mContext));
        mSearchChipViewManager.bindMirrorGroup(mirror);

        assertThat(mirror.getVisibility()).isEqualTo(View.GONE);
    }

    @Test
    @DisableFlags(Flags.FLAG_USE_ALLFILES_ROOT_FOR_RECENTS)
    public void testBindMirrorGroup_showRow() throws Exception {
        mSearchChipViewManager.updateChips(new String[] {"image/*"});

        ViewGroup mirror = spy(new LinearLayout(mContext));
        mSearchChipViewManager.bindMirrorGroup(mirror);

        assertThat(mirror.getVisibility()).isEqualTo(View.VISIBLE);
    }

    @DesktopTest(cujs = {"b/434068218"})
    @Test
    public void testChipChecked_resetScroll() {
        // Resetting scrolling is only available on devices that has the config
        // "move_search_chip_when_selected" enabled.
        assumeTrue(mContext.getResources().getBoolean(R.bool.move_search_chip_when_selected));

        // Mock chip group's parent chain according to search_chip_row.xml.
        FrameLayout parent = spy(new FrameLayout(mContext));
        HorizontalScrollView grandparent = spy(new HorizontalScrollView(mContext));
        parent.addView(mChipGroup);
        grandparent.addView(parent);
        // Verify that getParent().getParent() returns the HorizontalScrollView mock.
        ViewParent result = mChipGroup.getParent().getParent();
        assertEquals(grandparent, result);

        // Mock isAttachedToWindow so reorderCheckedChips executes the animation/scroll block
        doReturn(true).when(mChipGroup).isAttachedToWindow();

        mSearchChipViewManager.initChipSets(
                new String[] {"image/*", "audio/*", "video/*", "text/*"});
        mSearchChipViewManager.updateChips(new String[] {"*/*"});

        // Manually set HorizontalScrollView's scrollX to something larger than 0.
        grandparent.scrollTo(100, 0);
        assertTrue(grandparent.getScaleX() > 0);

        assertEquals(6, mChipGroup.getChildCount());
        Chip lastChip = (Chip) mChipGroup.getChildAt(5);

        // performClick will trigger reorder animation, which needs to be run inside
        // the looper thread.
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            // Click last chip will move it to the first child and reset scroll view.
            lastChip.performClick();
            assertEquals(0, grandparent.getScrollX());
        });
    }

    @Test
    @DisableFlags(Flags.FLAG_HIDE_NON_SEARCH_CHIPS)
    @EnableFlags({Flags.FLAG_USE_MATERIAL3})
    public void testUpdateArrowVisibility() {
        doTestUpdateArrowVisibility(false);
    }

    @Test
    @EnableFlags({
        Flags.FLAG_HIDE_NON_SEARCH_CHIPS,
        Flags.FLAG_USE_SEARCH_V2_READ_ONLY,
        Flags.FLAG_USE_MATERIAL3
    })
    public void testHideNonSearchChips() {
        doTestUpdateArrowVisibility(true);
    }

    private void doTestUpdateArrowVisibility(boolean hideNonSearchChips) {
        Context themedContext =
                new ContextThemeWrapper(mContext, getRes(R.style.DocumentsDefaultTheme));
        LayoutInflater inflater = LayoutInflater.from(themedContext);
        View inflatedView = inflater.inflate(R.layout.search_chip_row_m3, null);
        ChipGroup chipGroup = inflatedView.findViewById(R.id.search_chip_group);
        assertNotNull(chipGroup);
        SearchChipViewManager manager = new SearchChipViewManager(chipGroup);

        manager.initChipSets(
                new String[] {"image/*", "video/*", "audio/*", "text/*", "application/pdf"});
        manager.updateChips(new String[] {"*/*"});

        MaterialButton leftArrow = manager.getChipBarLeftArrow();
        assertNotNull(leftArrow);
        MaterialButton rightArrow = manager.getChipBarRightArrow();
        assertNotNull(rightArrow);

        // Find the scroll view inside which chip group is nested.
        HorizontalScrollView scrollView = inflatedView.findViewById(R.id.search_chip_scroll_view);
        assertNotNull(scrollView);
        // Trigger visibility update.
        assertTrue(chipGroup.getChildCount() > 1);
        manager.setChipsRowVisible(true);
        if (hideNonSearchChips) {
            assertEquals("chipGroup should not be visible", View.GONE, chipGroup.getVisibility());
            return;
        }
        assertEquals("chipGroup should be visible", View.VISIBLE, chipGroup.getVisibility());

        scrollView.setLayoutParams(new RelativeLayout.LayoutParams(200, 800));

        // 2. Force the root to measure and layout with a specific width.
        // Create a MeasureSpec for the width and height, as specified above.
        int widthMeasureSpec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        int heightMeasureSpec = View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY);

        // Trigger the measure pass on the scrollView parent.
        RelativeLayout root = inflatedView.findViewById(R.id.relative_layout_added_for_arrows);
        assertNotNull(root);
        root.measure(widthMeasureSpec, heightMeasureSpec);
        root.layout(0, 0, root.getMeasuredWidth(), root.getMeasuredHeight());

        chipGroup.setVisibility(View.VISIBLE);

        scrollView.scrollTo(0, 0);
        manager.setChipsRowVisible(true);

        // Right arrow should be visible, left arrow hidden.
        assertEquals("left arrow should be GONE", View.GONE, leftArrow.getVisibility());
        assertEquals("right arrow should be VISIBLE", View.VISIBLE, rightArrow.getVisibility());

        scrollView.scrollTo(100, 0);
        manager.setChipsRowVisible(true);

        // Both arrows should be visible.
        assertEquals(View.VISIBLE, leftArrow.getVisibility());
        assertEquals(View.VISIBLE, rightArrow.getVisibility());

        int maxScrollX = chipGroup.getWidth() - scrollView.getWidth();
        scrollView.scrollTo(maxScrollX, 0);
        manager.setChipsRowVisible(true);

        // Left arrow should be visible, right arrow hidden.
        assertEquals(View.VISIBLE, leftArrow.getVisibility());
        assertEquals(View.GONE, rightArrow.getVisibility());
    }

    private static Set<SearchChipData> getFakeSearchChipDataList() {
        final Set<SearchChipData> chipDataList = new HashSet<>();
        chipDataList.add(new SearchChipData(CHIP_TYPE, 0 /* titleRes */, TEST_MIME_TYPES));
        return chipDataList;
    }
}
