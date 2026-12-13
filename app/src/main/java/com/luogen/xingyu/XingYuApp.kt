package com.luogen.xingyu

import android.app.Application
import com.luogen.xingyu.chat.Engine
import com.luogen.xingyu.data.Store

class XingYuApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        Store.init(this)
        Engine.ensureInit(this)
    }

    companion object {
        lateinit var instance: XingYuApp
            private set
    }
}