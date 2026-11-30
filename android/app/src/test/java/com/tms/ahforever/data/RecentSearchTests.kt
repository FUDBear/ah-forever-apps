package com.tms.ahforever.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Recent searches */
class RecentSearchTests {
    @Test fun newestFirstWithoutRepeats() {
        var recent = RecentSearches()
        recent = recent.add("linen cloth")
        recent = recent.add("  Fishing Rack ")
        recent = recent.add("LINEN CLOTH")
        assertEquals("searching again moves it to the top, trimmed", listOf("LINEN CLOTH", "Fishing Rack"), recent.terms)
        recent = recent.add("a")
        recent = recent.add("   ")
        assertEquals("too short to search, so not kept", 2, recent.terms.size)
    }

    @Test fun keepsOnlyTheLastFew() {
        var recent = RecentSearches()
        for (n in 1..12) recent = recent.add("item $n")
        assertEquals(RecentSearches.limit, recent.terms.size)
        assertEquals("item 12", recent.terms.first())
        assertEquals("item 5", recent.terms.last())
        recent = recent.remove("item 12")
        assertEquals("item 11", recent.terms.first())
        recent = recent.clear()
        assertTrue(recent.isEmpty)
    }

    /** What the app saves reads back the same, in the shape the iPhone app saves it. */
    @Test fun savedBetweenLaunches() {
        val store = InMemoryKeyValueStore()
        store.putString("ahf.recent", dataJson.encodeToString(RecentSearches.serializer(), RecentSearches().add("fishing rack")))
        assertEquals("""{"terms":["fishing rack"]}""", store.getString("ahf.recent"))
        assertEquals(listOf("fishing rack"), dataJson.decodeFromString(RecentSearches.serializer(), store.getString("ahf.recent")!!).terms)

        val ledger = AlertLedger().arm(PriceAlert(id = 7, price = 100.0), currentPrice = ItemPrice(90.0, 90.0, 1, 1, null))
        assertEquals(ledger, dataJson.decodeFromString(AlertLedger.serializer(), dataJson.encodeToString(AlertLedger.serializer(), ledger)))
        val preferences = ListPreferences(profession = "TAILORING", hideBoP = true, rareFilter = RareFilter.New, flipSort = FlipSort.Each)
        val saved = dataJson.encodeToString(ListPreferences.serializer(), preferences)
        assertEquals("""{"profession":"TAILORING","hideBoP":true,"rareFilter":"new","flipSort":"each"}""", saved)
        assertEquals(preferences, dataJson.decodeFromString(ListPreferences.serializer(), saved))
        assertEquals("""{"discount":30.0,"dealProfit":1000.0,"flipProfit":100.0}""", dataJson.encodeToString(DealSettings.serializer(), DealSettings()))
        store.putString("ahf.recent", null)
        assertEquals(null, store.getString("ahf.recent"))
    }
}
