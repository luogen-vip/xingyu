package com.luogen.xingyu.notify

import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.luogen.xingyu.R
import com.luogen.xingyu.chat.Engine
import com.luogen.xingyu.data.ConnState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SyncService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watchdog: Job? = null
    private var collector: Job? = null

    override fun onCreate() {
        super.onCreate()
        Engine.ensureInit(this)
        startForeground(NOTIFICATION_ID, buildNotification(Engine.connection.value))
        startWatchdog()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Engine.ensureInit(this)
        if (Engine.activeAccount.value == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        collector?.cancel()
        collector = scope.launch {
            Engine.connection.collect { state ->
                runCatching {
                    NotificationManagerCompat.from(this@SyncService)
                        .notify(NOTIFICATION_ID, buildNotification(state))
                }
            }
        }
        return START_STICKY
    }

    private fun startWatchdog() {
        watchdog?.cancel()
        watchdog = scope.launch {
            while (true) {
                delay(20000)
                val account = Engine.activeAccount.value ?: continue
                if (Engine.connection.value == ConnState.DISCONNECTED || Engine.connection.value == ConnState.ERROR) {
                    delay(3000)
                    if (Engine.connection.value != ConnState.CONNECTED) {
                        runCatching { Engine.reconnect() }
                    }
                }
            }
        }
    }

    private fun buildNotification(state: ConnState): Notification {
        val open = PendingIntent.getActivity(
            this, 100,
            Intent(this, com.luogen.xingyu.ui.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = when (state) {
            ConnState.CONNECTED -> getString(R.string.service_connected)
            ConnState.CONNECTING -> getString(R.string.service_connecting)
            ConnState.RECONNECTING -> getString(R.string.service_reconnecting)
            ConnState.ERROR -> getString(R.string.service_error)
            else -> getString(R.string.service_disconnected)
        }
        return NotificationCompat.Builder(this, Notifier.CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.service_title))
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(open)
            .build()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        scheduleRestart()
        super.onTaskRemoved(rootIntent)
    }

    private fun scheduleRestart() {
        runCatching {
            val am = getSystemService(AlarmManager::class.java)
            val intent = Intent(this, RestartReceiver::class.java)
            val pi = PendingIntent.getBroadcast(
                this, 300, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 3000, pi)
            } else {
                am.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 3000, pi)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val NOTIFICATION_ID = 1001

        fun stop(context: Context) {
            runCatching { context.stopService(android.content.Intent(context, SyncService::class.java)) }
        }

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, SyncService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }
    }
}