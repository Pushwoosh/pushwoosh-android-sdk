package com.pushwoosh.inapp.ui.presentation

import android.content.Context
import com.pushwoosh.inapp.ui.InAppModule
import com.pushwoosh.inapp.ui.activity.InAppOverlayActivity
import com.pushwoosh.inapp.ui.model.InAppMessage
import com.pushwoosh.internal.utils.PWLog

/**
 * Presentation channel for blocking templates: launches the shared translucent
 * [InAppOverlayActivity], handing it the message's raw JSON (re-parsed on the other side so the
 * hand-off survives process death / configuration changes).
 */
internal class InAppActivityChannel(private val context: Context) : InAppPresentationChannel {

    override fun present(message: InAppMessage) {
        try {
            context.startActivity(InAppOverlayActivity.intent(context, message.rawJson))
        } catch (e: Throwable) {
            // A failed launch never reaches onDestroy and would stall the queue slot: release it.
            // Throwable: an Error must not strand the slot either, same as InAppOverlayChannel.
            PWLog.error(TAG, "Failed to present in-app overlay activity", e)
            InAppModule.queueManager(context).onDismissed(message.id)
        }
    }

    private companion object {
        const val TAG = "InAppActivityChannel"
    }
}
