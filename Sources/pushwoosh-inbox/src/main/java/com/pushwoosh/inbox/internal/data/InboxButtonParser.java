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

package com.pushwoosh.inbox.internal.data;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.pushwoosh.inbox.data.InboxButton;
import com.pushwoosh.inbox.data.InboxButtonAction;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Reads server buttons from the {@code action_params} of an Inbox message. */
public final class InboxButtonParser {
    private static final int MAX_BUTTONS = 3;
    private static final Set<String> VALID_IDS = new HashSet<>(Arrays.asList("0", "1", "2"));
    private static final Set<String> BLOCKED_SCHEMES =
            new HashSet<>(Arrays.asList("javascript", "data", "vbscript", "file", "intent"));
    private static final Pattern COLOR = Pattern.compile("#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})");

    private InboxButtonParser() {}

    /**
     * @return executable server buttons, empty when the message has none or has old custom-data buttons
     */
    @NonNull public static List<InboxButton> parse(@Nullable String actionParams) {
        JSONArray elements = readElements(actionParams);
        if (elements == null || !containsValidId(elements)) {
            return Collections.emptyList();
        }
        List<InboxButton> buttons = new ArrayList<>();
        for (int i = 0; i < elements.length() && buttons.size() < MAX_BUTTONS; i++) {
            JSONObject element = elements.optJSONObject(i);
            InboxButton button = element == null ? null : toButton(element);
            if (button != null) {
                buttons.add(button);
            }
        }
        return Collections.unmodifiableList(buttons);
    }

    /**
     * @return true when at least one button has a valid server id, even if none of them is executable
     */
    public static boolean hasServerButtons(@Nullable String actionParams) {
        JSONArray elements = readElements(actionParams);
        return elements != null && containsValidId(elements);
    }

    @Nullable private static JSONArray readElements(@Nullable String actionParams) {
        if (actionParams == null || actionParams.isEmpty()) {
            return null;
        }
        try {
            JSONObject root = new JSONObject(actionParams);
            JSONObject u = root.optJSONObject("u");
            if (u == null) {
                u = new JSONObject(root.optString("u"));
            }
            return u.optJSONArray("buttons");
        } catch (JSONException e) {
            return null;
        }
    }

    private static boolean containsValidId(JSONArray elements) {
        for (int i = 0; i < elements.length(); i++) {
            JSONObject element = elements.optJSONObject(i);
            if (element != null && validId(element) != null) {
                return true;
            }
        }
        return false;
    }

    @Nullable private static String validId(JSONObject element) {
        String id = string(element, "id");
        return id != null && VALID_IDS.contains(id) ? id : null;
    }

    @Nullable private static InboxButton toButton(JSONObject element) {
        String id = validId(element);
        String title = string(element, "title");
        String action = string(element, "action");
        if (id == null || isBlank(title) || action == null) {
            return null;
        }
        Integer textColor = parseColor(string(element, "text_color"));
        Integer backgroundColor = parseColor(string(element, "bg_color"));
        Integer borderColor = parseColor(string(element, "border_color"));
        JSONObject data = element.optJSONObject("data");
        String dataJson = data == null ? null : data.toString();
        switch (action) {
            case "open":
                String url = validUrl(string(element, "url"));
                if (url == null) {
                    return null;
                }
                JSONObject urls = element.optJSONObject("urls");
                String androidUrl = urls == null ? null : validUrl(string(urls, "android"));
                return new InboxButton(
                        id,
                        title,
                        textColor,
                        backgroundColor,
                        borderColor,
                        InboxButtonAction.OPEN,
                        androidUrl != null ? androidUrl : url,
                        null,
                        dataJson);
            case "copy":
                String copyText = string(element, "copy_text");
                if (copyText == null || copyText.isEmpty()) {
                    return null;
                }
                return new InboxButton(
                        id,
                        title,
                        textColor,
                        backgroundColor,
                        borderColor,
                        InboxButtonAction.COPY,
                        null,
                        copyText,
                        dataJson);
            case "custom":
                return new InboxButton(
                        id,
                        title,
                        textColor,
                        backgroundColor,
                        borderColor,
                        InboxButtonAction.CUSTOM,
                        null,
                        null,
                        dataJson);
            default:
                return null;
        }
    }

    private static boolean isBlank(@Nullable String s) {
        if (s == null) {
            return true;
        }
        for (int i = 0; i < s.length(); i++) {
            if (!isUnicodeWhitespace(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    // Matches iOS whitespaceAndNewlineCharacterSet so both platforms drop the same buttons.
    private static boolean isUnicodeWhitespace(char c) {
        return Character.isSpaceChar(c) || (c >= '\t' && c <= '\r') || c == '\u0085';
    }

    @Nullable private static String validUrl(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String url = raw.trim();
        return hasAllowedScheme(url) ? url : null;
    }

    private static boolean hasAllowedScheme(String url) {
        String scheme = Uri.parse(url).getScheme();
        return scheme != null && !BLOCKED_SCHEMES.contains(scheme.toLowerCase(Locale.ROOT));
    }

    @Nullable private static String string(JSONObject object, String key) {
        Object value = object.opt(key);
        return value instanceof String ? (String) value : null;
    }

    @Nullable private static Integer parseColor(@Nullable String s) {
        if (s == null || !COLOR.matcher(s).matches()) {
            return null;
        }
        long v = Long.parseLong(s.substring(1), 16);
        return s.length() == 7 ? (int) (0xFF000000L | v) : (int) (((v & 0xFF) << 24) | (v >>> 8));
    }
}
