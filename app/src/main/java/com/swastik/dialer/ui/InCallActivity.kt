package com.swastik.dialer.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.GridLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.swastik.dialer.R
import com.swastik.dialer.core.ActiveCallSnapshot
import com.swastik.dialer.core.AudioOutputRoute
import com.swastik.dialer.core.CallPhase
import com.swastik.dialer.core.PhoneFormatter
import com.swastik.dialer.databinding.ActivityInCallBinding
import com.swastik.dialer.telecom.PersonalCallController
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class InCallActivity : AppCompatActivity() {
    private lateinit var binding: ActivityInCallBinding
    private var showDtmfKeypad = false
    private var latestSnapshot: ActiveCallSnapshot? = null
    private val dtmfBuffer = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenWake()

        binding = ActivityInCallBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupButtons()
        setupDtmfKeypad()
        observeCallState()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // Hardware volume keys silence an incoming ringing call just like Google Phone.
        if (latestSnapshot?.phase == CallPhase.RINGING &&
            latestSnapshot?.isIncoming == true &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP)
        ) {
            PersonalCallController.silenceRinger()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun configureLockScreenWake() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun setupButtons() {
        binding.btnIncomingAnswer.setOnClickListener { PersonalCallController.answer() }
        binding.btnIncomingDecline.setOnClickListener { PersonalCallController.decline() }
        binding.btnSilenceRinger.setOnClickListener { PersonalCallController.silenceRinger() }
        binding.btnEndCall.setOnClickListener { PersonalCallController.hangup() }

        binding.btnWaitingAnswer.setOnClickListener { PersonalCallController.answer() }
        binding.btnWaitingDecline.setOnClickListener { PersonalCallController.decline() }

        binding.btnControlMute.setOnClickListener { PersonalCallController.toggleMute() }
        binding.btnControlSpeaker.setOnClickListener {
            if (latestSnapshot?.hasBluetoothRoute == true) {
                PersonalCallController.cycleAudioRoute()
            } else {
                PersonalCallController.toggleSpeaker()
            }
        }
        binding.btnControlHold.setOnClickListener { PersonalCallController.toggleHold() }
        binding.btnControlSwap.setOnClickListener { PersonalCallController.swapCalls() }
        binding.btnControlKeypad.setOnClickListener {
            showDtmfKeypad = true
            updateKeypadVisibility()
        }
        binding.btnHideDtmf.setOnClickListener {
            showDtmfKeypad = false
            updateKeypadVisibility()
        }
        binding.btnControlBrowse.setOnClickListener {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                },
            )
        }
    }

    private fun setupDtmfKeypad() {
        val keys = listOf('1', '2', '3', '4', '5', '6', '7', '8', '9', '*', '0', '#')
        val keySizePx = (64 * resources.displayMetrics.density).toInt()
        val marginPx = (8 * resources.displayMetrics.density).toInt()

        for (digit in keys) {
            val tv = TextView(this).apply {
                text = digit.toString()
                textSize = 22f
                setTextColor(ContextCompat.getColor(context, R.color.incall_text_primary))
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_circle_avatar)
                background.setTint(ContextCompat.getColor(context, R.color.incall_button_bg))
                layoutParams = GridLayout.LayoutParams().apply {
                    width = keySizePx
                    height = keySizePx
                    setMargins(marginPx, marginPx / 2, marginPx, marginPx / 2)
                }
                setOnClickListener {
                    dtmfBuffer.append(digit)
                    binding.tvDtmfDigits.text = dtmfBuffer.toString()
                    PersonalCallController.sendDtmf(digit)
                }
            }
            binding.dtmfGrid.addView(tv)
        }
    }

    private fun observeCallState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    PersonalCallController.callState.collect { snapshot ->
                        latestSnapshot = snapshot
                        if (snapshot == null || snapshot.phase == CallPhase.DISCONNECTED) {
                            finishAndRemoveTask()
                            return@collect
                        }
                        renderSnapshot(snapshot)
                    }
                }
                launch {
                    while (isActive) {
                        latestSnapshot?.let { updateTimerText(it) }
                        delay(1000L)
                    }
                }
            }
        }
    }

    private fun renderSnapshot(snapshot: ActiveCallSnapshot) {
        binding.tvInCallName.text = snapshot.primaryName
        binding.tvInCallNumber.text = snapshot.phoneNumber
        AvatarBinder.bind(
            binding.tvInCallInitials,
            binding.ivInCallPhoto,
            snapshot.primaryName,
            snapshot.phoneNumber,
            snapshot.contactPhotoUri,
        )

        updateTimerText(snapshot)

        val isIncomingRinging = snapshot.phase == CallPhase.RINGING && snapshot.isIncoming
        binding.layoutIncomingActions.visibility = if (isIncomingRinging) View.VISIBLE else View.GONE
        binding.layoutOngoingActions.visibility = if (isIncomingRinging) View.GONE else View.VISIBLE
        binding.tvRingerSilencedBadge.visibility =
            if (isIncomingRinging && snapshot.ringerSilenced) View.VISIBLE else View.GONE

        if (!isIncomingRinging) {
            binding.cardCallWaiting.visibility =
                if (!snapshot.callWaitingNumber.isNullOrBlank()) View.VISIBLE else View.GONE
            binding.tvCallWaitingCaller.text =
                "Incoming call: ${snapshot.callWaitingName ?: snapshot.callWaitingNumber.orEmpty()}"
        } else {
            binding.cardCallWaiting.visibility = View.GONE
        }

        val activeBg = ContextCompat.getColor(this, R.color.incall_button_active_bg)
        val activeFg = ContextCompat.getColor(this, R.color.incall_button_active_fg)
        val idleBg = ContextCompat.getColor(this, R.color.incall_button_bg)
        val idleFg = ContextCompat.getColor(this, R.color.incall_text_primary)

        // Mute button state
        binding.ivControlMute.setImageResource(if (snapshot.isMuted) R.drawable.ic_mic_off else R.drawable.ic_mic)
        binding.ivControlMute.background.setTint(if (snapshot.isMuted) activeBg else idleBg)
        binding.ivControlMute.setColorFilter(if (snapshot.isMuted) activeFg else idleFg)
        binding.tvControlMute.text = if (snapshot.isMuted) "Unmute" else "Mute"

        // Audio route button state
        val (routeIcon, routeLabel, routeActive) = when (snapshot.audioRoute) {
            AudioOutputRoute.SPEAKER -> Triple(R.drawable.ic_volume_up, "Speaker", true)
            AudioOutputRoute.BLUETOOTH -> Triple(R.drawable.ic_bluetooth, "Bluetooth", true)
            AudioOutputRoute.WIRED_HEADSET -> Triple(R.drawable.ic_volume_up, "Headset", true)
            AudioOutputRoute.EARPIECE -> Triple(R.drawable.ic_volume_up, "Speaker", false)
        }
        binding.ivControlSpeaker.setImageResource(routeIcon)
        binding.ivControlSpeaker.background.setTint(if (routeActive) activeBg else idleBg)
        binding.ivControlSpeaker.setColorFilter(if (routeActive) activeFg else idleFg)
        binding.tvControlSpeaker.text = routeLabel

        // Hold & Swap buttons
        binding.ivControlHold.background.setTint(if (snapshot.isOnHold) activeBg else idleBg)
        binding.ivControlHold.setColorFilter(if (snapshot.isOnHold) activeFg else idleFg)
        binding.tvControlHold.text = if (snapshot.isOnHold) "Resume" else "Hold"
        binding.btnControlSwap.visibility = if (snapshot.callCount > 1) View.VISIBLE else View.GONE

        if (isIncomingRinging) {
            showDtmfKeypad = false
        }
        updateKeypadVisibility(isIncomingRinging = isIncomingRinging)
    }

    private fun updateKeypadVisibility(isIncomingRinging: Boolean = latestSnapshot?.phase == CallPhase.RINGING) {
        if (isIncomingRinging) {
            binding.layoutActiveControls.visibility = View.INVISIBLE
            binding.inCallDtmfBox.visibility = View.GONE
        } else {
            binding.layoutActiveControls.visibility = if (showDtmfKeypad) View.GONE else View.VISIBLE
            binding.inCallDtmfBox.visibility = if (showDtmfKeypad) View.VISIBLE else View.GONE
        }
    }

    private fun updateTimerText(snapshot: ActiveCallSnapshot) {
        val simPrefix = snapshot.simLabel?.let { "$it • " }.orEmpty()
        val elapsedSec = if (snapshot.connectTimeMs > 0L) {
            maxOf(0L, (System.currentTimeMillis() - snapshot.connectTimeMs) / 1000L)
        } else {
            0L
        }
        val stateLabel = when (snapshot.phase) {
            CallPhase.RINGING -> if (snapshot.isIncoming) "Incoming call" else "Ringing…"
            CallPhase.DIALING -> "Calling…"
            CallPhase.HOLDING -> "On hold • ${PhoneFormatter.formatElapsedTimer(elapsedSec)}"
            CallPhase.DISCONNECTING -> "Ending call…"
            CallPhase.ACTIVE -> PhoneFormatter.formatElapsedTimer(elapsedSec)
            else -> ""
        }
        binding.tvInCallStatus.text = "$simPrefix$stateLabel"
    }
}
