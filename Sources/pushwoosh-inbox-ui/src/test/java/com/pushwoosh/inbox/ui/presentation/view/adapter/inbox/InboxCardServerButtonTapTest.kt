/*
 *
 * Copyright (c) 2026. Pushwoosh Inc. (http://www.pushwoosh.com)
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

package com.pushwoosh.inbox.ui.presentation.view.adapter.inbox

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.pushwoosh.inbox.PushwooshInbox
import com.pushwoosh.inbox.data.InboxMessage
import com.pushwoosh.inbox.data.InboxMessageType
import com.pushwoosh.inbox.ui.InboxCardButton
import com.pushwoosh.inbox.ui.OnInboxButtonClickListener
import com.pushwoosh.inbox.ui.PushwooshInboxUi
import com.pushwoosh.inbox.ui.R
import com.pushwoosh.inbox.ui.fakeInboxMessage
import com.pushwoosh.inbox.ui.presentation.view.style.ColorSchemeProvider
import com.pushwoosh.inbox.ui.presentation.presenter.InboxPresenter
import com.pushwoosh.inbox.ui.presentation.presenter.InboxView
import com.pushwoosh.inbox.ui.THREE_SERVER_BUTTONS
import com.pushwoosh.inbox.ui.serverButtons
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowToast

/** Tap on a server card button: statistics first, then the app listener, then the default action. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.LEGACY)
class InboxCardServerButtonTapTest {

    private companion object {
        const val DEEP_LINK = """[{"id":"0","title":"Open app","action":"open","url":"myapp://catalog"}]"""
        const val OLD_BUTTONS =
            """{"displayType":"classic","l":"https://message.example","buttons":[{"title":"Site","url":"https://site.example"}]}"""
    }

    @After
    fun tearDown() {
        PushwooshInboxUi.onButtonClickListener = null
    }

    private fun ctx(): Context = RuntimeEnvironment.getApplication()

    private fun colorScheme(): ColorSchemeProvider = object : ColorSchemeProvider {
        override val cellBackground: Drawable? = null
        override val titleColor: ColorStateList = ColorStateList.valueOf(0)
        override val descriptionColor: ColorStateList = ColorStateList.valueOf(0)
        override val dateColor: ColorStateList = ColorStateList.valueOf(0)
        override val divider: Drawable? = null
        override val accentColor: Int = 0xFF2196F3.toInt()
        override val imageColor: ColorStateList = ColorStateList.valueOf(0)
        override val defaultIcon: Drawable? = null
        override val backgroundColor: Int = 0
    }

    private fun fake(
        buttonsJson: String = THREE_SERVER_BUTTONS,
        actionParams: String? = "{\"l\":\"https://message.example\"}"
    ): InboxMessage = fakeInboxMessage(
        code = "c1",
        type = InboxMessageType.URL,
        actionParams = actionParams,
        buttons = serverButtons(buttonsJson)
    )

    private fun newAdapter(): InboxAdapter = InboxAdapter(ctx(), colorScheme()) { _, _ -> }

    private fun bound(message: InboxMessage, onRow: (InboxMessage?) -> Unit = {}) =
        newAdapter().let { adapter ->
            adapter.onItemClick = onRow
            adapter.setCollection(listOf(message))
            attachedHolder(adapter)
        }

    private fun row(message: InboxMessage = fake()): LinearLayout =
        bound(message).itemView.findViewById(R.id.inboxClassicButtonsRow)

    private fun startedActivity(): Intent? = Shadows.shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity

    private inline fun withInboxStatic(body: (MockedStatic<PushwooshInbox>) -> Unit) =
        mockStatic(PushwooshInbox::class.java).use(body)

    private fun clipboardText(): String? {
        val manager = ctx().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        return manager.primaryClip?.getItemAt(0)?.text?.toString()
    }

    @Test
    fun openTap_opensButtonUrlNotMessageAction() {
        val row = row()

        withInboxStatic { inbox ->
            row.getChildAt(1).performClick()

            inbox.verify({ PushwooshInbox.reportButtonClick("c1", "1") }, times(1))
            inbox.verify({ PushwooshInbox.performAction(anyString()) }, never())
            inbox.verify({ PushwooshInbox.markMessageOpened(anyString()) }, never())
        }

        assertEquals("https://example.com/catalog", startedActivity()?.dataString)
    }

    @Test
    fun openTap_deepLink_startsViewIntent() {
        val row = row(fake(DEEP_LINK))

        withInboxStatic { row.getChildAt(0).performClick() }

        val intent = startedActivity()
        assertEquals(Intent.ACTION_VIEW, intent?.action)
        assertEquals("myapp://catalog", intent?.dataString)
    }

    @Test
    fun copyTap_putsTextOnClipboard() {
        val row = row()

        withInboxStatic { row.getChildAt(0).performClick() }

        assertEquals("WEEKEND20", clipboardText())
        assertNull(startedActivity())
    }

    @Test
    @Config(sdk = [32])
    fun copyTap_belowApi33_showsDefaultConfirmation() {
        val row = row()

        withInboxStatic { row.getChildAt(0).performClick() }

        assertEquals("Copied", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun copyTap_api33Plus_leavesConfirmationToSystem() {
        val row = row()

        withInboxStatic { row.getChildAt(0).performClick() }

        assertEquals(0, ShadowToast.shownToastCount())
    }

    @Test
    fun customTap_listenerGetsIdAndData_sdkOpensNothing() {
        var message: InboxMessage? = null
        var button: InboxCardButton? = null
        PushwooshInboxUi.onButtonClickListener = OnInboxButtonClickListener { m, b ->
            message = m
            button = b
            true
        }
        val row = row()

        withInboxStatic { row.getChildAt(2).performClick() }

        assertEquals("c1", message?.code)
        assertEquals("2", button?.id)
        assertEquals("1d", (button?.action as InboxCardButton.Action.Custom).payload.getString("remind"))
        assertNull(startedActivity())
    }

    @Test
    fun statisticsStartBeforeListener() {
        val row = row()

        withInboxStatic { inbox ->
            var listenerRan = false
            PushwooshInboxUi.onButtonClickListener = OnInboxButtonClickListener { _, _ ->
                inbox.verify({ PushwooshInbox.reportButtonClick("c1", "0") }, times(1))
                listenerRan = true
                true
            }

            row.getChildAt(0).performClick()

            assertEquals(true, listenerRan)
        }
    }

    @Test
    fun listenerVetoOnOpen_opensNothing_clickStillReported() {
        PushwooshInboxUi.onButtonClickListener = OnInboxButtonClickListener { _, _ -> false }
        val row = row()

        withInboxStatic { inbox ->
            row.getChildAt(1).performClick()

            inbox.verify({ PushwooshInbox.reportButtonClick("c1", "1") }, times(1))
        }

        assertNull(startedActivity())
    }

    @Test
    fun twoTaps_reportTwoClicks() {
        val row = row()

        withInboxStatic { inbox ->
            row.getChildAt(2).performClick()
            row.getChildAt(2).performClick()

            inbox.verify({ PushwooshInbox.reportButtonClick("c1", "2") }, times(2))
        }
    }

    @Test
    fun cardTapBesideButtons_runsMessageActionWithoutClick() {
        val presenter = InboxPresenter(mock(InboxView::class.java))
        val holder = bound(fake()) { it?.let(presenter::onItemClick) }

        withInboxStatic { inbox ->
            holder.itemView.performClick()

            inbox.verify({ PushwooshInbox.performAction("c1") }, times(1))
            inbox.verify({ PushwooshInbox.reportButtonClick(anyString(), anyString()) }, never())
        }
    }

    @Test
    fun openTap_noActivityToHandleUrl_stillReportsClick() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true)
        val row = row(fake(DEEP_LINK))

        withInboxStatic { inbox ->
            row.getChildAt(0).performClick()

            inbox.verify({ PushwooshInbox.reportButtonClick("c1", "0") }, times(1))
        }

        assertNull(startedActivity())
    }

    @Test
    fun oldLinkButtonOnMessageWithAction_unchanged() {
        val message = fakeInboxMessage(
            code = "c1",
            type = InboxMessageType.URL,
            actionParams = OLD_BUTTONS
        )
        val row = row(message)

        withInboxStatic { inbox ->
            row.getChildAt(0).performClick()

            inbox.verify({ PushwooshInbox.markMessageOpened("c1") }, times(1))
            inbox.verify({ PushwooshInbox.performAction("c1") }, times(1))
            inbox.verify({ PushwooshInbox.reportButtonClick(anyString(), anyString()) }, never())
        }
    }

    @Test
    fun buttonTap_keepsCardInList() {
        val row = row()

        withInboxStatic { inbox ->
            for (i in 0..2) row.getChildAt(i).performClick()

            inbox.verify({ PushwooshInbox.deleteMessage(anyString()) }, never())
        }
    }
}
