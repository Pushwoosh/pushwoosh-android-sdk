package com.pushwoosh.appevents;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.screenopen.StubLibraryFragment;

import com.example.screenopen.StubSdkScreenActivity;
import com.example.screenopen.StubSdkScreenFragment;
import com.example.screenopen.UserScreenFragment;
import com.example.screenopen.ViewlessFragment;
import com.pushwoosh.DeepLinkActivity;
import com.pushwoosh.PushwooshPlatform;
import com.pushwoosh.demoapp.StubDemoActivity;
import com.pushwoosh.demoapp.StubDemoFragment;
import com.pushwoosh.inapp.view.RichMediaWebActivity;
import com.pushwoosh.internal.utils.Config;
import com.pushwoosh.internal.utils.NotificationPermissionActivity;
import com.pushwoosh.internal.utils.PermissionActivity;
import com.pushwoosh.notification.NotificationOpenActivity;
import com.pushwoosh.pushmart.StubPushmartActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.LooperMode;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@LooperMode(LooperMode.Mode.PAUSED)
@org.robolectric.annotation.Config(manifest = org.robolectric.annotation.Config.NONE)
public class PushwooshAppLifecycleCallbacksTest {

    private static final int EXIT_INTENT_TIMEOUT_SECONDS = ExitIntentDetector.MIN_EXIT_INTENT_TIMEOUT_SECONDS;

    private List<String> emittedEvents;
    private List<String> screenOpenedNames;
    private boolean callbacksRegistered;
    private PushwooshAppLifecycleCallbacks callbacks;
    private Activity activity;
    private PushwooshPlatform pushwooshPlatform;
    private Config config;

    @Before
    public void setUp() {
        emittedEvents = new ArrayList<>();
        screenOpenedNames = new ArrayList<>();
        callbacks = new PushwooshAppLifecycleCallbacks(
                (eventName, activityName) -> {
                    emittedEvents.add(eventName);
                    if (eventName.equals(PushwooshAppLifecycleCallbacks.SCREEN_OPENED_EVENT)) {
                        screenOpenedNames.add(activityName);
                    }
                },
                0,
                null,
                0,
                null);

        pushwooshPlatform = mock(PushwooshPlatform.class);
        config = mock(Config.class);
        when(pushwooshPlatform.getConfig()).thenReturn(config);
        when(config.isCollectingLifecycleEventsAllowed()).thenReturn(true);
        when(pushwooshPlatform.getTopActivity()).thenReturn(null);

        activity = Robolectric.buildActivity(Activity.class).get();
    }

    @After
    public void tearDown() {
        if (callbacksRegistered) {
            RuntimeEnvironment.getApplication().unregisterActivityLifecycleCallbacks(callbacks);
        }
    }

    private <T extends Activity> ActivityController<T> launch(Class<T> cls) {
        if (!callbacksRegistered) {
            RuntimeEnvironment.getApplication().registerActivityLifecycleCallbacks(callbacks);
            callbacksRegistered = true;
        }
        return Robolectric.buildActivity(cls).setup();
    }

    private static void addFragment(FragmentManager fm, Fragment f) {
        fm.beginTransaction().add(f, f.getClass().getName()).commitNow();
    }

    /**
     * Calls notifyScreenOpened() via reflection: drives the debounce path directly, bypassing the
     * fragment filter in onFragmentStarted.
     */
    private void triggerNotifyScreenOpened() throws Exception {
        Method method = PushwooshAppLifecycleCallbacks.class.getDeclaredMethod("notifyScreenOpened");
        method.setAccessible(true);
        method.invoke(callbacks);
    }

    private void idle(long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    private MockedStatic<PushwooshPlatform> stubPlatform() {
        MockedStatic<PushwooshPlatform> mocked = mockStatic(PushwooshPlatform.class);
        mocked.when(PushwooshPlatform::getInstance).thenReturn(pushwooshPlatform);
        return mocked;
    }

    @Test
    public void freshLaunchEmitsApplicationOpenAndScreenOpen() throws Exception {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            callbacks.onActivityCreated(activity, null);
            callbacks.onActivityStarted(activity);
            triggerNotifyScreenOpened();

            idle(200);

            assertEquals(
                    Arrays.asList(
                            PushwooshAppLifecycleCallbacks.APPLICATION_OPENED_EVENT,
                            PushwooshAppLifecycleCallbacks.SCREEN_OPENED_EVENT),
                    emittedEvents);
        }
    }

    @Test
    public void rapidRestoreSuppressesAllThreeEvents() throws Exception {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            callbacks.onActivityCreated(activity, null);
            callbacks.onActivityStarted(activity);
            triggerNotifyScreenOpened();
            idle(200);
            emittedEvents.clear();

            callbacks.onActivityStopped(activity);
            idle(500);

            callbacks.onActivityStarted(activity);
            triggerNotifyScreenOpened();

            idle(600);

            assertTrue(
                    "No events should be emitted on rapid-restore, but got: " + emittedEvents, emittedEvents.isEmpty());
        }
    }

    @Test
    public void slowRestoreEmitsMinimizedThenOpenAndScreen() throws Exception {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            callbacks.onActivityCreated(activity, null);
            callbacks.onActivityStarted(activity);
            triggerNotifyScreenOpened();
            idle(200);
            emittedEvents.clear();

            callbacks.onActivityStopped(activity);
            idle(1100);

            assertEquals(Arrays.asList(PushwooshAppLifecycleCallbacks.APPLICATION_CLOSED_EVENT), emittedEvents);

            callbacks.onActivityStarted(activity);
            triggerNotifyScreenOpened();
            idle(200);

            assertEquals(
                    Arrays.asList(
                            PushwooshAppLifecycleCallbacks.APPLICATION_CLOSED_EVENT,
                            PushwooshAppLifecycleCallbacks.APPLICATION_OPENED_EVENT,
                            PushwooshAppLifecycleCallbacks.SCREEN_OPENED_EVENT),
                    emittedEvents);
        }
    }

    @Test
    public void inAppNavigationEmitsScreenOpen() throws Exception {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            callbacks.onActivityCreated(activity, null);
            callbacks.onActivityStarted(activity);
            triggerNotifyScreenOpened();
            idle(200);
            emittedEvents.clear();

            triggerNotifyScreenOpened();
            idle(200);

            assertEquals(Arrays.asList(PushwooshAppLifecycleCallbacks.SCREEN_OPENED_EVENT), emittedEvents);
        }
    }

    // --- Fragment starts (SDK-1201) ---

    @Test
    public void libraryFragmentStartDoesNotEmitScreenOpen() {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            FragmentActivity a = launch(FragmentActivity.class).get();
            idle(200);
            emittedEvents.clear();
            addFragment(a.getSupportFragmentManager(), new StubLibraryFragment());
            idle(200);
            assertTrue(emittedEvents.toString(), emittedEvents.isEmpty());
        }
    }

    @Test
    public void viewlessFragmentStartEmitsNothing() {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            FragmentActivity a = launch(FragmentActivity.class).get();
            idle(200);
            emittedEvents.clear();
            addFragment(a.getSupportFragmentManager(), new ViewlessFragment());
            idle(200);
            assertTrue(emittedEvents.toString(), emittedEvents.isEmpty());
        }
    }

    @Test
    public void userFragmentStartEmitsScreenOpen() {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            FragmentActivity a = launch(FragmentActivity.class).get();
            idle(200);
            emittedEvents.clear();
            screenOpenedNames.clear();
            addFragment(a.getSupportFragmentManager(), new UserScreenFragment());
            idle(200);
            assertEquals(Arrays.asList(FragmentActivity.class.getName()), screenOpenedNames);
        }
    }

    @Test
    public void userFragmentNestedInLibraryHostEmitsScreenOpen() {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            FragmentActivity a = launch(FragmentActivity.class).get();
            idle(200);
            emittedEvents.clear();
            Fragment host = new Fragment();
            addFragment(a.getSupportFragmentManager(), host);
            idle(200);
            assertTrue(emittedEvents.toString(), emittedEvents.isEmpty());
            addFragment(host.getChildFragmentManager(), new UserScreenFragment());
            idle(200);
            assertEquals(Arrays.asList(PushwooshAppLifecycleCallbacks.SCREEN_OPENED_EVENT), emittedEvents);
        }
    }

    @Test
    public void rapidRestoreWithRealUserFragmentEmitsNothing() {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            ActivityController<FragmentActivity> c = launch(FragmentActivity.class);
            addFragment(c.get().getSupportFragmentManager(), new UserScreenFragment());
            idle(200);
            emittedEvents.clear();
            c.pause().stop();
            idle(500);
            c.start().resume();
            idle(600);
            assertTrue(emittedEvents.toString(), emittedEvents.isEmpty());
        }
    }

    // --- SDK classes (SDK-1201) ---

    @Test
    public void sdkActivityCreationDoesNotEmitScreenOpen() throws Exception {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            List<Class<? extends Activity>> classes = new ArrayList<>(Arrays.asList(
                    RichMediaWebActivity.class,
                    NotificationOpenActivity.class,
                    PermissionActivity.class,
                    NotificationPermissionActivity.class,
                    DeepLinkActivity.class,
                    StubSdkScreenActivity.class));
            // By name: it extends AppCompatActivity, which is not on the test compile classpath.
            classes.add(
                    Class.forName("com.pushwoosh.calls.ui.IncomingCallActivity").asSubclass(Activity.class));
            for (Class<? extends Activity> cls : classes) {
                String name = cls.getName();
                Activity a = Robolectric.buildActivity(cls).get();
                callbacks.onActivityCreated(a, null);
                callbacks.onActivityStarted(a);
                idle(200);
                assertTrue(name + " emitted " + screenOpenedNames, screenOpenedNames.isEmpty());
                callbacks.onActivityStopped(a);
                idle(1100);
            }
        }
    }

    @Test
    public void unmarkedActivitiesInPushwooshPackagesAreTracked() {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            for (Class<? extends Activity> cls : Arrays.asList(StubDemoActivity.class, StubPushmartActivity.class)) {
                screenOpenedNames.clear();
                Activity a = Robolectric.buildActivity(cls).get();
                callbacks.onActivityCreated(a, null);
                callbacks.onActivityStarted(a);
                idle(200);
                assertEquals(Arrays.asList(cls.getName()), screenOpenedNames);
                callbacks.onActivityStopped(a);
                idle(1100);
            }
        }
    }

    @Test
    public void sdkActivityOpenedWithinDebounceKeepsUserScreenName() {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            Activity user = Robolectric.buildActivity(StubDemoActivity.class).get();
            Activity rich =
                    Robolectric.buildActivity(RichMediaWebActivity.class).get();
            callbacks.onActivityCreated(user, null);
            callbacks.onActivityStarted(user);
            callbacks.onActivityCreated(rich, null);
            callbacks.onActivityStarted(rich);
            idle(200);
            assertEquals(Arrays.asList(StubDemoActivity.class.getName()), screenOpenedNames);
        }
    }

    @Test
    public void userFragmentInsideMarkedActivityEmitsNothing() {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            launch(FragmentActivity.class);
            StubSdkScreenActivity sdk = launch(StubSdkScreenActivity.class).get();
            idle(200);
            screenOpenedNames.clear();
            addFragment(sdk.getSupportFragmentManager(), new UserScreenFragment());
            idle(200);
            assertTrue(screenOpenedNames.toString(), screenOpenedNames.isEmpty());
        }
    }

    @Test
    public void demoAppFragmentStartEmitsScreenOpen() {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            FragmentActivity a = launch(FragmentActivity.class).get();
            idle(200);
            screenOpenedNames.clear();
            addFragment(a.getSupportFragmentManager(), new StubDemoFragment());
            idle(200);
            assertEquals(Arrays.asList(FragmentActivity.class.getName()), screenOpenedNames);
        }
    }

    @Test
    public void markedFragmentStartEmitsNothing() {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            FragmentActivity a = launch(FragmentActivity.class).get();
            idle(200);
            screenOpenedNames.clear();
            addFragment(a.getSupportFragmentManager(), new StubSdkScreenFragment());
            idle(200);
            assertTrue(screenOpenedNames.toString(), screenOpenedNames.isEmpty());
        }
    }

    @Test
    public void markedActivityOutsideSdkPackagesEmitsNothing() {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            launch(StubSdkScreenActivity.class);
            idle(200);
            assertTrue(screenOpenedNames.toString(), screenOpenedNames.isEmpty());
        }
    }

    @Test
    public void userScreenAfterMarkedActivityReportsUserScreenName() {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            FragmentActivity user = launch(FragmentActivity.class).get();
            launch(StubSdkScreenActivity.class);
            idle(200);
            screenOpenedNames.clear();
            addFragment(user.getSupportFragmentManager(), new UserScreenFragment());
            idle(200);
            assertEquals(Arrays.asList(FragmentActivity.class.getName()), screenOpenedNames);
        }
    }

    // --- Screen name of exit-intent events ---

    private List<String> trackExitIntentScreenNames() {
        List<String> names = new ArrayList<>();
        callbacks = new PushwooshAppLifecycleCallbacks(
                (eventName, activityName) -> {},
                0,
                null,
                EXIT_INTENT_TIMEOUT_SECONDS,
                (screenName, session, timeout) -> names.add(screenName));
        return names;
    }

    private Activity startRichMediaOver() {
        Activity rich = Robolectric.buildActivity(RichMediaWebActivity.class).get();
        callbacks.onActivityCreated(rich, null);
        callbacks.onActivityStarted(rich);
        return rich;
    }

    @Test
    public void userFragmentNameSurvivesTranslucentSdkActivity() {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            List<String> exitIntentScreenNames = trackExitIntentScreenNames();
            ActivityController<FragmentActivity> host = launch(FragmentActivity.class);
            addFragment(host.get().getSupportFragmentManager(), new UserScreenFragment());
            Activity rich = startRichMediaOver();
            callbacks.onActivityStopped(rich);
            host.pause().stop();
            idle(EXIT_INTENT_TIMEOUT_SECONDS * 1000L);
            assertEquals(Arrays.asList("FragmentActivity/UserScreenFragment"), exitIntentScreenNames);
        }
    }

    @Test
    public void sdkActivityDoesNotBorrowFragmentNameOfTheScreenBelow() {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            List<String> exitIntentScreenNames = trackExitIntentScreenNames();
            ActivityController<FragmentActivity> host = launch(FragmentActivity.class);
            addFragment(host.get().getSupportFragmentManager(), new UserScreenFragment());
            Activity rich = startRichMediaOver();
            host.pause().stop();
            callbacks.onActivityStopped(rich);
            idle(EXIT_INTENT_TIMEOUT_SECONDS * 1000L);
            assertEquals(Arrays.asList("RichMediaWebActivity"), exitIntentScreenNames);
        }
    }

    // --- Host activity tracking (SDK-961) ---

    @Test
    public void hostActivity_setOnOpaqueStart_survivesPauseAndStop() {
        try (MockedStatic<PushwooshPlatform> mocked = stubPlatform()) {
            mocked.when(() -> PushwooshPlatform.isHostCandidate(any(Activity.class)))
                    .thenCallRealMethod();
            activity.setTheme(android.R.style.Theme_Material_Light);

            callbacks.onActivityStarted(activity);
            verify(pushwooshPlatform).setHostActivity(activity);
            when(pushwooshPlatform.getHostActivity()).thenReturn(activity);

            callbacks.onActivityPaused(activity);
            callbacks.onActivityStopped(activity);
            verify(pushwooshPlatform, never()).setHostActivity(null);
        }
    }

    @Test
    public void hostActivity_notSetOnTranslucentStart() {
        try (MockedStatic<PushwooshPlatform> mocked = stubPlatform()) {
            mocked.when(() -> PushwooshPlatform.isHostCandidate(any(Activity.class)))
                    .thenCallRealMethod();
            // Same theme RichMediaWebActivity carries in the SDK manifest (class runs manifest=NONE).
            activity.setTheme(android.R.style.Theme_Translucent_NoTitleBar);

            callbacks.onActivityStarted(activity);

            verify(pushwooshPlatform, never()).setHostActivity(nullable(Activity.class));
        }
    }

    @Test
    public void hostActivity_setOnOpaqueResume() {
        try (MockedStatic<PushwooshPlatform> mocked = stubPlatform()) {
            mocked.when(() -> PushwooshPlatform.isHostCandidate(any(Activity.class)))
                    .thenCallRealMethod();
            activity.setTheme(android.R.style.Theme_Material_Light);

            callbacks.onActivityResumed(activity);

            verify(pushwooshPlatform).setHostActivity(activity);
        }
    }

    @Test
    public void hostActivity_notSetOnTranslucentResume() {
        try (MockedStatic<PushwooshPlatform> mocked = stubPlatform()) {
            mocked.when(() -> PushwooshPlatform.isHostCandidate(any(Activity.class)))
                    .thenCallRealMethod();
            activity.setTheme(android.R.style.Theme_Translucent_NoTitleBar);

            callbacks.onActivityResumed(activity);

            verify(pushwooshPlatform, never()).setHostActivity(nullable(Activity.class));
        }
    }

    /**
     * A short-lived activity on top can be destroyed before the one underneath is stopped, so the
     * lower activity never gets onStart on the way back — only onResume.
     */
    @Test
    public void hostActivity_restoredOnResumeAfterTopActivityDestroyed() {
        try (MockedStatic<PushwooshPlatform> mocked = stubPlatform()) {
            mocked.when(() -> PushwooshPlatform.isHostCandidate(any(Activity.class)))
                    .thenCallRealMethod();
            activity.setTheme(android.R.style.Theme_Material_Light);
            Activity top = Robolectric.buildActivity(Activity.class).get();
            top.setTheme(android.R.style.Theme_Material);

            callbacks.onActivityStarted(activity);
            callbacks.onActivityStarted(top);
            when(pushwooshPlatform.getHostActivity()).thenReturn(top);
            callbacks.onActivityDestroyed(top);
            verify(pushwooshPlatform).setHostActivity(null);

            callbacks.onActivityResumed(activity);

            verify(pushwooshPlatform, times(2)).setHostActivity(activity);
        }
    }

    @Test
    public void hostActivity_clearedOnDestroyOfHost() {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            when(pushwooshPlatform.getHostActivity()).thenReturn(activity);

            callbacks.onActivityDestroyed(activity);

            verify(pushwooshPlatform).setHostActivity(null);
        }
    }

    @Test
    public void hostActivity_keptOnDestroyOfOtherActivity() {
        try (MockedStatic<PushwooshPlatform> ignored = stubPlatform()) {
            when(pushwooshPlatform.getHostActivity()).thenReturn(activity);
            Activity other = Robolectric.buildActivity(Activity.class).get();

            callbacks.onActivityDestroyed(other);

            verify(pushwooshPlatform, never()).setHostActivity(nullable(Activity.class));
        }
    }
}
