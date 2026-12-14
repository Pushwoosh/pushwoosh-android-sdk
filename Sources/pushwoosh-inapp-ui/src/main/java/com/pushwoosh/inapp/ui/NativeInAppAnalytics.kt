package com.pushwoosh.inapp.ui

import androidx.annotation.VisibleForTesting
import com.pushwoosh.PushwooshPlatform
import com.pushwoosh.inapp.network.model.Resource
import com.pushwoosh.inapp.view.InAppViewEvent
import com.pushwoosh.internal.event.EventBus
import com.pushwoosh.internal.utils.PWLog

/**
 * Maps a routed native in-app back to its originating ZIP [Resource] so show/click/close analytics
 * fire on the actual display, not on route acceptance (frequency caps, pause or the host delegate
 * may still suppress the show after present() returned true). Keyed by the raw config JSON — the
 * only identifier that survives the Intent round-trip to InAppOverlayActivity. The message hash is
 * the one carried by the registered [Resource]; it rides inside every event sent from here, show
 * included. Entries of never-shown messages are evicted by size.
 */
internal object NativeInAppAnalytics {
    private const val TAG = "NativeInAppAnalytics"
    private const val MAX_PENDING = 8
    private const val ACTION_TYPE_CLICK = 1
    private const val ACTION_TYPE_CLOSE = 4

    private val pending =
        object : LinkedHashMap<String, Resource>() {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, Resource>
            ): Boolean = size > MAX_PENDING
        }

    @Synchronized
    fun register(rawJson: String, resource: Resource) {
        pending[rawJson] = resource
    }

    fun onShown(rawJson: String?) {
        val resource = peek(rawJson) ?: return
        try {
            EventBus.sendEvent(InAppViewEvent(resource))
        } catch (e: Throwable) {
            PWLog.error(TAG, "failed to send in-app show event", e)
        }
    }

    fun onClicked(rawJson: String?) {
        // peek, not remove: the click is followed by a dismiss that must still reach onClosed.
        val resource = peek(rawJson) ?: return
        sendRichMediaAction(resource, ACTION_TYPE_CLICK)
    }

    fun onClosed(rawJson: String?) {
        val resource = remove(rawJson) ?: return
        sendRichMediaAction(resource, ACTION_TYPE_CLOSE)
    }

    /** Fire-and-forget /richMediaAction, code mapping as in PushwooshJSInterface.onPageStarted. */
    private fun sendRichMediaAction(resource: Resource, actionType: Int) {
        try {
            val code = resource.code
            val richMediaCode = if (resource.isInApp) "" else code.substring(2)
            val inAppCode = if (resource.isInApp) code else ""
            PushwooshPlatform.getInstance()
                .pushwooshInApp()
                .sendRichMediaAction(
                    richMediaCode, inAppCode, resource.messageHash, null, actionType, null)
        } catch (e: Throwable) {
            // Throwable, not Exception: main-thread tap/dismiss; Resource.getMessageHash() may be
            // missing in an older core.
            PWLog.error(TAG, "failed to send /richMediaAction request", e)
        }
    }

    @VisibleForTesting
    @Synchronized
    fun reset() {
        pending.clear()
    }

    @Synchronized private fun peek(rawJson: String?): Resource? = rawJson?.let { pending[it] }

    @Synchronized
    private fun remove(rawJson: String?): Resource? = rawJson?.let { pending.remove(it) }
}
