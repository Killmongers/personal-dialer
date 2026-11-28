package com.swastik.dialer.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure formatting and phone-number normalization utilities shared across UI, Telecom, and tests.
 */
object PhoneFormatter {
    fun normalizeDigits(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        return buildString(raw.length) {
            for (ch in raw) {
                if (ch.isDigit()) append(ch)
            }
        }
    }

    fun normalizeDialable(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val trimmed = raw.trim()
        return buildString(trimmed.length) {
            for ((idx, ch) in trimmed.withIndex()) {
                when {
                    ch.isDigit() || ch == '*' || ch == '#' -> append(ch)
                    ch == '+' && idx == 0 -> append(ch)
                }
            }
        }
    }

    fun isUssdCode(dialable: String): Boolean {
        val cleaned = normalizeDialable(dialable)
        return cleaned.startsWith("*") && cleaned.endsWith("#") && cleaned.length >= 3
    }

    fun phonesMatch(a: String?, b: String?): Boolean {
        val da = normalizeDigits(a)
        val db = normalizeDigits(b)
        if (da.isEmpty() || db.isEmpty()) return false
        if (da == db) return true
        return da.length >= 10 && db.length >= 10 && da.takeLast(10) == db.takeLast(10)
    }

    fun formatElapsedTimer(totalSeconds: Long): String {
        val safe = maxOf(0L, totalSeconds)
        val hours = safe / 3600L
        val minutes = (safe % 3600L) / 60L
        val seconds = safe % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatRelativeCallTime(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (timestampMs <= 0L) return ""
        val diffMs = nowMs - timestampMs
        if (diffMs < 60_000L && diffMs >= 0L) return "Just now"
        if (diffMs in 0L until 3_600_000L) {
            val mins = (diffMs / 60_000L).coerceAtLeast(1L)
            return "${mins}m ago"
        }
        val dayFmt = SimpleDateFormat("yyyyMMdd", Locale.US)
        val callDate = Date(timestampMs)
        val todayStr = dayFmt.format(Date(nowMs))
        val yesterdayStr = dayFmt.format(Date(nowMs - 86_400_000L))
        val targetStr = dayFmt.format(callDate)
        return when (targetStr) {
            todayStr -> SimpleDateFormat("h:mm a", Locale.US).format(callDate)
            yesterdayStr -> "Yesterday"
            else -> SimpleDateFormat("EEE, MMM d", Locale.US).format(callDate)
        }
    }

    fun extractInitials(displayName: String?, fallbackNumber: String = ""): String {
        val cleaned = displayName?.trim().orEmpty()
        if (cleaned.isNotEmpty() && cleaned.any { it.isLetter() }) {
            val parts = cleaned.split(Regex("\\s+")).filter { it.any { c -> c.isLetterOrDigit() } }
            val first = parts.firstOrNull()?.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()
            val second = if (parts.size > 1) {
                parts.last().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()
            } else {
                null
            }
            return buildString {
                if (first != null) append(first)
                if (second != null) append(second)
            }.ifEmpty { "#" }
        }
        val digits = normalizeDigits(fallbackNumber.ifEmpty { cleaned })
        return if (digits.isNotEmpty()) digits.last().toString() else "#"
    }
}
