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

package com.pushwoosh.inbox.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.Serializable;
import java.util.Collections;
import java.util.Date;
import java.util.List;

public interface InboxMessage extends Serializable, Comparable<InboxMessage> {
    @NonNull String getCode();

    @Nullable String getTitle();

    @Nullable String getImageUrl();

    @NonNull String getMessage();

    @NonNull Date getSendDate();

    @NonNull String getISO8601SendDate();

    @NonNull InboxMessageType getType();

    @Nullable String getBannerUrl();

    @Nullable String getActionParams();

    /**
     * Tab this message belongs to, as configured in the Pushwoosh Control Panel.
     *
     * <p>A message with no tab, or with a tab id that is not in the current
     * {@link com.pushwoosh.inbox.PushwooshInbox#getTabs()} list, is shown only on the "All" tab.
     *
     * @return tab id matching {@link InboxTab#getId()}, or null when the message has no tab
     */
    @Nullable String getTabId();

    /**
     * Buttons configured for this message in the Pushwoosh Control Panel, at most three, in display order.
     *
     * <p>Inbox card buttons only: buttons an app puts into custom data are never in this list.
     *
     * @return the buttons, empty when the message has none
     */
    @NonNull default List<InboxButton> getButtons() {
        return Collections.emptyList();
    }

    /**
     * Inbox Message which is read, see {@link com.pushwoosh.inbox.PushwooshInbox#readMessage(String)}
     * @return true if read otherwise false
     */
    boolean isRead();

    /**
     * Action of the Inbox Message is performed {@link com.pushwoosh.inbox.PushwooshInbox#performAction(String)}
     * or an action was performed on the push tap )
     * @return true if an action was performed in the Inbox
     */
    boolean isActionPerformed();
}
