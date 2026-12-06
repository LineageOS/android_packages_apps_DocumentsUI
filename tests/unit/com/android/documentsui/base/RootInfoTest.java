/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.documentsui.base;

import static android.provider.Flags.FLAG_ENABLE_FLAG_UNMOUNTABLE;

import static com.google.common.truth.Truth.assertThat;

import android.os.Build;
import android.os.Bundle;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.provider.DocumentsContract.Root;

import androidx.test.filters.SdkSuppress;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.documentsui.flags.Flags;
import com.android.documentsui.rules.OverrideFlagsRule;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class RootInfoTest {
    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Rule public final OverrideFlagsRule mOverrideFlagsRule = new OverrideFlagsRule();

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
    @RequiresFlagsEnabled(FLAG_ENABLE_FLAG_UNMOUNTABLE)
    @EnableFlags({Flags.FLAG_USE_MATERIAL3, Flags.FLAG_ENABLE_FLAG_UNMOUNTABLE})
    public void testIsUnmountable() {
        RootInfo root = new RootInfo();
        root.flags = Root.FLAG_UNMOUNTABLE;
        assertThat(root.isUnmountable()).isTrue();

        root.flags = 0;
        assertThat(root.isUnmountable()).isFalse();
    }

    @Test
    public void testEquals_sameUser() {
        RootInfo rootInfo = new RootInfo();
        rootInfo.userId = UserId.of(100);
        rootInfo.authority = "authority";
        rootInfo.rootId = "root";

        RootInfo rootInfo2 = new RootInfo();
        rootInfo2.userId = UserId.of(100);
        rootInfo2.authority = "authority";
        rootInfo2.rootId = "root";

        assertThat(rootInfo).isEqualTo(rootInfo2);
    }

    @Test
    public void testNotEquals_differentUser() {
        RootInfo rootInfo = new RootInfo();
        rootInfo.userId = UserId.of(100);
        rootInfo.authority = "authority";
        rootInfo.rootId = "root";

        RootInfo rootInfo2 = new RootInfo();
        rootInfo2.userId = UserId.of(101);
        rootInfo2.authority = "authority";
        rootInfo2.rootId = "root";

        assertThat(rootInfo).isNotEqualTo(rootInfo2);
    }

    @Test
    public void testCopyInfo_equal() {
        RootInfo rootInfo = new RootInfo();
        rootInfo.userId = UserId.of(100);
        rootInfo.authority = "authority";
        rootInfo.rootId = "root";

        RootInfo copied = RootInfo.copyRootInfo(rootInfo);
        assertThat(copied).isEqualTo(rootInfo);
        assertThat(copied).isNotSameInstanceAs(rootInfo);
    }

    @Test
    public void testSaveStateToBundle() {
        RootInfo originalRootInfo = new RootInfo();
        originalRootInfo.userId = UserId.of(100);
        originalRootInfo.authority = "authority";
        originalRootInfo.rootId = "root";

        Bundle bundle = new Bundle();
        bundle.putParcelable("root", originalRootInfo);

        // Unable to use non-deprecated version due to DocumentsUI required version < 33.
        RootInfo restoredRootInfo = bundle.getParcelable("root");
        assertThat(restoredRootInfo).isEqualTo(originalRootInfo);
    }
}
