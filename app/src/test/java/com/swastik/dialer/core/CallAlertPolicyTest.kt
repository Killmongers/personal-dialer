package com.swastik.dialer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallAlertPolicyTest {
    @Test
    fun respectsNormalVibrateSilentRingerModes() {
        assertEquals(
            IncomingAlertDecision.RING_AND_VIBRATE,
            CallAlertPolicy.resolveIncomingAlert(
                ringerMode = CallAlertPolicy.RINGER_MODE_NORMAL,
                vibrateEnabled = true,
                hasExistingActiveOrHoldingCall = false,
            ),
        )
        assertEquals(
            IncomingAlertDecision.RING_ONLY,
            CallAlertPolicy.resolveIncomingAlert(
                ringerMode = CallAlertPolicy.RINGER_MODE_NORMAL,
                vibrateEnabled = false,
                hasExistingActiveOrHoldingCall = false,
            ),
        )
        assertEquals(
            IncomingAlertDecision.VIBRATE_ONLY,
            CallAlertPolicy.resolveIncomingAlert(
                ringerMode = CallAlertPolicy.RINGER_MODE_VIBRATE,
                vibrateEnabled = false,
                hasExistingActiveOrHoldingCall = false,
            ),
        )
        assertEquals(
            IncomingAlertDecision.SILENT,
            CallAlertPolicy.resolveIncomingAlert(
                ringerMode = CallAlertPolicy.RINGER_MODE_SILENT,
                vibrateEnabled = true,
                hasExistingActiveOrHoldingCall = false,
            ),
        )
    }

    @Test
    fun usesCallWaitingToneInsteadOfFullRingtoneDuringExistingCall() {
        assertEquals(
            IncomingAlertDecision.CALL_WAITING_TONE,
            CallAlertPolicy.resolveIncomingAlert(
                ringerMode = CallAlertPolicy.RINGER_MODE_NORMAL,
                vibrateEnabled = true,
                hasExistingActiveOrHoldingCall = true,
            ),
        )
        assertFalse(
            CallAlertPolicy.shouldPlayAudioRingtone(
                ringerMode = CallAlertPolicy.RINGER_MODE_NORMAL,
                hasExistingCall = true,
            ),
        )
        assertTrue(
            CallAlertPolicy.shouldPlayAudioRingtone(
                ringerMode = CallAlertPolicy.RINGER_MODE_NORMAL,
                hasExistingCall = false,
            ),
        )
    }
}
