package com.pushwoosh.repository;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.SharedPreferences;

import com.pushwoosh.internal.platform.AndroidPlatformModule;
import com.pushwoosh.internal.platform.AndroidPlatformModuleTest;
import com.pushwoosh.internal.preference.PreferenceBooleanValue;
import com.pushwoosh.internal.prefs.TestPrefsProvider;
import com.pushwoosh.internal.utils.Config;
import com.pushwoosh.internal.utils.MockConfig;
import com.pushwoosh.richmedia.RichMediaColorScheme;
import com.pushwoosh.testutil.PlatformTestManager;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(manifest = "AndroidManifest.xml")
public class NotificationPrefsTest {
    private NotificationPrefs notificationPrefs;

    private PlatformTestManager testManager;

    @Before
    public void setUp() throws Exception {
        testManager = new PlatformTestManager();
        testManager.setUp();
        notificationPrefs = new NotificationPrefs(MockConfig.createMock());
    }

    @After
    public void tearDown() throws Exception {
        testManager.tearDown();
    }

    @Test
    public void shouldReturnBooleanStorage() {
        PreferenceBooleanValue preferenceBooleanValue = notificationPrefs.tagsMigrationDone();
        Assert.assertNotNull(preferenceBooleanValue);
    }

    @Test
    public void repeatedRepositoryInitKeepsServerCommunicationDisabled() {
        NotificationPrefs current = testManager.getNotificationPrefs();
        current.isServerCommunicationAllowed().set(false);

        RepositoryModule.init(MockConfig.createMock());

        NotificationPrefs afterInit = RepositoryModule.getNotificationPreferences();
        Assert.assertSame(current, afterInit);
        Assert.assertFalse(afterInit.isServerCommunicationAllowed().get());
    }

    @Test
    public void richMediaColorSchemeDefaultsToConfigValue() {
        Config config = MockConfig.createMock();
        when(config.getRichMediaColorScheme()).thenReturn(RichMediaColorScheme.DARK);

        NotificationPrefs prefs = new NotificationPrefs(config);

        Assert.assertEquals("DARK", prefs.richMediaColorScheme().get());
    }

    @Test
    public void richMediaColorSchemeSetterBeatsConfigDefault() {
        notificationPrefs.richMediaColorScheme().set(RichMediaColorScheme.LIGHT.name());

        Config config = MockConfig.createMock();
        when(config.getRichMediaColorScheme()).thenReturn(RichMediaColorScheme.DARK);
        NotificationPrefs reloaded = new NotificationPrefs(config);

        Assert.assertEquals("LIGHT", reloaded.richMediaColorScheme().get());
    }

    // Verifies that a message hash left by a pre-upgrade SDK is cleared when preferences initialize.
    @Test
    public void init_clearsLegacyMessageHash() {
        SharedPreferences stored =
                AndroidPlatformModule.getPrefsProvider().providePrefs("com.pushwoosh.pushnotifications");
        stored.edit().putString("pw_message_hash", "stale").commit();

        NotificationPrefs prefs = new NotificationPrefs(MockConfig.createMock());

        Assert.assertNull(prefs.messageHash().get());
        Assert.assertNull(
                new NotificationPrefs(MockConfig.createMock()).messageHash().get());
    }

    // Verifies that a cold start without a legacy message hash does not open a preferences editor.
    @Test
    public void init_withoutLegacyMessageHash_doesNotEditPreferences() {
        SharedPreferences stored = spy(new TestPrefsProvider().providePrefs("com.pushwoosh.pushnotifications"));
        AndroidPlatformModuleTest.changePrefsProvider(new TestPrefsProvider() {
            @Override
            public SharedPreferences providePrefs(String tag) {
                return "com.pushwoosh.pushnotifications".equals(tag) ? stored : super.providePrefs(tag);
            }
        });

        new NotificationPrefs(MockConfig.createMock());

        verify(stored, never()).edit();
    }
}
