package com.pushwoosh.inbox.ui.presentation.view.activity

import android.os.Bundle
import android.text.TextUtils
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.bumptech.glide.Glide
import com.pushwoosh.inbox.ui.R
import com.pushwoosh.inbox.ui.presentation.view.style.ColorSchemeProvider
import com.pushwoosh.inbox.ui.presentation.view.style.ColorSchemeProviderFactory
import com.pushwoosh.internal.SdkScreen

open class AttachmentActivity : AppCompatActivity(), SdkScreen {
    companion object {
        const val attachmentUrlExtra: String = "ATTACHMENT_URL_EXTRA"
    }

    private lateinit var colorSchemeProvider: ColorSchemeProvider

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.pw_activity_attachment)

        if (intent != null) {
            val url = intent.getStringExtra(attachmentUrlExtra)
            if (!TextUtils.isEmpty(url)) {
                Glide.with(this).load(url).into(findViewById(R.id.attachment))
            }
        }

        colorSchemeProvider = ColorSchemeProviderFactory.generateColorScheme(this)

        val containerView = findViewById<View>(R.id.container)
        ViewCompat.setOnApplyWindowInsetsListener(containerView) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        containerView.setBackgroundColor(colorSchemeProvider.backgroundColor)
        containerView.setOnClickListener { finish() }
    }
}
