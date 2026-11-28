package com.swastik.dialer.ui

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.swastik.dialer.databinding.ActivitySettingsBinding
import com.swastik.dialer.telecom.CallNotificationManager
import com.swastik.dialer.telecom.DialerPreferences

class DialerSettingsActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: DialerPreferences

    private val ringtonePickerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val data = result.data ?: return@registerForActivityResult
            val pickedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }

            if (pickedUri == null) {
                prefs.setRingtone(DialerPreferences.SILENT_RINGTONE_SENTINEL, "None (Silent)")
            } else {
                val title = runCatching {
                    RingtoneManager.getRingtone(this, pickedUri)?.getTitle(this)
                }.getOrNull() ?: "Selected ringtone"
                prefs.setRingtone(pickedUri.toString(), title)
            }
            refreshUi()
        }

    private val roleLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            refreshUi()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = DialerPreferences(this)

        binding.toolbarSettings.setNavigationOnClickListener { finish() }

        binding.rowPickRingtone.setOnClickListener { launchRingtonePicker() }

        binding.switchVibrate.isChecked = prefs.isVibrateEnabled()
        binding.switchVibrate.setOnCheckedChangeListener { _, checked ->
            prefs.setVibrateEnabled(checked)
        }

        binding.switchKeypadTones.isChecked = prefs.isKeypadTonesEnabled()
        binding.switchKeypadTones.setOnCheckedChangeListener { _, checked ->
            prefs.setKeypadTonesEnabled(checked)
        }

        binding.btnSettingsSetDefault.setOnClickListener { requestDefaultDialer() }
        binding.btnAllowFullScreen.setOnClickListener { openFullScreenIntentSettings() }
        binding.btnCallingAccounts.setOnClickListener { openCallingAccountsSettings() }
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    private fun refreshUi() {
        binding.tvCurrentRingtone.text = prefs.getRingtoneTitle()

        val isDefault = isDefaultDialer()
        binding.tvSettingsDefaultDialer.text = if (isDefault) {
            "Phone is active as your default calling app"
        } else {
            "Not set as default calling app yet"
        }
        binding.btnSettingsSetDefault.text = if (isDefault) "Default apps settings" else "Set as default dialer"

        val canFullScreen = CallNotificationManager.canUseFullScreenIntent(this)
        binding.tvFullScreenStatus.text = if (canFullScreen) {
            "Allowed — incoming calls wake lock screen"
        } else {
            "Restricted on Android 14+ — tap below to allow lock-screen incoming calls"
        }
        binding.btnAllowFullScreen.visibility = if (canFullScreen) View.GONE else View.VISIBLE
    }

    private fun launchRingtonePicker() {
        val currentRaw = prefs.getRingtoneUri()
        val existingUri = when {
            currentRaw == DialerPreferences.SILENT_RINGTONE_SENTINEL -> null
            !currentRaw.isNullOrBlank() -> runCatching { Uri.parse(currentRaw) }.getOrNull()
            else -> RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE)
        }

        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Select Call Ringtone")
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
        }
        ringtonePickerLauncher.launch(intent)
    }

    private fun isDefaultDialer(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                return rm.isRoleHeld(RoleManager.ROLE_DIALER)
            }
        }
        val tm = getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        return tm?.defaultDialerPackage == packageName
    }

    private fun requestDefaultDialer() {
        try {
            if (!isDefaultDialer()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val rm = getSystemService(RoleManager::class.java)
                    if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                        roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER))
                        return
                    }
                }
                @Suppress("DEPRECATION")
                val intent = Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).apply {
                    putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, packageName)
                }
                roleLauncher.launch(intent)
            } else {
                startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            }
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun openFullScreenIntentSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                        Uri.parse("package:$packageName"),
                    ),
                )
                return
            } catch (_: Exception) {
            }
        }
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
        )
    }

    private fun openCallingAccountsSettings() {
        try {
            startActivity(Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}
