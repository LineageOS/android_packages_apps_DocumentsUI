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

package com.android.documentsui.testing;

import static org.mockito.Mockito.mock;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

import com.android.documentsui.base.DocumentStack;
import com.android.documentsui.base.RootInfo;
import com.android.documentsui.queries.CommandInterceptor;
import com.android.documentsui.queries.SearchViewManager;
import com.android.documentsui.queries.SearchableLocation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Test copy of {@link com.android.documentsui.queries.SearchViewManager}
 *
 * Specifically used to test whether {@link #showMenu(boolean)}
 * and {@link #updateMenu()} are called.
 */
public class TestSearchViewManager extends SearchViewManager {

    public boolean isSearching;
    public Bundle queryArgs;

    private boolean mUpdateMenuCalled;
    private boolean mShowMenuCalled;

    public TestSearchViewManager() {
        super(mock(SearchManagerListener.class),
                new CommandInterceptor(new TestFeatures()), mock(ViewGroup.class),
                mock(View.class), /*savedState=*/null);
    }

    @Override
    public boolean isSearching() {
        return isSearching;
    }

    @Override
    public Bundle buildQueryArgs() {
        if (queryArgs != null) {
            return queryArgs;
        }
        return super.buildQueryArgs();
    }

    @Override
    public void showMenu(DocumentStack stack) {
        mShowMenuCalled = true;
    }

    @Override
    public void updateMenu() {
        mUpdateMenuCalled = true;
    }

    public boolean showMenuCalled() {
        return mShowMenuCalled;
    }

    public boolean updateMenuCalled() {
        return mUpdateMenuCalled;
    }

    @Override
    public Collection<SearchableLocation> getSearchLocations(
            Collection<RootInfo> roots, DocumentStack stack) {
        if (!isSearching) {
            return super.getSearchLocations(roots, stack);
        }

        List<SearchableLocation> locs = new ArrayList<>();
        for (RootInfo r : roots) {
            if (r.authority != null && r.authority.contains("localsearch")) {
                locs.add(new SearchableLocation(r));
            }
        }

        return !locs.isEmpty() ? locs : super.getSearchLocations(roots, stack);
    }
}
