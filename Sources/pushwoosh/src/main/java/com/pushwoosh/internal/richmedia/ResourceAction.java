/*
 *
 * Copyright (c) 2017. Pushwoosh Inc. (http://www.pushwoosh.com)
 *
 * Permission is hereby granted, free of charge, to any person obtaining
 * a copy of this software and associated documentation files (the
 * "Software"), to deal in the Software without restriction, including
 * without limitation the rights to use, copy, modify, merge, publish,
 * distribute, sublicense, and/or sell copies of the Software, and to
 * permit persons to whom the Software is furnished to do so, subject to
 * the following conditions:
 *
 * (i) the original and/or modified Software should be used exclusively to work with Pushwoosh services,
 *
 * (ii) the above copyright notice and this permission notice shall be
 * included in all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
 * EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
 * MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
 * NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE
 * LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION
 * OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */

package com.pushwoosh.internal.richmedia;

import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.pushwoosh.PushwooshPlatform;
import com.pushwoosh.inapp.view.strategy.model.ResourceWrapper;
import com.pushwoosh.internal.utils.PWLog;
import com.pushwoosh.repository.NotificationPrefs;
import com.pushwoosh.repository.RepositoryModule;
import com.pushwoosh.richmedia.RichMediaController;

/**
 * Utility for triggering Rich Media display from various entry points.
 */
public final class ResourceAction {

    /**
     * Builds ResourceWrapper from Rich Media JSON and triggers display via RichMediaController.
     * Used by Inbox and other entry points that need to show Rich Media.
     */
    public static void performRichMediaAction(@Nullable String richMedia, @Nullable String messageHash) {
        PWLog.noise("ResourceAction", "performRichMediaAction()");

        if (TextUtils.isEmpty(richMedia)) {
            PWLog.warn("ResourceAction", "richMedia is null or empty");
            return;
        }

        PushwooshPlatform pushwooshPlatform = PushwooshPlatform.getInstance();
        if (pushwooshPlatform == null) {
            PWLog.warn("ResourceAction", "Pushwoosh is not initialized, skipping Rich Media action");
            return;
        }

        NotificationPrefs notificationPrefs = RepositoryModule.getNotificationPreferences();
        if (notificationPrefs == null) {
            PWLog.warn("ResourceAction", "notification preferences unavailable, skipping Rich Media action");
            return;
        }

        ResourceWrapper resourceWrapper = new ResourceWrapper.Builder()
                .setRichMedia(richMedia, messageHash)
                .setDelay(notificationPrefs.richMediaDelayMs().get())
                .build();

        RichMediaController richMediaController = pushwooshPlatform.getRichMediaController();
        if (richMediaController != null) richMediaController.showResourceWrapper(resourceWrapper);
    }

    /**
     * @deprecated Kept for mixed module versions (new core with older pushwoosh-inapp-ui / pushwoosh-inbox); remove in the next major.
     */
    @Deprecated
    public static void performRichMediaAction(String richMedia) {
        performRichMediaAction(richMedia, null);
    }

    private ResourceAction() {}
}
