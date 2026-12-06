package com.android.documentsui;

import static com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.VectorDrawable;
import android.os.Build;
import android.platform.test.annotations.EnableFlags;

import androidx.test.InstrumentationRegistry;
import androidx.test.filters.SdkSuppress;
import androidx.test.filters.SmallTest;

import com.android.documentsui.rules.OverrideFlagsRule;
import com.android.documentsui.testing.TestProvidersAccess;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

@SmallTest
public class IconUtilsTest {
    private static final String AUDIO_MIME_TYPE = "audio";
    private static final String IMAGE_MIME_TYPE = "image";
    private static final String TEXT_MIME_TYPE = "text";
    private static final String VIDEO_MIME_TYPE = "video";
    private static final String GENERIC_MIME_TYPE = "generic";

    @Rule public final OverrideFlagsRule mOverrideFlagsRule = new OverrideFlagsRule();

    private Context mTargetContext;

    @Before
    public void setUp() throws Exception {
        mTargetContext = InstrumentationRegistry.getTargetContext();
    }

    @Test
    public void testLoadMimeIcon_isAudioMimeType() {
        assertThat(IconUtils.loadMimeIcon(mTargetContext, AUDIO_MIME_TYPE)).isNotNull();
    }

    @Test
    public void testLoadMimeIcon_isImageMimeType() {
        assertThat(IconUtils.loadMimeIcon(mTargetContext, IMAGE_MIME_TYPE)).isNotNull();
    }

    @Test
    public void testLoadMimeIcon_isGenericMimeType() {
        assertThat(IconUtils.loadMimeIcon(mTargetContext, GENERIC_MIME_TYPE)).isNotNull();
    }

    @Test
    public void testLoadMimeIcon_isVideoMimeType() {
        assertThat(IconUtils.loadMimeIcon(mTargetContext, VIDEO_MIME_TYPE)).isNotNull();
    }

    @Test
    public void testLoadMimeIcon_isTextMimeType() {
        assertThat(IconUtils.loadMimeIcon(mTargetContext, TEXT_MIME_TYPE)).isNotNull();
    }

    @Test
    public void testLoadMimeIcon_isMimeTypeNull_shouldReturnNull() {
        assertThat(IconUtils.loadMimeIcon(mTargetContext, null)).isNull();
    }

    @Test
    public void testLoadPackageIcon() throws PackageManager.NameNotFoundException {
        final String authority = "a";
        final int icon = 1234;
        final ProviderInfo providerInfo = new ProviderInfo();

        Context context = mock(Context.class);
        PackageManager packageManager = mock(PackageManager.class);
        Drawable drawable = mock(Drawable.class);

        when(context.getPackageManager()).thenReturn(packageManager);
        when(packageManager.resolveContentProvider(eq(authority), anyInt())).thenReturn(
                providerInfo);
        when(packageManager.getDrawable(anyString(), eq(icon), any(ApplicationInfo.class)))
                .thenReturn(drawable);

        IconUtils.loadPackageIcon(context, TestProvidersAccess.USER_ID, authority, icon,
                /* maybeShowBadge= */false);

        verify(packageManager).getDrawable(any(), eq(icon), any());
        verify(packageManager, never()).getUserBadgedIcon(drawable,
                TestProvidersAccess.USER_HANDLE);
    }

    @Test
    public void testLoadPackageIcon_maybeShowBadge() throws PackageManager.NameNotFoundException {
        final String authority = "a";
        final int icon = 1234;
        final ProviderInfo providerInfo = new ProviderInfo();

        Context context = mock(Context.class);
        PackageManager packageManager = mock(PackageManager.class);
        Drawable drawable = mock(Drawable.class);

        when(context.getPackageManager()).thenReturn(packageManager);
        when(packageManager.resolveContentProvider(eq(authority), anyInt())).thenReturn(
                providerInfo);
        when(packageManager.getDrawable(any(), eq(icon), any())).thenReturn(drawable);

        IconUtils.loadPackageIcon(context, TestProvidersAccess.USER_ID, authority, icon,
                /* maybeShowBadge= */true);

        verify(packageManager).getDrawable(any(), eq(icon), any());
        verify(packageManager).getUserBadgedIcon(drawable, TestProvidersAccess.USER_HANDLE);
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    public void testLoadPackageIcon_themedIcon_adaptiveWithBothLayers_shouldNotTint()
            throws PackageManager.NameNotFoundException {
        final String authority = "a";
        final int icon = 1234;
        final ProviderInfo providerInfo = new ProviderInfo();

        Context context = mock(Context.class);
        PackageManager packageManager = mock(PackageManager.class);
        AdaptiveIconDrawable adaptiveIcon = mock(AdaptiveIconDrawable.class);
        Drawable foreground = mock(Drawable.class);
        Drawable background = mock(Drawable.class);

        when(context.getPackageManager()).thenReturn(packageManager);
        when(packageManager.resolveContentProvider(eq(authority), anyInt()))
                .thenReturn(providerInfo);
        when(packageManager.getDrawable(any(), eq(icon), any())).thenReturn(adaptiveIcon);
        when(adaptiveIcon.getForeground()).thenReturn(foreground);
        when(adaptiveIcon.getBackground()).thenReturn(background);

        Drawable result =
                IconUtils.loadPackageIcon(
                        context,
                        TestProvidersAccess.USER_ID,
                        authority,
                        icon,
                        /* maybeShowBadge= */ false);

        assertThat(result).isEqualTo(adaptiveIcon);
        verify(foreground, never()).setTint(anyInt());
        verify(background, never()).setTint(anyInt());
    }

    @Test
    @EnableFlags(FLAG_USE_MATERIAL3)
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    public void testLoadPackageIcon_withTintResId_vector_shouldTintList()
            throws PackageManager.NameNotFoundException {
        final String authority = "a";
        final int icon = 1234;
        final ProviderInfo providerInfo = new ProviderInfo();
        final int tintResId = android.R.color.white;

        Context context = mock(Context.class);
        PackageManager packageManager = mock(PackageManager.class);
        VectorDrawable vector = mock(VectorDrawable.class);
        Resources resources = mock(Resources.class);

        when(context.getPackageManager()).thenReturn(packageManager);
        when(context.getResources()).thenReturn(resources);
        when(context.getTheme()).thenReturn(mTargetContext.getTheme());
        when(resources.getColorStateList(eq(tintResId), any()))
                .thenReturn(mock(ColorStateList.class));

        when(packageManager.resolveContentProvider(eq(authority), anyInt()))
                .thenReturn(providerInfo);
        when(packageManager.getDrawable(any(), eq(icon), any())).thenReturn(vector);
        when(vector.mutate()).thenReturn(vector);

        Drawable result =
                IconUtils.loadPackageIcon(
                        context,
                        TestProvidersAccess.USER_ID,
                        authority,
                        icon,
                        /* maybeShowBadge= */ false,
                        tintResId);

        assertThat(result).isEqualTo(vector);
        verify(vector).setTintList(any());
    }
}
