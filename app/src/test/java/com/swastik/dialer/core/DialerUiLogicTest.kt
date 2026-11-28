package com.swastik.dialer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DialerUiLogicTest {
    private val alice = ContactMatchCandidate(1L, "Alice", "+919876543210", isFavorite = true, timesContacted = 1)
    private val bob = ContactMatchCandidate(2L, "Bob", "+919111222333", isFavorite = false, timesContacted = 0)
    private val papa = ContactMatchCandidate(3L, "Papa", "+919913060237", isFavorite = false, timesContacted = 0)

    @Test
    fun selectFavoritesReturnsStarredWhenPresent() {
        val result = DialerUiLogic.selectFavoritesOrFrequents(listOf(alice, bob, papa), emptyList())
        assertEquals(listOf(alice), result)
    }

    @Test
    fun selectFavoritesFallsBackToRecentsFrequencyWhenNoStarOrTimesContacted() {
        val unstarred = listOf(alice.copy(isFavorite = false, timesContacted = 0), bob, papa)
        val recents = listOf(
            RecentSearchCandidate(10L, "09913060237", "Papa", null),
            RecentSearchCandidate(11L, "+919913060237", "Papa", null),
            RecentSearchCandidate(12L, "+919111222333", "Bob", null),
        )
        val result = DialerUiLogic.selectFavoritesOrFrequents(unstarred, recents)
        assertEquals(listOf(papa, bob), result)
    }

    @Test
    fun searchContactsAndRecentsMergesUnknownRecentsWithoutDuplicatingContacts() {
        val recents = listOf(
            RecentSearchCandidate(20L, "+919876543210", "Alice", null), // duplicates saved contact Alice
            RecentSearchCandidate(21L, "+917713532156", "+917713532156", null),
            RecentSearchCandidate(22L, "+917713532156", "+917713532156", null), // duplicate unknown number
        )

        val digitSearch = DialerUiLogic.searchContactsAndRecents("7713", listOf(alice, bob), recents)
        assertEquals(1, digitSearch.size)
        assertEquals("+917713532156", digitSearch[0].phoneNumber)
        assertEquals("Recent", digitSearch[0].typeLabel)

        val savedSearch = DialerUiLogic.searchContactsAndRecents("9876", listOf(alice, bob), recents)
        assertEquals(1, savedSearch.size)
        assertEquals("Alice", savedSearch[0].name)
        assertTrue(savedSearch[0].id > 0L)
    }
}
