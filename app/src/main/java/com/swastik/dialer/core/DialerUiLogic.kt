package com.swastik.dialer.core

data class RecentSearchCandidate(
    val id: Long,
    val number: String,
    val displayName: String,
    val photoUri: String?,
)

/**
 * Pure JVM selection and search helpers shared between fragments, activities, and unit tests.
 */
object DialerUiLogic {
    fun selectFavoritesOrFrequents(
        contacts: List<ContactMatchCandidate>,
        recents: List<RecentSearchCandidate>,
        maxFrequents: Int = 12,
    ): List<ContactMatchCandidate> {
        val starred = contacts.filter { it.isFavorite }.distinctBy { it.id }
        if (starred.isNotEmpty()) return starred

        val byTimesContacted = contacts
            .filter { it.timesContacted > 0 }
            .sortedByDescending { it.timesContacted }
            .distinctBy { it.id }
            .take(maxFrequents)
        if (byTimesContacted.isNotEmpty()) return byTimesContacted

        if (contacts.isEmpty() || recents.isEmpty()) return emptyList()

        val counts = LinkedHashMap<Long, Int>()
        val byId = HashMap<Long, ContactMatchCandidate>()
        for (recent in recents) {
            if (recent.number.isBlank()) continue
            val matched = contacts.firstOrNull { PhoneFormatter.phonesMatch(it.phoneNumber, recent.number) }
                ?: continue
            byId[matched.id] = matched
            counts[matched.id] = (counts[matched.id] ?: 0) + 1
        }
        return counts.entries
            .sortedByDescending { it.value }
            .take(maxFrequents.coerceAtMost(9))
            .mapNotNull { byId[it.key] }
    }

    fun searchContactsAndRecents(
        query: String,
        contacts: List<ContactMatchCandidate>,
        recents: List<RecentSearchCandidate>,
        contactLimit: Int = 40,
        recentLimit: Int = 10,
    ): List<ContactMatchCandidate> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()

        val contactMatches = T9DialMatcher.search(q, contacts, limit = contactLimit).map { it.candidate }
        val knownNumbers = contactMatches
            .mapNotNull { PhoneFormatter.normalizeDigits(it.phoneNumber).takeLast(10).ifEmpty { null } }
            .toHashSet()

        val recentUnknownMatches = ArrayList<ContactMatchCandidate>()
        val seenUnknown = HashSet<String>()
        val qDigits = PhoneFormatter.normalizeDigits(q)
        val qLower = q.lowercase()

        for (recent in recents) {
            val tail = PhoneFormatter.normalizeDigits(recent.number).takeLast(10)
            if (tail.isEmpty() || knownNumbers.contains(tail) || !seenUnknown.add(tail)) continue
            val matchesDigits = qDigits.isNotEmpty() && PhoneFormatter.normalizeDigits(recent.number).contains(qDigits)
            val matchesName = recent.displayName.lowercase().contains(qLower)
            if (matchesDigits || matchesName) {
                recentUnknownMatches.add(
                    ContactMatchCandidate(
                        id = -recent.id.coerceAtLeast(1L),
                        name = recent.displayName,
                        phoneNumber = recent.number,
                        typeLabel = "Recent",
                        photoUri = recent.photoUri,
                    ),
                )
            }
            if (recentUnknownMatches.size >= recentLimit) break
        }

        return contactMatches + recentUnknownMatches
    }
}
