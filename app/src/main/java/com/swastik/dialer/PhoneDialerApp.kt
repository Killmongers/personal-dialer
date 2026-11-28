package com.swastik.dialer

import android.app.Application
import com.swastik.dialer.telecom.CallNotificationManager

class PhoneDialerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CallNotificationManager.ensureChannels(this)
    }
}
