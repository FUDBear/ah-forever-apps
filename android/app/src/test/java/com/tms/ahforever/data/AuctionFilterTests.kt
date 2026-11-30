package com.tms.ahforever.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Auction house filter */
class AuctionFilterTests {
    /** items.json rows: [name, quality, class, subclass, vendor, icon, required level, item level, slot, bind]. */
    private val catalog: ItemCatalog = dataJson.decodeFromString<ItemCatalog>(
        """
        {"1": ["Worn Axe", 0, 2, 0, 5, 1, 1, 2, "WEAPON", null],
         "2": ["Fiery War Axe", 3, 2, 1, 5000, 1, 30, 35, "TWOHWEAPON", 2],
         "3": ["Linen Cloth", 1, 7, 5, 13, 1, 0, 5, "NON_EQUIP", null],
         "4": ["Scalemail Boots", 1, 4, 3, 90, 1, 12, 17, "FEET", 2],
         "5": ["Scalemail Vest", 1, 4, 3, 120, 1, 12, 17, "CHEST", 2],
         "6": ["Robe of Power", 4, 4, 1, 9000, 1, 58, 64, "ROBE", 1],
         "7": ["Pattern: Red Linen Robe", 2, 9, 2, 50, 1, 0, 10, "NON_EQUIP", null],
         "8": ["Axe of the Deep Woods", 4, 2, 1, 20000, 1, 55, 62, "TWOHWEAPON", 1]}
        """
    )

    private val prices: Map<ItemID, ItemPrice> = mapOf(
        1 to ItemPrice(min = 10.0, market = 10.0, quantity = 3, listingCount = 3, usual = null),
        2 to ItemPrice(min = 900_000.0, market = 950_000.0, quantity = 1, listingCount = 1, usual = null),
        3 to ItemPrice(min = 40.0, market = 45.0, quantity = 400, listingCount = 30, usual = 50.0),
        4 to ItemPrice(min = 2_000.0, market = 2_000.0, quantity = 2, listingCount = 2, usual = null),
        5 to ItemPrice(min = 3_000.0, market = 3_000.0, quantity = 1, listingCount = 1, usual = null),
        6 to ItemPrice(min = 5_000_000.0, market = 5_000_000.0, quantity = 1, listingCount = 1, usual = null),
        7 to ItemPrice(min = 500.0, market = 500.0, quantity = 5, listingCount = 5, usual = null),
    )

    private fun ids(filter: AuctionFilter): List<ItemID> = filter.results(catalog = catalog, prices = prices).map { it.id }

    @Test fun nameSearchMatchesTheOldSearch() {
        var f = AuctionFilter(text = "axe").copy(listedOnly = false)
        assertEquals("names starting with the text first, then listed before unlisted, then by name", listOf(8, 2, 1), ids(f))
        f = f.copy(listedOnly = true)
        assertEquals("unlisted items left out, as on the auction house", listOf(2, 1), ids(f))
        assertTrue("one letter is too short", ids(AuctionFilter(text = "a")).isEmpty())
    }

    @Test fun browsingACategoryNeedsNoText() {
        var f = AuctionFilter()
        assertFalse(f.canSearch)
        f = f.choose(category = "Weapons")
        assertEquals(setOf(1, 2), ids(f).toSet())
        f = f.choose(category = "Weapons", sub = ItemCategory.named("Weapons")!!.subs[1].id)
        assertEquals("Two-Handed Axes", listOf(2), ids(f))
        f = f.choose(category = "Trade Goods")
        assertEquals(listOf(3), ids(f))
        f = f.choose(category = "Recipes")
        assertEquals(listOf(7), ids(f))
    }

    @Test fun armorNarrowsBySlotAndChestIncludesRobes() {
        var f = AuctionFilter(listedOnly = false)
        f = f.choose(category = "Armor")
        f = f.copy(slot = ArmorSlot.Chest)
        assertEquals(setOf(5, 6), ids(f).toSet())
        f = f.copy(slot = ArmorSlot.Feet)
        assertEquals(listOf(4), ids(f))
        f = f.choose(category = "Weapons")
        assertNull("slots only apply to armor", f.slot)
    }

    @Test fun levelAndRarityWorkLikeTheGame() {
        var f = AuctionFilter(minLevel = 10, maxLevel = 40)
        assertEquals(setOf(2, 4, 5), ids(f).toSet())
        f = AuctionFilter(minQuality = 3, listedOnly = false)
        assertEquals("Rare or better", setOf(2, 6, 8), ids(f).toSet())
    }

    @Test fun sortsWithUnlistedLast() {
        var f = AuctionFilter(text = "axe", listedOnly = false, sort = AuctionFilter.Sort.Price)
        assertEquals(listOf(1, 2, 8), ids(f))
        f = f.copy(descending = true)
        assertEquals("unlisted stays last either way", listOf(2, 1, 8), ids(f))
        f = f.copy(sort = AuctionFilter.Sort.Level, descending = false)
        assertEquals(listOf(1, 2, 8), ids(f))
        f = f.copy(sort = AuctionFilter.Sort.Name)
        assertEquals(listOf(8, 2, 1), ids(f))
    }

    @Test fun everyCategoryHasDistinctSubs() {
        for (category in ItemCategory.all) {
            assertEquals(category.name, category.subs.size, category.subs.map { it.id }.toSet().size)
        }
        assertEquals(2, AuctionFilter(minQuality = 2, listedOnly = false).extraCount)
    }
}
