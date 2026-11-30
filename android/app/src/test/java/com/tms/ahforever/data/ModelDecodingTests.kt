package com.tms.ahforever.data

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Decoding the live JSON */
class ModelDecodingTests {
    @Test fun currentMetaAndLists() {
        val s = Fixture.decode<Snapshot>("current.json")
        assertEquals("PvP · Alliance", s.meta.label)
        assertEquals(110, s.meta.house)
        assertEquals(64, s.meta.shardCount)
        assertEquals(s.items.size, s.meta.itemCount)
        assertEquals(Instant.ofEpochSecond(1_795_037_104), s.meta.updatedDate)
        assertEquals(232, s.flips.size)
        assertEquals(230, s.rare.size)
        assertEquals(147, s.writs.size)
    }

    @Test fun fixtureIsStillLearningPrices() {
        val s = Fixture.decode<Snapshot>("current.json")
        assertEquals(2, s.meta.snapshots)
        assertTrue(s.meta.isLearningPrices)
        assertTrue(s.deals.isEmpty())
        assertTrue(s.items.values.all { it.usual == null })
    }

    @Test fun itemPriceArray() {
        val s = Fixture.decode<Snapshot>("current.json")
        assertEquals(ItemPrice(min = 474_791.0, market = 484_484.0, quantity = 45, listingCount = 43, usual = null), s.items[12360])
    }

    @Test fun writsKeepNullPrices() {
        val writs = Fixture.decode<Snapshot>("current.json").writs
        assertEquals("Elixir of Ogre's Strength", writs.firstOrNull()?.name)
        assertEquals("Journeyman", writs.firstOrNull()?.tierName)
        assertEquals("Alchemy", writs.firstOrNull()?.professionName)
        assertEquals(12, writs.count { it.total == null })
        assertEquals(12, writs.count { it.itemPrice == null })
    }

    @Test fun itemCatalogEntries() {
        val items = Fixture.decode<ItemCatalog>("items.json")
        assertEquals(6644, items.size)
        val bar = items[12360]!!
        assertEquals("Arcanite Bar", bar.name)
        assertEquals(2, bar.quality)
        assertEquals(7, bar.classID)
        assertEquals(5000.0, bar.vendorSell, 0.0)
        assertEquals(134459, bar.iconFileID)
        assertNull(bar.bindType)
        assertEquals(150, items.values.count { it.bindType != null })
    }

    @Test fun catalogItemFallsBackForUnknownIDs() {
        val item = CatalogItem.of(id = 99, info = null)
        assertEquals("Item #99", item.name)
        assertEquals(1, item.quality)
        assertEquals("https://render.worldofwarcraft.com/forever-us/icons/56/134400.jpg", item.iconURL)
        assertEquals("https://www.wowhead.com/forever/item=99", item.wowheadURL)
    }

    @Test fun historyShardHoldsItem() {
        assertEquals(8, DataLoader.shard(12360, shardCount = 64))
        val shard = Fixture.decode<HistoryShard>("hist/8.json")
        val history = shard[12360]!!
        assertEquals(HistoryPoint(time = 498_620, min = 459_899.0, market = 494_484.0, quantity = 42), history.hourly.firstOrNull())
        assertEquals(2, history.hourly.size)
        assertEquals(HistoryPoint(time = 20_775, min = 459_899.0, market = 489_484.0, quantity = 45), history.daily.firstOrNull())
        assertEquals(100, Fixture.decode<HistoryShard>("hist/0.json").size)
    }

    @Test fun fractionalPricesDecode() {
        val json = """{"meta":{"updated":1,"built":2,"label":"x","region":"us","ruleset":1,"house":1,"listings":1,"units":1,"itemCount":1},"items":{"7":[12.34,15.5,3,2,20.25]},"deals":[{"id":7,"min":12.34,"usual":20.25,"qty":3,"cheap":[[12.34,3]]}]}"""
        val s = dataJson.decodeFromString<Snapshot>(json)
        assertEquals(12.34, s.items[7]?.min)
        assertEquals(20.25, s.items[7]?.usual)
        assertEquals(CheapListing(unitPrice = 12.34, quantity = 3), s.deals.firstOrNull()?.cheap?.firstOrNull())
        assertEquals(64, s.meta.shardCount)
        assertTrue(s.meta.isLearningPrices)
        assertTrue(s.flips.isEmpty())
    }

    @Test fun arraysRoundTrip() {
        val original = Fixture.decode<Snapshot>("current.json")
        val again = dataJson.decodeFromString<Snapshot>(dataJson.encodeToString(Snapshot.serializer(), original))
        assertEquals(original, again)
        val items = Fixture.decode<ItemCatalog>("items.json")
        assertEquals(items, dataJson.decodeFromString<ItemCatalog>(dataJson.encodeToString(items)))
    }

    @Test fun alertIsMetAtOrUnderItsPrice() {
        val alert = PriceAlert(id = 1, price = 100.0)
        assertTrue(alert.isMet(ItemPrice(min = 100.0, market = 1.0, quantity = 1, listingCount = 1, usual = null)))
        assertFalse(alert.isMet(ItemPrice(min = 101.0, market = 1.0, quantity = 1, listingCount = 1, usual = null)))
        assertFalse(alert.isMet(null))
    }

    @Test fun bundledFarmsSkipHordeAndUseOneZoneEach() {
        val farms = Fixture.farms()
        assertEquals(105, farms.size)
        val top = FarmCatalog.topFarms(farms)
        val zones = top.map { it.zone }
        val allSuit = top.all { it.suits("Alliance") }
        assertEquals(listOf("Silithus", "Eastern Plaguelands", "Un'Goro Crater"), zones)
        assertTrue(allSuit)
        val horde = Farm(id = "x", title = "T", category = "Raw Gold", level = 7, zone = "Z", faction = "Horde")
        assertFalse(horde.suits("Alliance"))
        assertTrue(horde.suits("Horde"))
        assertTrue(horde.suits(null))
        assertFalse(Farm(id = "y", title = "T", category = "C", zone = "Z", faction = "Skyborne race (starting zone)").suits(null))
        val hordeTop = FarmCatalog.topFarms(farms, faction = "Horde").all { it.suits("Horde") }
        assertTrue(hordeTop)
    }
}
