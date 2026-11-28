package com.swastik.dialer.ui

import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.TextView
import com.swastik.dialer.core.PhoneFormatter
import kotlin.math.abs

/**
 * Shared circular avatar renderer for contacts, recents, favorites, T9 search, and InCallActivity.
 */
object AvatarBinder {
    private val AVATAR_PALETTE = listOf(
        Pair(0xFFD3E3FD.toInt(), 0xFF041E49.toInt()), // Google Blue tint
        Pair(0xFFC4EED0.toInt(), 0xFF072711.toInt()), // Mint Green tint
        Pair(0xFFFFD8E4.toInt(), 0xFF31111D.toInt()), // Rose tint
        Pair(0xFFFFE0B2.toInt(), 0xFF4A2500.toInt()), // Warm Amber tint
        Pair(0xFFEADDFF.toInt(), 0xFF21005D.toInt()), // Lavender tint
        Pair(0xFFB2EBF2.toInt(), 0xFF00363D.toInt()), // Cyan tint
        Pair(0xFFFCDAD5.toInt(), 0xFF410E0B.toInt()), // Coral tint
    )

    private val CIRCLE_OUTLINE = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setOval(0, 0, view.width, view.height)
        }
    }

    fun bind(
        initialsView: TextView,
        photoView: ImageView,
        displayName: String?,
        phoneNumber: String,
        photoUri: String?,
    ) {
        val initials = PhoneFormatter.extractInitials(displayName, phoneNumber)
        val seed = abs((displayName ?: phoneNumber).hashCode())
        val (bgColor, fgColor) = AVATAR_PALETTE[seed % AVATAR_PALETTE.size]

        initialsView.text = initials
        initialsView.setTextColor(fgColor)
        initialsView.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(bgColor)
        }

        if (!photoUri.isNullOrBlank()) {
            photoView.outlineProvider = CIRCLE_OUTLINE
            photoView.clipToOutline = true
            try {
                photoView.setImageURI(Uri.parse(photoUri))
                if (photoView.drawable != null) {
                    photoView.visibility = View.VISIBLE
                    return
                }
            } catch (_: Exception) {
            }
        }
        photoView.setImageDrawable(null)
        photoView.visibility = View.GONE
        initialsView.setBackgroundColor(Color.TRANSPARENT)
        initialsView.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(bgColor)
        }
    }
}
