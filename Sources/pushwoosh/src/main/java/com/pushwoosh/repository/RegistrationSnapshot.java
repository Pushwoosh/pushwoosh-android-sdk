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

package com.pushwoosh.repository;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.pushwoosh.internal.specific.DeviceSpecificProvider;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * The values {@code registerDevice} reports about this device, read once so the request sends what existed when it
 * was created.
 */
final class RegistrationSnapshot {
    private static final String KEY_PUSH_TOKEN = "push_token";
    private static final String KEY_APPLICATION = "application";
    private static final String KEY_HWID = "hwid";
    private static final String KEY_DEVICE_TYPE = "device_type";
    private static final String KEY_LANGUAGE = "language";
    private static final String KEY_LOCALE = "locale";

    @NonNull private final String pushToken;

    @NonNull private final String applicationCode;

    @NonNull private final String hwid;

    private final int deviceType;

    @Nullable private final String language;

    @Nullable private final String locale;

    private RegistrationSnapshot(
            @NonNull String pushToken,
            @NonNull String applicationCode,
            @NonNull String hwid,
            int deviceType,
            @Nullable String language,
            @Nullable String locale) {
        this.pushToken = pushToken;
        this.applicationCode = applicationCode;
        this.hwid = hwid;
        this.deviceType = deviceType;
        this.language = language;
        this.locale = locale;
    }

    /**
     * Reads the current registration state.
     * <p>
     * {@code language} and {@code locale} are {@code null} when locale collection is not allowed at the moment of
     * reading. Values are stored as read, without normalisation.
     *
     * @return the snapshot, or {@code null} when the SDK is not initialized, no push transport module is present or
     *     the HWID is empty
     */
    @Nullable static RegistrationSnapshot current() {
        RegistrationPrefs prefs = RepositoryModule.getRegistrationPreferences();
        DeviceSpecificProvider provider = DeviceSpecificProvider.getInstance();
        if (prefs == null || provider == null || TextUtils.isEmpty(prefs.hwid().get())) {
            return null;
        }

        boolean collectingLocale = AppOpenRequest.isLocaleCollectionAllowed();
        return new RegistrationSnapshot(
                prefs.pushToken().get(),
                prefs.applicationId().get(),
                prefs.hwid().get(),
                provider.deviceType(),
                collectingLocale ? prefs.language().get() : null,
                collectingLocale ? prefs.localeForRequest() : null);
    }

    /**
     * Restores a snapshot written by {@link #toJson()}.
     *
     * @return the snapshot, or {@code null} when {@code json} is {@code null} or a required field is missing or has
     *     the wrong type
     */
    @Nullable static RegistrationSnapshot fromJson(@Nullable JSONObject json) {
        if (json == null) {
            return null;
        }
        String pushToken = stringOrNull(json, KEY_PUSH_TOKEN);
        String application = stringOrNull(json, KEY_APPLICATION);
        String hwid = stringOrNull(json, KEY_HWID);
        Object deviceType = json.opt(KEY_DEVICE_TYPE);
        if (pushToken == null || application == null || hwid == null || !(deviceType instanceof Integer)) {
            return null;
        }
        return new RegistrationSnapshot(
                pushToken,
                application,
                hwid,
                (Integer) deviceType,
                stringOrNull(json, KEY_LANGUAGE),
                stringOrNull(json, KEY_LOCALE));
    }

    @Nullable private static String stringOrNull(@NonNull JSONObject json, @NonNull String key) {
        Object value = json.opt(key);
        return value instanceof String ? (String) value : null;
    }

    /**
     * Serializes the snapshot for {@link #fromJson(JSONObject)}; a {@code null} language or locale omits its key.
     */
    @NonNull JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put(KEY_PUSH_TOKEN, pushToken);
            json.put(KEY_APPLICATION, applicationCode);
            json.put(KEY_HWID, hwid);
            json.put(KEY_DEVICE_TYPE, deviceType);
            if (language != null) {
                json.put(KEY_LANGUAGE, language);
            }
            if (locale != null) {
                json.put(KEY_LOCALE, locale);
            }
        } catch (JSONException e) {
            // unreachable: keys are non-null and values are strings or an int
        }
        return json;
    }

    /**
     * True when {@code confirmed}, the snapshot of the last successful {@code registerDevice}, already describes
     * this one, so the server holds the current registration.
     * <p>
     * Push token, application code, HWID and device type must be equal. Language and locale are absent on this
     * side when locale collection is off: an absent value matches anything, since it is not sent; a present
     * value must equal the confirmed one, so turning collection on delivers values the server never got.
     *
     * @param confirmed the confirmed snapshot, or {@code null} when there is none
     */
    boolean isConfirmedBy(@Nullable RegistrationSnapshot confirmed) {
        if (confirmed == null) {
            return false;
        }
        return pushToken.equals(confirmed.pushToken)
                && applicationCode.equals(confirmed.applicationCode)
                && hwid.equals(confirmed.hwid)
                && deviceType == confirmed.deviceType
                && (language == null || language.equals(confirmed.language))
                && (locale == null || locale.equals(confirmed.locale));
    }

    @NonNull String pushToken() {
        return pushToken;
    }

    @NonNull String applicationCode() {
        return applicationCode;
    }

    @NonNull String hwid() {
        return hwid;
    }

    int deviceType() {
        return deviceType;
    }

    @Nullable String language() {
        return language;
    }

    @Nullable String locale() {
        return locale;
    }
}
