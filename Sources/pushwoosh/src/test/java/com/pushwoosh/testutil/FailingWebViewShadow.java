package com.pushwoosh.testutil;

import android.content.Context;
import android.content.res.Resources;
import android.util.AndroidRuntimeException;
import android.webkit.WebView;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowWebView;

/**
 * {@link WebView} shadow whose constructor, while {@link #failing} is set, throws the exception seen on
 * Android 16 devices without the AOSP fix ("failed to redirect ResourcesImpl"). The last thrown exception is
 * kept in {@link #lastThrown} so tests can check it arrives as the cause of the reported error.
 * Call {@link #reset()} in tear-down: the state is static and shared across tests.
 */
// Extends ShadowWebView so the View super-constructor chain stays shadowed.
@Implements(WebView.class)
public class FailingWebViewShadow extends ShadowWebView {
    public static volatile boolean failing;
    public static volatile Throwable lastThrown;

    public static void reset() {
        failing = false;
        lastThrown = null;
    }

    @Implementation
    protected void __constructor__(Context context) {
        if (!failing) {
            return;
        }
        AndroidRuntimeException thrown =
                new AndroidRuntimeException(new Resources.NotFoundException("failed to redirect ResourcesImpl"));
        lastThrown = thrown;
        throw thrown;
    }
}
