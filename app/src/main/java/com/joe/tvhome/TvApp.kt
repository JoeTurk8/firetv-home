package com.joe.tvhome

import android.app.Application

class TvApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        // Fire OS can switch accessibility services off after an update; switch ours back on.
        HomeButtonService.tryEnable(this)
        EditorServer.ensureRunning(this)
        Scores.start()
        Weather.start()
    }
}
