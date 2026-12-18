/*
 *
 * Copyright (c) 2026. Pushwoosh Inc. (http://www.pushwoosh.com)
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

package com.pushwoosh.inbox.storage.db;

import com.pushwoosh.inbox.data.InboxMessageType;
import com.pushwoosh.inbox.internal.data.InboxMessageInternal;
import com.pushwoosh.inbox.internal.data.InboxMessageSource;
import com.pushwoosh.inbox.internal.data.InboxMessageStatus;

import java.util.concurrent.TimeUnit;

/**
 * Builds delivered plain inbox messages for the {@code DbInboxStorage*Test} classes.
 * Every message expires in 14 days, so {@code removeExpired()} never drops it during a test.
 */
final class InboxTestMessages {

    private InboxTestMessages() {}

    static long nowSeconds() {
        return TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis());
    }

    /** A push-delivered message sent now: inside the fresh-push grace of the full-list merge. */
    static InboxMessageInternal pushMessage(String id) {
        return message(id, InboxMessageSource.PUSH, nowSeconds());
    }

    /** A server-delivered message sent an hour ago: outside the fresh-push grace of the full-list merge. */
    static InboxMessageInternal serviceMessage(String id) {
        return message(id, InboxMessageSource.SERVICE, nowSeconds() - TimeUnit.HOURS.toSeconds(1));
    }

    static InboxMessageInternal message(String id, InboxMessageSource source, long sendDateSeconds) {
        return new InboxMessageInternal.Builder()
                .setId(id)
                .setOrder(sendDateSeconds)
                .setSendDate(sendDateSeconds)
                .setExpiredDate(nowSeconds() + TimeUnit.DAYS.toSeconds(14))
                .setTitle("title-" + id)
                .setMessage("message-" + id)
                .setInboxMessageType(InboxMessageType.PLAIN)
                .setInboxMessageStatus(InboxMessageStatus.DELIVERED)
                .setSource(source)
                .build();
    }
}
