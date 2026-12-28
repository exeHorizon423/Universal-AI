package com.universalai.app

import android.app.Application

class UaiApp : Application() {
    lateinit var state: AppState
    override fun onCreate() {
        super.onCreate()
        state = AppState(this)
    }
}
