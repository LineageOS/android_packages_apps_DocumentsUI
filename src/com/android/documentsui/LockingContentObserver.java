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

import static com.android.documentsui.base.SharedMinimal.DEBUG;
import static com.android.documentsui.base.SharedMinimal.TAG;

import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;

/**
 * A custom {@link ContentObserver} which constructed by a {@link ContentLock} and a {@link
 * Runnable} callback. It will callback when it's onChange and ContentLock is unlock.
 */
public class LockingContentObserver extends ContentObserver {
    private final Handler mHandler;
    private final ContentLock mLock;
    private final Runnable mContentChangedCallback;
    private String mTag = "";

    public String getTag() {
        return mTag;
    }

    public void setTag(String tag) {
        mTag = tag;
    }

    /** Synchronizes internal state independently of the observer instance. */
    private final Object mStateLock = new Object();

    /** Internal states used to track pending notifications while paused. */
    private enum State {
        UNPAUSED,
        PAUSED,
        PAUSED_WITH_PENDING
    }

    private State mState = State.UNPAUSED;

    public LockingContentObserver(ContentLock lock, Runnable contentChangedCallback) {
        this(new Handler(Looper.getMainLooper()), lock, contentChangedCallback);
    }

    public LockingContentObserver(
            Handler handler, ContentLock lock, Runnable contentChangedCallback) {
        super(handler);
        mHandler = handler;
        mLock = lock;
        mContentChangedCallback = contentChangedCallback;
    }

    public Handler getHandler() {
        return mHandler;
    }

    /**
     * Sets whether this observer is paused or not. In the paused state the change notifications are
     * not propagated. However, the observer remembers if it ignored any notifications. Once
     * unpaused, if any notifications were suppressed, a single onChange notification, for all those
     * suppressed notifications, is generated.
     *
     * @param paused Whether or not the observer is paused.
     */
    public void setPaused(boolean paused) {
        boolean shouldTrigger = false;

        synchronized (mStateLock) {
            if (paused && mState == State.UNPAUSED) {
                mState = State.PAUSED;
            } else if (!paused) {
                shouldTrigger = (mState == State.PAUSED_WITH_PENDING);
                mState = State.UNPAUSED;
            }
        }

        if (shouldTrigger) {
            debugLog("Triggering a pending request. " + mTag);
            onChange(true);
        }
    }

    public String getDbgState() {
        return mState.toString();
    }

    private void debugLog(String message) {
        debugLog(message, null);
    }

    private void debugLog(String message, @Nullable Exception e) {
        if (DEBUG) {
            Log.d(TAG, message, e);
        }
    }

    @Override
    public boolean deliverSelfNotifications() {
        return true;
    }

    @Override
    public void onChange(boolean selfChange) {
        boolean shouldRun = false;

        synchronized (mStateLock) {
            if (mState == State.UNPAUSED) {
                shouldRun = true;
            } else {
                mState = State.PAUSED_WITH_PENDING;
                debugLog("Change dropped due to pause. " + mTag);
            }
        }

        if (shouldRun) {
            debugLog("Content updated. " + mTag);
            mLock.runWhenUnlocked(mContentChangedCallback);
        }
    }
}
