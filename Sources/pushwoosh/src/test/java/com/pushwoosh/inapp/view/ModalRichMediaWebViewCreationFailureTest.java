package com.pushwoosh.inapp.view;

import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.app.Activity;

import com.pushwoosh.PushwooshPlatform;
import com.pushwoosh.exception.PushwooshException;
import com.pushwoosh.inapp.event.ActivityBroughtOnTopEvent;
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
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

import java.util.concurrent.TimeUnit;

/**
 * SDK-1239 (Zendesk #105245): Modal Rich Media when {@code new WebView(...)} throws.
 *
 * <p>Contract under test: a WebView creation failure must not reach the host app and must be reported via
 * {@code RichMediaPresentingDelegate.onError}.
 *
 * <p>The platform defect is forced by a WebView shadow whose constructor throws the exact exception seen on
 * the device; the rest of the chain (showModalRichMediaWindow, createPopupWindow, getParentViewAsync,
 * ModalRichMediaWindow, ResourceWebView, RichMediaController) is real SDK code.
 */
@RunWith(RobolectricTestRunner.class)
@Config(
        manifest = "AndroidManifest.xml",
        shadows = {FailingWebViewShadow.class})
@LooperMode(LooperMode.Mode.LEGACY)
public class ModalRichMediaWebViewCreationFailureTest {

    private static final long SHOW_DELAY_MS = 1000;

    private PlatformTestManager platformTestManager;
    private RichMediaPresentingDelegate delegate;
    private RichMediaController controller;

    @Before
    public void setUp() {
        platformTestManager = new PlatformTestManager();
        EventBus.clearSubscribersMap();

        delegate = mock(RichMediaPresentingDelegate.class);
        FailingWebViewShadow.failing = true;
        ActivityBroughtOnTopEvent.INSTANCE = null;
        controller = new RichMediaController(
                mock(ResourceViewStrategyFactory.class), new RichMediaFactory(), mock(RichMediaStyle.class));
        controller.setDelegate(delegate);

        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        PushwooshPlatform.getInstance().setTopActivity(activity);
    }

    @After
    public void tearDown() {
        FailingWebViewShadow.reset();
        EventBus.clearSubscribersMap();
        platformTestManager.tearDown();
    }

    private static Resource richMediaResource() {
        return new Resource("r-105245", "url-105245", "hash-105245", 0, InAppLayout.FULLSCREEN, null, false, 0);
    }

    private void presentModalAndDrainMainLooper() {
        ModalRichMediaWindow.showModalRichMediaWindow(richMediaResource());
        ShadowLooper.idleMainLooper(SHOW_DELAY_MS * 2, TimeUnit.MILLISECONDS);
        ShadowLooper.idleMainLooper();
    }

    private void assertOnErrorCarriesOriginalCause() {
        presentModalAndDrainMainLooper();

        ArgumentCaptor<PushwooshException> captor = ArgumentCaptor.forClass(PushwooshException.class);
        verify(delegate, times(1))
                .onError(eq(new RichMediaFactory().buildRichMedia(richMediaResource())), captor.capture());
        assertSame(FailingWebViewShadow.lastThrown, captor.getValue().getCause());
        verify(delegate, never()).onPresent(any());
        verify(delegate, never()).onClose(any());
    }

    @Test
    @Config(sdk = 23)
    public void webViewCreationFails_api23_onErrorCarriesOriginalCause_noPresentNoClose() {
        assertOnErrorCarriesOriginalCause();
    }

    @Test
    @Config(sdk = 24)
    public void webViewCreationFails_api24_onErrorCarriesOriginalCause_noPresentNoClose() {
        assertOnErrorCarriesOriginalCause();
    }

    // Default test SDK (35), closest to the Android 16 device in the ticket.
    @Test
    public void webViewCreationFails_defaultSdk_onErrorCarriesOriginalCause_noPresentNoClose() {
        assertOnErrorCarriesOriginalCause();
    }

    @Test
    @Config(sdk = 23)
    public void webViewCreationFails_api23_noActivityOnTopYet_reportsOnceAndUnsubscribes() {
        PushwooshPlatform.getInstance().setTopActivity(null);
        presentModalAndDrainMainLooper();
        PushwooshPlatform.getInstance()
                .setTopActivity(
                        Robolectric.buildActivity(Activity.class).setup().get());
        EventBus.sendEvent(ActivityBroughtOnTopEvent.getInstance());
        ShadowLooper.idleMainLooper();
        EventBus.sendEvent(ActivityBroughtOnTopEvent.getInstance());
        ShadowLooper.idleMainLooper();

        verify(delegate, times(1)).onError(any(RichMedia.class), any());
    }

    @Test
    @Config(sdk = 23)
    public void webViewCreationFails_api23_noDelegate_doesNotThrow() {
        controller.setDelegate(null);
        presentModalAndDrainMainLooper();
    }

    @Test
    public void webViewCreationFails_defaultSdk_noDelegate_doesNotThrow() {
        controller.setDelegate(null);
        presentModalAndDrainMainLooper();
    }
}
