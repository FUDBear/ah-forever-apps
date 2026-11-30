package com.tms.ahforever.data

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Houses by region */
class HouseRegionTests {
    private fun list(json: String): HouseList = dataJson.decodeFromString<HouseList>(json)

    private val multi = """
    {"region": "us", "legacy": "pvp-alliance",
     "regions": [{"key": "us", "name": "Americas & Oceania", "short": "US"}, {"key": "eu", "name": "Europe", "short": "EU"},
                 {"key": "kr", "name": "Korea", "short": "KR"}, {"key": "tw", "name": "Taiwan", "short": "TW"}],
     "rulesets": [{"key": "pvp", "name": "PvP", "confirmed": false}, {"key": "rp1", "name": "Roleplay market 1", "confirmed": false}],
     "houses": [
       {"key": "pvp-alliance", "region": "us", "ruleset": "pvp", "rulesetName": "PvP", "faction": "Alliance", "house": 110, "label": "PvP · Alliance", "confirmed": false},
       {"key": "rp1-horde", "region": "us", "ruleset": "rp1", "rulesetName": "Roleplay market 1", "faction": "Horde", "house": 120, "label": "Roleplay market 1 · Horde", "confirmed": false},
       {"key": "eu-pvp-alliance", "region": "eu", "ruleset": "pvp", "rulesetName": "PvP", "faction": "Alliance", "house": 110, "label": "PvP · Alliance", "confirmed": false},
       {"key": "kr-pvp-horde", "region": "kr", "ruleset": "pvp", "rulesetName": "PvP", "faction": "Horde", "house": 113, "label": "PvP · Horde", "confirmed": false}]}
    """

    @Test fun eachRegionShowsOnlyItsOwnHouses() {
        val l = list(multi)
        assertEquals("Taiwan has no houses in this list", listOf("us", "eu", "kr"), l.availableRegions.map { it.key })
        val pvp = l.rulesets[0]
        val rp1 = l.rulesets[1]
        assertEquals(listOf("pvp-alliance"), l.houses(pvp).map { it.key })
        assertEquals(listOf("eu-pvp-alliance"), l.houses(pvp, region = "eu").map { it.key })
        assertTrue("Korea has no Roleplay market", l.houses(rp1, region = "kr").isEmpty())
        assertEquals("EU · PvP · Alliance", l.displayLabel(l.house("eu-pvp-alliance")!!))
        assertEquals("PvP · Alliance", l.displayLabel(l.house("pvp-alliance")!!))
    }

    @Test fun pickerOpensOnTheChosenHouseElseThePhonesRegion() {
        val l = list(multi)
        assertEquals("kr", l.startingRegion(selected = l.house("kr-pvp-horde")))
        assertEquals("eu", l.startingRegion(selected = null, locale = Locale.forLanguageTag("de-DE")))
        assertEquals("us", l.startingRegion(selected = null, locale = Locale.forLanguageTag("en-AU")))
        assertEquals("no Taiwan houses here, so the first region", "us", l.startingRegion(selected = null, locale = Locale.forLanguageTag("zh-TW")))
        assertEquals("tw", HouseList.regionFor("TW"))
        assertEquals("eu", HouseList.regionFor("GB"))
        assertEquals("us", HouseList.regionFor(null))
    }

    @Test fun housesFromBeforeRegionsAreUS() {
        val l = list("""
        {"region": "us", "rulesets": [{"key": "pvp", "name": "PvP", "confirmed": false}],
         "houses": [{"key": "pvp-horde", "ruleset": "pvp", "rulesetName": "PvP", "faction": "Horde", "house": 113, "label": "PvP · Horde", "confirmed": false}]}
        """)
        assertEquals(listOf(HouseList.Region.us), l.availableRegions)
        assertEquals(1, l.houses(l.rulesets[0]).size)
        assertEquals("PvP · Horde", l.displayLabel(l.houses[0]))
    }

    @Test fun snapshotLabelsNameTheRegionOutsideTheUS() {
        var meta = Snapshot.Meta(updated = 0.0, built = 0.0, label = "Normal · Horde", region = "eu", ruleset = "Normal", house = 114,
                                 listings = 1, units = 1, itemCount = 1)
        assertEquals("EU · Normal · Horde", meta.displayLabel)
        meta = meta.copy(region = "us")
        assertEquals("Normal · Horde", meta.displayLabel)
    }
}
