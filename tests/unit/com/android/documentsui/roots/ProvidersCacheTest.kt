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

package com.android.documentsui.roots

import android.content.Context
import android.content.res.Resources
import android.content.res.TypedArray
import android.os.Build
import android.os.Handler
import android.os.Message
import android.platform.test.annotations.EnableFlags
import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import com.android.documentsui.R
import com.android.documentsui.base.Providers
import com.android.documentsui.base.RootInfo
import com.android.documentsui.base.ShortcutInfo
import com.android.documentsui.base.UserId
import com.android.documentsui.flags.Flags
import com.android.documentsui.rules.OverrideFlagsRule
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito.`when` as whenever
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations

@RunWith(AndroidJUnit4::class)
@SmallTest
class ProvidersCacheTest {
    @get:Rule val setFlags = OverrideFlagsRule()

    @Mock private lateinit var context: Context
    @Mock private lateinit var context2: Context
    lateinit var providers: ProvidersCache

    @Mock private lateinit var resources: Resources
    private lateinit var authoritiesArray: Array<String>
    private lateinit var rootIdsArray: Array<String>
    private lateinit var parentDocIdsArray: Array<String>
    private lateinit var titlesArray: Array<String>
    private lateinit var localizedTitlesArray: Array<String>

    @Mock private lateinit var iconTypedArray: TypedArray
    private val ICON_DEFAULT_RES_ID: Int = 10
    private val TEST_AUTHORITY: String = "test_authority"
    private val TEST_ROOT: String = "test_root"
    private val TEST_PARENT_DOCID: String = "test_parent_document_id"
    private val TEST_TITLE: String = "test_title"

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        providers = ProvidersCache(context)
        authoritiesArray = arrayOf("test authority", "test authority")
        rootIdsArray = arrayOf("root one", "root two")
        parentDocIdsArray = arrayOf("parent one", "parent two")
        titlesArray = arrayOf("title A", "title B")
        localizedTitlesArray = arrayOf("localized A", "localized B")
        whenever(context.getResources()).thenReturn(resources)
        whenever(resources.obtainTypedArray(R.array.shortcut_icons)).thenReturn(iconTypedArray)
        whenever(iconTypedArray.getResourceId(anyInt(), anyInt())).thenReturn(ICON_DEFAULT_RES_ID)
    }

    // TODO: b/446064228 - Test flag dependency by returning the async task in updateAsync() and
    //  testing the output of updateAsync().
    @Test
    fun testGetShortcutResourcesOneShortcutSuccess() {
        // Set up the resources for mocking
        whenever(resources.getStringArray(R.array.shortcut_authorities))
            .thenReturn(arrayOf(authoritiesArray[0]))
        whenever(resources.getStringArray(R.array.shortcut_root_ids))
            .thenReturn(arrayOf(rootIdsArray[0]))
        whenever(resources.getStringArray(R.array.shortcut_parent_doc_ids))
            .thenReturn(arrayOf(parentDocIdsArray[0]))
        whenever(resources.getStringArray(R.array.shortcut_titles))
            .thenReturn(arrayOf(titlesArray[0]))
        whenever(resources.getStringArray(R.array.shortcut_folder_names))
            .thenReturn(arrayOf(localizedTitlesArray[0]))
        whenever(iconTypedArray.length()).thenReturn(1)

        val expected: List<ShortcutResourceValues> =
            listOf(
                ShortcutResourceValues(
                    authoritiesArray[0],
                    rootIdsArray[0],
                    parentDocIdsArray[0],
                    titlesArray[0],
                    titlesArray[0],
                    ICON_DEFAULT_RES_ID,
                )
            )

        assertEquals(expected, providers.getShortcutResources(context))
    }

    // TODO: b/446064228 - Test flag dependency by returning the async task in updateAsync() and
    //  testing the output of updateAsync().
    @Test
    fun testGetShortcutResourcesMultipleShortcutsSuccess() {
        // Set up the resources for mocking
        whenever(resources.getStringArray(R.array.shortcut_authorities))
            .thenReturn(authoritiesArray)
        whenever(resources.getStringArray(R.array.shortcut_root_ids)).thenReturn(rootIdsArray)
        whenever(resources.getStringArray(R.array.shortcut_parent_doc_ids))
            .thenReturn(parentDocIdsArray)
        whenever(resources.getStringArray(R.array.shortcut_titles)).thenReturn(titlesArray)
        whenever(resources.getStringArray(R.array.shortcut_folder_names))
            .thenReturn(localizedTitlesArray)
        whenever(iconTypedArray.length()).thenReturn(2)

        val shortcutResources1 =
            ShortcutResourceValues(
                authoritiesArray[0],
                rootIdsArray[0],
                parentDocIdsArray[0],
                titlesArray[0],
                titlesArray[0],
                ICON_DEFAULT_RES_ID,
            )
        val shortcutResources2 =
            ShortcutResourceValues(
                authoritiesArray[1],
                rootIdsArray[1],
                parentDocIdsArray[1],
                titlesArray[1],
                titlesArray[1],
                ICON_DEFAULT_RES_ID,
            )

        val expected: List<ShortcutResourceValues> = listOf(shortcutResources1, shortcutResources2)

        assertEquals(expected, providers.getShortcutResources(context))
    }

    // TODO: b/446064228 - Test flag dependency by returning the async task in updateAsync() and
    //  testing the output of updateAsync().
    @Test
    fun testGetShortcutResourcesFailedMismatchInSize() {
        // Set up the resources for mocking. rootIdsArray will only return 1 value rather than 2
        whenever(resources.getStringArray(R.array.shortcut_authorities))
            .thenReturn(authoritiesArray)
        whenever(resources.getStringArray(R.array.shortcut_root_ids))
            .thenReturn(arrayOf(rootIdsArray[0]))
        whenever(resources.getStringArray(R.array.shortcut_parent_doc_ids))
            .thenReturn(parentDocIdsArray)
        whenever(resources.getStringArray(R.array.shortcut_titles)).thenReturn(titlesArray)
        whenever(resources.getStringArray(R.array.shortcut_folder_names))
            .thenReturn(localizedTitlesArray)
        whenever(iconTypedArray.length()).thenReturn(2)

        val expected: List<ShortcutResourceValues> = listOf()

        assertEquals(expected, providers.getShortcutResources(context))
    }

    @Test
    fun testLoadShortcutsForUserSuccess() {
        val docsProviderRoot: RootInfo =
            RootInfo().apply {
                userId = UserId.DEFAULT_USER
                authority = TEST_AUTHORITY
                rootId = TEST_ROOT
            }
        val roots: List<RootInfo?> = listOf(docsProviderRoot)

        val shortcutResources: List<ShortcutResourceValues> =
            listOf(
                ShortcutResourceValues(
                    TEST_AUTHORITY,
                    TEST_ROOT,
                    TEST_PARENT_DOCID,
                    TEST_TITLE,
                    TEST_TITLE,
                    ICON_DEFAULT_RES_ID,
                )
            )
        // Set the mRoots and shortcut resources for the test.
        providers.setRoots(roots)
        providers.setShortcutResources(shortcutResources)

        val expected: List<ShortcutInfo> =
            listOf(
                ShortcutInfo(
                    docsProviderRoot,
                    TEST_PARENT_DOCID,
                    TEST_TITLE,
                    TEST_TITLE,
                    R.drawable.ic_root_homescreen,
                )
            )
        assertEquals(expected, providers.loadShortcutsForUser(UserId.DEFAULT_USER))
    }

    @Test
    fun testLoadShortcutsForMultipleUsersSuccess() {
        val docsProviderRoot1: RootInfo =
            RootInfo().apply {
                userId = UserId.DEFAULT_USER
                authority = TEST_AUTHORITY
                rootId = TEST_ROOT
            }
        val docsProviderRoot2: RootInfo =
            RootInfo().apply {
                userId = UserId.of(100)
                authority = TEST_AUTHORITY
                rootId = TEST_ROOT
            }
        val roots: List<RootInfo?> = listOf(docsProviderRoot1, docsProviderRoot2)

        // This shortcut resource should have a different authority/rootId so that the
        // parent documents provider root cannot be matched.
        val shortcutResources: List<ShortcutResourceValues> =
            listOf(
                ShortcutResourceValues(
                    TEST_AUTHORITY,
                    TEST_ROOT,
                    TEST_PARENT_DOCID,
                    TEST_TITLE,
                    TEST_TITLE,
                    ICON_DEFAULT_RES_ID,
                )
            )
        // Set the mRoots and shortcut resources for the test.
        providers.setRoots(roots)
        providers.setShortcutResources(shortcutResources)

        val expected1: List<ShortcutInfo> =
            listOf(
                ShortcutInfo(
                    docsProviderRoot1,
                    TEST_PARENT_DOCID,
                    TEST_TITLE,
                    TEST_TITLE,
                    R.drawable.ic_root_homescreen,
                )
            )
        assertEquals(expected1, providers.loadShortcutsForUser(UserId.DEFAULT_USER))

        val expected2: List<ShortcutInfo> =
            listOf(
                ShortcutInfo(
                    docsProviderRoot2,
                    TEST_PARENT_DOCID,
                    TEST_TITLE,
                    TEST_TITLE,
                    R.drawable.ic_root_homescreen,
                )
            )
        assertEquals(expected2, providers.loadShortcutsForUser(UserId.of(100)))
    }

    @Test
    fun testLoadShortcutsForUserNoMatchingDocsProviderRoot() {
        val docsProviderRoot: RootInfo =
            RootInfo().apply {
                userId = UserId.DEFAULT_USER
                authority = TEST_AUTHORITY
                rootId = TEST_ROOT
            }
        val roots: List<RootInfo?> = listOf(docsProviderRoot)

        // This shortcut resource should have a different authority/rootId so that the
        // parent documents provider root cannot be matched.
        val shortcutResources: List<ShortcutResourceValues> =
            listOf(
                ShortcutResourceValues(
                    "diff authority",
                    "diff root",
                    TEST_PARENT_DOCID,
                    TEST_TITLE,
                    TEST_TITLE,
                    ICON_DEFAULT_RES_ID,
                )
            )

        // Set the mRoots and shortcut resources for the test.
        providers.setRoots(roots)
        providers.setShortcutResources(shortcutResources)

        val expected: List<ShortcutInfo> = listOf()
        // Load the shortcuts, should expect empty collection due to no matching parent
        // documents provider root.
        assertEquals(expected, providers.loadShortcutsForUser(UserId.DEFAULT_USER))
    }

    @Test
    fun testLoadShortcutsWithLocalizedTitleSuccess() {
        val docsProviderRoot: RootInfo =
            RootInfo().apply {
                userId = UserId.DEFAULT_USER
                authority = TEST_AUTHORITY
                rootId = TEST_ROOT
            }
        val roots: List<RootInfo?> = listOf(docsProviderRoot)

        val shortcutResources: List<ShortcutResourceValues> =
            listOf(
                ShortcutResourceValues(
                    TEST_AUTHORITY,
                    TEST_ROOT,
                    TEST_PARENT_DOCID,
                    TEST_TITLE,
                    "Tuisskerm",
                    ICON_DEFAULT_RES_ID,
                )
            )
        // Set the mRoots and shortcut resources for the test.
        providers.setRoots(roots)
        providers.setShortcutResources(shortcutResources)

        val expected: List<ShortcutInfo> =
            listOf(
                ShortcutInfo(
                    docsProviderRoot,
                    TEST_PARENT_DOCID,
                    TEST_TITLE,
                    "Tuisskerm",
                    R.drawable.ic_root_homescreen,
                )
            )
        assertEquals(expected, providers.loadShortcutsForUser(UserId.DEFAULT_USER))
    }

    @Test
    @EnableFlags(Flags.FLAG_USE_MATERIAL3, Flags.FLAG_ENABLE_TRASH_FLOW_RO)
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "C")
    fun testRootsChangedObserverTrashThrottling() {
        val mockHandler = mock(Handler::class.java)
        val runnables = mutableListOf<Runnable>()
        val run = {
            assertThat(runnables).isNotEmpty()
            runnables.removeFirst().run()
        }
        // Mocking sendMessageAtTime because postDelayed is final.
        whenever(mockHandler.sendMessageAtTime(any(Message::class.java), anyLong())).thenAnswer {
            invocation ->
            val msg = invocation.getArgument<Message>(0)
            assertThat(msg.callback).isNotNull()
            msg.callback?.let { runnables.add(it) }
            true
        }
        val pm = mock(android.content.pm.PackageManager::class.java)
        whenever(context.packageManager).thenReturn(pm)
        val observer = providers.createOrGetRootsChangedObserver(UserId.DEFAULT_USER, mockHandler)

        // Non-trash URI: no throttling.
        listOf(
                DocumentsContract.buildRootsUri("auth"),
                DocumentsContract.buildRootsUri("auth"),
                DocumentsContract.buildRootUri("auth", "root_a"),
                DocumentsContract.buildRootUri("auth", "root_b"),
            )
            .forEach { observer.onChange(false, it) }

        verify(pm, times(4)).resolveContentProvider(eq("auth"), anyInt())
        verify(mockHandler, never()).sendMessageAtTime(any(), anyLong())
        clearInvocations(pm)

        // Trash URI: throttled until the handler runs.
        val trashUriA1 = DocumentsContract.buildTrashDocumentsUri("auth_a", "root_a")
        val trashUriA2 = DocumentsContract.buildTrashDocumentsUri("auth_a", "root_b")
        val trashUriB = DocumentsContract.buildTrashDocumentsUri("auth_b", "root_a")
        val mediaProviderUri = DocumentsContract.buildRootsUri(Providers.AUTHORITY_MEDIA)
        // Queued.
        observer.onChange(false, trashUriA1)
        // Same root: no-op.
        observer.onChange(false, trashUriA1)
        // Different root on the same authority: no-op.
        observer.onChange(false, trashUriA2)

        verify(pm, never()).resolveContentProvider(any(), anyInt())
        verify(mockHandler, times(1)).sendMessageAtTime(any(Message::class.java), anyLong())
        clearInvocations(mockHandler)

        // Different authority: queued again.
        observer.onChange(false, trashUriB)

        verify(pm, never()).resolveContentProvider(any(), anyInt())
        verify(mockHandler, times(1)).sendMessageAtTime(any(Message::class.java), anyLong())
        clearInvocations(mockHandler)

        // Media provider root: queued again.
        observer.onChange(false, mediaProviderUri)

        verify(pm, never()).resolveContentProvider(any(), anyInt())
        verify(mockHandler, times(1)).sendMessageAtTime(any(Message::class.java), anyLong())
        clearInvocations(mockHandler)

        // Fire the delayed notification for A.
        run()

        verify(pm, times(1)).resolveContentProvider(eq("auth_a"), anyInt())
        clearInvocations(pm)

        // Fire the delayed notification for B.
        run()

        verify(pm, times(1)).resolveContentProvider(eq("auth_b"), anyInt())
        clearInvocations(pm)

        // Queued again.
        observer.onChange(false, trashUriA1)

        verify(pm, never()).resolveContentProvider(any(), anyInt())
        verify(mockHandler, times(1)).sendMessageAtTime(any(Message::class.java), anyLong())
    }
}
