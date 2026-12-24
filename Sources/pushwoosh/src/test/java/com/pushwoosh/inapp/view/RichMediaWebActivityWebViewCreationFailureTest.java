package com.pushwoosh.inapp.view;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.content.Intent;
import android.os.Bundle;

import com.pushwoosh.exception.PushwooshException;
import com.pushwoosh.inapp.network.model.InAppLayout;
import com.pushwoosh.inapp.network.model.Resource;
import com.pushwoosh.inapp.view.strategy.ResourceViewStrategyFactory;
import com.pushwoosh.internal.event.EventBus;
import com.pushwoosh.richmedia.RichMedia;
import com.pushwoosh.richmedia.RichMediaController;
import com.pushwoosh.richmedia.RichMediaFactory;
import com.pushwoosh.richmedia.RichMediaPresentingDelegate;
import com.pushwoosh.richmedia.RichMediaStyle;
import com.pushwoosh.testutil.FailingWebViewShadow;
import com.pushwoosh.testutil.PlatformTestManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

/**
 * SDK-1239: a WebView creation failure inside {@link RichMediaWebActivity} (default and lock-screen modes)
 * must reach {@code RichMediaPresentingDelegate.onError} once, with the original cause, and without
 * {@code onPresent}/{@code onClose} — except re-delivery to a live activity, where the failed Rich Media
 * still gets its {@code onClose}.
 */
@RunWith(RobolectricTestRunner.class)
@Config(
        manifest = "AndroidManifest.xml",
        shadows = {FailingWebViewShadow.class})
@LooperMode(LooperMode.Mode.LEGACY)
public class RichMediaWebActivityWebViewCreationFailureTest {

    private PlatformTestManager platformTestManager;
    private RichMediaPresentingDelegate delegate;
    private RichMediaController richMediaController;

    @Before
    public void setUp() {
        platformTestManager = new PlatformTestManager();
        EventBus.clearSubscribersMap();

        delegate = mock(RichMediaPresentingDelegate.class);
        richMediaController = new RichMediaController(
                mock(ResourceViewStrategyFactory.class), new RichMediaFactory(), mock(RichMediaStyle.class));
        richMediaController.setDelegate(delegate);
    }

    @After
    public void tearDown() {
        FailingWebViewShadow.reset();
        EventBus.clearSubscribersMap();
        platformTestManager.tearDown();
    }

    private static Resource resource(String code) {
        return new Resource(code, "url-" + code, "hash-" + code, 0, InAppLayout.FULLSCREEN, null, false, 0);
    }

    private static RichMedia richMedia(String code) {
        return new RichMediaFactory().buildRichMedia(resource(code));
    }

    private static Intent richMediaIntent(String code) {
        return WebActivity.applyIntentParams(new Intent(), resource(code), "", InAppView.MODE_DEFAULT);
    }

    private static void destroyAndDrain(ActivityController<RichMediaWebActivity> controller) {
        controller.destroy();
        ShadowLooper.idleMainLooper();
    }

    private void assertSingleOnErrorWithCause_noPresentNoClose(String code) {
        ArgumentCaptor<PushwooshException> captor = ArgumentCaptor.forClass(PushwooshException.class);
        verify(delegate, times(1)).onError(eq(richMedia(code)), captor.capture());
        assertSame(FailingWebViewShadow.lastThrown, captor.getValue().getCause());
        verify(delegate, never()).onClose(any());
        verify(delegate, never()).onPresent(any());
    }

    @Test
    public void firstDisplay_webViewFails_reportsOnErrorWithCause_noPresentNoClose() {
        FailingWebViewShadow.failing = true;
        ActivityController<RichMediaWebActivity> controller =
                Robolectric.buildActivity(RichMediaWebActivity.class, richMediaIntent("r-first"));
        controller.create();
        assertTrue(controller.get().isFinishing());
        destroyAndDrain(controller);

        assertSingleOnErrorWithCause_noPresentNoClose("r-first");
    }

    @Test
    public void lockScreen_firstDisplay_webViewFails_reportsOnError_noClose() {
        FailingWebViewShadow.failing = true;
        Intent intent = RichMediaWebActivity.createRichMediaLockScreenIntent(
                RuntimeEnvironment.getApplication(), resource("r-first"), "");
        ActivityController<RichMediaWebActivity> controller =
                Robolectric.buildActivity(RichMediaWebActivity.class, intent);
        controller.create();
        assertTrue(controller.get().isFinishing());
        destroyAndDrain(controller);

        assertSingleOnErrorWithCause_noPresentNoClose("r-first");
    }

    @Test
    public void redelivery_webViewFails_reportsOnErrorAndCloseForFailedOne() {
        FailingWebViewShadow.failing = false;
        ActivityController<RichMediaWebActivity> controller =
                Robolectric.buildActivity(RichMediaWebActivity.class, richMediaIntent("r-first"));
        controller.create();
        FailingWebViewShadow.failing = true;

        controller.get().onNewIntent(richMediaIntent("r-second"));
        assertTrue(controller.get().isFinishing());
        destroyAndDrain(controller);

        verify(delegate, times(1)).onError(eq(richMedia("r-second")), any());
        verify(delegate, times(1)).onClose(eq(richMedia("r-second")));
        verify(delegate, never()).onError(eq(richMedia("r-first")), any());
    }

    @Test
    public void recreation_webViewFails_reportsOnErrorForSavedRichMedia_noClose() {
        Bundle state = new Bundle();
        state.putSerializable(WebActivity.EXTRA_INAPP, resource("r-first"));
        FailingWebViewShadow.failing = true;
        ActivityController<RichMediaWebActivity> controller =
                Robolectric.buildActivity(RichMediaWebActivity.class, richMediaIntent("r-first"));
        controller.create(state);
        assertTrue(controller.get().isFinishing());
        destroyAndDrain(controller);

        assertSingleOnErrorWithCause_noPresentNoClose("r-first");
    }

    @Test
    public void noInAppInIntent_reportsNothing() {
        FailingWebViewShadow.failing = true;
        ActivityController<RichMediaWebActivity> controller =
                Robolectric.buildActivity(RichMediaWebActivity.class, new Intent());
        controller.create();
        destroyAndDrain(controller);

        verify(delegate, never()).onError(any(), any());
    }

    @Test
    public void noDelegate_webViewFails_finishesWithoutThrowing() {
        richMediaController.setDelegate(null);
        FailingWebViewShadow.failing = true;
        ActivityController<RichMediaWebActivity> controller =
                Robolectric.buildActivity(RichMediaWebActivity.class, richMediaIntent("r-first"));
        controller.create();
        assertTrue(controller.get().isFinishing());
        destroyAndDrain(controller);
    }

    @Test
    public void healthyWebView_firstDisplay_closeAsBefore_noError() {
        FailingWebViewShadow.failing = false;
        ActivityController<RichMediaWebActivity> controller =
                Robolectric.buildActivity(RichMediaWebActivity.class, richMediaIntent("r-first"));
        controller.create();
        destroyAndDrain(controller);

        verify(delegate, never()).onError(any(), any());
        verify(delegate, times(1)).onClose(eq(richMedia("r-first")));
    }
}
