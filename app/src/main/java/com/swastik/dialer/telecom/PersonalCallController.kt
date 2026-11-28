package com.swastik.dialer.telecom

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.DisconnectCause
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.swastik.dialer.core.ActiveCallSnapshot
import com.swastik.dialer.core.AudioOutputRoute
import com.swastik.dialer.core.CallPhase
import com.swastik.dialer.core.PhoneFormatter
import com.swastik.dialer.ui.InCallActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Central coordinator connecting Android Telecom InCallService, CallRinger,
 * foreground call notifications, and reactive UI state.
 */
object PersonalCallController {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _callState = MutableStateFlow<ActiveCallSnapshot?>(null)
    val callState: StateFlow<ActiveCallSnapshot?> = _callState.asStateFlow()

    @Volatile
    private var inCallService: PersonalInCallService? = null

    @Volatile
    private var callRinger: CallRinger? = null

    private val calls = ArrayList<Call>()
    private val callConnectTimes = HashMap<Call, Long>()
    private val resolvedContacts = HashMap<String, Pair<String, String?>>()
    private val callCallbacks = HashMap<Call, Call.Callback>()
    private val rejectedLocally = HashSet<Call>()
    private val everAnswered = HashSet<Call>()

    @Volatile
    private var ringerSilencedForCurrentCall = false

    fun attachService(service: PersonalInCallService) {
        inCallService = service
        if (callRinger == null) {
            callRinger = CallRinger(service.applicationContext)
        }
    }

    fun detachService(service: PersonalInCallService) {
        if (inCallService == service) {
            callRinger?.stopRinging()
            stopForegroundCallService(service)
            inCallService = null
        }
    }

    @Synchronized
    fun onCallAdded(service: PersonalInCallService, call: Call) {
        attachService(service)
        if (!calls.contains(call)) {
            calls.add(call)
        }

        val callback = object : Call.Callback() {
            override fun onStateChanged(updatedCall: Call, state: Int) {
                handleCallStateChanged(updatedCall, state)
            }
        }
        callCallbacks[call] = callback
        call.registerCallback(callback)

        @Suppress("DEPRECATION")
        val state = call.state
        val number = extractNumber(call)
        lookupContactAsync(service.applicationContext, number)

        if (state == Call.STATE_ACTIVE) {
            everAnswered.add(call)
            callConnectTimes[call] = System.currentTimeMillis()
        }

        if (state == Call.STATE_RINGING) {
            ringerSilencedForCurrentCall = false
            val hasExistingCall = calls.any {
                it != call && callStateInt(it) in setOf(Call.STATE_ACTIVE, Call.STATE_HOLDING)
            }
            callRinger?.startRinging(hasExistingActiveOrHoldingCall = hasExistingCall)
        }

        publishAndNotify(service)
        launchInCallUi(service)
    }

    @Synchronized
    fun onCallRemoved(call: Call) {
        callCallbacks.remove(call)?.let { call.unregisterCallback(it) }
        val wasIncomingUnanswered = isIncomingCall(call) &&
            !everAnswered.contains(call) &&
            !rejectedLocally.contains(call)

        val number = extractNumber(call)
        val cachedName = resolvedContacts[number]?.first ?: call.details?.callerDisplayName

        calls.remove(call)
        callConnectTimes.remove(call)
        rejectedLocally.remove(call)
        everAnswered.remove(call)

        val anyRinging = calls.any { callStateInt(it) == Call.STATE_RINGING }
        if (!anyRinging) {
            callRinger?.stopRinging()
            ringerSilencedForCurrentCall = false
        }

        val service = inCallService
        if (wasIncomingUnanswered && service != null) {
            val causeCode = call.details?.disconnectCause?.code
            if (causeCode == DisconnectCause.MISSED || causeCode == DisconnectCause.CANCELED || causeCode == DisconnectCause.UNKNOWN) {
                CallNotificationManager.showMissedCallNotification(service, cachedName, number)
            }
        }

        if (service != null) {
            publishAndNotify(service)
        } else if (calls.isEmpty()) {
            _callState.value = null
        }
    }

    @Synchronized
    @Suppress("DEPRECATION")
    fun onAudioStateChanged(audioState: CallAudioState) {
        val service = inCallService ?: return
        publishAndNotify(service, audioState)
    }

    @Synchronized
    private fun handleCallStateChanged(call: Call, state: Int) {
        when (state) {
            Call.STATE_ACTIVE -> {
                everAnswered.add(call)
                if (!callConnectTimes.containsKey(call)) {
                    callConnectTimes[call] = System.currentTimeMillis()
                }
                if (calls.none { callStateInt(it) == Call.STATE_RINGING }) {
                    callRinger?.stopRinging()
                    ringerSilencedForCurrentCall = false
                }
            }
            Call.STATE_HOLDING, Call.STATE_DISCONNECTED, Call.STATE_DISCONNECTING -> {
                if (calls.none { callStateInt(it) == Call.STATE_RINGING }) {
                    callRinger?.stopRinging()
                }
            }
        }
        inCallService?.let { publishAndNotify(it) }
    }

    fun placeCall(
        context: Context,
        rawNumber: String,
        accountHandle: PhoneAccountHandle? = null,
    ): Boolean {
        val dialable = PhoneFormatter.normalizeDialable(rawNumber)
        if (dialable.isEmpty()) return false

        val hasCallPhone = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE,
        ) == PackageManager.PERMISSION_GRANTED

        if (hasCallPhone) {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            if (telecom != null) {
                val uri = Uri.fromParts("tel", dialable, null)
                val extras = Bundle().apply {
                    if (accountHandle != null) {
                        putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, accountHandle)
                    }
                }
                try {
                    telecom.placeCall(uri, extras)
                    return true
                } catch (_: SecurityException) {
                } catch (_: Exception) {
                }
            }
        }

        val fallback = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$dialable")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(fallback)
        return true
    }

    @Synchronized
    fun answer() {
        val ringing = calls.firstOrNull { callStateInt(it) == Call.STATE_RINGING } ?: return
        callRinger?.stopRinging()
        ringerSilencedForCurrentCall = false
        ringing.answer(0)
    }

    @Synchronized
    fun decline() {
        val ringing = calls.firstOrNull { callStateInt(it) == Call.STATE_RINGING } ?: return
        rejectedLocally.add(ringing)
        callRinger?.stopRinging()
        ringerSilencedForCurrentCall = false
        ringing.reject(false, null)
    }

    @Synchronized
    fun silenceRinger() {
        ringerSilencedForCurrentCall = true
        callRinger?.stopRinging()
        inCallService?.let { publishAndNotify(it) }
    }

    @Synchronized
    fun hangup() {
        callRinger?.stopRinging()
        val target = getPrimaryCall() ?: return
        if (callStateInt(target) == Call.STATE_RINGING) {
            rejectedLocally.add(target)
            target.reject(false, null)
        } else {
            target.disconnect()
        }
    }

    @Synchronized
    fun toggleMute() {
        val service = inCallService ?: return
        @Suppress("DEPRECATION")
        val currentlyMuted = service.callAudioState?.isMuted ?: false
        service.setMuted(!currentlyMuted)
        publishAndNotify(service)
    }

    @Synchronized
    @Suppress("DEPRECATION")
    fun toggleSpeaker() {
        val service = inCallService ?: return
        val audio = service.callAudioState
        val isSpeaker = audio?.route == CallAudioState.ROUTE_SPEAKER
        val target = if (isSpeaker) CallAudioState.ROUTE_WIRED_OR_EARPIECE else CallAudioState.ROUTE_SPEAKER
        service.setAudioRoute(target)
        publishAndNotify(service)
    }

    @Synchronized
    @Suppress("DEPRECATION")
    fun cycleAudioRoute() {
        val service = inCallService ?: return
        val audio = service.callAudioState ?: return
        val supported = audio.supportedRouteMask
        val next = when (audio.route) {
            CallAudioState.ROUTE_EARPIECE, CallAudioState.ROUTE_WIRED_HEADSET -> {
                if ((supported and CallAudioState.ROUTE_SPEAKER) != 0) {
                    CallAudioState.ROUTE_SPEAKER
                } else if ((supported and CallAudioState.ROUTE_BLUETOOTH) != 0) {
                    CallAudioState.ROUTE_BLUETOOTH
                } else {
                    audio.route
                }
            }
            CallAudioState.ROUTE_SPEAKER -> {
                if ((supported and CallAudioState.ROUTE_BLUETOOTH) != 0) {
                    CallAudioState.ROUTE_BLUETOOTH
                } else {
                    CallAudioState.ROUTE_WIRED_OR_EARPIECE
                }
            }
            CallAudioState.ROUTE_BLUETOOTH -> CallAudioState.ROUTE_WIRED_OR_EARPIECE
            else -> CallAudioState.ROUTE_WIRED_OR_EARPIECE
        }
        service.setAudioRoute(next)
        publishAndNotify(service)
    }

    @Synchronized
    fun toggleHold() {
        val primary = getPrimaryCall() ?: return
        if (callStateInt(primary) == Call.STATE_HOLDING) {
            primary.unhold()
        } else if (callStateInt(primary) == Call.STATE_ACTIVE) {
            primary.hold()
        }
    }

    @Synchronized
    fun swapCalls() {
        val holding = calls.firstOrNull { callStateInt(it) == Call.STATE_HOLDING }
        val active = calls.firstOrNull { callStateInt(it) == Call.STATE_ACTIVE }
        holding?.unhold()
        active?.hold()
    }

    @Synchronized
    fun sendDtmf(digit: Char) {
        val target = getPrimaryCall() ?: return
        target.playDtmfTone(digit)
        target.stopDtmfTone()
    }

    @Synchronized
    @Suppress("DEPRECATION")
    private fun publishAndNotify(
        service: PersonalInCallService,
        overrideAudioState: CallAudioState? = null,
    ) {
        val primary = getPrimaryCall()
        if (primary == null) {
            _callState.value = null
            stopForegroundCallService(service)
            return
        }

        val audio = overrideAudioState ?: service.callAudioState
        val number = extractNumber(primary)
        val contact = resolvedContacts[number]
        val callerName = contact?.first
            ?: primary.details?.callerDisplayName?.takeIf { it.isNotBlank() }
            ?: number.ifBlank { "Private number" }

        val stateInt = callStateInt(primary)
        val phase = mapPhase(stateInt)
        val waitingCall = calls.firstOrNull {
            it != primary && callStateInt(it) == Call.STATE_RINGING
        }
        val waitingNumber = waitingCall?.let { extractNumber(it) }
        val waitingName = waitingNumber?.let {
            resolvedContacts[it]?.first ?: waitingCall.details?.callerDisplayName
        }

        val audioRoute = when (audio?.route) {
            CallAudioState.ROUTE_SPEAKER -> AudioOutputRoute.SPEAKER
            CallAudioState.ROUTE_BLUETOOTH -> AudioOutputRoute.BLUETOOTH
            CallAudioState.ROUTE_WIRED_HEADSET -> AudioOutputRoute.WIRED_HEADSET
            else -> AudioOutputRoute.EARPIECE
        }
        val hasBluetooth = ((audio?.supportedRouteMask ?: 0) and CallAudioState.ROUTE_BLUETOOTH) != 0

        val snapshot = ActiveCallSnapshot(
            callCount = calls.size,
            primaryName = callerName,
            phoneNumber = number,
            contactPhotoUri = contact?.second,
            phase = phase,
            isIncoming = isIncomingCall(primary),
            isMuted = audio?.isMuted ?: false,
            audioRoute = audioRoute,
            hasBluetoothRoute = hasBluetooth,
            isOnHold = stateInt == Call.STATE_HOLDING,
            connectTimeMs = callConnectTimes[primary] ?: 0L,
            simLabel = resolveSimLabel(service, primary),
            callWaitingName = waitingName,
            callWaitingNumber = waitingNumber,
            ringerSilenced = ringerSilencedForCurrentCall,
        )

        _callState.value = snapshot

        val notification = CallNotificationManager.buildCallNotification(service, snapshot)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                ServiceCompat.startForeground(
                    service,
                    CallNotificationManager.CALL_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL,
                )
            } catch (_: Exception) {
                val nm = service.getSystemService(NotificationManager::class.java)
                nm?.notify(CallNotificationManager.CALL_NOTIFICATION_ID, notification)
            }
        } else {
            try {
                ServiceCompat.startForeground(
                    service,
                    CallNotificationManager.CALL_NOTIFICATION_ID,
                    notification,
                    0,
                )
            } catch (_: Exception) {
            }
        }
    }

    private fun stopForegroundCallService(service: PersonalInCallService) {
        try {
            ServiceCompat.stopForeground(service, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
    }

    private fun launchInCallUi(context: Context) {
        try {
            val intent = Intent(context, InCallActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
                )
            }
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun getPrimaryCall(): Call? {
        return calls.firstOrNull { callStateInt(it) == Call.STATE_ACTIVE }
            ?: calls.firstOrNull { callStateInt(it) == Call.STATE_RINGING }
            ?: calls.firstOrNull {
                callStateInt(it) in setOf(Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_NEW)
            }
            ?: calls.firstOrNull { callStateInt(it) == Call.STATE_HOLDING }
            ?: calls.firstOrNull()
    }

    private fun extractNumber(call: Call): String {
        return call.details?.handle?.schemeSpecificPart ?: ""
    }

    @Suppress("DEPRECATION")
    private fun callStateInt(call: Call): Int = call.state

    private fun isIncomingCall(call: Call): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            call.details?.callDirection == Call.Details.DIRECTION_INCOMING
        } else {
            callStateInt(call) == Call.STATE_RINGING
        }
    }

    private fun mapPhase(state: Int): CallPhase {
        return when (state) {
            Call.STATE_NEW, Call.STATE_CONNECTING, Call.STATE_DIALING, Call.STATE_SELECT_PHONE_ACCOUNT -> CallPhase.DIALING
            Call.STATE_RINGING -> CallPhase.RINGING
            Call.STATE_ACTIVE -> CallPhase.ACTIVE
            Call.STATE_HOLDING -> CallPhase.HOLDING
            Call.STATE_DISCONNECTING -> CallPhase.DISCONNECTING
            Call.STATE_DISCONNECTED -> CallPhase.DISCONNECTED
            else -> CallPhase.IDLE
        }
    }

    private fun resolveSimLabel(context: Context, call: Call): String? {
        val handle = call.details?.accountHandle ?: return null
        val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return null
        return try {
            telecom.getPhoneAccount(handle)?.label?.toString()?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun lookupContactAsync(context: Context, phoneNumber: String) {
        if (phoneNumber.isBlank()) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        ioScope.launch {
            try {
                val uri = Uri.withAppendedPath(
                    ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                    Uri.encode(phoneNumber),
                )
                val projection = arrayOf(
                    ContactsContract.PhoneLookup.DISPLAY_NAME,
                    ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI,
                )
                context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val name = cursor.getString(0) ?: ""
                        val photo = cursor.getString(1)
                        if (name.isNotBlank()) {
                            synchronized(this@PersonalCallController) {
                                resolvedContacts[phoneNumber] = name to photo
                                inCallService?.let { publishAndNotify(it) }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }
}
