package com.swastik.dialer.telecom

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService

class PersonalInCallService : InCallService() {
    override fun onCreate() {
        super.onCreate()
        PersonalCallController.attachService(this)
    }

    override fun onDestroy() {
        PersonalCallController.detachService(this)
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        PersonalCallController.onCallAdded(this, call)
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        PersonalCallController.onCallRemoved(call)
    }

    @Deprecated("Overrides framework InCallService audio callback")
    @Suppress("DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        PersonalCallController.onAudioStateChanged(audioState)
    }
}
