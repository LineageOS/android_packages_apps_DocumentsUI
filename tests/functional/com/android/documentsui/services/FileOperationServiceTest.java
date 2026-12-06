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

package com.android.documentsui.services;

import static com.android.documentsui.flags.Flags.FLAG_ENABLE_EJECT_CONFIRMATION;
import static com.android.documentsui.flags.Flags.FLAG_USE_MATERIAL3;
import static com.android.documentsui.services.FileOperationService.EXTRA_CANCEL;
import static com.android.documentsui.services.FileOperationService.EXTRA_JOB_ID;
import static com.android.documentsui.services.FileOperationService.OPERATION_COPY;
import static com.android.documentsui.services.FileOperationService.OPERATION_DELETE;
import static com.android.documentsui.services.FileOperations.createBaseIntent;
import static com.android.documentsui.services.FileOperations.createJobId;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.ResultReceiver;
import android.platform.test.annotations.EnableFlags;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.documentsui.R;
import com.android.documentsui.base.DocumentInfo;
import com.android.documentsui.base.DocumentStack;
import com.android.documentsui.base.Features;
import com.android.documentsui.base.RootInfo;
import com.android.documentsui.clipping.UrisSupplier;
import com.android.documentsui.rules.OverrideFlagsRule;
import com.android.documentsui.services.FileOperationService.OpType;
import com.android.documentsui.testing.DocsProviders;
import com.android.documentsui.testing.Roots;
import com.android.documentsui.testing.TestFeatures;
import com.android.documentsui.testing.TestHandler;
import com.android.documentsui.testing.TestScheduledExecutorService;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
@MediumTest
public class FileOperationServiceTest {

    @Rule public final OverrideFlagsRule mOverrideFlagsRule = new OverrideFlagsRule();

    private static final Uri SRC_PARENT =
            Uri.parse("content://com.android.documentsui.testing/parent");
    private static final DocumentInfo ALPHA_DOC = createDoc("alpha");
    private static final DocumentInfo BETA_DOC = createDoc("alpha");
    private static final DocumentInfo GAMMA_DOC = createDoc("gamma");
    private static final DocumentInfo DELTA_DOC = createDoc("delta");

    private final List<TestJob> mCopyJobs = new ArrayList<>();
    private final List<TestJob> mDeleteJobs = new ArrayList<>();

    private TestService mService;
    private TestScheduledExecutorService mExecutor;
    private TestScheduledExecutorService mDeletionExecutor;
    private TestScheduledExecutorService mSyncExecutor;
    private TestHandler mHandler;
    private TestForegroundManager mForegroundManager;
    private TestNotificationManager mTestNotificationManager;
    private int mLastServiceId = 0;

    @Before
    public void setUp() throws Exception {
        mExecutor = new TestScheduledExecutorService();
        mDeletionExecutor = new TestScheduledExecutorService();
        mSyncExecutor = new TestScheduledExecutorService();
        mHandler = new TestHandler();
        mTestNotificationManager = new TestNotificationManager();
        mForegroundManager = new TestForegroundManager(mTestNotificationManager);
        TestFeatures features = new TestFeatures();
        features.notificationChannel =
                getContext().getResources().getBoolean(R.bool.feature_notification_channel);

        mCopyJobs.clear();
        mDeleteJobs.clear();

        mService = new TestService();
        mService.wrapAttachBaseContext(getContext());

        // Install test doubles.
        assertNull(mService.executor);
        mService.executor = mExecutor;

        assertNull(mService.deletionExecutor);
        mService.deletionExecutor = mDeletionExecutor;

        assertNull(mService.mSyncExecutor);
        mService.mSyncExecutor = mSyncExecutor;

        assertNull(mService.handler);
        mService.handler = mHandler;

        assertNull(mService.foregroundManager);
        mService.foregroundManager = mForegroundManager;

        assertNull(mService.notificationManager);
        mService.notificationManager = mTestNotificationManager.createNotificationManager();

        assertNull(mService.features);
        mService.features = features;

        mService.onCreate();
    }

    @After
    public void tearDown() {
        // Release all possibly held wake lock here
        mExecutor.runAll();
        mDeletionExecutor.runAll();
        mSyncExecutor.runAll();

        // There are lots of progress notifications generated in this test case.
        // Dismiss all of them here.
        mHandler.dispatchAllMessages();

        mService.onDestroy();
    }

    @Test
    public void testRunsCopyJobs() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));
        startService(createCopyIntent(Arrays.asList(GAMMA_DOC), DELTA_DOC));

        mExecutor.runAll();
        assertAllCopyJobsStarted();
    }

    @Test
    public void testRunsCopyJobs_AfterExceptionInJobCreation() throws Exception {
        try {
            startService(createCopyIntent(new ArrayList<>(), BETA_DOC));
            fail("Should have throw exception.");
        } catch (IllegalArgumentException expected) {
            // We're sending a naughty empty list that should result in an IllegalArgumentException.
        }
        startService(createCopyIntent(Arrays.asList(GAMMA_DOC), DELTA_DOC));

        assertJobsCreated(1);

        mExecutor.runAll();
        assertAllCopyJobsStarted();
    }

    @Test
    public void testRunsCopyJobs_AfterFailure() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));
        startService(createCopyIntent(Arrays.asList(GAMMA_DOC), DELTA_DOC));

        mCopyJobs.get(0).fail(ALPHA_DOC);

        mExecutor.runAll();
        assertAllCopyJobsStarted();
    }

    @Test
    public void testRunsCopyJobs_notRunsDeleteJobs() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));
        startService(createDeleteIntent(Arrays.asList(GAMMA_DOC)));

        mExecutor.runAll();
        assertNoDeleteJobsStarted();
    }

    @Test
    public void testRunsDeleteJobs() throws Exception {
        startService(createDeleteIntent(Arrays.asList(ALPHA_DOC)));

        mDeletionExecutor.runAll();
        assertAllDeleteJobsStarted();
    }

    @Test
    public void testRunsDeleteJobs_NotRunsCopyJobs() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));
        startService(createDeleteIntent(Arrays.asList(GAMMA_DOC)));

        mDeletionExecutor.runAll();
        assertNoCopyJobsStarted();
    }

    @Test
    public void testUpdatesNotification() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));
        mExecutor.runAll();

        // Assert monitoring continues until job is done
        assertTrue(mHandler.hasScheduledMessage());
        // Two notifications -- one for setup; one for progress
        assertEquals(2, mCopyJobs.get(0).getNumOfNotifications());
    }

    @Test
    public void testStopsUpdatingNotificationAfterFinished() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));
        mExecutor.runAll();

        mHandler.dispatchNextMessage();
        // Assert monitoring stops once job is completed.
        assertFalse(mHandler.hasScheduledMessage());

        // Assert no more notification is generated after finish.
        assertEquals(2, mCopyJobs.get(0).getNumOfNotifications());

    }

    @Test
    public void testHoldsWakeLockWhileWorking() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));

        assertTrue(mService.holdsWakeLock());
    }

    @Test
    public void testReleasesWakeLock_AfterSuccess() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));

        assertTrue(mService.holdsWakeLock());
        mExecutor.runAll();
        assertFalse(mService.holdsWakeLock());
    }

    @Test
    public void testReleasesWakeLock_AfterFailure() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));

        assertTrue(mService.holdsWakeLock());
        mExecutor.runAll();
        assertFalse(mService.holdsWakeLock());
    }

    @Test
    public void testShutdownStopsExecutor_AfterSuccess() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));

        mExecutor.assertAlive();
        mDeletionExecutor.assertAlive();

        mExecutor.runAll();
        mService.onDestroy();

        assertExecutorsShutdown();
    }

    @Test
    public void testShutdownStopsExecutor_AfterMixedFailures() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));
        startService(createCopyIntent(Arrays.asList(GAMMA_DOC), DELTA_DOC));

        mCopyJobs.get(0).fail(ALPHA_DOC);

        mExecutor.runAll();
        mService.onDestroy();

        assertExecutorsShutdown();
    }

    @Test
    public void testShutdownStopsExecutor_AfterTotalFailure() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));
        startService(createCopyIntent(Arrays.asList(GAMMA_DOC), DELTA_DOC));

        mCopyJobs.get(0).fail(ALPHA_DOC);
        mCopyJobs.get(1).fail(GAMMA_DOC);

        mExecutor.runAll();
        mService.onDestroy();

        assertExecutorsShutdown();
    }

    @Test
    public void testRunsInForeground_MultipleJobs() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));
        startService(createCopyIntent(Arrays.asList(GAMMA_DOC), DELTA_DOC));
        Job job2 = mCopyJobs.get(1);

        mExecutor.run(0);
        mForegroundManager.assertInForeground();

        while (mTestNotificationManager.hasNotification(
                FileOperationService.NOTIFICATION_ID_PROGRESS, job2.id)) {
            mHandler.dispatchNextMessage();
        }
        mForegroundManager.assertInForeground();
    }

    @Test
    public void testFinishesInBackground_MultipleJobs() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));
        startService(createCopyIntent(Arrays.asList(GAMMA_DOC), DELTA_DOC));
        Job job2 = mCopyJobs.get(1);

        mExecutor.run(0);
        mForegroundManager.assertInForeground();

        while (mTestNotificationManager.hasNotification(
                FileOperationService.NOTIFICATION_ID_PROGRESS, job2.id)) {
            mHandler.dispatchNextMessage();
        }
        mForegroundManager.assertInForeground();

        mExecutor.run(0);
        while (mTestNotificationManager.hasNotification(
                FileOperationService.NOTIFICATION_ID_PROGRESS, null)) {
            mHandler.dispatchNextMessage();
        }
        mForegroundManager.assertInBackground();
    }

    @Test
    public void testAllNotificationsDismissedAfterShutdown() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));
        startService(createCopyIntent(Arrays.asList(GAMMA_DOC), DELTA_DOC));

        mExecutor.runAll();

        mHandler.dispatchAllMessages();
        mTestNotificationManager.assertNumberOfNotifications(0);
    }

    @Test
    public void testNotificationUpdateAfterForegroundJobSwitch() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));
        startService(createCopyIntent(Arrays.asList(GAMMA_DOC), DELTA_DOC));
        Job job1 = mCopyJobs.get(0);
        Job job2 = mCopyJobs.get(1);

        mService.onStart(job1);
        mTestNotificationManager.assertHasNotification(
                FileOperationService.NOTIFICATION_ID_PROGRESS, null);

        mService.onStart(job2);
        mTestNotificationManager.assertHasNotification(
                FileOperationService.NOTIFICATION_ID_PROGRESS, job2.id);

        startService(createCancelIntent(job1.id));
        mService.onFinished(job1);
        mTestNotificationManager.assertHasNotification(
                FileOperationService.NOTIFICATION_ID_PROGRESS, null);
        mTestNotificationManager.assertNoNotification(
                FileOperationService.NOTIFICATION_ID_PROGRESS, job2.id);

        startService(createCancelIntent(job2.id));
        mService.onFinished(job2);
        mTestNotificationManager.assertNumberOfNotifications(0);
    }

    @Test
    public void testCancelJobWithQueuedJobs() throws Exception {
        startService(createCopyIntent(Arrays.asList(ALPHA_DOC), BETA_DOC));
        startService(createCopyIntent(Arrays.asList(GAMMA_DOC), DELTA_DOC));
        Job job1 = mCopyJobs.get(0);
        Job job2 = mCopyJobs.get(1);

        mService.onStart(job1);
        startService(createCancelIntent(job1.id));
        mService.onFinished(job1);

        startService(createCancelIntent(job2.id));
        mTestNotificationManager.assertNumberOfNotifications(0);
    }

    @Test
    @EnableFlags({FLAG_USE_MATERIAL3, FLAG_ENABLE_EJECT_CONFIRMATION})
    public void testCancelJobsForRoot() throws Exception {
        RootInfo root1 = Roots.create("root1");
        RootInfo root2 = Roots.create("root2");

        startService(createCopyIntent(root1, Arrays.asList(ALPHA_DOC), BETA_DOC));
        startService(createCopyIntent(root1, Arrays.asList(GAMMA_DOC), DELTA_DOC));
        startService(createCopyIntent(root2, Arrays.asList(ALPHA_DOC), BETA_DOC));

        assertJobsCreated(3);
        TestJob job1 = mCopyJobs.get(0);
        TestJob job2 = mCopyJobs.get(1);
        TestJob job3 = mCopyJobs.get(2);

        // Signal start for these jobs so they are in the active map and have notifications
        mService.onStart(job1);
        mService.onStart(job2);
        mService.onStart(job3);

        // Cancel jobs for root1
        startService(createCancelJobsForRootIntent(root1));

        // Verify jobs on root1 are canceled
        assertTrue(job1.isCanceled());
        assertTrue(job1.getJobProgressWithCounts().isEjectionFailure);
        assertTrue(job2.isCanceled());
        assertTrue(job2.getJobProgressWithCounts().isEjectionFailure);
        // Verify job on root2 is NOT canceled
        assertFalse(job3.isCanceled());
        assertFalse(job3.getJobProgressWithCounts().isEjectionFailure);

        // Verify notifications for canceled jobs are dismissed
        mTestNotificationManager.assertNoNotification(
                FileOperationService.NOTIFICATION_ID_PROGRESS, job1.id);
        mTestNotificationManager.assertNoNotification(
                FileOperationService.NOTIFICATION_ID_PROGRESS, job2.id);

        // Verify no failure notification is shown for ejection failures
        mTestNotificationManager.assertNoNotification(
                FileOperationService.NOTIFICATION_ID_FAILURE, job1.id);
        mTestNotificationManager.assertNoNotification(
                FileOperationService.NOTIFICATION_ID_FAILURE, job2.id);

        // Verify notification for active job is still there.
        // Since job3 is now the foreground job, its tag is null.
        mTestNotificationManager.assertHasNotification(
                FileOperationService.NOTIFICATION_ID_PROGRESS, null);
    }

    @Test
    @EnableFlags({FLAG_USE_MATERIAL3, FLAG_ENABLE_EJECT_CONFIRMATION})
    public void testCancelJobsForRoot_Synchronized() throws Exception {
        RootInfo root1 = Roots.create("root1");
        startService(createCopyIntent(root1, Arrays.asList(ALPHA_DOC), BETA_DOC));

        assertJobsCreated(1);
        TestJob job1 = mCopyJobs.get(0);
        mService.onStart(job1);

        CountDownLatch latch = new CountDownLatch(1);
        ResultReceiver receiver =
                new ResultReceiver(new Handler(Looper.getMainLooper())) {
                    @Override
                    protected void onReceiveResult(int resultCode, Bundle resultData) {
                        latch.countDown();
                    }
                };

        // Trigger synchronized cancellation
        Intent intent = createCancelJobsForRootIntent(root1);
        intent.putExtra(FileOperationService.EXTRA_RESULT_RECEIVER, receiver);
        startService(intent);

        // Verify it's canceled but NOT yet "finished" (latch not released)
        // because the executor hasn't run the task yet.
        assertTrue(job1.isCanceled());
        assertEquals(1, latch.getCount());

        // Now run the background task to completion
        mSyncExecutor.runAll();

        // The background task in FileOperationService will call future.get() (which returns
        // immediately in tests) and then post a cleanup task to the handler.
        mHandler.dispatchAllMessages();

        // Verify the latch is released (synchronized completion)
        assertTrue("Timed out waiting for ResultReceiver", latch.await(1, TimeUnit.SECONDS));
    }

    private void startService(Intent intent) {
        mService.onStartCommand(intent, 0, mLastServiceId++);
    }

    private Context getContext() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    private Intent createCopyIntent(RootInfo root, List<DocumentInfo> files, DocumentInfo dest)
            throws Exception {
        DocumentStack stack = new DocumentStack(root, dest);

        List<Uri> uris = new ArrayList<>(files.size());
        for (DocumentInfo file : files) {
            uris.add(file.derivedUri);
        }

        UrisSupplier urisSupplier = DocsProviders.createDocsProvider(uris);
        TestFileOperation operation = new TestFileOperation(OPERATION_COPY, urisSupplier, stack);

        return createBaseIntent(getContext(), createJobId(), operation);
    }

    private Intent createCopyIntent(List<DocumentInfo> files, DocumentInfo dest)
            throws Exception {
        DocumentStack stack = new DocumentStack();
        stack.push(dest);

        List<Uri> uris = new ArrayList<>(files.size());
        for (DocumentInfo file : files) {
            uris.add(file.derivedUri);
        }

        UrisSupplier urisSupplier = DocsProviders.createDocsProvider(uris);
        TestFileOperation operation = new TestFileOperation(OPERATION_COPY, urisSupplier, stack);

        return createBaseIntent(getContext(), createJobId(), operation);
    }

    private Intent createDeleteIntent(List<DocumentInfo> files) {
        DocumentStack stack = new DocumentStack();

        List<Uri> uris = new ArrayList<>(files.size());
        for (DocumentInfo file : files) {
            uris.add(file.derivedUri);
        }

        UrisSupplier urisSupplier = DocsProviders.createDocsProvider(uris);
        TestFileOperation operation = new TestFileOperation(OPERATION_DELETE, urisSupplier, stack);

        return createBaseIntent(getContext(), createJobId(), operation);
    }

    private Intent createCancelIntent(String jobId) {
        Intent intent = new Intent(getContext(), FileOperationService.class);
        intent.putExtra(EXTRA_CANCEL, true);
        intent.putExtra(EXTRA_JOB_ID, jobId);
        return intent;
    }

    private Intent createCancelJobsForRootIntent(RootInfo root) {
        Intent intent = new Intent(getContext(), FileOperationService.class);
        intent.putExtra(EXTRA_CANCEL, true);
        intent.putExtra(FileOperationService.EXTRA_ROOT, root);
        return intent;
    }

    private static DocumentInfo createDoc(String name) {
        // Doesn't need to be valid content Uri, just some urly looking thing.
        Uri uri = new Uri.Builder()
                .scheme("content")
                .authority("com.android.documentsui.testing")
                .path(name)
                .build();

        return createDoc(uri);
    }

    void assertAllCopyJobsStarted() {
        for (TestJob job : mCopyJobs) {
            job.assertStarted();
        }
    }

    void assertAllDeleteJobsStarted() {
        for (TestJob job : mDeleteJobs) {
            job.assertStarted();
        }
    }

    void assertNoCopyJobsStarted() {
        for (TestJob job : mCopyJobs) {
            job.assertNotStarted();
        }
    }

    void assertNoDeleteJobsStarted() {
        for (TestJob job : mDeleteJobs) {
            job.assertNotStarted();
        }
    }

    void assertJobsCreated(int expected) {
        assertEquals(expected, mCopyJobs.size() + mDeleteJobs.size());
    }

    private static DocumentInfo createDoc(Uri destination) {
        DocumentInfo destDoc = new DocumentInfo();
        destDoc.derivedUri = destination;
        return destDoc;
    }

    private void assertExecutorsShutdown() {
        mExecutor.assertShutdown();
        mDeletionExecutor.assertShutdown();
    }

    private class TestService extends FileOperationService {
        private boolean mDestroyed = false;

        public void wrapAttachBaseContext(Context context) {
            super.attachBaseContext(context);
        }

        @Override
        public void onDestroy() {
            if (!mDestroyed) {
                super.onDestroy();
                mDestroyed = true;
            }
        }

        @Override
        public Object getSystemService(String name) {
            if (Context.NOTIFICATION_SERVICE.equals(name)) {
                return notificationManager;
            }
            return super.getSystemService(name);
        }

        @Override
        public String getPackageName() {
            return getContext().getPackageName();
        }
    }

    private final class TestFileOperation extends FileOperation {

        private final Runnable mJobRunnable = () -> {
            // The following statement is executed concurrently to Job.start() in real situation.
            // Call it in TestJob.start() to mimic this behavior.
            mHandler.dispatchNextMessage();
        };
        private final @OpType int mOpType;
        private final UrisSupplier mSrcs;
        private final DocumentStack mDestination;

        private TestFileOperation(
                @OpType int opType, UrisSupplier srcs, DocumentStack destination) {
            super(opType, srcs, destination);
            mOpType = opType;
            mSrcs = srcs;
            mDestination = destination;
        }

        @Override
        public Job createJob(Context service, Job.Listener listener, String id, Features features) {
            TestJob job = new TestJob(
                    service, listener, id, mOpType, mDestination, mSrcs, mJobRunnable, features);

            if (mOpType == OPERATION_COPY) {
                mCopyJobs.add(job);
            }

            if (mOpType == OPERATION_DELETE) {
                mDeleteJobs.add(job);
            }

            return job;
        }

        /**
         * CREATOR is required for Parcelables, but we never pass this class via parcel.
         */
        public Parcelable.Creator<TestFileOperation> CREATOR =
                new Parcelable.Creator<TestFileOperation>() {

                    @Override
                    public TestFileOperation createFromParcel(Parcel source) {
                        throw new UnsupportedOperationException("Can't create from a parcel.");
                    }

                    @Override
                    public TestFileOperation[] newArray(int size) {
                        throw new UnsupportedOperationException("Can't create a new array.");
                    }
                };
    }
}
