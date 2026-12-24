package com.pushwoosh.demoapp.qa

import android.util.Log
import com.pushwoosh.exception.PushwooshException
import com.pushwoosh.richmedia.RichMedia
import com.pushwoosh.richmedia.RichMediaPresentingDelegate

/** Debug-only delegate that logs every Rich Media callback under [TAG] and lets the SDK present. */
class LoggingRichMediaDelegate : RichMediaPresentingDelegate {
    override fun shouldPresent(richMedia: RichMedia): Boolean {
        Log.i(TAG, "shouldPresent ${richMedia.content}")
        return true
    }

    override fun onPresent(richMedia: RichMedia) {
        Log.i(TAG, "onPresent ${richMedia.content}")
    }

    override fun onError(richMedia: RichMedia, pushwooshException: PushwooshException) {
        Log.e(TAG, "onError ${richMedia.content}", pushwooshException)
    }

    override fun onClose(richMedia: RichMedia) {
        Log.i(TAG, "onClose ${richMedia.content}")
    }

    companion object {
        const val TAG = "DemoRichMedia"
    }
}
