package com.swastik.dialer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class T9DialMatcherTest {
    private val contacts = listOf(
        ContactMatchCandidate(1L, "Swastik Moolya", "+91 99130 60237", isFavorite = true),
        ContactMatchCandidate(2L, "Mom", "9820012345"),
        ContactMatchCandidate(3L, "Rahul Office", "9811122233"),
    )

    @Test
    fun matchesT9DigitsAgainstContactNameAndRanksExactPrefixFirst() {
        // 792 -> S-W-A
        val matches = T9DialMatcher.search("792", contacts)
        assertEquals(1, matches.size)
        assertEquals("Swastik Moolya", matches.first().candidate.name)
    }

    @Test
    fun matchesWordInitialsAndLastTenPhoneDigits() {
        // 76 -> R-O (Rahul Office word initials)
        val initialMatches = T9DialMatcher.search("76", contacts)
        assertTrue(initialMatches.any { it.candidate.name == "Rahul Office" })

        val phoneMatches = T9DialMatcher.search("98200", contacts)
        assertEquals("Mom", phoneMatches.first().candidate.name)
    }

    @Test
    fun matchesTextQueriesCaseInsensitively() {
        val matches = T9DialMatcher.search("rah", contacts)
        assertEquals(1, matches.size)
        assertEquals("Rahul Office", matches.first().candidate.name)
    }
}
