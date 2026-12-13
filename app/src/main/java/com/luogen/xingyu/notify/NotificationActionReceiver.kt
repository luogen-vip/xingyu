package com.luogen.xingyu.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.luogen.xingyu.chat.Engine

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Engine.ensureInit(context)
        when (intent.action) {
            Notifier.ACTION_REPLY -> {
                val convId = intent.getStringExtra(Notifier.EXTRA_CONV).orEmpty()
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifier.KEY_REPLY)?.toString()
                if (convId.isNotEmpty() && !text.isNullOrBlank()) {
                    Engine.sendText(convId, text)
                    Notifier.cancel(context, convId)
                }
            }
            Notifier.ACTION_MARK_READ -> {
                val convId = intent.getStringExtra(Notifier.EXTRA_CONV).orEmpty()
                if (convId.isNotEmpty()) {
                    Engine.markRead(convId)
                    Notifier.cancel(context, convId)
                }
            }
            Notifier.ACTION_CALL_ACCEPT -> {
                Engine.call.answer()
                val open = Intent(context, com.luogen.xingyu.ui.MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra("openCall", true)
                }
                runCatching { context.startActivity(open) }
            }
            Notifier.ACTION_CALL_DECLINE -> {
                Engine.call.decline()
            }
        }
    }
}