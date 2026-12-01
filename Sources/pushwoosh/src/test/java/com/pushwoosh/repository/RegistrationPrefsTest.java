package com.pushwoosh.repository;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

import android.content.SharedPreferences;

import com.pushwoosh.internal.platform.AndroidPlatformModule;
import com.pushwoosh.internal.platform.AndroidPlatformModuleTest;
import com.pushwoosh.internal.platform.prefs.migration.DefaultPrefsMigration;
import com.pushwoosh.internal.platform.prefs.migration.MigrationScheme;
import com.pushwoosh.internal.platform.utils.GeneralUtils;
import com.pushwoosh.internal.preference.PreferenceIntValue;
import com.pushwoosh.internal.prefs.TestPrefsProvider;
import com.pushwoosh.internal.utils.Config;
import com.pushwoosh.internal.utils.MockConfig;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.LooperMode;

import java.util.Collections;
import java.util.Locale;

@RunWith(RobolectricTestRunner.class)
@LooperMode(LooperMode.Mode.LEGACY)
@org.robolectric.annotation.Config(manifest = org.robolectric.annotation.Config.NONE)
public class RegistrationPrefsTest {

    private static final String PREFERENCE = "com.pushwoosh.registration";
    private static final String PROPERTY_PUSH_TOKEN = "registration_id";
    private static final String PROPERTY_CONFIRMED_REGISTRATION = "pw_confirmed_registration";
    private static final String PROPERTY_APP_VERSION = "app_version";
    private static final String PROPERTY_USER_ID = "user_id";
    private static final String PROPERTY_IS_REGISTERED_FOR_NOTIFICATION = "pw_registered_for_push";
    private static final String PROPERTY_FCM_MESSAGE_RECEIVED = "pw_fcm_message_received_since_app_update";

    private RegistrationPrefs registrationPrefs;
    private Locale originalLocale;

    @Before
    public void setUp() {
        AndroidPlatformModule.init(RuntimeEnvironment.application, true);
        originalLocale = Locale.getDefault();
    }

    @After
    public void tearDown() {
        if (registrationPrefs != null) {
            RepositoryTestManager.destroyRegistrationPrefs(registrationPrefs);
        }
        Locale.setDefault(originalLocale);
    }

    private RegistrationPrefs createWithAppId(String appId) {
        Config config = MockConfig.createMock(appId);
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);
        return registrationPrefs;
    }

    private RegistrationPrefs createWithAppIdAndRequestUrl(String appId, String requestUrl) {
        Config config = MockConfig.createMock(appId);
        when(config.getRequestUrl()).thenReturn(requestUrl);
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);
        return registrationPrefs;
    }

    // Constructor must not write baseUrl even when appId is valid; baseUrl is set via AppCodeApplier.
    @Test
    public void constructor_validAppId_doesNotPersistBaseUrl() {
        RegistrationPrefs prefs = createWithAppId("APP_ID_VALID");

        assertThat(prefs.applicationId().get(), is(equalTo("APP_ID_VALID")));
        assertThat(prefs.baseUrl().get(), is(equalTo("")));
    }

    @Test
    public void getDefaultBaseUrl_buildsUrlFromAppId() {
        RegistrationPrefs prefs = createWithAppId(null);
        String url = prefs.getDefaultBaseUrl("XXXXX");
        assertThat(url, is(equalTo("https://XXXXX.api.pushwoosh.com/json/1.3/")));
    }

    // config.getRequestUrl() takes precedence over default builder; trailing slash added.
    @Test
    public void getDefaultBaseUrl_customRequestUrl_takesPrecedence() {
        RegistrationPrefs prefs = createWithAppIdAndRequestUrl("XXXXX", "https://custom.example.com");
        String url = prefs.getDefaultBaseUrl("XXXXX");
        assertThat(url, is(equalTo("https://custom.example.com/")));
    }

    // updateBaseUrl is the single entry point: normalize + persist + return normalized.
    @Test
    public void updateBaseUrl_validUrl_persistsAndReturnsNormalized() {
        RegistrationPrefs prefs = createWithAppId(null);

        String result = prefs.updateBaseUrl("https://server.example.com/json/1.3/");

        assertThat(result, is(equalTo("https://server.example.com/json/1.3/")));
        assertThat(prefs.baseUrl().get(), is(equalTo("https://server.example.com/json/1.3/")));
    }

    @Test
    public void updateBaseUrl_urlWithoutTrailingSlash_addsSlash() {
        RegistrationPrefs prefs = createWithAppId(null);

        String result = prefs.updateBaseUrl("https://server.example.com/json/1.3");

        assertThat(result, is(equalTo("https://server.example.com/json/1.3/")));
        assertThat(prefs.baseUrl().get(), is(equalTo("https://server.example.com/json/1.3/")));
    }

    @Test
    public void updateBaseUrl_urlWithWhitespace_trimsAndPersists() {
        RegistrationPrefs prefs = createWithAppId(null);

        String result = prefs.updateBaseUrl("  https://server.example.com/  ");

        assertThat(result, is(equalTo("https://server.example.com/")));
        assertThat(prefs.baseUrl().get(), is(equalTo("https://server.example.com/")));
    }

    // Parameterized rejection branches: all return null and keep current baseUrl.
    @Test
    public void updateBaseUrl_invalidInput_rejectsAndKeepsCurrent() {
        String[] invalidInputs = new String[] {
            "",
            null,
            "   ",
            "not-a-url",
            "file:///data/data/com.example/",
            "https://server example.com/",
            "https://[bad"
        };

        for (String invalidInput : invalidInputs) {
            RegistrationPrefs prefs = createWithAppId(null);
            prefs.applicationId().set("XXXXX");
            prefs.updateBaseUrl("https://XXXXX.api.pushwoosh.com/json/1.3/");

            String result = prefs.updateBaseUrl(invalidInput);

            assertNull("input=\"" + invalidInput + "\" must return null", result);
            assertThat(
                    "input=\"" + invalidInput + "\" must keep current baseUrl",
                    prefs.baseUrl().get(),
                    is(equalTo("https://XXXXX.api.pushwoosh.com/json/1.3/")));

            RepositoryTestManager.destroyRegistrationPrefs(prefs);
            registrationPrefs = null;
        }
    }

    @Test
    public void updateBaseUrl_httpScheme_isAccepted() {
        RegistrationPrefs prefs = createWithAppId(null);

        String result = prefs.updateBaseUrl("http://server.example.com/");

        assertThat(result, is(equalTo("http://server.example.com/")));
        assertThat(prefs.baseUrl().get(), is(equalTo("http://server.example.com/")));
    }

    @Test
    public void updateBaseUrl_sameAsCurrent_isDedupedAndReturnsNormalized() {
        RegistrationPrefs prefs = createWithAppId(null);
        prefs.updateBaseUrl("https://server.example.com/");

        String result = prefs.updateBaseUrl("https://server.example.com/");

        assertThat(result, is(equalTo("https://server.example.com/")));
        assertThat(prefs.baseUrl().get(), is(equalTo("https://server.example.com/")));
    }

    // Constructor seeds apiToken from config when prefs are pristine.
    @Test
    public void constructor_pristinePrefs_seedsApiTokenFromConfig() {
        Config config = MockConfig.createMock("APP");
        when(config.getApiToken()).thenReturn("token-123");
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);

        assertThat(registrationPrefs.apiToken().get(), is(equalTo("token-123")));
    }

    // Constructor seeds logLevel from config when prefs are pristine.
    @Test
    public void constructor_pristinePrefs_seedsLogLevelFromConfig() {
        Config config = MockConfig.createMock("APP");
        when(config.getLogLevel()).thenReturn("DEBUG");
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);

        assertThat(registrationPrefs.logLevel().get(), is(equalTo("DEBUG")));
    }

    // Constructor seeds language from device locale when locale collection is allowed.
    @Test
    public void constructor_localeCollectionAllowed_seedsLanguageFromLocale() {
        Locale.setDefault(Locale.FRENCH);
        Config config = MockConfig.createMock("APP");
        when(config.isCollectingDeviceLocaleAllowed()).thenReturn(true);
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);

        assertThat(registrationPrefs.language().get(), is(equalTo("fr")));
    }

    // Constructor falls back to "en" when locale collection is disabled.
    @Test
    public void constructor_localeCollectionDisabled_fallsBackToEnglish() {
        Locale.setDefault(Locale.FRENCH);
        Config config = MockConfig.createMock("APP");
        when(config.isCollectingDeviceLocaleAllowed()).thenReturn(false);
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);

        assertThat(registrationPrefs.language().get(), is(equalTo("en")));
    }

    // Chinese locale uses full language tag (workaround for simplified/traditional split).
    @Test
    public void constructor_chineseLocale_usesLanguageTag() {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE);
        Config config = MockConfig.createMock("APP");
        when(config.isCollectingDeviceLocaleAllowed()).thenReturn(true);
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);

        assertThat(registrationPrefs.language().get(), is(equalTo(Locale.SIMPLIFIED_CHINESE.toLanguageTag())));
    }

    // Constructor with existing non-empty pushToken seeds isRegisteredForPush=true.
    @Test
    public void constructor_existingPushToken_defaultsRegisteredForPushTrue() {
        SharedPreferences prefs = installFreshTestPrefsProvider();
        prefs.edit().putString(PROPERTY_PUSH_TOKEN, "tkn").apply();

        Config config = MockConfig.createMock("APP");
        registrationPrefs = new RegistrationPrefs(config);

        assertTrue(registrationPrefs.isRegisteredForPush().get());
    }

    // Constructor with empty pushToken defaults isRegisteredForPush=false.
    @Test
    public void constructor_emptyPushToken_defaultsRegisteredForPushFalse() {
        Config config = MockConfig.createMock("APP");
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);

        assertFalse(registrationPrefs.isRegisteredForPush().get());
    }

    // Constructor resets pushToken when stored app_version differs from current app version.
    @Test
    public void constructor_appVersionDiverges_resetsPushToken() {
        SharedPreferences prefs = installFreshTestPrefsProvider();
        prefs.edit().putString(PROPERTY_PUSH_TOKEN, "old-token").apply();
        // Plant a clearly-bogus version code so it cannot accidentally match getAppVersion().
        new PreferenceIntValue(prefs, PROPERTY_APP_VERSION, 0).set(987654);

        Config config = MockConfig.createMock("APP");
        registrationPrefs = new RegistrationPrefs(config);

        assertThat(registrationPrefs.pushToken().get(), is(equalTo("")));
        assertEquals(
                "app_version must be rewritten to current after divergent reset",
                GeneralUtils.getAppVersion(),
                prefs.getInt(PROPERTY_APP_VERSION, -1));
    }

    @Test
    public void constructor_appVersionDiverges_resetsFcmMessageReceivedFlag() {
        SharedPreferences prefs = installFreshTestPrefsProvider();
        prefs.edit().putBoolean(PROPERTY_FCM_MESSAGE_RECEIVED, true).apply();
        // Plant a clearly-bogus version code so it cannot accidentally match getAppVersion().
        new PreferenceIntValue(prefs, PROPERTY_APP_VERSION, 0).set(987654);

        Config config = MockConfig.createMock("APP");
        registrationPrefs = new RegistrationPrefs(config);

        assertFalse(
                "flag must reset together with push token on app update",
                registrationPrefs.fcmMessageReceivedSinceInstallOrUpdate().get());
    }

    @Test
    public void constructor_sameAppVersion_keepsFcmMessageReceivedFlag() {
        SharedPreferences prefs = installFreshTestPrefsProvider();
        prefs.edit().putBoolean(PROPERTY_FCM_MESSAGE_RECEIVED, true).apply();
        new PreferenceIntValue(prefs, PROPERTY_APP_VERSION, 0).set(GeneralUtils.getAppVersion());

        Config config = MockConfig.createMock("APP");
        registrationPrefs = new RegistrationPrefs(config);

        assertTrue(registrationPrefs.fcmMessageReceivedSinceInstallOrUpdate().get());
    }

    // setLanguage with non-null value persists language only; zeroing lastPushRegistration and
    // delivering the token are the registrar's job now, reported via Pushwoosh.setLanguage.
    @Test
    public void setLanguage_nonNull_persistsLanguageOnly() {
        RegistrationPrefs prefs = createWithAppId("APP");
        prefs.lastPushRegistration().set(12345L);

        prefs.setLanguage("de");

        assertThat(prefs.language().get(), is(equalTo("de")));
        assertEquals(12345L, (long) prefs.lastPushRegistration().get());
    }

    // setLanguage(null) reverts to the device locale, as the public Javadoc promises.
    @Test
    public void setLanguage_null_revertsToDeviceLocale() {
        Locale.setDefault(Locale.FRENCH);
        Config config = MockConfig.createMock("APP");
        when(config.isCollectingDeviceLocaleAllowed()).thenReturn(true);
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);
        registrationPrefs.language().set("de");

        registrationPrefs.setLanguage(null);

        assertThat(registrationPrefs.language().get(), is(equalTo("fr")));
    }

    // setLanguage(null) must not store a snapshot of the locale: a later device-language change,
    // seen by re-created prefs over the same storage, wins again.
    @Test
    public void setLanguage_null_thenLocaleChange_recreatedPrefsFollowDevice() {
        Locale.setDefault(Locale.FRENCH);
        Config config = MockConfig.createMock("APP");
        when(config.isCollectingDeviceLocaleAllowed()).thenReturn(true);
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);
        registrationPrefs.setLanguage("es");
        registrationPrefs.setLanguage(null);

        Locale.setDefault(Locale.GERMAN);
        RegistrationPrefs recreated = new RegistrationPrefs(config);

        assertThat(recreated.language().get(), is(equalTo("de")));
    }

    // setLanguage(null) with locale collection disabled falls back to "en", not the device locale.
    @Test
    public void setLanguage_null_localeCollectionDisabled_fallsBackToEnglish() {
        Locale.setDefault(Locale.FRENCH);
        Config config = MockConfig.createMock("APP");
        when(config.isCollectingDeviceLocaleAllowed()).thenReturn(false);
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);
        registrationPrefs.language().set("de");

        registrationPrefs.setLanguage(null);

        assertThat(registrationPrefs.language().get(), is(equalTo("en")));
    }

    // Verifies that setLanguage reports a change when the new value differs from the stored one.
    @Test
    public void setLanguage_newValue_reportsChange() {
        RegistrationPrefs prefs = createWithAppId("APP");
        prefs.setLanguage("de");

        assertThat(prefs.setLanguage("es"), is(true));
    }

    // Verifies that setLanguage reports no change when the same value is set again.
    @Test
    public void setLanguage_sameValue_reportsNoChange() {
        RegistrationPrefs prefs = createWithAppId("APP");
        prefs.setLanguage("es");

        assertThat(prefs.setLanguage("es"), is(false));
    }

    // Verifies that resetting an overridden language to the device language reports a change.
    @Test
    public void setLanguage_nullAfterOverride_reportsChange() {
        Locale.setDefault(Locale.FRENCH);
        Config config = MockConfig.createMock("APP");
        when(config.isCollectingDeviceLocaleAllowed()).thenReturn(true);
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);
        registrationPrefs.setLanguage("de");

        assertThat(registrationPrefs.setLanguage(null), is(true));
    }

    // A reset that lands on the value already in effect changes nothing the server would see.
    @Test
    public void setLanguage_nullWhenOverrideEqualsDeviceLanguage_reportsNoChange() {
        Locale.setDefault(Locale.FRENCH);
        Config config = MockConfig.createMock("APP");
        when(config.isCollectingDeviceLocaleAllowed()).thenReturn(true);
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);
        registrationPrefs.setLanguage("fr");

        assertThat(registrationPrefs.setLanguage(null), is(false));
    }

    @Test
    public void setLocale_trimsWhitespaceAndReportsChange() {
        RegistrationPrefs prefs = createWithAppId("APP");

        assertThat(prefs.setLocale("  es-419  "), is(true));
        assertThat(prefs.localeForRequest(), is(equalTo("es-419")));
    }

    @Test
    public void setLocale_sameValueAfterTrim_reportsNoChange() {
        RegistrationPrefs prefs = createWithAppId("APP");
        prefs.setLocale("es-419");

        assertThat(prefs.setLocale("  es-419  "), is(false));
    }

    @Test
    public void setLocale_blankString_behavesAsNull() {
        Locale.setDefault(new Locale.Builder().setLanguage("pt").setRegion("BR").build());
        RegistrationPrefs prefs = createWithAppId("APP");
        prefs.setLocale("es-419");

        assertThat(prefs.setLocale("   "), is(true));
        assertThat(prefs.localeForRequest(), is(equalTo("pt-BR")));
    }

    @Test
    public void setLocale_null_clearsStoredLocaleAndReportsChange() {
        Locale.setDefault(new Locale.Builder().setLanguage("pt").setRegion("BR").build());
        RegistrationPrefs prefs = createWithAppId("APP");
        prefs.setLocale("es-419");

        assertThat(prefs.setLocale(null), is(true));
        assertThat(prefs.localeForRequest(), is(equalTo("pt-BR")));
    }

    @Test
    public void setLocale_nullWithoutStoredLocale_reportsNoChange() {
        RegistrationPrefs prefs = createWithAppId("APP");

        assertThat(prefs.setLocale(null), is(false));
    }

    @Test
    public void localeForRequest_noManualLocale_returnsFullDeviceTag() {
        Locale.setDefault(new Locale.Builder().setLanguage("pt").setRegion("BR").build());
        RegistrationPrefs prefs = createWithAppId("APP");

        assertThat(prefs.localeForRequest(), is(equalTo("pt-BR")));
    }

    @Test
    public void localeForRequest_deviceLocaleWithUnicodeExtensions_stripsThemKeepingScriptAndRegion() {
        Locale.setDefault(Locale.forLanguageTag("zh-Hant-TW-u-fw-mon-mu-celsius"));
        RegistrationPrefs prefs = createWithAppId("APP");

        assertThat(prefs.localeForRequest(), is(equalTo("zh-Hant-TW")));
    }

    // A region-less device locale must still yield a usable tag.
    @Test
    public void localeForRequest_deviceLocaleWithoutRegion_returnsLanguageOnly() {
        Locale.setDefault(Locale.ENGLISH);
        RegistrationPrefs prefs = createWithAppId("APP");

        assertThat(prefs.localeForRequest(), is(equalTo("en")));
    }

    @Test
    public void localeForRequest_noManualLocale_followsDeviceLocaleChange() {
        Locale.setDefault(new Locale.Builder().setLanguage("pt").setRegion("BR").build());
        RegistrationPrefs prefs = createWithAppId("APP");

        Locale.setDefault(
                new Locale.Builder().setLanguage("es").setRegion("419").build());

        assertThat(prefs.localeForRequest(), is(equalTo("es-419")));
    }

    // The manual locale must survive a process restart.
    @Test
    public void setLocale_survivesRegistrationPrefsRecreation() {
        RegistrationPrefs prefs = createWithAppId("APP");
        prefs.setLocale("es-419");
        RepositoryModule.setRegistrationPreferences(null);

        registrationPrefs = new RegistrationPrefs(MockConfig.createMock("APP"));

        assertThat(registrationPrefs.localeForRequest(), is(equalTo("es-419")));
    }

    @Test
    public void setLocale_doesNotTouchLanguage() {
        Locale.setDefault(new Locale.Builder().setLanguage("pt").setRegion("BR").build());
        Config config = MockConfig.createMock("APP");
        when(config.isCollectingDeviceLocaleAllowed()).thenReturn(true);
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);

        registrationPrefs.setLocale("es-419");

        assertThat(registrationPrefs.language().get(), is(equalTo("pt")));
    }

    // setApiToken with non-null value overwrites stored apiToken.
    @Test
    public void setApiToken_nonNull_overwritesStoredValue() {
        Config config = MockConfig.createMock("APP");
        when(config.getApiToken()).thenReturn("initial");
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);

        registrationPrefs.setApiToken("updated");

        assertThat(registrationPrefs.apiToken().get(), is(equalTo("updated")));
    }

    // setApiToken(null) is a no-op.
    @Test
    public void setApiToken_null_preservesExistingValue() {
        Config config = MockConfig.createMock("APP");
        when(config.getApiToken()).thenReturn("initial");
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);

        registrationPrefs.setApiToken(null);

        assertThat(registrationPrefs.apiToken().get(), is(equalTo("initial")));
    }

    // getTrackingUrl returns normalized url from config (trailing slash added) when valid.
    @Test
    public void getTrackingUrl_validConfigUrl_normalizesAndReturns() {
        Config config = MockConfig.createMock("APP");
        when(config.getTrackingUrl()).thenReturn("https://custom-tracking.example.com");
        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);

        assertThat(registrationPrefs.getTrackingUrl(), is(equalTo("https://custom-tracking.example.com/")));
    }

    // Parameterized fallback: both null and malformed config urls fall back to the default constant.
    @Test
    public void getTrackingUrl_invalidConfigUrl_fallsBackToDefault() {
        String[] invalidInputs = new String[] {null, "not-a-url"};

        for (String invalidInput : invalidInputs) {
            Config config = MockConfig.createMock("APP");
            when(config.getTrackingUrl()).thenReturn(invalidInput);
            registrationPrefs = RepositoryTestManager.createRegistrationPrefs(config);

            assertThat(
                    "config.getTrackingUrl()=\"" + invalidInput + "\" must fall back to default",
                    registrationPrefs.getTrackingUrl(),
                    is(equalTo("https://tracking.svc-nue.pushwoosh.com/api/v2/device-api/")));

            RepositoryTestManager.destroyRegistrationPrefs(registrationPrefs);
            registrationPrefs = null;
        }
    }

    // clearPushRegistrationInfo resets pushToken and lastPushRegistration only.
    @Test
    public void clearPushRegistrationInfo_resetsPushTokenAndLastRegistrationOnly() {
        RegistrationPrefs prefs = createWithAppId("APP");
        prefs.pushToken().set("tkn");
        prefs.lastPushRegistration().set(42L);
        prefs.registeredOnServer().set(true);

        prefs.clearPushRegistrationInfo();

        assertThat(prefs.pushToken().get(), is(equalTo("")));
        assertEquals(0L, (long) prefs.lastPushRegistration().get());
        assertTrue(prefs.registeredOnServer().get());
    }

    // removeAppId clears the confirmed registration alongside registeredOnServer: both describe the old app code's
    // delivery state and must not leak into the new one (or into a switch back to the old one).
    @Test
    public void removeAppId_clearsConfirmedRegistration() throws Exception {
        RegistrationPrefs prefs = createWithAppId("APP");
        prefs.confirmedRegistration().set(new JSONObject("{\"push_token\":\"tkn\"}"));

        prefs.removeAppId();

        assertNull(prefs.confirmedRegistration().get());
    }

    // provideMigrationScheme carries the existing IS_REGISTERED_FOR_NOTIFICATION flag verbatim.
    @Test
    public void provideMigrationScheme_existingFlag_carriesValue() {
        TestPrefsProvider sourceProvider = new TestPrefsProvider();
        SharedPreferences raw = sourceProvider.providePrefs(PREFERENCE);
        raw.edit().putBoolean(PROPERTY_IS_REGISTERED_FOR_NOTIFICATION, true).apply();

        MigrationScheme scheme = RegistrationPrefs.provideMigrationScheme(sourceProvider);

        TestPrefsProvider destinationProvider = new TestPrefsProvider();
        new DefaultPrefsMigration(destinationProvider).migrate(Collections.singletonList(scheme));

        SharedPreferences migrated = destinationProvider.providePrefs(PREFERENCE);
        assertTrue(migrated.contains(PROPERTY_IS_REGISTERED_FOR_NOTIFICATION));
        assertTrue(migrated.getBoolean(PROPERTY_IS_REGISTERED_FOR_NOTIFICATION, false));
    }

    // provideMigrationScheme carries the confirmed registration snapshot so a migration does not force a re-register.
    @Test
    public void provideMigrationScheme_confirmedRegistration_carriesSnapshot() throws Exception {
        TestPrefsProvider sourceProvider = new TestPrefsProvider();
        SharedPreferences raw = sourceProvider.providePrefs(PREFERENCE);
        raw.edit()
                .putString(PROPERTY_CONFIRMED_REGISTRATION, "{\"token\":\"tkn\"}")
                .apply();

        MigrationScheme scheme = RegistrationPrefs.provideMigrationScheme(sourceProvider);

        TestPrefsProvider destinationProvider = new TestPrefsProvider();
        new DefaultPrefsMigration(destinationProvider).migrate(Collections.singletonList(scheme));

        SharedPreferences migrated = destinationProvider.providePrefs(PREFERENCE);
        assertEquals("tkn", new JSONObject(migrated.getString(PROPERTY_CONFIRMED_REGISTRATION, "")).getString("token"));
    }

    // provideMigrationScheme infers IS_REGISTERED_FOR_NOTIFICATION=true from non-empty pushToken.
    @Test
    public void provideMigrationScheme_pushTokenPresent_infersFlagTrue() {
        TestPrefsProvider sourceProvider = new TestPrefsProvider();
        SharedPreferences raw = sourceProvider.providePrefs(PREFERENCE);
        raw.edit().putString(PROPERTY_PUSH_TOKEN, "tkn").apply();

        MigrationScheme scheme = RegistrationPrefs.provideMigrationScheme(sourceProvider);

        TestPrefsProvider destinationProvider = new TestPrefsProvider();
        new DefaultPrefsMigration(destinationProvider).migrate(Collections.singletonList(scheme));

        SharedPreferences migrated = destinationProvider.providePrefs(PREFERENCE);
        assertTrue(migrated.getBoolean(PROPERTY_IS_REGISTERED_FOR_NOTIFICATION, false));
    }

    // provideMigrationScheme infers IS_REGISTERED_FOR_NOTIFICATION=false when both inputs are absent.
    @Test
    public void provideMigrationScheme_pristine_infersFlagFalse() {
        TestPrefsProvider sourceProvider = new TestPrefsProvider();
        // touch prefs to materialize an empty backing store
        sourceProvider.providePrefs(PREFERENCE);

        MigrationScheme scheme = RegistrationPrefs.provideMigrationScheme(sourceProvider);

        TestPrefsProvider destinationProvider = new TestPrefsProvider();
        new DefaultPrefsMigration(destinationProvider).migrate(Collections.singletonList(scheme));

        SharedPreferences migrated = destinationProvider.providePrefs(PREFERENCE);
        assertTrue(migrated.contains(PROPERTY_IS_REGISTERED_FOR_NOTIFICATION));
        assertFalse(migrated.getBoolean(PROPERTY_IS_REGISTERED_FOR_NOTIFICATION, true));
    }

    /**
     * Installs a fresh {@link TestPrefsProvider} into {@link AndroidPlatformModule} and returns
     * the in-memory {@link SharedPreferences} backing for {@link #PREFERENCE}. Use to pre-seed
     * data BEFORE constructing {@code RegistrationPrefs} directly via {@code new ...}.
     * <p>NOTE: do NOT pair with {@link RepositoryTestManager#createRegistrationPrefs} — that
     * helper overwrites the prefs provider, discarding any pre-seeded data.
     */
    private SharedPreferences installFreshTestPrefsProvider() {
        TestPrefsProvider provider = new TestPrefsProvider();
        AndroidPlatformModuleTest.changePrefsProvider(provider);
        return provider.providePrefs(PREFERENCE);
    }
}
