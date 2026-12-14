package com.pushwoosh.inapp.ui.presentation

import com.pushwoosh.inapp.ui.model.InAppMessage
import com.pushwoosh.inapp.ui.overlay.InAppOverlayController
import com.pushwoosh.internal.utils.PWLog

/**
 * Presentation channel for non-blocking templates (banner, floating modal). Adapts the decorView
 * overlay ([InAppOverlayController]) to the queue's synchronous handshake: an attach that succeeds
 * confirms the show ([InAppQueueManager.onPresentConfirmed]); an attach that finds no host Activity
 * yet is a transient, retryable state, deferred back onto the queue
 * ([InAppQueueManager.onPresentDeferred]) rather than dropped; a present that throws is a real
 * failure and releases the slot silently ([InAppQueueManager.onDismissed] with no `didClose`,
 * mirroring iOS skipping a failed present).
 *
 * The eventual dismissal is reported back through a callback bound to this same queue manager and
 * threaded into [InAppOverlayController.show], so a close routes to the queue this channel holds a
 * strong reference to — never by re-resolving the nullable application-context global from inside
 * the controller.
 *
 * The [show] seam defaults to the real controller and is overridden in unit tests.
 */
internal class InAppOverlayChannel(
    private val queueManager: InAppQueueManager,
    private val show: (InAppMessage, (String?) -> Unit) -> Boolean = InAppOverlayController::show
) : InAppPresentationChannel {

    override fun present(message: InAppMessage) {
        val shown =
            try {
                show(message, queueManager::onDismissed)
            } catch (e: Throwable) {
                // A throw from show() or its delegates would hold the claimed slot: release it.
                // Throwable, not Exception: BackgroundExecutor.main swallows an Error anyway.
                PWLog.error(TAG, "Failed to present in-app overlay", e)
                queueManager.onDismissed(message.id)
                return
            }
        if (shown) {
            queueManager.onPresentConfirmed()
        } else {
            // false only means "no host Activity yet" (failures throw): defer, not drop, so a burst
            // in this window is not lost and nothing spins while topActivity stays null.
            queueManager.onPresentDeferred(message)
        }
    }

    private companion object {
        const val TAG = "InAppOverlayChannel"
    }
}
