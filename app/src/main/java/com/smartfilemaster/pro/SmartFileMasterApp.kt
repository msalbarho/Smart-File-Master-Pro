package com.smartfilemaster.pro

import android.app.Application
import com.smartfilemaster.pro.util.CrashReporter

class SmartFileMasterApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
    }
}
