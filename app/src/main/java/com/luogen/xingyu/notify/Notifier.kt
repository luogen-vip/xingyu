package com.luogen.xingyu.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import com.luogen.xingyu.R
import com.luogen.xingyu.data.AppSettings
import com.luogen.xingyu.data.Contact
import com.luogen.xingyu.data.Conversation
import com.luogen.xingyu.data.Message
import com.luogen.xingyu.data.Moment
import com.luogen.xingyu.data.MsgType
import com.luogen.xingyu.ui.MainActivity
import java.io.File

object Notifier {
    const val CHANNEL_MESSAGES = "messages"
    const val CHANNEL_CALLS = "calls"
    const val CHANNEL_SERVICE = "service"
    const val CHANNEL_MOMENTS = "moments"
    const val GROUP_MESSAGES = "com.luogen.xingyu.MESSAGES"
    const val GROUP_CALLS = "com.luogen.xingyu.CALLS"

    const val ACTION_REPLY = "com.luogen.xingyu.action.REPLY"
    const val ACTION_MARK_READ = "com.luogen.xingyu.action.MARK_READ"
    const val ACTION_CALL_ACCEPT = "com.luogen.xingyu.action.CALL_ACCEPT"
    const val ACTION_CALL_DECLINE = "com.luogen.xingyu.action.CALL_DECLINE"
    const val EXTRA_CONV = "conv_id"
    const val EXTRA_TEXT = "text"
    const val KEY_REPLY = "reply_text"

    private var context: Context? = null
    private var mediaPlayer: MediaPlayer? = null

    fun init(ctx: Context) {
        context = ctx.applicationContext
        createChannels(ctx)
    }

    private fun createChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val msgChannel = NotificationChannel(
            CHANNEL_MESSAGES, ctx.getString(R.string.channel_messages), NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = ctx.getString(R.string.channel_messages_desc)
            enableVibration(true)
            setShowBadge(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        val callChannel = NotificationChannel(
            CHANNEL_CALLS, ctx.getString(R.string.channel_calls), NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = ctx.getString(R.string.channel_calls_desc)
            setSound(null, null)
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val serviceChannel = NotificationChannel(
            CHANNEL_SERVICE, ctx.getString(R.string.channel_service), NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = ctx.getString(R.string.channel_service_desc)
            setShowBadge(false)
        }
        val momentChannel = NotificationChannel(
            CHANNEL_MOMENTS, ctx.getString(R.string.channel_moments), NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = ctx.getString(R.string.channel_moments_desc)
        }
        nm.createNotificationChannel(msgChannel)
        nm.createNotificationChannel(callChannel)
        nm.createNotificationChannel(serviceChannel)
        nm.createNotificationChannel(momentChannel)
    }

    private fun openIntent(ctx: Context, convId: String): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("convId", convId)
        }
        return PendingIntent.getActivity(
            ctx, convId.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun replyAction(ctx: Context, convId: String, label: String): NotificationCompat.Action {
        val intent = Intent(ctx, NotificationActionReceiver::class.java).apply {
            action = ACTION_REPLY
            putExtra(EXTRA_CONV, convId)
        }
        val pi = PendingIntent.getBroadcast(
            ctx, ("reply" + convId).hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        val remoteInput = RemoteInput.Builder(KEY_REPLY).setLabel(label).build()
        return NotificationCompat.Action.Builder(R.drawable.ic_send, label, pi)
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .build()
    }

    fun onMessage(ctx: Context, conv: Conversation, msg: Message, settings: AppSettings) {
        val nm = NotificationManagerCompat.from(ctx)
        val title = if (conv.isGroup) conv.name else conv.name.ifEmpty { msg.senderName }
        val text = if (settings.hideNotificationContent) ctx.getString(R.string.notif_new_message)
        else when (msg.type) {
            MsgType.IMAGE -> ctx.getString(R.string.notif_image)
            MsgType.VIDEO -> ctx.getString(R.string.notif_video)
            MsgType.AUDIO -> ctx.getString(R.string.notif_voice)
            MsgType.FILE -> ctx.getString(R.string.notif_file, msg.fileName)
            MsgType.LOCATION -> ctx.getString(R.string.notif_location)
            MsgType.CARD -> ctx.getString(R.string.notif_card)
            MsgType.STICKER -> ctx.getString(R.string.notif_sticker)
            else -> msg.body
        }
        val person = Person.Builder()
            .setName(msg.senderName.ifEmpty { conv.name })
            .setIcon(androidx.core.graphics.drawable.IconCompat.createWithBitmap(letterAvatar(msg.senderName, 96)))
            .setImportant(true)
            .build()
        val me = Person.Builder().setName(ctx.getString(R.string.app_name)).build()
        val style = NotificationCompat.MessagingStyle(me)
            .setConversationTitle(if (conv.isGroup) conv.name else null)
            .setGroupConversation(conv.isGroup)
            .addMessage(text, msg.ts, person)
        val builder = NotificationCompat.Builder(ctx, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setLargeIcon(letterAvatar(title, 128))
            .setContentTitle(title)
            .setContentText(if (conv.isGroup) "${msg.senderName}: $text" else text)
            .setStyle(style)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openIntent(ctx, conv.id))
            .setWhen(msg.ts)
            .setShowWhen(true)
            .addAction(replyAction(ctx, conv.id, ctx.getString(R.string.notif_reply)))
            .setGroup(GROUP_MESSAGES)
            .setVisibility(if (settings.hideNotificationContent) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PRIVATE)
        if (conv.muted) builder.setSilent(true)
        if (settings.vibration && !conv.muted) builder.setVibrate(longArrayOf(0, 120, 80, 120))
        runCatching { nm.notify(conv.id.hashCode(), builder.build()) }
    }

    fun onMention(ctx: Context, conv: Conversation, msg: Message, settings: AppSettings) {
        val nm = NotificationManagerCompat.from(ctx)
        val builder = NotificationCompat.Builder(ctx, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setLargeIcon(letterAvatar(conv.name, 128))
            .setContentTitle(ctx.getString(R.string.notif_mention_title, conv.name))
            .setContentText("${msg.senderName}: ${msg.body}")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openIntent(ctx, conv.id))
            .setGroup(GROUP_MESSAGES)
            .addAction(replyAction(ctx, conv.id, ctx.getString(R.string.notif_reply)))
        runCatching { nm.notify(("mention" + conv.id).hashCode(), builder.build()) }
    }

    fun onFriendRequest(ctx: Context, contact: Contact, settings: AppSettings) {
        val nm = NotificationManagerCompat.from(ctx)
        val builder = NotificationCompat.Builder(ctx, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setLargeIcon(letterAvatar(contact.name, 128))
            .setContentTitle(ctx.getString(R.string.notif_friend_request))
            .setContentText(ctx.getString(R.string.notif_friend_request_desc, contact.name))
            .setAutoCancel(true)
            .setContentIntent(openIntent(ctx, ""))
        runCatching { nm.notify(("friend" + contact.userId).hashCode(), builder.build()) }
    }

    fun onMoment(ctx: Context, moment: Moment, settings: AppSettings) {
        val nm = NotificationManagerCompat.from(ctx)
        val builder = NotificationCompat.Builder(ctx, CHANNEL_MOMENTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setLargeIcon(letterAvatar(moment.authorName, 128))
            .setContentTitle(ctx.getString(R.string.notif_moment_title, moment.authorName))
            .setContentText(if (settings.hideNotificationContent) ctx.getString(R.string.notif_new_moment) else moment.text.take(60))
            .setAutoCancel(true)
            .setContentIntent(openIntent(ctx, "moment:" + moment.id))
        runCatching { nm.notify(("moment" + moment.id).hashCode(), builder.build()) }
    }

    private fun callIntent(ctx: Context, accept: Boolean): PendingIntent {
        val intent = Intent(ctx, NotificationActionReceiver::class.java).apply {
            action = if (accept) ACTION_CALL_ACCEPT else ACTION_CALL_DECLINE
        }
        return PendingIntent.getBroadcast(
            ctx, if (accept) 9001 else 9002, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun onIncomingCall(ctx: Context, conv: Conversation, fromId: String, fromName: String, video: Boolean, callId: String) {
        val full = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("openCall", true)
        }
        val fullPi = PendingIntent.getActivity(
            ctx, 9003, full,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(ctx, CHANNEL_CALLS)
            .setSmallIcon(R.drawable.ic_call)
            .setLargeIcon(letterAvatar(fromName, 160))
            .setContentTitle(ctx.getString(if (video) R.string.call_incoming_video else R.string.call_incoming_audio))
            .setContentText(fromName.ifEmpty { fromId })
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullPi, true)
            .setContentIntent(fullPi)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(R.drawable.ic_call_end, ctx.getString(R.string.call_decline), callIntent(ctx, false))
            .addAction(R.drawable.ic_call, ctx.getString(R.string.call_answer), callIntent(ctx, true))
        runCatching { NotificationManagerCompat.from(ctx).notify(9003, builder.build()) }
        playRingtone(ctx)
    }

    fun onOutgoingCall(ctx: Context, conv: Conversation, video: Boolean) {
        val builder = NotificationCompat.Builder(ctx, CHANNEL_CALLS)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle(ctx.getString(if (video) R.string.call_outgoing_video else R.string.call_outgoing_audio))
            .setContentText(conv.name)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setContentIntent(openIntent(ctx, conv.id))
        runCatching { NotificationManagerCompat.from(ctx).notify(9004, builder.build()) }
    }

    fun cancelCall(ctx: Context) {
        runCatching { NotificationManagerCompat.from(ctx).cancel(9003) }
        runCatching { NotificationManagerCompat.from(ctx).cancel(9004) }
        stopRingtone()
    }

    fun cancel(ctx: Context, convId: String) {
        runCatching { NotificationManagerCompat.from(ctx).cancel(convId.hashCode()) }
    }

    fun playRingtone(ctx: Context) {
        stopRingtone()
        val settings = com.luogen.xingyu.chat.Engine.settings.value
        val uri: Uri = if (settings.callRingtone.isNotEmpty() && File(settings.callRingtone).exists()) {
            Uri.fromFile(File(settings.callRingtone))
        } else {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        }
        runCatching {
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(ctx, uri)
                isLooping = true
                prepare()
                start()
            }
            // 30 秒上限，符合铃声时长约定
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                stopRingtone()
            }, 30000)
        }
    }

    fun stopRingtone() {
        runCatching {
            mediaPlayer?.let { if (it.isPlaying) it.stop(); it.release() }
        }
        mediaPlayer = null
    }

    fun letterAvatar(name: String, size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val colors = intArrayOf(
            Color.parseColor("#5B6CFF"), Color.parseColor("#13C2A8"), Color.parseColor("#F2994A"),
            Color.parseColor("#EB5757"), Color.parseColor("#9B51E0"), Color.parseColor("#2D9CDB")
        )
        val color = colors[Math.abs(name.hashCode()) % colors.size]
        paint.color = color
        val rect = RectF(0f, 0f, size.toFloat(), size.toFloat())
        canvas.drawRoundRect(rect, size / 2.4f, size / 2.4f, paint)
        val letter = name.trim().take(1).ifEmpty { "?" }.uppercase()
        paint.color = Color.WHITE
        paint.textSize = size * 0.46f
        paint.textAlign = Paint.Align.CENTER
        val fm = paint.fontMetrics
        val y = size / 2f - (fm.ascent + fm.descent) / 2f
        canvas.drawText(letter, size / 2f, y, paint)
        return bmp
    }
}