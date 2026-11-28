package com.swastik.dialer.telecom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class CallNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_ANSWER -> PersonalCallController.answer()
            ACTION_DECLINE -> PersonalCallController.decline()
            ACTION_HANGUP -> PersonalCallController.hangup()
            ACTION_SILENCE -> PersonalCallController.silenceRinger()
            ACTION_CALL_BACK -> {
                val number = intent.getStringExtra(EXTRA_PHONE_NUMBER).orEmpty()
                if (number.isNotBlank()) {
                    PersonalCallController.placeCall(context, number)
                }
            }
        }
    }

    companion object {
        const val ACTION_ANSWER = "com.swastik.dialer.ACTION_ANSWER"
        const val ACTION_DECLINE = "com.swastik.dialer.ACTION_DECLINE"
        const val ACTION_HANGUP = "com.swastik.dialer.ACTION_HANGUP"
        const val ACTION_SILENCE = "com.swastik.dialer.ACTION_SILENCE"
        const val ACTION_CALL_BACK = "com.swastik.dialer.ACTION_CALL_BACK"
        const val EXTRA_PHONE_NUMBER = "extra_phone_number"
    }
}
