package com.luogen.xingyu.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON" -> {
                EngineInitHelper.init(context)
                SyncService.start(context)
            }
        }
    }
}

class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        EngineInitHelper.init(context)
        SyncService.start(context)
    }
}

object EngineInitHelper {
    fun init(context: Context) {
        runCatching { com.luogen.xingyu.chat.Engine.ensureInit(context) }
    }
}
