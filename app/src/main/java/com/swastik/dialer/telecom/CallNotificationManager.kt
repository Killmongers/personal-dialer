package com.swastik.dialer.telecom

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.swastik.dialer.R
import com.swastik.dialer.core.ActiveCallSnapshot
import com.swastik.dialer.core.CallPhase
import com.swastik.dialer.ui.InCallActivity
import com.swastik.dialer.ui.MainActivity

object CallNotificationManager {
    const val CALL_NOTIFICATION_ID = 7001
    private const val MISSED_NOTIFICATION_BASE_ID = 7100

    private const val CHANNEL_INCOMING_CALL = "incoming_call_channel_v1"
    private const val CHANNEL_ONGOING_CALL = "ongoing_call_channel_v1"
    private const val CHANNEL_MISSED_CALL = "missed_call_channel_v1"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val incomingChannel = NotificationChannel(
            CHANNEL_INCOMING_CALL,
            "Incoming calls",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Full-screen alert and heads-up banner for incoming calls"
            // CallRinger handles ringtone audio and vibration cleanly without channel chime overlap.
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
        }

        val ongoingChannel = NotificationChannel(
            CHANNEL_ONGOING_CALL,
            "Ongoing calls",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Active and dialing call status bar"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }

        val missedChannel = NotificationChannel(
            CHANNEL_MISSED_CALL,
            "Missed calls",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Notifications when a call is missed"
        }

        manager.createNotificationChannel(incomingChannel)
        manager.createNotificationChannel(ongoingChannel)
        manager.createNotificationChannel(missedChannel)
    }

    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val manager = context.getSystemService(NotificationManager::class.java) ?: return true
        return manager.canUseFullScreenIntent()
    }

    fun buildCallNotification(context: Context, snapshot: ActiveCallSnapshot): Notification {
        ensureChannels(context)

        val fullScreenIntent = Intent(context, InCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            10,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val callerLabel = snapshot.primaryName.ifBlank {
            snapshot.phoneNumber.ifBlank { "Unknown caller" }
        }
        val person = Person.Builder()
            .setName(callerLabel)
            .build()

        return if (snapshot.phase == CallPhase.RINGING && snapshot.isIncoming) {
            val answerIntent = actionPendingIntent(
                context,
                requestCode = 11,
                action = CallNotificationActionReceiver.ACTION_ANSWER,
            )
            val declineIntent = actionPendingIntent(
                context,
                requestCode = 12,
                action = CallNotificationActionReceiver.ACTION_DECLINE,
            )
            val style = NotificationCompat.CallStyle.forIncomingCall(
                person,
                declineIntent,
                answerIntent,
            )

            NotificationCompat.Builder(context, CHANNEL_INCOMING_CALL)
                .setSmallIcon(R.drawable.ic_call)
                .setContentTitle(callerLabel)
                .setContentText(
                    buildString {
                        append("Incoming call")
                        if (!snapshot.simLabel.isNullOrBlank()) {
                            append(" • ").append(snapshot.simLabel)
                        }
                    },
                )
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(contentPendingIntent)
                .setFullScreenIntent(contentPendingIntent, true)
                .setStyle(style)
                .build()
        } else {
            val hangupIntent = actionPendingIntent(
                context,
                requestCode = 13,
                action = CallNotificationActionReceiver.ACTION_HANGUP,
            )
            val statusText = when (snapshot.phase) {
                CallPhase.DIALING -> "Calling…"
                CallPhase.HOLDING -> "On hold"
                CallPhase.DISCONNECTING -> "Ending call…"
                CallPhase.ACTIVE -> "Ongoing call"
                else -> "Phone call"
            }
            val style = NotificationCompat.CallStyle.forOngoingCall(person, hangupIntent)

            NotificationCompat.Builder(context, CHANNEL_ONGOING_CALL)
                .setSmallIcon(R.drawable.ic_call)
                .setContentTitle(callerLabel)
                .setContentText(statusText)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(contentPendingIntent)
                .apply {
                    if (snapshot.phase == CallPhase.ACTIVE && snapshot.connectTimeMs > 0L) {
                        setWhen(snapshot.connectTimeMs)
                        setUsesChronometer(true)
                    }
                }
                .setStyle(style)
                .build()
        }
    }

    fun showMissedCallNotification(context: Context, callerName: String?, phoneNumber: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        ensureChannels(context)
        val displayTitle = callerName?.takeIf { it.isNotBlank() } ?: phoneNumber.ifBlank { "Private number" }

        val openRecentsIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_RECENTS, true)
        }
        val openPending = PendingIntent.getActivity(
            context,
            20,
            openRecentsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val callbackIntent = Intent(context, CallNotificationActionReceiver::class.java).apply {
            action = CallNotificationActionReceiver.ACTION_CALL_BACK
            putExtra(CallNotificationActionReceiver.EXTRA_PHONE_NUMBER, phoneNumber)
        }
        val callbackPending = PendingIntent.getBroadcast(
            context,
            (System.currentTimeMillis() and 0xFFFF).toInt(),
            callbackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_MISSED_CALL)
            .setSmallIcon(R.drawable.ic_call_missed)
            .setContentTitle("Missed call")
            .setContentText(displayTitle)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .apply {
                if (phoneNumber.isNotBlank()) {
                    addAction(R.drawable.ic_call, "Call back", callbackPending)
                }
            }
            .build()

        val id = MISSED_NOTIFICATION_BASE_ID + ((System.currentTimeMillis() % 500).toInt())
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    private fun actionPendingIntent(context: Context, requestCode: Int, action: String): PendingIntent {
        val intent = Intent(context, CallNotificationActionReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
