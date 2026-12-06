package dev.pi.droid

import android.app.Application

class PiDroidApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PiNotifier.createChannels(this)
    }
}
