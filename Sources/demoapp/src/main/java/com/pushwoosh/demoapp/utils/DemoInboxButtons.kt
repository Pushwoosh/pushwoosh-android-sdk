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

package com.pushwoosh.demoapp.utils

import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.pushwoosh.inbox.PushwooshInbox
import com.pushwoosh.inbox.data.InboxButton
import com.pushwoosh.inbox.ui.InboxCardButton
import com.pushwoosh.inbox.ui.OnInboxButtonClickListener
import com.pushwoosh.inbox.ui.PushwooshInboxUi
import com.pushwoosh.internal.utils.PWLog
import com.pushwoosh.sampleapp.BuildConfig

/** Launch-extra hooks that let e2e runs drive inbox card buttons. */
object DemoInboxButtons {
    private const val TAG = "DemoInboxButtons"
    private const val EXTRA_VETO_OPEN = "demo_veto_open"
    private const val EXTRA_DUMP = "demo_dump_inbox_buttons"
    private const val EXTRA_CLICK_CODE = "demo_report_click_code"
    private const val EXTRA_CLICK_ID = "demo_report_click_id"

    fun install(context: Context, intent: Intent, runOneShotHooks: Boolean) {
        val appContext = context.applicationContext
        val vetoOpen = intent.getBooleanExtra(EXTRA_VETO_OPEN, false)
        PushwooshInboxUi.onButtonClickListener = OnInboxButtonClickListener { message, button ->
            val (kind, value) = describe(button.action)
            PWLog.info(
                TAG,
                "tap code=${message.code} id=${button.id} action=$kind value=$value " +
                    "border=${hex(button.borderColor)} data=${button.data ?: "none"}")
            val action = button.action
            if (action is InboxCardButton.Action.Custom) {
                Toast.makeText(appContext, action.payload.toString(), Toast.LENGTH_LONG).show()
            }
            !(vetoOpen && action is InboxCardButton.Action.OpenUrl)
        }

        if (!runOneShotHooks || !BuildConfig.DEBUG) return
        if (intent.getBooleanExtra(EXTRA_DUMP, false)) dumpButtons()
        val code = intent.getStringExtra(EXTRA_CLICK_CODE)
        val id = intent.getStringExtra(EXTRA_CLICK_ID)
        if (code != null && id != null) {
            PushwooshInbox.reportButtonClick(code, id)
            PWLog.info(TAG, "reportButtonClick called code=$code id=$id")
        }
    }

    private fun dumpButtons() {
        PushwooshInbox.loadMessages { result ->
            if (!result.isSuccess) {
                PWLog.info(TAG, "dump failed: ${result.exception?.message}")
                return@loadMessages
            }
            for (message in result.data.orEmpty()) {
                PWLog.info(
                    TAG, "message code=${message.code} buttons=${message.buttons.map(::describe)}")
            }
        }
    }

    private fun describe(button: InboxButton) =
        "{id=${button.id} title=${button.title} text=${hex(button.textColor)} " +
            "bg=${hex(button.backgroundColor)} border=${hex(button.borderColor)} action=${button.action} " +
            "value=${button.url ?: button.copyText} data=${button.data ?: "none"}}"

    private fun hex(argb: Int?) = argb?.let { String.format("#%08X", it) } ?: "none"

    private fun describe(action: InboxCardButton.Action): Pair<String, String?> =
        when (action) {
            is InboxCardButton.Action.OpenUrl -> "OpenUrl" to action.url
            is InboxCardButton.Action.Copy -> "Copy" to action.text
            is InboxCardButton.Action.Custom -> "Custom" to action.payload.toString()
            InboxCardButton.Action.Dismiss -> "Dismiss" to null
            InboxCardButton.Action.MarkRead -> "MarkRead" to null
        }
}
