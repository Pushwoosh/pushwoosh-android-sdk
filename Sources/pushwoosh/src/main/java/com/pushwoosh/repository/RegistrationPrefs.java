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

import android.content.SharedPreferences;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RestrictTo;

import com.pushwoosh.internal.platform.AndroidPlatformModule;
import com.pushwoosh.internal.platform.prefs.PrefsProvider;
import com.pushwoosh.internal.platform.prefs.migration.MigrationScheme;
import com.pushwoosh.internal.platform.utils.GeneralUtils;
import com.pushwoosh.internal.preference.PreferenceBooleanValue;
import com.pushwoosh.internal.preference.PreferenceIntValue;
import com.pushwoosh.internal.preference.PreferenceJsonObjectValue;
import com.pushwoosh.internal.preference.PreferenceLongValue;
import com.pushwoosh.internal.preference.PreferenceStringValue;
import com.pushwoosh.internal.utils.Config;
import com.pushwoosh.internal.utils.PWLog;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.IllformedLocaleException;
import java.util.Locale;

public class RegistrationPrefs implements RegistrationPrefsInterface {
    private static final String TAG = "RegistrationPrefs";

    private static final String BASE_API_URL_FORMAT = "https://%s.api.pushwoosh.com/json/1.3/";
    private static final String DEFAULT_TRACKING_URL = "https://tracking.svc-nue.pushwoosh.com/api/v2/device-api/";

    private static final String PREFERENCE = "com.pushwoosh.registration";

    private static final String PROPERTY_APPLICATION_ID = "application_id";
    private static final String PROPERTY_PROJECT_ID = "project_id";

    private static final String PROPERTY_PUSH_TOKEN = "registration_id";
    private static final String PROPERTY_CONFIRMED_REGISTRATION = "pw_confirmed_registration";
    private static final String PROPERTY_REGISTERED_ON_SERVER = "registered_on_server";
    private static final String PROPERTY_LAST_REGISTRATION = "last_registration_change";
    private static final String PROPERTY_LAST_FIREBASE_TOKEN_REGISTRATION = "last_firebase_registration";
    private static final String PROPERTY_LAST_KNOCK_PATTERN_TIME = "last_knock_pattern_time";
    private static final String PROPERTY_APP_VERSION = "app_version";
    private static final String PROPERTY_USER_ID = "user_id";
    private static final String PROPERTY_DEVICE_ID = "device_id";
    private static final String PROPERTY_LOG_LEVEL = "log_level";
    private static final String PROPERTY_BASE_URL = "pw_base_url";
    private static final String PROPERTY_IS_REGISTERED_FOR_NOTIFICATION = "pw_registered_for_push";
    private static final String PROPERTY_LANGUAGE = "pw_language";
    private static final String PROPERTY_LOCALE = "pw_locale";
    private static final String PROPERTY_DENIED_NOTIFICATIONS = "pw_user_denied_notification_permission";
    private static final String PROPERTY_FCM_MESSAGE_RECEIVED = "pw_fcm_message_received_since_app_update";
    private static final String PROPERTY_PUSH_PERMISSION_FIRST_OBSERVED = "pw_push_permission_first_observed_granted";
    private static final String PROPERTY_PUSH_PERMISSION_EVER_GRANTED = "pw_push_permission_ever_granted";
    private static final String PROPERTY_PUSH_PERMISSION_VIA_SDK_PROMPT = "pw_push_permission_granted_via_sdk_prompt";
    private static final String PROPERTY_PUSH_PERMISSION_RATIONALE_SEEN = "pw_push_permission_rationale_seen";
    private static final String PROPERTY_PUSH_PERMISSION_LAST_SENT = "pw_push_permission_last_sent";

    private static final String PROPERTY_ADVERTISING_ID = "pw_advertising_id";
    private static final String COMMUNICATION_ENABLE = "pw_communication_enable";
    private static final String REMOVE_ALL_DEVICE_DATA = "pw_remove_all_device_data";
    private static final String HWID = "pw_hwid";
    private static final String API_TOKEN = "pw_api_token";
    private final PreferenceStringValue pushToken;
    private final PreferenceJsonObjectValue confirmedRegistration;
    private final PreferenceBooleanValue registeredOnServer;
    private final PreferenceStringValue applicationId;
    private final PreferenceLongValue lastPushRegistration;
    private final PreferenceLongValue lastKnockPatternTime;
    private final PreferenceStringValue userId;
    private final PreferenceStringValue deviceId;
    private final PreferenceStringValue logLevel;
    private final PreferenceStringValue baseUrl;
    private final PreferenceBooleanValue communicationEnable;
    private final PreferenceBooleanValue removeAllDeviceData;
    private final PreferenceStringValue hwid;
    private final PreferenceStringValue apiToken;
    private final PreferenceStringValue language;
    private final PreferenceStringValue locale;
    private final PreferenceStringValue advertisingId;
    private final Config config;
    private PreferenceBooleanValue registeredForPush;
    private PreferenceBooleanValue userDeniedNotificationPermission;
    private PreferenceBooleanValue fcmMessageReceivedSinceInstallOrUpdate;
    private PreferenceIntValue pushPermissionFirstObservedGranted;
    private PreferenceBooleanValue pushPermissionEverGranted;
    private PreferenceBooleanValue pushPermissionGrantedViaSdkPrompt;
    private PreferenceBooleanValue pushPermissionRationaleSeen;
    private PreferenceStringValue pushPermissionLastSent;

    RegistrationPrefs(Config config) {
        PWLog.noise("RegistrationPrefs()...");
        this.config = config;

        SharedPreferences preferences = AndroidPlatformModule.getPrefsProvider().providePrefs(PREFERENCE);

        applicationId = new PreferenceStringValue(preferences, PROPERTY_APPLICATION_ID, "");
        String configAppId = config.getAppId();
        if (applicationId.get().isEmpty() && !TextUtils.isEmpty(configAppId)) {
            applicationId.set(configAppId);
        }

        pushToken = new PreferenceStringValue(preferences, PROPERTY_PUSH_TOKEN, "");
        confirmedRegistration = new PreferenceJsonObjectValue(preferences, PROPERTY_CONFIRMED_REGISTRATION);
        PreferenceIntValue appVersion = new PreferenceIntValue(preferences, PROPERTY_APP_VERSION, 0);

        final String pushToken = this.pushToken.get();
        registeredForPush = new PreferenceBooleanValue(
                preferences, PROPERTY_IS_REGISTERED_FOR_NOTIFICATION, pushToken != null && !pushToken.isEmpty());
        userDeniedNotificationPermission =
                new PreferenceBooleanValue(preferences, PROPERTY_DENIED_NOTIFICATIONS, false);
        fcmMessageReceivedSinceInstallOrUpdate =
                new PreferenceBooleanValue(preferences, PROPERTY_FCM_MESSAGE_RECEIVED, false);
        pushPermissionFirstObservedGranted =
                new PreferenceIntValue(preferences, PROPERTY_PUSH_PERMISSION_FIRST_OBSERVED, -1);
        pushPermissionEverGranted =
                new PreferenceBooleanValue(preferences, PROPERTY_PUSH_PERMISSION_EVER_GRANTED, false);
        pushPermissionGrantedViaSdkPrompt =
                new PreferenceBooleanValue(preferences, PROPERTY_PUSH_PERMISSION_VIA_SDK_PROMPT, false);
        pushPermissionRationaleSeen =
                new PreferenceBooleanValue(preferences, PROPERTY_PUSH_PERMISSION_RATIONALE_SEEN, false);
        pushPermissionLastSent = new PreferenceStringValue(preferences, PROPERTY_PUSH_PERMISSION_LAST_SENT, "");

        int newVersion = GeneralUtils.getAppVersion();
        if (appVersion.get() != newVersion) {
            // Registration should be reset after application update:
            // http://stackoverflow.com/questions/11422806/why-do-gcm-docs-recommend-invalidating-registration-on-app-update
            PWLog.noise(
                    TAG,
                    "App version changed from " + appVersion.get() + " to " + newVersion
                            + "; resetting registration id");
            this.pushToken.set("");
            fcmMessageReceivedSinceInstallOrUpdate.set(false);
            appVersion.set(newVersion);
        }

        registeredOnServer = new PreferenceBooleanValue(preferences, PROPERTY_REGISTERED_ON_SERVER, false);

        lastPushRegistration = new PreferenceLongValue(preferences, PROPERTY_LAST_REGISTRATION, 0);
        lastKnockPatternTime = new PreferenceLongValue(preferences, PROPERTY_LAST_KNOCK_PATTERN_TIME, 0);
        userId = new PreferenceStringValue(preferences, PROPERTY_USER_ID, "");
        deviceId = new PreferenceStringValue(preferences, PROPERTY_DEVICE_ID, "");
        logLevel = new PreferenceStringValue(preferences, PROPERTY_LOG_LEVEL, config.getLogLevel());
        communicationEnable = new PreferenceBooleanValue(preferences, COMMUNICATION_ENABLE, true);
        removeAllDeviceData = new PreferenceBooleanValue(preferences, REMOVE_ALL_DEVICE_DATA, false);

        // baseUrl is computed only via setAppId(...) — not in constructor.
        baseUrl = new PreferenceStringValue(preferences, PROPERTY_BASE_URL, "");

        hwid = new PreferenceStringValue(preferences, HWID, "");
        advertisingId = new PreferenceStringValue(preferences, PROPERTY_ADVERTISING_ID, "");
        apiToken = new PreferenceStringValue(preferences, API_TOKEN, config.getApiToken());
        language = new PreferenceStringValue(preferences, PROPERTY_LANGUAGE, deviceLanguage());
        locale = new PreferenceStringValue(preferences, PROPERTY_LOCALE, "");

        PWLog.noise("RegistrationPrefs() done");
    }

    public PreferenceBooleanValue communicationEnable() {
        return communicationEnable;
    }

    public PreferenceBooleanValue removeAllDeviceData() {
        return removeAllDeviceData;
    }

    public PreferenceStringValue applicationId() {
        return applicationId;
    }

    public PreferenceStringValue pushToken() {
        return pushToken;
    }

    public PreferenceJsonObjectValue confirmedRegistration() {
        return confirmedRegistration;
    }

    public PreferenceBooleanValue registeredOnServer() {
        return registeredOnServer;
    }

    @SuppressWarnings("WeakerAccess")
    public PreferenceLongValue lastPushRegistration() {
        return lastPushRegistration;
    }

    public PreferenceLongValue lastKnockPatternTime() {
        return lastKnockPatternTime;
    }

    /**
     * True if PushwooshFcmHelper has recognized at least one Pushwoosh message since install or update.
     * <p>
     * Messages that belong to another push provider do not set it, even when the host app forwards every
     * incoming FCM message to the helper.
     */
    public PreferenceBooleanValue fcmMessageReceivedSinceInstallOrUpdate() {
        return fcmMessageReceivedSinceInstallOrUpdate;
    }

    public PreferenceStringValue userId() {
        return userId;
    }

    public PreferenceStringValue advertisingId() {
        return advertisingId;
    }

    public PreferenceStringValue deviceId() {
        return deviceId;
    }

    public PreferenceStringValue logLevel() {
        return logLevel;
    }

    /**
     * Returns the {@link PreferenceStringValue} for {@code pw_base_url}.
     *
     * <p><b>Reads</b> are safe.
     *
     * <p><b>Writes</b> via {@link PreferenceStringValue#set(String)} bypass URL normalization
     * (trim, basic URL parsing, trailing slash) and de-duplication. Use
     * {@link #updateBaseUrl(String)} for any base URL update from server response, push command,
     * or other source so all writers go through the single normalization point.
     */
    public PreferenceStringValue baseUrl() {
        return baseUrl;
    }

    @Override
    public PreferenceStringValue hwid() {
        return hwid;
    }

    public PreferenceStringValue apiToken() {
        return apiToken;
    }

    public PreferenceStringValue language() {
        return language;
    }

    @NonNull public String getDefaultBaseUrl(@NonNull String appId) {
        String url = config.getRequestUrl();
        if (TextUtils.isEmpty(url)) {
            url = String.format(BASE_API_URL_FORMAT, appId);
        }
        if (!url.endsWith("/")) {
            url += "/";
        }
        return url;
    }

    /**
     * The canonical per-app-code API endpoint, always ending with {@code json/1.3/}.
     *
     * <p>Unlike {@link #getDefaultBaseUrl(String)} it ignores the {@code com.pushwoosh.base_url} manifest
     * override on purpose: callers that compose an address from this root need the legacy tail to be there,
     * and the override is the very value that may lack it.
     *
     * @param appId Pushwoosh application code
     * @return the canonical base URL for the application code
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @NonNull public static String canonicalBaseUrl(@NonNull String appId) {
        return String.format(BASE_API_URL_FORMAT, appId);
    }

    /**
     * Single entry point for updating the persisted {@code pw_base_url}.
     *
     * <p>The raw URL is trimmed, parsed via {@link URL} for basic validity, and forced to end
     * with {@code /} so request URL composition (base + method) stays correct. If the normalized
     * URL equals the currently persisted value, no write is performed (de-duplication).
     *
     * @param rawUrl raw URL from any source (server response, push command, default URL builder)
     * @return the normalized URL on accept, or {@code null} if the input was empty or malformed
     */
    @Nullable public String updateBaseUrl(@Nullable String rawUrl) {
        String normalized = normalizeBaseUrl(rawUrl);
        if (normalized == null) {
            return null;
        }
        if (TextUtils.equals(baseUrl.get(), normalized)) {
            return normalized;
        }
        PWLog.info(TAG, String.format("Update base URL: %s", normalized));
        baseUrl.set(normalized);
        return normalized;
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @Nullable public static String normalizeBaseUrl(@Nullable String rawUrl) {
        if (TextUtils.isEmpty(rawUrl)) {
            PWLog.warn(TAG, "Reject URL: empty value");
            return null;
        }
        String trimmed = rawUrl.trim();
        if (TextUtils.isEmpty(trimmed)) {
            PWLog.warn(TAG, "Reject URL: whitespace-only value");
            return null;
        }
        if (containsWhitespace(trimmed)) {
            PWLog.warn(TAG, "Reject URL: contains whitespace: " + rawUrl);
            return null;
        }
        if (!trimmed.startsWith("https://") && !trimmed.startsWith("http://")) {
            PWLog.warn(TAG, "Reject URL: scheme must be http(s)://: " + rawUrl);
            return null;
        }
        try {
            new URL(trimmed);
        } catch (MalformedURLException e) {
            PWLog.warn(TAG, "Reject URL: malformed URL: " + rawUrl);
            return null;
        }
        return trimmed.endsWith("/") ? trimmed : trimmed + "/";
    }

    private static boolean containsWhitespace(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    public String getTrackingUrl() {
        String normalized = normalizeBaseUrl(config.getTrackingUrl());
        return normalized != null ? normalized : DEFAULT_TRACKING_URL;
    }

    void removeAppId() {
        applicationId().set("");
        baseUrl().set("");
        lastPushRegistration().set(0);
        registeredOnServer.set(false);
        confirmedRegistration().set(null);
    }

    /**
     * {@code null} drops the stored key rather than storing a snapshot of the device locale: with
     * the key absent, every process start re-reads the locale, so the app follows the device again.
     *
     * @param language language code, or {@code null} to follow the device language
     * @return {@code true} when the effective language value changed, {@code false} otherwise
     */
    public boolean setLanguage(@Nullable String language) {
        String previous = language().get();
        if (language == null) {
            language().reset(deviceLanguage());
        } else {
            language().set(language);
        }
        return !TextUtils.equals(previous, language().get());
    }

    /**
     * Stores the developer-set locale override, normalizing a null or blank value to "no override".
     *
     * @param locale manual locale tag, or {@code null}/blank to clear the override
     * @return {@code true} when the stored value changed, {@code false} otherwise
     */
    public boolean setLocale(@Nullable String locale) {
        String normalized = locale == null ? "" : locale.trim();
        if (TextUtils.equals(this.locale.get(), normalized)) {
            return false;
        }
        this.locale.set(normalized);
        return true;
    }

    /**
     * @return the stored manual locale when one is set, otherwise the device's current locale tag.
     */
    public String localeForRequest() {
        String storedLocale = locale.get();
        return TextUtils.isEmpty(storedLocale) ? deviceLocaleTag() : storedLocale;
    }

    public void setApiToken(String apiToken) {
        if (apiToken == null) {
            return;
        }
        apiToken().set(apiToken);
    }

    public void clearPushRegistrationInfo() {
        pushToken().set("");
        lastPushRegistration().set(0);
    }

    public PreferenceBooleanValue isRegisteredForPush() {
        return registeredForPush;
    }

    public PreferenceBooleanValue hasUserDeniedNotificationPermission() {
        return userDeniedNotificationPermission;
    }

    /**
     * -1 until the SDK first sees the notification permission, then 1 if it was granted at that moment, else 0.
     */
    public PreferenceIntValue pushPermissionFirstObservedGranted() {
        return pushPermissionFirstObservedGranted;
    }

    public PreferenceBooleanValue pushPermissionEverGranted() {
        return pushPermissionEverGranted;
    }

    public PreferenceBooleanValue pushPermissionGrantedViaSdkPrompt() {
        return pushPermissionGrantedViaSdkPrompt;
    }

    public PreferenceBooleanValue pushPermissionRationaleSeen() {
        return pushPermissionRationaleSeen;
    }

    public PreferenceStringValue pushPermissionLastSent() {
        return pushPermissionLastSent;
    }

    /**
     * Create {@link com.pushwoosh.internal.platform.prefs.migration.MigrationScheme} associated with this class.
     * Don't forget add field here if it will be added to this class
     * @param prefsProvider - prefsProvider which will provide prefs for migrationScheme
     * @return MigrationScheme to correct migration from one prefs to another
     */
    static MigrationScheme provideMigrationScheme(PrefsProvider prefsProvider) {
        MigrationScheme migrationScheme = new MigrationScheme(PREFERENCE);
        migrationScheme.put(prefsProvider, MigrationScheme.AvailableType.STRING, PROPERTY_APPLICATION_ID);
        migrationScheme.put(prefsProvider, MigrationScheme.AvailableType.STRING, PROPERTY_PROJECT_ID);
        migrationScheme.put(prefsProvider, MigrationScheme.AvailableType.STRING, PROPERTY_PUSH_TOKEN);
        migrationScheme.put(prefsProvider, MigrationScheme.AvailableType.INT, PROPERTY_APP_VERSION);
        migrationScheme.put(prefsProvider, MigrationScheme.AvailableType.STRING, PROPERTY_CONFIRMED_REGISTRATION);
        migrationScheme.put(prefsProvider, MigrationScheme.AvailableType.BOOLEAN, PROPERTY_REGISTERED_ON_SERVER);
        migrationScheme.put(prefsProvider, MigrationScheme.AvailableType.LONG, PROPERTY_LAST_REGISTRATION);
        migrationScheme.put(
                prefsProvider, MigrationScheme.AvailableType.LONG, PROPERTY_LAST_FIREBASE_TOKEN_REGISTRATION);
        migrationScheme.put(prefsProvider, MigrationScheme.AvailableType.LONG, PROPERTY_LAST_KNOCK_PATTERN_TIME);
        migrationScheme.put(prefsProvider, MigrationScheme.AvailableType.STRING, PROPERTY_USER_ID);
        migrationScheme.put(prefsProvider, MigrationScheme.AvailableType.STRING, PROPERTY_DEVICE_ID);
        migrationScheme.put(prefsProvider, MigrationScheme.AvailableType.STRING, PROPERTY_LOG_LEVEL);
        migrationScheme.put(prefsProvider, MigrationScheme.AvailableType.STRING, PROPERTY_BASE_URL);
        migrationScheme.put(prefsProvider, MigrationScheme.AvailableType.BOOLEAN, PROPERTY_FCM_MESSAGE_RECEIVED);

        final SharedPreferences sharedPreferences = prefsProvider.providePrefs(PREFERENCE);
        if (sharedPreferences == null) {
            return migrationScheme;
        }
        if (sharedPreferences.contains(PROPERTY_IS_REGISTERED_FOR_NOTIFICATION)) {
            migrationScheme.putBoolean(
                    PROPERTY_IS_REGISTERED_FOR_NOTIFICATION,
                    sharedPreferences.getBoolean(PROPERTY_IS_REGISTERED_FOR_NOTIFICATION, false));
        } else {
            final String token = sharedPreferences.getString(PROPERTY_PUSH_TOKEN, "");
            migrationScheme.putBoolean(PROPERTY_IS_REGISTERED_FOR_NOTIFICATION, !TextUtils.isEmpty(token));
        }
        return migrationScheme;
    }

    private String deviceLanguage() {
        return config.isCollectingDeviceLocaleAllowed() ? languageCode() : "en";
    }

    private String languageCode() {
        // workaround to support simplified and traditional chinese on backend:
        // https://jira.corp.pushwoosh.com/browse/PUSH-33298
        return Locale.getDefault().getLanguage().equals("zh")
                ? Locale.getDefault().toLanguageTag()
                : Locale.getDefault().getLanguage();
    }

    private String deviceLocaleTag() {
        // Unicode extensions ("en-US-u-mu-celsius") are personal settings, not a locale: the server
        // tag must match plain "en-US", the same way iOS reports it.
        Locale deviceLocale = Locale.getDefault();
        try {
            // Locale.stripExtensions() needs API 26; the Builder path works from API 21.
            return new Locale.Builder()
                    .setLocale(deviceLocale)
                    .clearExtensions()
                    .build()
                    .toLanguageTag();
        } catch (IllformedLocaleException e) {
            return deviceLocale.toLanguageTag();
        }
    }
}
