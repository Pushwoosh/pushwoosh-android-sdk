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

package com.pushwoosh.inbox.internal.action;

import androidx.annotation.Nullable;

import com.pushwoosh.inbox.notification.InboxPayloadDataProvider;
import com.pushwoosh.internal.richmedia.ResourceAction;
import com.pushwoosh.internal.utils.PWLog;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Handles Rich Media action from Inbox message click.
 */
class RichmediaActionStrategy implements InboxActionStrategy {
    @Nullable private final String messageHash;

    RichmediaActionStrategy(@Nullable String messageHash) {
        this.messageHash = messageHash;
    }

    @Override
    public void performAction(JSONObject actionParams) throws JSONException {
        final JSONObject richMediaJson = InboxPayloadDataProvider.getRichMedia(actionParams);
        if (richMediaJson == null) {
            PWLog.noise("Incorrect richMedia action");
            return;
        }

        String richMedia = richMediaJson.toString();
        ResourceAction.performRichMediaAction(richMedia, messageHash);
    }
}
