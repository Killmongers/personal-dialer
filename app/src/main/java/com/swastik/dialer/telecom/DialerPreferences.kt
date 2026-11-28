package com.swastik.dialer.telecom

import android.content.Context
import android.content.SharedPreferences

class DialerPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("personal_dialer_prefs", Context.MODE_PRIVATE)

    fun getRingtoneUri(): String? = prefs.getString(KEY_RINGTONE_URI, null)

    fun setRingtone(uri: String?, title: String?) {
        prefs.edit()
            .putString(KEY_RINGTONE_URI, uri)
            .putString(KEY_RINGTONE_TITLE, title)
            .apply()
    }

    fun getRingtoneTitle(): String =
        prefs.getString(KEY_RINGTONE_TITLE, null) ?: "Device default ringtone"

    fun isVibrateEnabled(): Boolean = prefs.getBoolean(KEY_VIBRATE_ENABLED, true)

    fun setVibrateEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VIBRATE_ENABLED, enabled).apply()
    }

    fun isKeypadTonesEnabled(): Boolean = prefs.getBoolean(KEY_KEYPAD_TONES, true)

    fun setKeypadTonesEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_KEYPAD_TONES, enabled).apply()
    }

    companion object {
        const val SILENT_RINGTONE_SENTINEL = "silent"
        private const val KEY_RINGTONE_URI = "ringtone_uri"
        private const val KEY_RINGTONE_TITLE = "ringtone_title"
        private const val KEY_VIBRATE_ENABLED = "vibrate_when_ringing"
        private const val KEY_KEYPAD_TONES = "keypad_tones_enabled"
    }
}
