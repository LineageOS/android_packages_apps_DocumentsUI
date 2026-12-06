package com.android.documentsui;

import static com.android.documentsui.flags.Flags.FLAG_HOME_SCREEN_FILES_RO;
import static com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3;

import static com.google.common.truth.Truth.assertThat;

import android.content.Intent;
import android.net.Uri;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.base.Providers;
import com.android.documentsui.base.State;
import com.android.documentsui.rules.OverrideFlagsRule;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for the specialized behaviors provided by Metrics.
 */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class MetricsTest {
    @Rule public final OverrideFlagsRule mOverrideFlagsRule = new OverrideFlagsRule();

    @Test
    public void logActivityLaunch_storageAuthority_shouldNotCrash() {
        final Intent intent = new Intent(null, Uri.parse(
                "content://" + Providers.AUTHORITY_STORAGE + "/document/primary:"));
        final State state = new State();
        state.action = State.ACTION_BROWSE;
        Metrics.logActivityLaunch(state, intent);
    }

    @Test
    public void logActivityLaunch_mediaAuthority_shouldNotCrash() {
        final Intent intent = new Intent(null, Uri.parse(
                "content://" + Providers.AUTHORITY_MEDIA + "/document/primary:"));
        final State state = new State();
        state.action = State.ACTION_BROWSE;
        Metrics.logActivityLaunch(state, intent);
    }

    @Test
    public void logDragInitiated_shouldNotCrash() {
        Metrics.logDragInitiated(true);
    }

    @Test
    @EnableFlags({FLAG_HOME_SCREEN_FILES_RO, FLAG_USE_MATERIAL3})
    public void testSanitizeRoot_documentInfo_withHomeScreen() {
        DocumentInfo document = null;
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_NONE);

        document = new DocumentInfo();
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_NONE);

        document.authority = "com.test.authority";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_NONE);

        // Test blank authority doesn't get treated as the tracked authority.
        document.authority = "";
        document.documentId = "test:document";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_OTHER_DOCS_PROVIDER);

        document.authority = "com.test.authority";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_OTHER_DOCS_PROVIDER);
        Metrics.setTrackedProviderAuthority(document.authority);
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_TRACKED_PROVIDER);

        document.authority = Providers.AUTHORITY_STORAGE;
        document.documentId = "primary:Download";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_DOWNLOADS);
        document.documentId = "primary:Home screen";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_HOME_SCREEN);
        document.documentId = "primary:Download/nested";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_DOWNLOADS);
        document.documentId = "primary:Home screen/nested/twice";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_HOME_SCREEN);
        document.documentId = "primary:Download2";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_DEVICE_STORAGE);
        document.documentId = "primary:Down";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_DEVICE_STORAGE);
        document.documentId = "primary:Home screen3";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_DEVICE_STORAGE);
        document.documentId = "secondary:Download";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_DEVICE_STORAGE);

        document.authority = Providers.AUTHORITY_MEDIA;
        document.documentId = "audio:sound";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_AUDIO);
        document.documentId = "image:picture";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_IMAGES);
        document.documentId = "video:film";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_VIDEOS);
        document.documentId = "document:text";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_DOCUMENTS);
        document.documentId = "file:recent";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_RECENTS);
        document.documentId = "unknown:file";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_OTHER_DOCS_PROVIDER);
        document.documentId = "primary:Download";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_OTHER_DOCS_PROVIDER);

        document.authority = Providers.AUTHORITY_DOWNLOADS;
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_DOWNLOADS);
        document.authority = Providers.AUTHORITY_MTP;
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_MTP);
    }

    @Test
    @DisableFlags({FLAG_HOME_SCREEN_FILES_RO, FLAG_USE_MATERIAL3})
    public void testSanitizeRoot_documentInfo_withoutHomeScreen() {
        DocumentInfo document = new DocumentInfo();
        document.authority = Providers.AUTHORITY_STORAGE;
        document.documentId = "primary:Download";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_DEVICE_STORAGE);
        document.documentId = "primary:Home screen";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_DEVICE_STORAGE);
        document.documentId = "primary:Download/nested";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_DEVICE_STORAGE);
        document.documentId = "primary:Home screen/nested/twice";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_DEVICE_STORAGE);
        document.documentId = "primary:Download2";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_DEVICE_STORAGE);
        document.documentId = "primary:Down";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_DEVICE_STORAGE);
        document.documentId = "primary:Home screen3";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_DEVICE_STORAGE);
        document.documentId = "secondary:Download";
        assertThat(Metrics.sanitizeRoot(document)).isEqualTo(MetricConsts.ROOT_DEVICE_STORAGE);
    }
}
