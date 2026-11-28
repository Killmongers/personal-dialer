package com.swastik.dialer.core

enum class CallPhase {
    IDLE,
    DIALING,
    RINGING,
    ACTIVE,
    HOLDING,
    DISCONNECTING,
    DISCONNECTED,
}

enum class AudioOutputRoute {
    EARPIECE,
    SPEAKER,
    BLUETOOTH,
    WIRED_HEADSET,
}

enum class IncomingAlertDecision {
    RING_AND_VIBRATE,
    RING_ONLY,
    VIBRATE_ONLY,
    SILENT,
    CALL_WAITING_TONE,
}

data class ActiveCallSnapshot(
    val callCount: Int,
    val primaryName: String,
    val phoneNumber: String,
    val contactPhotoUri: String?,
    val phase: CallPhase,
    val isIncoming: Boolean,
    val isMuted: Boolean,
    val audioRoute: AudioOutputRoute,
    val hasBluetoothRoute: Boolean,
    val isOnHold: Boolean,
    val connectTimeMs: Long,
    val simLabel: String?,
    val callWaitingName: String? = null,
    val callWaitingNumber: String? = null,
    val ringerSilenced: Boolean = false,
)

object CallAlertPolicy {
    // Matches Android AudioManager.RINGER_MODE_* constants without linking Android runtime in unit tests.
    const val RINGER_MODE_SILENT = 0
    const val RINGER_MODE_VIBRATE = 1
    const val RINGER_MODE_NORMAL = 2

    fun resolveIncomingAlert(
        ringerMode: Int,
        vibrateEnabled: Boolean,
        hasExistingActiveOrHoldingCall: Boolean,
    ): IncomingAlertDecision {
        if (hasExistingActiveOrHoldingCall) {
            return IncomingAlertDecision.CALL_WAITING_TONE
        }
        return when (ringerMode) {
            RINGER_MODE_SILENT -> IncomingAlertDecision.SILENT
            RINGER_MODE_VIBRATE -> IncomingAlertDecision.VIBRATE_ONLY
            RINGER_MODE_NORMAL -> if (vibrateEnabled) {
                IncomingAlertDecision.RING_AND_VIBRATE
            } else {
                IncomingAlertDecision.RING_ONLY
            }
            else -> IncomingAlertDecision.SILENT
        }
    }

    fun shouldVibrate(ringerMode: Int, vibrateEnabled: Boolean, hasExistingCall: Boolean): Boolean {
        if (hasExistingCall) return false
        return when (ringerMode) {
            RINGER_MODE_VIBRATE -> true
            RINGER_MODE_NORMAL -> vibrateEnabled
            else -> false
        }
    }

    fun shouldPlayAudioRingtone(ringerMode: Int, hasExistingCall: Boolean): Boolean {
        return !hasExistingCall && ringerMode == RINGER_MODE_NORMAL
    }
}
