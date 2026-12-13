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
    private var wakeLock: android.os.PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        Engine.ensureInit(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                buildNotification(Engine.connection.value),
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, buildNotification(Engine.connection.value))
        }
        acquireWakeLock()
        startWatchdog()
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
            wakeLock = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "XingYu:sync").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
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
                val state = Engine.connection.value
                val now = System.currentTimeMillis()
                if (state != ConnState.CONNECTED && state != ConnState.CONNECTING) {
                    delay(3000)
                    if (Engine.connection.value != ConnState.CONNECTED) {
                        runCatching { Engine.onForeground() }
                    }
                } else if (state == ConnState.CONNECTING) {
                    runCatching { Engine.watchdogCheck() }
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
        // 先把聊天记录同步落盘，再从最近任务划掉也不会丢消息
        runCatching { Engine.flushNow() }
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
        runCatching { Engine.flushNow() }
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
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