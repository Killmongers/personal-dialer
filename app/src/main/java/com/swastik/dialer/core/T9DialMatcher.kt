package com.swastik.dialer.core

data class ContactMatchCandidate(
    val id: Long,
    val name: String,
    val phoneNumber: String,
    val typeLabel: String = "Mobile",
    val photoUri: String? = null,
    val isFavorite: Boolean = false,
    val timesContacted: Int = 0,
)

data class T9MatchResult(
    val candidate: ContactMatchCandidate,
    val score: Int,
)

/**
 * Matches keypad T9 digits (e.g. "792" -> "Swastik") and text queries against contacts.
 */
object T9DialMatcher {
    fun charToT9Digit(ch: Char): Char? {
        return when (ch.lowercaseChar()) {
            'a', 'b', 'c' -> '2'
            'd', 'e', 'f' -> '3'
            'g', 'h', 'i' -> '4'
            'j', 'k', 'l' -> '5'
            'm', 'n', 'o' -> '6'
            'p', 'q', 'r', 's' -> '7'
            't', 'u', 'v' -> '8'
            'w', 'x', 'y', 'z' -> '9'
            in '0'..'9' -> ch
            else -> null
        }
    }

    fun nameToT9(name: String): String {
        return buildString(name.length) {
            for (ch in name) {
                val digit = charToT9Digit(ch)
                if (digit != null) append(digit)
            }
        }
    }

    fun search(
        query: String,
        contacts: List<ContactMatchCandidate>,
        limit: Int = 15,
    ): List<T9MatchResult> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val digitsOnlyQuery = PhoneFormatter.normalizeDigits(trimmed)
        val hasLetters = trimmed.any { it.isLetter() }
        val results = ArrayList<T9MatchResult>()
        val seenKeys = HashSet<String>()

        for (contact in contacts) {
            val score = if (hasLetters) {
                scoreTextMatch(trimmed, contact)
            } else {
                scoreT9OrDigitMatch(digitsOnlyQuery.ifEmpty { trimmed }, contact)
            }
            if (score > 0) {
                val dedupeKey = "${contact.id}:${PhoneFormatter.normalizeDigits(contact.phoneNumber)}"
                if (seenKeys.add(dedupeKey)) {
                    results.add(T9MatchResult(contact, score))
                }
            }
        }

        return results
            .sortedWith(
                compareByDescending<T9MatchResult> { it.score }
                    .thenByDescending { it.candidate.isFavorite }
                    .thenByDescending { it.candidate.timesContacted }
                    .thenBy { it.candidate.name.lowercase() },
            )
            .take(limit)
    }

    private fun scoreTextMatch(query: String, contact: ContactMatchCandidate): Int {
        val lowerName = contact.name.lowercase()
        val lowerQuery = query.lowercase()
        val idx = lowerName.indexOf(lowerQuery)
        if (idx == 0) return 1000
        if (idx > 0 && lowerName[idx - 1] == ' ') return 850
        if (idx > 0) return 650

        val qDigits = PhoneFormatter.normalizeDigits(query)
        val pDigits = PhoneFormatter.normalizeDigits(contact.phoneNumber)
        if (qDigits.isNotEmpty() && pDigits.contains(qDigits)) return 500
        return 0
    }

    private fun scoreT9OrDigitMatch(queryDigits: String, contact: ContactMatchCandidate): Int {
        if (queryDigits.isEmpty()) return 0
        var best = 0

        // 1. Word-start and full-name T9 match
        val words = contact.name.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val fullNameT9 = nameToT9(contact.name)
        if (fullNameT9.startsWith(queryDigits)) {
            best = maxOf(best, 950)
        } else {
            val wordInitialsT9 = buildString {
                for (w in words) {
                    val first = w.firstNotNullOfOrNull { charToT9Digit(it) }
                    if (first != null) append(first)
                }
            }
            if (wordInitialsT9.startsWith(queryDigits)) {
                best = maxOf(best, 900)
            } else if (words.any { nameToT9(it).startsWith(queryDigits) }) {
                best = maxOf(best, 820)
            } else if (fullNameT9.contains(queryDigits)) {
                best = maxOf(best, 650)
            }
        }

        // 2. Phone number match
        val phoneDigits = PhoneFormatter.normalizeDigits(contact.phoneNumber)
        val tail10 = if (phoneDigits.length > 10) phoneDigits.takeLast(10) else phoneDigits
        if (phoneDigits == queryDigits || tail10 == queryDigits) {
            best = maxOf(best, 1000)
        } else if (phoneDigits.startsWith(queryDigits) || tail10.startsWith(queryDigits)) {
            best = maxOf(best, 880)
        } else if (phoneDigits.contains(queryDigits)) {
            best = maxOf(best, 720)
        }

        return best
    }
}
