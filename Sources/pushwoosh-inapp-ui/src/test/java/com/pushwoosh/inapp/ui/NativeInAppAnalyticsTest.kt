package com.pushwoosh.inapp.ui

import com.pushwoosh.PushwooshPlatform
import com.pushwoosh.inapp.PushwooshInAppImpl
import com.pushwoosh.inapp.event.RichMediaCloseEvent
import com.pushwoosh.inapp.event.RichMediaPresentEvent
import com.pushwoosh.inapp.network.model.Resource
import com.pushwoosh.inapp.view.InAppViewEvent
import com.pushwoosh.internal.event.EventBus
import com.pushwoosh.internal.event.Subscription
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@LooperMode(LooperMode.Mode.LEGACY)
class NativeInAppAnalyticsTest {

    private val resource = Resource("code-a", false)
    private val rawJson = """{"displayType":"banner"}"""

    private val viewEvents = mutableListOf<InAppViewEvent>()
    private val presentEvents = mutableListOf<RichMediaPresentEvent>()
    private val closeEvents = mutableListOf<RichMediaCloseEvent>()
    private val subscriptions = mutableListOf<Subscription<*>>()

    private fun subscribeAll() {
        subscriptions += EventBus.subscribe(InAppViewEvent::class.java) { viewEvents.add(it) }
        subscriptions +=
            EventBus.subscribe(RichMediaPresentEvent::class.java) { presentEvents.add(it) }
        subscriptions += EventBus.subscribe(RichMediaCloseEvent::class.java) { closeEvents.add(it) }
    }

    /** Static-mocks PushwooshPlatform for the duration of [block], exposing the send target. */
    private fun withPlatform(block: (PushwooshInAppImpl) -> Unit) {
        val inApp = Mockito.mock(PushwooshInAppImpl::class.java)
        val platform = Mockito.mock(PushwooshPlatform::class.java)
        Mockito.`when`(platform.pushwooshInApp()).thenReturn(inApp)
        Mockito.mockStatic(PushwooshPlatform::class.java).use { statics ->
            statics.`when`<PushwooshPlatform>(PushwooshPlatform::getInstance).thenReturn(platform)
            block(inApp)
        }
    }

    @After
    fun tearDown() {
        subscriptions.forEach { it.unsubscribe() }
        NativeInAppAnalytics.reset()
    }

    // The legacy RichMediaPresentEvent must not fire from the native path: the legacy
    // RichMediaPresentingDelegate stays silent for native in-apps (iOS parity, MVP p.13).
    @Test
    fun onShownSendsViewEventWithoutLegacyPresentEvent() {
        NativeInAppAnalytics.register(rawJson, resource)
        subscribeAll()

        NativeInAppAnalytics.onShown(rawJson)

        assertEquals(1, viewEvents.size)
        assertSame(resource, viewEvents[0].resource)
        assertTrue(presentEvents.isEmpty())
        assertTrue(closeEvents.isEmpty())
    }

    // Verifies that the show event carries the resource with its message hash.
    @Test
    fun onShownSendsEventWithResourceHash() {
        NativeInAppAnalytics.register(rawJson, resource.withMessageHash("hash-1"))
        subscribeAll()

        NativeInAppAnalytics.onShown(rawJson)

        assertEquals(1, viewEvents.size)
        assertEquals("hash-1", viewEvents[0].resource.messageHash)
    }

    // Verifies that a resource without a hash produces a show event without a hash.
    @Test
    fun onShownForResourceWithoutHashSendsNoHash() {
        NativeInAppAnalytics.register(rawJson, resource.withMessageHash(null))
        subscribeAll()

        NativeInAppAnalytics.onShown(rawJson)

        assertEquals(1, viewEvents.size)
        assertNull(viewEvents[0].resource.messageHash)
    }

    // Acceptance criterion 1: two native in-apps in a row — each show carries its own captured
    // hash,
    // not the one the global slot happened to hold at show time.
    @Test
    fun twoRegistrationsShowWithTheirOwnHashes() {
        val jsonB = """{"displayType":"modal"}"""
        val resourceB = Resource("code-b", false)
        NativeInAppAnalytics.register(rawJson, resource.withMessageHash("hash-a"))
        NativeInAppAnalytics.register(jsonB, resourceB.withMessageHash("hash-b"))
        subscribeAll()

        NativeInAppAnalytics.onShown(rawJson)
        NativeInAppAnalytics.onShown(jsonB)

        assertEquals(listOf("hash-a", "hash-b"), viewEvents.map { it.resource.messageHash })
    }

    @Test
    fun onShownForUnknownKeySendsNothing() {
        subscribeAll()

        NativeInAppAnalytics.onShown("""{"displayType":"modal"}""")
        NativeInAppAnalytics.onShown(null)

        assertTrue(viewEvents.isEmpty())
        assertTrue(presentEvents.isEmpty())
    }

    // Verifies that the pending map is bounded at MAX_PENDING (8): the ninth registration
    // evicts exactly the eldest never-shown entry while the next-eldest stays routable.
    @Test
    fun registrationBeyondCapacityEvictsEldestEntryOnly() {
        val resources = (0..8).map { Resource("code-$it", false) }
        val jsons = (0..8).map { """{"displayType":"banner","n":$it}""" }
        jsons.forEachIndexed { i, json -> NativeInAppAnalytics.register(json, resources[i]) }
        subscribeAll()

        NativeInAppAnalytics.onShown(jsons[0])
        NativeInAppAnalytics.onShown(jsons[1])

        assertEquals(1, viewEvents.size)
        assertSame(resources[1], viewEvents[0].resource)
    }

    // Same guarantee for the close side: the legacy RichMediaCloseEvent is not sent.
    @Test
    fun onClosedSendsNoLegacyCloseEvent() {
        NativeInAppAnalytics.register(rawJson, resource)
        subscribeAll()

        NativeInAppAnalytics.onShown(rawJson)
        NativeInAppAnalytics.onClosed(rawJson)

        assertTrue(closeEvents.isEmpty())
    }

    @Test
    fun onClickedSendsClickForRichMediaResource() {
        NativeInAppAnalytics.register(rawJson, Resource("r-AB123-4567", false))

        withPlatform { inApp ->
            NativeInAppAnalytics.onClicked(rawJson)
            Mockito.verify(inApp).sendRichMediaAction("AB123-4567", "", null, null, 1, null)
        }
    }

    @Test
    fun onClickedSendsClickForInAppResource() {
        NativeInAppAnalytics.register(rawJson, resource)

        withPlatform { inApp ->
            NativeInAppAnalytics.onClicked(rawJson)
            Mockito.verify(inApp).sendRichMediaAction("", "code-a", null, null, 1, null)
        }
    }

    @Test
    fun onClickedForUnknownKeySendsNothing() {
        subscribeAll()

        withPlatform { inApp ->
            NativeInAppAnalytics.onClicked("""{"displayType":"modal"}""")
            NativeInAppAnalytics.onClicked(null)
            Mockito.verifyNoInteractions(inApp)
        }

        assertTrue(viewEvents.isEmpty())
        assertTrue(presentEvents.isEmpty())
        assertTrue(closeEvents.isEmpty())
    }

    // peek, not remove: the dismiss that follows a click must still find the entry.
    @Test
    fun onClickedDoesNotConsumePending() {
        NativeInAppAnalytics.register(rawJson, resource)

        withPlatform { inApp ->
            NativeInAppAnalytics.onClicked(rawJson)
            NativeInAppAnalytics.onClicked(rawJson)
            Mockito.verify(inApp, Mockito.times(2))
                .sendRichMediaAction("", "code-a", null, null, 1, null)
        }
    }

    // A failed type=4 send (uninitialized platform) is swallowed by the try/catch:
    // onClosed must not throw on the UI thread.
    @Test
    fun onClosedWithUninitializedPlatformDoesNotThrow() {
        NativeInAppAnalytics.register(rawJson, resource)

        Mockito.mockStatic(PushwooshPlatform::class.java).use { statics ->
            statics.`when`<PushwooshPlatform>(PushwooshPlatform::getInstance).thenReturn(null)
            NativeInAppAnalytics.onClosed(rawJson)
        }
    }

    // Verifies that a duplicate close for the same key (e.g. eviction racing an animated
    // dismiss) sends only one type=4: onClosed removes the entry on first use.
    @Test
    fun duplicateOnClosedSendsSingleCloseAction() {
        NativeInAppAnalytics.register(rawJson, resource)

        withPlatform { inApp ->
            NativeInAppAnalytics.onClosed(rawJson)
            NativeInAppAnalytics.onClosed(rawJson)
            Mockito.verify(inApp, Mockito.times(1))
                .sendRichMediaAction("", "code-a", null, null, 4, null)
        }
    }

    @Test
    fun onClosedSendsCloseActionWithoutLegacyEvent() {
        NativeInAppAnalytics.register(rawJson, Resource("r-AB123-4567", false))
        subscribeAll()

        withPlatform { inApp ->
            NativeInAppAnalytics.onClosed(rawJson)
            Mockito.verify(inApp).sendRichMediaAction("AB123-4567", "", null, null, 4, null)
        }

        assertTrue(closeEvents.isEmpty())
    }

    // Verifies that click then close both carry the hash of the registered resource.
    @Test
    fun clickThenCloseSendsClickThenCloseWithSameHash() {
        NativeInAppAnalytics.register(rawJson, resource.withMessageHash("hash-1"))
        subscribeAll()

        withPlatform { inApp ->
            NativeInAppAnalytics.onClicked(rawJson)
            NativeInAppAnalytics.onClosed(rawJson)
            val order = Mockito.inOrder(inApp)
            order.verify(inApp).sendRichMediaAction("", "code-a", "hash-1", null, 1, null)
            order.verify(inApp).sendRichMediaAction("", "code-a", "hash-1", null, 4, null)
        }

        assertTrue(closeEvents.isEmpty())
    }
}
