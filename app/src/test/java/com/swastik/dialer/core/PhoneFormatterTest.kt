package com.swastik.dialer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneFormatterTest {
    @Test
    fun normalizeDialableKeepsLeadingPlusAndDtmfCharacters() {
        assertEquals("+919876543210", PhoneFormatter.normalizeDialable("  +91 98765-43210 "))
        assertEquals("*#06#", PhoneFormatter.normalizeDialable("*#06#"))
        assertEquals("1234", PhoneFormatter.normalizeDialable("12+34"))
    }

    @Test
    fun phonesMatchComparesLastTenDigitsAcrossCountryCodes() {
        assertTrue(PhoneFormatter.phonesMatch("+91 99130 60237", "09913060237"))
        assertTrue(PhoneFormatter.phonesMatch("9913060237", "+919913060237"))
        assertFalse(PhoneFormatter.phonesMatch("9913060237", "9913060238"))
    }

    @Test
    fun formatElapsedTimerFormatsMinutesAndHours() {
        assertEquals("00:05", PhoneFormatter.formatElapsedTimer(5))
        assertEquals("01:05", PhoneFormatter.formatElapsedTimer(65))
        assertEquals("1:01:05", PhoneFormatter.formatElapsedTimer(3665))
    }

    @Test
    fun extractInitialsHandlesNamesAndFallbackNumbers() {
        assertEquals("SM", PhoneFormatter.extractInitials("Swastik Moolya"))
        assertEquals("A", PhoneFormatter.extractInitials("Alice"))
        assertEquals("7", PhoneFormatter.extractInitials("", "+919913060237"))
    }
}
