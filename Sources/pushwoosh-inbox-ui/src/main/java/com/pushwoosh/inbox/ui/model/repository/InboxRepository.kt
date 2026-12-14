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

package com.pushwoosh.inbox.ui.model.repository

import com.pushwoosh.function.Callback
import com.pushwoosh.inbox.PushwooshInbox
import com.pushwoosh.inbox.data.InboxMessage
import com.pushwoosh.inbox.event.InboxMessagesUpdatedEvent
import com.pushwoosh.inbox.exception.InboxMessagesException
import com.pushwoosh.internal.event.EventBus
import com.pushwoosh.internal.event.Subscription
import com.pushwoosh.internal.utils.PWLog

object InboxRepository {

    private const val TAG = "InboxRepository"

    private val callbacks = mutableListOf<(InboxEvent) -> Unit>()
    private var currentInboxEvent: InboxEvent? = null
    private val currentInboxMessages: MutableList<InboxMessage> = ArrayList()

    fun addCallback(callback: (InboxEvent) -> Unit) {
        callbacks.add(callback)
        if (currentInboxEvent != null) {
            callback.invoke(currentInboxEvent!!)
        }
    }

    fun removeCallback(callback: (InboxEvent) -> Unit) {
        callbacks.remove(callback)
    }

    fun subscribeToEvent(): Subscription<InboxMessagesUpdatedEvent> =
        EventBus.subscribe(
            InboxMessagesUpdatedEvent::class.java,
            { event ->
                val added: MutableCollection<InboxMessage> =
                    ArrayList(event.messagesAdded.filter { !currentInboxMessages.contains(it) })
                val updated =
                    event.messagesUpdated.filter {
                        if (currentInboxMessages.contains(it)) {
                            currentInboxMessages[currentInboxMessages.indexOf(it)] = it
                            true
                        } else {
                            added.add(it)
                            false
                        }
                    }

                currentInboxMessages.addAll(added)

                if (currentInboxMessages.isEmpty()) {
                    // Only an empty screen redraws: it picks up tabs from this sync without the
                    // loading blink.
                    if (currentInboxEvent is InboxEvent.InboxEmpty)
                        updateEvent(InboxEvent.InboxEmpty())
                    return@subscribe
                }

                val deleted =
                    currentInboxMessages.remove { event.messagesDeleted.contains(it.code) }

                updateEvent(
                    if (currentInboxMessages.isEmpty()) InboxEvent.InboxEmpty()
                    else InboxEvent.InboxMessagesUpdated(added, updated, deleted))
            })

    @Suppress("UNUSED_PARAMETER")
    fun loadInbox(forceRequest: Boolean, inboxMessage: InboxMessage?, limit: Int) {
        updateEvent(InboxEvent.Loading())
        PushwooshInbox.loadMessages(
            getLoadMessagesCallback(isLoadingCachedMessages = false), inboxMessage, limit)
    }

    fun loadCachedInbox(inboxMessage: InboxMessage?, limit: Int): Collection<InboxMessage> {
        return PushwooshInbox.loadCachedMessages(inboxMessage, limit)
    }

    fun loadCachedInboxAsync(inboxMessage: InboxMessage?, limit: Int) {
        PushwooshInbox.loadCachedMessages(
            getLoadMessagesCallback(isLoadingCachedMessages = true), inboxMessage, limit)
    }

    private fun getLoadMessagesCallback(
        isLoadingCachedMessages: Boolean
    ): Callback<Collection<InboxMessage>, InboxMessagesException> {
        return Callback { result ->
            val source = if (isLoadingCachedMessages) "loadCachedInbox" else "loadInbox"
            PWLog.noise(TAG, "$source result isSuccess: " + result.isSuccess)
            updateEvent(InboxEvent.FinishLoading())
            val data = result.data
            val error = result.exception

            currentInboxMessages.clear()
            data?.let { currentInboxMessages.addAll(ArrayList(data)) }

            if (isLoadingCachedMessages) {
                // An empty cache is a cache read like any other: only the sync it starts may call
                // the Inbox empty.
                if (error == null) {
                    updateEvent(InboxEvent.SuccessLoadingCache(currentInboxMessages))
                }
            } else if (data != null && data.isNotEmpty()) {
                updateEvent(InboxEvent.SuccessLoading(currentInboxMessages))
            }

            if (error != null) {
                updateEvent(InboxEvent.FailedLoading(error))
            }

            if (error == null && !isLoadingCachedMessages && (data == null || data.isEmpty())) {
                updateEvent(InboxEvent.InboxEmpty())
            }
        }
    }

    private fun updateEvent(inboxEvent: InboxEvent) {
        PWLog.noise(TAG, "updateEvent InboxEvent: " + inboxEvent.describe())
        currentInboxEvent = inboxEvent
        callbacks.forEach { it(inboxEvent) }
    }

    fun removeItem(inboxMessage: InboxMessage) {
        // A swipe is the same interaction as the dismiss button, and counts the same.
        PushwooshInbox.markMessageOpened(inboxMessage.code)
        PushwooshInbox.deleteMessage(inboxMessage.code)
    }
}

sealed class InboxEvent {
    class OnCreate : InboxEvent()

    class Loading : InboxEvent()

    class FinishLoading : InboxEvent()

    class FailedLoading(val error: Throwable) : InboxEvent()

    class SuccessLoadingCache(val inboxMessages: Collection<InboxMessage>) : InboxEvent()

    class SuccessLoading(val inboxMessages: Collection<InboxMessage>) : InboxEvent()

    class InboxEmpty : InboxEvent()

    class InboxMessagesUpdated(
        val addedInboxMessages: Collection<InboxMessage>,
        val updatedInboxMessages: Collection<InboxMessage>,
        val deleted: Collection<InboxMessage>
    ) : InboxEvent()

    class RestoreState : InboxEvent()
}

// Literal names, not javaClass.name: R8 in the consumer app renames these classes
// (InboxMessagesUpdated -> J4.d), which blanks the log exactly where it gets read.
private fun InboxEvent.describe(): String =
    when (this) {
        is InboxEvent.OnCreate -> "OnCreate"
        is InboxEvent.Loading -> "Loading"
        is InboxEvent.FinishLoading -> "FinishLoading"
        is InboxEvent.FailedLoading -> "FailedLoading(${error.message})"
        is InboxEvent.SuccessLoadingCache -> "SuccessLoadingCache(${inboxMessages.size})"
        is InboxEvent.SuccessLoading -> "SuccessLoading(${inboxMessages.size})"
        is InboxEvent.InboxEmpty -> "InboxEmpty"
        is InboxEvent.InboxMessagesUpdated ->
            "InboxMessagesUpdated(added=${addedInboxMessages.size}, updated=${updatedInboxMessages.size}, deleted=${deleted.size})"
        is InboxEvent.RestoreState -> "RestoreState"
    }

fun <T> MutableCollection<T>.remove(filter: (T) -> Boolean): Collection<T> {
    val deleted = ArrayList<T>()
    val each = iterator()
    while (each.hasNext()) {
        val next = each.next()
        if (filter(next)) {
            each.remove()
            deleted.add(next)
        }
    }
    return deleted
}
