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

package com.pushwoosh.inapp.view;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;

import androidx.annotation.Nullable;
import androidx.core.os.BundleCompat;
import androidx.core.view.WindowCompat;

import com.pushwoosh.PushwooshPlatform;
import com.pushwoosh.inapp.network.model.Resource;
import com.pushwoosh.internal.SdkScreen;
import com.pushwoosh.internal.utils.PWLog;
import com.pushwoosh.richmedia.RichMediaStyle;

public abstract class WebActivity extends Activity implements InAppView, SdkScreen {
    private static final String TAG = "WebActivity";

    static final String EXTRA_INAPP = "extraInApp";
    static final String EXTRA_MODE = "extraMode";
    static final String EXTRA_SOUND = "extraSound";
    static final String RICH_MEDIA_CODE = "richMediaCode";
    static final String IN_APP_CODE = "inAppCode";

    protected static Intent applyIntentParams(Intent intent, Resource resource, String sound, int mode) {
        intent.putExtra(EXTRA_INAPP, resource);
        intent.putExtra(EXTRA_SOUND, sound);
        intent.putExtra(EXTRA_MODE, mode);

        intent.putExtra(
                RICH_MEDIA_CODE, !resource.isInApp() ? resource.getCode().substring(2) : "");
        intent.putExtra(IN_APP_CODE, resource.isInApp() ? resource.getCode() : "");

        if (!resource.isRequired()) {
            intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        } else {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        return intent;
    }

    private int mode;
    protected Resource resource;
    protected String richMediaCode;
    protected String inAppCode;

    @Nullable private ResourceWebView resourceWebView;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Theme.Translucent.NoTitleBar doesn't set FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS; without it, bars stay
        // opaque black even with setDecorFitsSystemWindows(false) below; keep this flag and the explicit colors.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        if (state != null) {
            resource = BundleCompat.getSerializable(state, EXTRA_INAPP, Resource.class);
        }

        processIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);

        try {
            processIntent(intent);
        } catch (Throwable t) {
            // Symmetric with RichMediaWebActivity.onCreate: WebView construction in processIntent can throw
            // when the system WebView provider is mid-update; onNewIntent is the entry point onCreate misses.
            PWLog.warn(TAG, "processIntent threw in onNewIntent, finishing activity", t);
            finish();
            return;
        }
        setIntent(intent);
    }

    @SuppressLint("SetJavaScriptEnabled")
    @SuppressWarnings("ResourceType")
    private void processIntent(Intent intent) {
        Bundle intentExtras = intent.getExtras();
        Resource intentResource =
                intentExtras != null ? BundleCompat.getSerializable(intentExtras, EXTRA_INAPP, Resource.class) : null;
        boolean isSameResource = resource != null && resource.equals(intentResource);

        if (isSameResource && resourceWebView != null) {
            return;
        }

        boolean replacedShownView = resourceWebView != null;
        Resource attempted = null;
        try {
            boolean isInMultiWindowMode = false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                isInMultiWindowMode = this.isInMultiWindowMode();
            }

            RichMediaStyle richMediaStyle =
                    PushwooshPlatform.getInstance().getRichMediaController().getRichMediaStyle();

            if (isSameResource) {
                attempted = resource;
                resourceWebView = new ResourceWebView(this, resource.getLayout(), richMediaStyle, isInMultiWindowMode);
                resourceWebView.setWebViewClient(new WebClient(this, resource));
                return;
            }

            resource = intentResource;
            if (resource == null) {
                // Tiramisu 13.0/13.1 lazy-bundle bug: BundleCompat.getSerializable may return null
                // for a valid Serializable from an IPC bundle. Fall back to the deprecated path.
                @SuppressWarnings("deprecation")
                Resource legacy = (Resource) intent.getSerializableExtra(EXTRA_INAPP);
                resource = legacy;
            }
            if (resource == null) {
                finish();
                return;
            }
            attempted = resource;

            richMediaCode = intent.getStringExtra(RICH_MEDIA_CODE);
            inAppCode = intent.getStringExtra(IN_APP_CODE);
            String sound = intent.getStringExtra(EXTRA_SOUND);
            mode = intent.getIntExtra(EXTRA_MODE, InAppView.MODE_DEFAULT);

            resourceWebView = new ResourceWebView(this, resource.getLayout(), richMediaStyle, isInMultiWindowMode);
            resourceWebView.setWebViewClient(new WebClient(this, resource));
            resourceChanged(resource, sound, mode);
        } catch (Throwable t) {
            if (attempted != null) {
                RichMediaDisplayFailure.report(attempted, t);
                onDisplayFailed(replacedShownView);
            }
            throw t;
        } finally {
            if (resourceWebView != null) {
                updateWebView(resourceWebView);
            }
        }
    }

    protected void onDisplayFailed(boolean replacedShownView) {}

    protected abstract void resourceChanged(Resource resource, String sound, int mode);

    protected abstract void updateWebView(@Nullable ResourceWebView resourceWebView);

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putSerializable(EXTRA_INAPP, resource);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        resourceWebView = null;
    }

    @Override
    public void onPageLoaded() {
        if (resourceWebView != null) {
            resourceWebView.hideProgress();
        }
    }

    @Override
    public void close() {
        if (resourceWebView != null) {
            resourceWebView.clear();
            resourceWebView = null;
        }
        finish();
    }

    @Override
    public int getMode() {
        return mode;
    }
}
