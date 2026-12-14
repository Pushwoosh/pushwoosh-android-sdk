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

package com.pushwoosh.inbox.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RestrictTo;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.Serializable;

/**
 * A button configured for an Inbox message in the Pushwoosh Control Panel.
 *
 * <p>Instances are immutable. Only buttons the SDK can execute are exposed.
 *
 * @see InboxMessage#getButtons()
 */
public final class InboxButton implements Serializable {
    private static final long serialVersionUID = 6310947720185544913L;

    private final String id;
    private final String title;
    private final Integer textColor;
    private final Integer backgroundColor;
    private final Integer borderColor;
    private final InboxButtonAction action;
    private final String url;
    private final String copyText;
    private final String dataJson;

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public InboxButton(
            @NonNull String id,
            @NonNull String title,
            @Nullable Integer textColor,
            @Nullable Integer backgroundColor,
            @Nullable Integer borderColor,
            @NonNull InboxButtonAction action,
            @Nullable String url,
            @Nullable String copyText,
            @Nullable String dataJson) {
        this.id = id;
        this.title = title;
        this.textColor = textColor;
        this.backgroundColor = backgroundColor;
        this.borderColor = borderColor;
        this.action = action;
        this.url = url;
        this.copyText = copyText;
        this.dataJson = dataJson;
    }

    /**
     * @return button position as sent by the server: "0", "1" or "2"
     */
    @NonNull public String getId() {
        return id;
    }

    @NonNull public String getTitle() {
        return title;
    }

    /**
     * @return title color as an ARGB int, or null when the server set none
     */
    @Nullable public Integer getTextColor() {
        return textColor;
    }

    /**
     * @return background color as an ARGB int, or null when the button has no fill; a button without fill
     *     still has a border when {@link #getBorderColor()} is set
     */
    @Nullable public Integer getBackgroundColor() {
        return backgroundColor;
    }

    /**
     * @return border color as an ARGB int, or null when the button has no border
     */
    @Nullable public Integer getBorderColor() {
        return borderColor;
    }

    @NonNull public InboxButtonAction getAction() {
        return action;
    }

    /**
     * @return the final link for {@link InboxButtonAction#OPEN}, null for other actions: the Android link the server
     *     sent for the button when it is valid, otherwise the common link of the button. This is the link the default
     *     Inbox UI opens
     */
    @Nullable public String getUrl() {
        return url;
    }

    /**
     * @return the text for {@link InboxButtonAction#COPY}, null for other actions
     */
    @Nullable public String getCopyText() {
        return copyText;
    }

    /**
     * @return a fresh copy of the app data the server sent for the button, or null when absent. Buttons of any
     *     action can carry data: the default Inbox UI opens the link or copies the text itself and hands the data to
     *     the app in the tap event
     */
    @Nullable public JSONObject getData() {
        if (dataJson == null) {
            return null;
        }
        try {
            return new JSONObject(dataJson);
        } catch (JSONException e) {
            return null;
        }
    }
}
