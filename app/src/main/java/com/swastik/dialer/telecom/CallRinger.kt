package com.swastik.dialer.telecom

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import com.swastik.dialer.core.CallAlertPolicy

/**
 * Plays call ringtones and incoming call vibration cleanly inside a custom InCallService,
 * respecting device RingerMode (Normal / Vibrate / Silent) and user ringtone settings.
 */
class CallRinger(private val context: Context) {
    private val prefs = DialerPreferences(context)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var mediaPlayer: MediaPlayer? = null
    private var fallbackRingtone: Ringtone? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var toneGenerator: ToneGenerator? = null
    private var activeVibrator: Vibrator? = null
    private var isRinging = false

    @Synchronized
    fun startRinging(hasExistingActiveOrHoldingCall: Boolean) {
        stopRinging()

        if (hasExistingActiveOrHoldingCall) {
            playCallWaitingBeep()
            return
        }

        val ringerMode = audioManager.ringerMode
        val shouldVibrate = CallAlertPolicy.shouldVibrate(
            ringerMode = ringerMode,
            vibrateEnabled = prefs.isVibrateEnabled(),
            hasExistingCall = false,
        )
        val shouldPlayAudio = CallAlertPolicy.shouldPlayAudioRingtone(
            ringerMode = ringerMode,
            hasExistingCall = false,
        )

        if (!shouldVibrate && !shouldPlayAudio) {
            return
        }

        isRinging = true

        if (shouldVibrate) {
            startVibration()
        }
        if (shouldPlayAudio) {
            startRingtoneAudio()
        }
    }

    @Synchronized
    fun stopRinging() {
        isRinging = false
        mainHandler.removeCallbacksAndMessages(null)

        mediaPlayer?.let { player ->
            try {
                if (player.isPlaying) player.stop()
            } catch (_: Exception) {
            }
            try {
                player.reset()
                player.release()
            } catch (_: Exception) {
            }
        }
        mediaPlayer = null

        fallbackRingtone?.let { ringtone ->
            try {
                if (ringtone.isPlaying) ringtone.stop()
            } catch (_: Exception) {
            }
        }
        fallbackRingtone = null

        toneGenerator?.let { tg ->
            try {
                tg.stopTone()
                tg.release()
            } catch (_: Exception) {
            }
        }
        toneGenerator = null

        activeVibrator?.let { vib ->
            try {
                vib.cancel()
            } catch (_: Exception) {
            }
        }
        activeVibrator = null

        abandonAudioFocus()
    }

    private fun startRingtoneAudio() {
        val stored = prefs.getRingtoneUri()
        if (stored == DialerPreferences.SILENT_RINGTONE_SENTINEL) {
            return
        }

        requestRingtoneAudioFocus()

        val candidateUris = LinkedHashSet<Uri>()
        if (!stored.isNullOrBlank()) {
            runCatching { Uri.parse(stored) }.getOrNull()?.let { candidateUris.add(it) }
        }
        RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE)
            ?.let { candidateUris.add(it) }
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?.let { candidateUris.add(it) }
        Settings.System.DEFAULT_RINGTONE_URI?.let { candidateUris.add(it) }

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        for (uri in candidateUris) {
            if (tryStartMediaPlayer(uri, attrs)) return
            if (tryStartSystemRingtone(uri, attrs)) return
        }
    }

    private fun tryStartMediaPlayer(uri: Uri, attrs: AudioAttributes): Boolean {
        var player: MediaPlayer? = null
        return try {
            player = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(context, uri)
                isLooping = true
                prepare()
                start()
            }
            mediaPlayer = player
            true
        } catch (_: Exception) {
            try {
                player?.reset()
                player?.release()
            } catch (_: Exception) {
            }
            false
        }
    }

    private fun tryStartSystemRingtone(uri: Uri, attrs: AudioAttributes): Boolean {
        return try {
            val ringtone = RingtoneManager.getRingtone(context, uri) ?: return false
            ringtone.audioAttributes = attrs
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ringtone.isLooping = true
            }
            ringtone.play()
            fallbackRingtone = ringtone
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun startVibration() {
        val vibrator = resolveVibrator() ?: return
        if (!vibrator.hasVibrator()) return
        activeVibrator = vibrator
        val pattern = longArrayOf(0L, 750L, 950L)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val effect = VibrationEffect.createWaveform(pattern, 0)
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_RINGTONE)
                    .build()
                vibrator.vibrate(effect, attrs)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = VibrationEffect.createWaveform(pattern, 0)
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, attrs)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, 0)
            }
        } catch (_: Exception) {
        }
    }

    private fun resolveVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun requestRingtoneAudioFocus() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener { }
                    .build()
                audioFocusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    null,
                    AudioManager.STREAM_RING,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun abandonAudioFocus() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(null)
            }
        } catch (_: Exception) {
        }
    }

    private fun playCallWaitingBeep() {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 75)
            toneGenerator = tg
            tg.startTone(ToneGenerator.TONE_SUP_CALL_WAITING, 500)
            mainHandler.postDelayed(
                {
                    try {
                        toneGenerator?.stopTone()
                        toneGenerator?.release()
                    } catch (_: Exception) {
                    }
                    toneGenerator = null
                },
                650L,
            )
        } catch (_: Exception) {
        }
    }
}
