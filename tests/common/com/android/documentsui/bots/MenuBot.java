/*
 * Copyright (C) 2015 The Android Open Source Project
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

import static androidx.test.espresso.Espresso.onData;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isPlatformPopup;
import static androidx.test.espresso.matcher.ViewMatchers.hasDescendant;
import static androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static androidx.test.espresso.matcher.ViewMatchers.withClassName;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

import static com.android.documentsui.actions.TouchscreenTapActionKt.touchscreenTap;
import static com.android.documentsui.util.FlagUtils.isUseCustomMenuEnabled;

import static org.hamcrest.CoreMatchers.allOf;
import static org.hamcrest.CoreMatchers.endsWith;
import static org.hamcrest.CoreMatchers.not;

import android.annotation.LayoutRes;
import android.content.Context;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.IdRes;
import androidx.annotation.StringRes;
import androidx.test.espresso.ViewInteraction;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;

import com.android.documentsui.R;
import com.android.documentsui.actions.WaitUntilExistsInRecyclerView;
import com.android.documentsui.actions.WaitUntilVisible;

import org.hamcrest.Description;
import org.hamcrest.Matcher;
import org.hamcrest.TypeSafeMatcher;

/**
 * A test helper class that provides support for controlling menu items.
 */
public class MenuBot extends Bots.BaseBot {

    private static final String TAG = "MenuBot";

    public MenuBot(UiDevice device, Context context, long timeout, @LayoutRes Integer layoutId) {
        super(device, context, timeout, layoutId);
    }

    public boolean hasMenuItem(String menuLabel) {
        return mDevice.findObject(By.text(menuLabel)) != null;
    }

    public boolean hasMenuItemByDesc(String menuDesc) {
        return mDevice.findObject(By.desc(menuDesc)) != null;
    }

    /** Clicks the menu item with the given label. */
    public void clickMenuItem(String label) {
        findListMenuItem(label).perform(touchscreenTap());
    }

    /** Finds the action menu item with the given label within the toolbar. */
    public ViewInteraction findToolbarActionMenuItem(@IdRes int id) {
        // The label is stored as the content description of the action menu item.
        return onView(allOf(withClassName(endsWith("ActionMenuItemView")), withId(id)))
                .perform(new WaitUntilVisible(mTimeout));
    }

    /** Finds the list menu item with the given label, scrolling to it if necessary. */
    public ViewInteraction findListMenuItem(String menuLabel) {
        if (isUseCustomMenuEnabled()) {
            // Custom menu dropdown is a RecyclerView.
            onView(allOf(withId(R.id.menu_recycler_view)))
                    .inRoot(isPlatformPopup())
                    .perform(
                            new WaitUntilExistsInRecyclerView(
                                    customMenuItemRootMatcher(menuLabel), mTimeout));
            // The custom menu item's state (enable, click) is on the content level, but the above
            // one is the menu item root, we need to find the content and return it. That's why we
            // use 2 onView() here, the above one is to check existence with
            // `WaitUntilExistsInRecyclerView` which requires the direct child of the RecyclerView.
            return onView(customMenuItemMatcher(menuLabel)).inRoot(isPlatformPopup());
        }
        return findSystemListMenuItem(menuLabel);
    }

    /**
     * This is used for the options menu, context menu when the use_custom_menu is OFF, and also the
     * search option dropdown menu.
     */
    public ViewInteraction findSystemListMenuItem(String menuLabel) {
        // System built-in menu dropdown is a ListView. onData scrolls to the item.
        return onData(new MenuItemMatcher(menuLabel))
                .inAdapterView(withClassName(endsWith("MenuDropDownListView")))
                .inRoot(isPlatformPopup())
                .perform(new WaitUntilVisible(mTimeout));
    }

    /** Asserts that given menu items are visible and disabled. */
    public void assertListMenuItemsVisibleAndDisabled(@StringRes int... menuItemResIds) {
        for (int id : menuItemResIds) {
            String menuLabel = mContext.getString(id);
            // Check that the menu item is disabled.
            findListMenuItem(menuLabel).check(matches(not(isEnabled())));
        }
    }

    /**
     * Asserts that given menu items are visible and enabled (and attempts to scroll to them if not
     * in view).
     */
    public void assertListMenuItemsVisibleAndEnabled(@StringRes int... menuItemResIds) {
        for (int id : menuItemResIds) {
            String menuLabel = mContext.getString(id);
            // Check that the menu item is enabled.
            findListMenuItem(menuLabel).check(matches(isEnabled()));
        }
    }

    /** Asserts that given menu items are not visible. */
    public void assertListMenuItemsGone(@StringRes int... menuItemResIds) {
        for (int id : menuItemResIds) {
            String menuLabel = mContext.getString(id);
            onView(withText(menuLabel)).inRoot(isPlatformPopup()).check(doesNotExist());
        }
    }

    /** Asserts that given action menu items within the toolbar are visible and disabled. */
    public void assertToolbarMenuItemsVisibleAndDisabled(@IdRes int... menuItemResIds) {
        for (int id : menuItemResIds) {
            findToolbarActionMenuItem(id).check(matches(not(isEnabled())));
        }
    }

    /** Asserts that given action menu items within the toolbar are visible and disabled. */
    public void assertToolbarMenuItemsVisibleAndEnabled(@IdRes int... menuItemResIds) {
        for (int id : menuItemResIds) {
            findToolbarActionMenuItem(id).check(matches(isEnabled()));
        }
    }

    /** Matcher used for finding a MenuItem. */
    private static class MenuItemMatcher extends TypeSafeMatcher<Object> {
        private final String mLabel;

        MenuItemMatcher(String label) {
            mLabel = label;
        }

        @Override
        public boolean matchesSafely(Object item) {
            if (!(item instanceof MenuItem menuItem)) {
                return false;
            }
            final CharSequence title = menuItem.getTitle();
            return title != null && mLabel.equalsIgnoreCase(title.toString());
        }

        @Override
        public void describeTo(Description description) {
            description.appendText("with menu item title: " + mLabel);
        }
    }

    /** Matcher for the custom menu item root when use_custom_menu flag is ON. */
    private static Matcher<View> customMenuItemRootMatcher(String label) {
        return allOf(
                withId(R.id.menu_item_root),
                hasDescendant(allOf(withId(R.id.menu_item_title), withText(label))));
    }

    /** Matcher for the custom menu item content when use_custom_menu flag is ON. */
    private static Matcher<View> customMenuItemMatcher(String label) {
        return allOf(
                withId(R.id.menu_item_content),
                isDescendantOfA(withId(R.id.menu_recycler_view)),
                hasDescendant(allOf(withId(R.id.menu_item_title), withText(label))));
    }
}
