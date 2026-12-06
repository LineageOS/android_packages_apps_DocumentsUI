/*
 * Copyright (C) 2019 The Android Open Source Project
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

package com.android.documentsui;

import static com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3;
import static com.android.documentsui.flags.Flags.FLAG_USE_SEARCH_V2_READ_ONLY;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ContentProviderClient;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.DeadObjectException;
import android.platform.test.annotations.EnableFlags;

import androidx.test.filters.MediumTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.rules.OverrideFlagsRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;

@RunWith(AndroidJUnit4.class)
@MediumTest
public class DirectoryResultTest {

    private ContentProviderClient mClient;
    private MatrixCursor mCursor;

    @Rule public final OverrideFlagsRule mOverrideFlagsRule = new OverrideFlagsRule();

    @Before
    public void setUp() {
        mClient = Mockito.mock(ContentProviderClient.class);
        mCursor = Mockito.mock(MatrixCursor.class);
    }

    @Test
    public void testClose() {
        DirectoryResult result = new DirectoryResult();
        DocumentInfo doc = new DocumentInfo();

        result.client = mClient;
        result.setCursor(mCursor);
        result.doc = doc;

        result.close();

        Mockito.verify(mClient).close();
        Mockito.verify(mCursor).close();
    }

    @Test
    public void testGetters_NullCursor() {
        DirectoryResult result = new DirectoryResult();
        result.setCursor(null);

        assertNull(result.getModelIds());
        assertNull(result.getFileNames());
        assertNull(result.getSyncInProgressModelIds());
    }

    @Test
    @EnableFlags({FLAG_USE_SEARCH_V2_READ_ONLY, FLAG_USE_MATERIAL3})
    public void testSetCursor_handlesDeadObjectException() {
        DirectoryResult result = new DirectoryResult();
        Cursor mockCursor = Mockito.mock(Cursor.class);
        Mockito.doReturn(1).when(mockCursor).getCount();
        Mockito.doThrow(new RuntimeException(new DeadObjectException()))
                .when(mockCursor)
                .moveToNext();

        result.setCursor(mockCursor);

        assertNotNull(result.exception);
        assertTrue(result.exception instanceof RuntimeException);
        assertTrue(result.exception.getCause() instanceof DeadObjectException);
    }
}
