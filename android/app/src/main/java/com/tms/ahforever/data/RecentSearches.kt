package com.tms.ahforever.data

import kotlinx.serialization.Required
import kotlinx.serialization.Serializable

/** The last few things typed into Search, newest first, so they can be run again with a tap. */
@Serializable
data class RecentSearches(
    @Required val terms: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = terms.isEmpty()

    /**
     * Puts `text` at the top. Searching the same thing again (in any letter case) moves it up
     * instead of listing it twice; anything too short to search is ignored.
     */
    fun add(text: String): RecentSearches {
        val term = text.trimmingWhitespacesAndNewlines()
        if (term.characterCount < Lists.minimumSearchLength) return this
        val kept = terms.filterNot { it.isSameIgnoringCase(term) }
        return RecentSearches(terms = (listOf(term) + kept).take(limit))
    }

    fun remove(term: String): RecentSearches = RecentSearches(terms = terms.filterNot { it == term })

    fun clear(): RecentSearches = RecentSearches()

    companion object {
        const val limit: Int = 8
    }
}
