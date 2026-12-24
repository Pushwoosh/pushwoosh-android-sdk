package com.pushwoosh.demoapp.qa

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import com.pushwoosh.richmedia.RichMediaManager

/**
 * Debug-only adb driver: `am broadcast -a com.pushwoosh.demoapp.QA_RICH_MEDIA --es cmd delegate
 * --es on true|false`.
 */
class RichMediaQaReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val cmd = intent.getStringExtra("cmd")) {
            "delegate" -> {
                val on = intent.getStringExtra("on") == "true"
                RichMediaManager.setDelegate(if (on) LoggingRichMediaDelegate() else null)
                Log.i(LoggingRichMediaDelegate.TAG, if (on) "delegate on" else "delegate off")
            }
            else -> Log.i(LoggingRichMediaDelegate.TAG, "receiver unknown cmd=$cmd")
        }
    }

    companion object {
        const val ACTION = "com.pushwoosh.demoapp.QA_RICH_MEDIA"

        fun register(context: Context) {
            ContextCompat.registerReceiver(
                context,
                RichMediaQaReceiver(),
                IntentFilter(ACTION),
                ContextCompat.RECEIVER_EXPORTED)
        }
    }
}
