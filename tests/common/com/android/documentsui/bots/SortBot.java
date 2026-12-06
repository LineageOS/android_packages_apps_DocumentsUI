/*
 * Copyright (C) 2016 The Android Open Source Project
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

package com.android.documentsui.bots;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA;
import static androidx.test.espresso.matcher.ViewMatchers.withChild;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withParent;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

import static com.android.documentsui.sorting.SortDimension.SORT_DIRECTION_ASCENDING;
import static com.android.documentsui.util.FlagUtils.isUseMaterial3FlagEnabled;

import static junit.framework.Assert.assertFalse;
import static junit.framework.Assert.assertTrue;

import static org.hamcrest.Matchers.allOf;

import android.annotation.LayoutRes;
import android.content.Context;
import android.view.View;

import androidx.annotation.StringRes;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.UiObjectNotFoundException;
import androidx.test.uiautomator.UiScrollable;
import androidx.test.uiautomator.UiSelector;

import com.android.documentsui.R;
import com.android.documentsui.sorting.SortDimension;
import com.android.documentsui.sorting.SortDimension.SortDirection;
import com.android.documentsui.sorting.SortListFragment;
import com.android.documentsui.sorting.SortModel;

import org.hamcrest.Matcher;

/**
 * A test helper class that provides support for controlling the UI Breadcrumb programmatically, and
 * making assertions against the state of the UI.
 *
 * <p>Support for working directly with Roots and Directory view can be found in the respective
 * bots.
 */
public class SortBot extends Bots.BaseBot {

    private final SortModel mSortModel = SortModel.createModel();
    private final ColumnSortBot mColumnBot;

    public SortBot(UiDevice device, Context context, long timeout, @LayoutRes Integer layoutId) {
        super(device, context, timeout, layoutId);
        mColumnBot = new ColumnSortBot();
    }

    public void scrollIntoView(String label) throws UiObjectNotFoundException {
        UiSelector selector =
                new UiSelector().resourceId(mTargetPackage + ":id/select_dialog_listview");
        new UiScrollable(selector).scrollIntoView(new UiSelector().text(label));
    }

    public void sortBy(int id, @SortDirection int direction) throws Exception {
        assert (direction != SortDimension.SORT_DIRECTION_NONE);

        final @StringRes int labelId = mSortModel.getDimensionById(id).getLabelId();
        final String label = mContext.getString(labelId);
        final boolean result;
        if (isSortHeaderShown(label)) {
            result = mColumnBot.sortBy(label, direction);
        } else {
            result = sortByMenu(id, direction);
        }

        assertTrue("Sorting by id: " + id + " in direction: " + direction + " failed.", result);
    }

    /** Check if the appropriate sort header is shown */
    public boolean isSortHeaderShown(String label) {
        return Matchers.present(
                allOf(withChild(withText(label)), isDescendantOfA(ColumnSortBot.MATCHER)));
    }

    public void assertHeaderHide() {
        assertFalse(Matchers.present(ColumnSortBot.MATCHER));
    }

    public void assertHeaderShow() {
        // BEWARE THOSE WHO TREAD IN THIS DARK CORNER.
        // Note that for some reason this doesn't work:
        // assertTrue(Matchers.present(mColumnBot.MATCHER));
        // Dunno why, something to do with our implementation
        // or with espresso. It's sad that I'm leaving you
        // with this little gremlin, but we all have to
        // move on and get stuff done :)
        assertTrue(Matchers.present(ColumnSortBot.MATCHER));
    }

    /**
     * Identify if the sort arrow in list mode is focused.
     *
     * @return True if the sort arrow in the file list is found.
     */
    public boolean isSortIconFocused() {
        UiObject2 sortArrow = mDevice.findObject(By.res(mTargetPackage + ":id/sort_arrow"));
        UiObject2 parent = sortArrow.getParent();
        return (parent != null) && parent.isFocused();
    }

    /**
     * Selects a sort item by its dimension id and direction.
     *
     * @return The resource id of the label for the selected item.
     */
    public @StringRes int selectItem(int id, @SortDirection int direction) throws Exception {
        SortDimension dimension = mSortModel.getDimensionById(id);
        @StringRes int labelRes = SortListFragment.getSheetLabelId(dimension, direction);
        String label = mContext.getString(labelRes);

        if (isUseMaterial3FlagEnabled()) {
            scrollIntoView(label);
            find(By.text(label)).click();
        } else {
            onView(withText(label)).perform(click());
        }
        mDevice.waitForIdle();
        return labelRes;
    }

    private boolean sortByMenu(int id, @SortDirection int direction) throws Exception {
        assert (direction != SortDimension.SORT_DIRECTION_NONE);

        clickMenuSort();
        @StringRes int labelRes = selectItem(id, direction);

        // In legacy mode (BottomSheet), clicking the item dismisses the menu,
        // so we must re-open it to verify the checked state.
        if (!isUseMaterial3FlagEnabled()) {
            clickMenuSort();
        }

        UiObject2 verifyLabel = mDevice.findObject(By.text(mContext.getString(labelRes)));
        boolean isSelected = verifyLabel.isChecked();

        // Dismiss the menu/dialog.
        if (isUseMaterial3FlagEnabled()) {
            mBots.main.clickDialogOkButton(false);
        } else {
            onView(withText(mContext.getString(labelRes))).perform(click());
        }

        return isSelected;
    }

    public void clickMenuSort() {
        mBots.main.clickToolbarOverflowItem(mContext.getString(R.string.menu_sort));
        mDevice.waitForIdle();
    }

    private static class ColumnSortBot {

        private static final Matcher<View> MATCHER = withId(R.id.table_header);

        private boolean sortBy(String label, @SortDirection int direction) {
            final Matcher<View> cellMatcher =
                    allOf(withChild(withText(label)), isDescendantOfA(MATCHER));
            onView(cellMatcher).perform(click());

            final @SortDirection int viewDirection = getDirection(cellMatcher);

            if (viewDirection != direction) {
                onView(cellMatcher).perform(click());
            }

            return getDirection(cellMatcher) == direction;
        }

        private @SortDirection int getDirection(Matcher<View> cellMatcher) {
            final boolean ascending =
                    Matchers.present(
                            allOf(
                                    withContentDescription(R.string.sort_direction_ascending),
                                    withParent(cellMatcher)));
            if (ascending) {
                return SORT_DIRECTION_ASCENDING;
            }

            final boolean descending =
                    Matchers.present(
                            allOf(
                                    withContentDescription(R.string.sort_direction_descending),
                                    withParent(cellMatcher)));

            return descending
                    ? SortDimension.SORT_DIRECTION_DESCENDING
                    : SortDimension.SORT_DIRECTION_NONE;
        }
    }
}
