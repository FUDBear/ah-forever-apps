package com.tms.ahforever.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun info(name: String): ItemInfo =
    dataJson.decodeFromString<ItemInfo>("""["$name",1,7,0,0,1,0,1,"NON_EQUIP",null]""")

private fun price(min: Copper = 100.0, quantity: Int = 1): ItemPrice =
    ItemPrice(min = min, market = min, quantity = quantity, listingCount = 1, usual = null)

private fun writ(id: Int, prof: String = "ALCHEMY", rep: Int = 100, total: Copper? = 1000.0, bop: Boolean = false): Writ =
    Writ(id = id, item = 1, count = 1, name = "W", tier = "J", rep = rep, prof = prof, npc = null, zone = null,
         writPrice = 1.0, writQty = 1, itemPrice = total, itemQty = 1, bop = bop, total = total)

/** Search */
class SearchTests {
    @Test fun startsWithThenListedThenName() {
        val catalog: ItemCatalog = mapOf(1 to info("Iron Bar"), 2 to info("Bar Stool"), 3 to info("Copper Bar"),
                                         4 to info("Barrel"), 5 to info("Tin Bar"))
        val hits = Lists.search("bar", catalog = catalog, prices = mapOf(2 to price(), 1 to price()))
        val ids = hits.map { it.id }
        // Listed starts-with, unlisted starts-with, listed contains, unlisted contains.
        assertEquals(listOf(2, 4, 1, 3, 5), ids)
    }

    @Test fun ignoresCaseAndNeedsTwoLetters() {
        val catalog: ItemCatalog = mapOf(1 to info("Arcanite Bar"))
        assertEquals(1, Lists.search("ARCA", catalog = catalog, prices = emptyMap()).size)
        assertTrue(Lists.search(" a ", catalog = catalog, prices = emptyMap()).isEmpty())
    }

    @Test fun findsArcaniteInTheLiveCatalog() {
        val catalog = Fixture.decode<ItemCatalog>("items.json")
        val prices = Fixture.decode<Snapshot>("current.json").items
        val hits = Lists.search("arcanite b", catalog = catalog, prices = prices)
        assertEquals(12360, hits.firstOrNull()?.id)
    }
}

/** More lists */
class MoreListTests {
    private fun flip(id: Int, min: Copper, sell: Copper, profit: Copper): Flip =
        Flip(id = id, min = min, sell = sell, units = 1, cost = min, profit = profit, qty = 1)

    @Test fun itemsWithNoNameAreLeftOutOnceTheCatalogHasLoaded() {
        val flips = listOf(flip(1, min = 100.0, sell = 110.0, profit = 500.0), flip(284_282, min = 100.0, sell = 200.0, profit = 150.0))
        val catalog: ItemCatalog = mapOf(1 to info("Iron Bar"))
        assertEquals(listOf(1), Lists.named(flips, catalog) { it.id }.map { it.id })
        assertEquals(listOf(1), Lists.named(listOf(writ(1), writ(284_282)), catalog) { it.id }.map { it.id })
        // Before the catalog arrives nothing has a name yet, so nothing is hidden.
        assertEquals(listOf(1, 284_282), Lists.named(flips, emptyMap()) { it.id }.map { it.id })
    }

    @Test fun flipsSortAndFilter() {
        val flips = listOf(flip(1, min = 100.0, sell = 110.0, profit = 500.0), flip(2, min = 100.0, sell = 200.0, profit = 150.0),
                           flip(3, min = 100.0, sell = 999.0, profit = 50.0))
        val byProfit = Lists.flips(flips, settings = DealSettings(), sort = FlipSort.Profit).map { it.id }
        val byEach = Lists.flips(flips, settings = DealSettings(), sort = FlipSort.Each).map { it.id }
        assertEquals(listOf(1, 2), byProfit)
        assertEquals(listOf(2, 1), byEach)
    }

    @Test fun rareFiltersAndOrder() {
        val rare = listOf(RareFind(id = 1, min = 5.0, qty = 2, q = 2, why = "Recipe, only 2 up"),
                          RareFind(id = 2, min = 9.0, qty = 1, q = 4, why = "Epic"),
                          RareFind(id = 3, min = 1.0, qty = 1, q = 4, why = "First time seen"),
                          RareFind(id = 4, min = 1.0, qty = 1, q = 3, why = "Back after 30 days"))
        fun ids(filter: RareFilter): List<Int> = Lists.rare(rare, filter = filter).map { it.id }
        assertEquals(listOf(2, 3, 4, 1), ids(RareFilter.All))
        assertEquals(listOf(2, 3), ids(RareFilter.Epic))
        assertEquals(listOf(1), ids(RareFilter.Recipe))
        assertEquals(listOf(3, 4), ids(RareFilter.New))
    }

    @Test fun writsSortByCostPerRepAndFilter() {
        val writs = listOf(writ(1, rep = 100, total = 1000.0), writ(2, prof = "ALCHEMY,TAILORING", rep = 200, total = 1000.0),
                           writ(3, total = null), writ(4, prof = "TAILORING", rep = 100, total = 500.0, bop = true))
        assertEquals(listOf("ALCHEMY", "TAILORING"), Lists.professions(writs))
        val all = Lists.writs(writs, profession = ListPreferences.allProfessions, hideBoP = false)
        val allIDs = all.map { it.id }
        assertEquals(listOf(2, 4, 1, 3), allIDs)
        assertEquals(500.0, all[0].costPer100Rep)
        assertNull(all[3].costPer100Rep)
        val tailoring = Lists.writs(writs, profession = "TAILORING", hideBoP = true).map { it.id }
        assertEquals(listOf(2), tailoring)
    }

    @Test fun liveWritsPriceLast() {
        val writs = Fixture.decode<Snapshot>("current.json").writs
        val rows = Lists.writs(writs, profession = ListPreferences.allProfessions, hideBoP = false)
        assertEquals(writs.size, rows.size)
        assertTrue(rows.takeLast(12).all { it.costPer100Rep == null })
    }

    @Test fun metAlertsComeFirstAndKeepOrder() {
        val alerts = listOf(PriceAlert(id = 1, price = 50.0), PriceAlert(id = 2, price = 500.0),
                            PriceAlert(id = 3, price = 50.0), PriceAlert(id = 4, price = 900.0))
        val rows = Lists.alerts(alerts, prices = mapOf(1 to price(100.0), 2 to price(100.0), 4 to price(100.0)))
        val ids = rows.map { it.id }
        assertEquals(listOf(2, 4, 1, 3), ids)
        assertTrue(rows[0].isMet)
        assertFalse(rows[3].isMet)
    }

    @Test fun watchedItemsKeepTheOrderTheyWereAdded() {
        val rows = Lists.watch(listOf(3, 1, 2), prices = mapOf(1 to price(100.0)))
        assertEquals(listOf(3, 1, 2), rows.map { it.id })
        assertEquals(100.0, rows[1].price?.min)
        assertNull("not listed right now", rows[0].price)
    }

    @Test fun pricesAreTypedAsGoldSilverAndCopper() {
        assertEquals("1", CoinAmount.of(12_345.0).gold)
        assertEquals("23", CoinAmount.of(12_345.0).silver)
        assertEquals("45", CoinAmount.of(12_345.0).copper)
        assertEquals("5 copper is not 0.0005 gold", CoinAmount(copper = "5"), CoinAmount.of(5.0))
        assertEquals(CoinAmount(), CoinAmount.of(null))
        val typed = CoinAmount().copy(gold = "2").copy(copper = "7")
        assertEquals("a blank box is none of that coin", 20_007.0, typed.total, 0.0)
        assertEquals(typed, CoinAmount.of(typed.total))
        assertEquals("digits only, two for silver and copper", "12", CoinAmount.cleaned("1a2.3", digits = 2))
        val s = DealSettings.parsed(discount = "40", dealProfit = 1_050.0, flipProfit = 0.0)
        assertEquals(40.0, s.discount, 0.0)
        assertEquals(1_050.0, s.dealProfit, 0.0)
        assertEquals(0.0, s.flipProfit, 0.0)
    }

    @Test fun settingsFormLimits() {
        val s = DealSettings.parsed(discount = "200", dealProfitGold = "1,5", flipProfitGold = "-3")
        assertEquals(DealSettings(discount = 90.0, dealProfit = 15_000.0, flipProfit = 0.0), s)
        val blank = DealSettings.parsed(discount = "", dealProfitGold = "", flipProfitGold = "")
        assertEquals(DealSettings(), blank)
        assertEquals(5.0, DealSettings.parsed(discount = "1", dealProfitGold = "0", flipProfitGold = "0").discount, 0.0)
    }
}

/** Farms */
class FarmTests {
    private fun index(): LootIndex =
        LootIndex(catalog = Fixture.decode<ItemCatalog>("items.json"), prices = Fixture.decode<Snapshot>("current.json").items)

    private fun farm(items: List<String>): Farm =
        Farm(id = "x", title = "T", category = "C", zone = "Z", faction = null,
             items = items.map { FarmItem(name = it, vendor = null) })

    @Test fun purposeSaysWhatTheFarmIsAndWhatItPays() {
        val scorpions = farm(items = emptyList()).copy(category = "Raw Gold + Skinning",
            mobs = listOf(FarmMob(name = "scorpions lvl 54-55", inferred = false), FarmMob(name = "Stonelash Scorpid", inferred = true)))
        assertEquals(listOf("Target: Scorpions.",
            "What you get: coin and loot that sells straight to a vendor and leather from skinning the kills."),
            FarmPurpose.sentences(scorpions))
        assertEquals(listOf("What you get: felcloth, a high-level tailoring cloth."),
            FarmPurpose.sentences(farm(items = emptyList()).copy(category = "CLOTH/FELCLOTH")))
        assertEquals(listOf("A gathering route: follow the path below and pick up every node on the way.",
            "What you get: ore from the veins nearby and herbs."),
            FarmPurpose.sentences(farm(items = emptyList()).copy(category = "Gathering route (Herbalism/Mining)")))
        assertEquals(emptyList<String>(), FarmPurpose.sentences(farm(items = emptyList()).copy(category = "MISC")))
    }

    @Test fun bestSellerIsTheDearestListedDrop() {
        assertEquals("Worth the most right now: Rugged Leather, at 17s 20c on the auction house.",
            FarmPurpose.bestSeller(listOf("Rugged Leather" to 1720.0, "Huge Venom Sac" to 1500.0)))
        assertEquals(null, FarmPurpose.bestSeller(emptyList()))
    }

    @Test fun bestFarmsRankByGoldPerHourOnePerZone() {
        val file = dataJson.decodeFromString(FarmDropFile.serializer(),
            """{"note":"n","killsPerHour":100,"farms":{"a":{"mobs":[1],"coin":100,"rest":0,"drops":[[1,1,10]]},
               "b":{"mobs":[1],"coin":300,"rest":0,"drops":[]},"c":{"mobs":[1],"coin":200,"rest":0,"drops":[]},
               "h":{"mobs":[1],"coin":900,"rest":0,"drops":[]}}}""")
        val farms = listOf(
            Farm(id = "a", title = "T", category = "Cloth", level = 10, zone = "One", faction = "Both"),
            Farm(id = "b", title = "T", category = "Raw Gold", level = 20, zone = "One", faction = "Both"),
            Farm(id = "c", title = "T", category = "Raw Gold", level = 30, zone = "Two", faction = "Both"),
            Farm(id = "h", title = "T", category = "Raw Gold", level = 40, zone = "Three", faction = "Horde"),
            // No drop table, so it can't be ranked by gold.
            Farm(id = "n", title = "T", category = "Raw Gold", level = 60, zone = "Four", faction = "Both"),
        )
        // Nothing on the auction house: coin decides, and the second farm in a zone is left out.
        val plain = FarmCatalog.bestFarms(farms, file) { null }
        assertEquals(listOf("b", "c"), plain.map { it.id })
        assertEquals(listOf(30_000.0, 20_000.0), plain.map { it.perHour })
        // A drop that sells well lifts its farm past the one next to it.
        val priced = FarmCatalog.bestFarms(farms, file) { if (it == 1) 2_000.0 else null }
        assertEquals(listOf("a", "c"), priced.map { it.id })
        assertEquals(200_000.0, priced.first().perHour)
        assertEquals(listOf("h", "b", "c"), FarmCatalog.bestFarms(farms, file, faction = "Horde") { null }.map { it.id })
        // Before prices load the list goes by level and shows no figures.
        val waiting = FarmCatalog.bestFarms(farms, file, price = null)
        assertEquals(listOf("n", "c", "b"), waiting.map { it.id })
        assertTrue(waiting.all { it.perHour == null })
    }

    @Test fun aSwitchedOffFarmIsLeftOutWithItsDropTable() {
        val rest = """"areas":[],"mobs":[],"items":[],"professions":[]"""
        val farms = """{"farms":[{"id":"a","title":"A","category":"Raw Gold","zone":"One","rowArt":"farm-row-bat","zoneArt":null,$rest},
            {"id":"b","title":"B","category":"Raw Gold","zone":"Two",$rest},{"id":"c","title":"C","category":"Raw Gold","zone":"Three",$rest}]}"""
        val drops = """{"killsPerHour":120,"farms":{"a":{"mobs":[1],"coin":1,"rest":0,"drops":[]},"b":{"mobs":[1],"coin":2,"rest":0,"drops":[]}}}"""
        val feed = FarmFeed(farms, drops, mapOf("a" to true, "b" to false), "https://example.com/art", 3)
        val shown = feed.resolved()
        // "b" is switched off; "c" has no switch, which means on.
        assertEquals(listOf("a", "c"), shown.farms.map { it.id })
        assertEquals("farm-row-bat", shown.farms.first().rowArt)
        assertNull(shown.farms.first().zoneArt)
        assertEquals(setOf("a"), shown.drops?.farms?.keys)
        assertEquals("https://example.com/art/app/", shown.artFolder)
        // A drop table that can't be read only costs the estimates; a list that can't be read is refused.
        assertNull(feed.copy(drops = "not json").resolved().drops)
        assertTrue(runCatching { feed.copy(farms = "not json").resolved() }.isFailure)
        // The kept copy reads back as it was saved.
        val file = java.io.File.createTempFile("farm-feed", ".json")
        try {
            val cache = FarmFeedCache(file)
            cache.save(feed)
            assertEquals(feed, cache.load())
        } finally {
            file.delete()
        }
    }

    @Test fun farmsFromOtherSourcesFindTheirPicturesAndEstimates() {
        val farms = Fixture.farms()
        val drops = Fixture.farmDrops()
        // A guide farm is named after its zone and page; the others take the picture of the zone they name.
        assertEquals("farm-zone-un-goro-crater", farms.first { it.id == "un-goro-crater-p73" }.zoneArt)
        val gliders = farms.first { it.id == "tanaris-surf-gliders" }
        assertEquals("farm-zone-tanaris", gliders.zoneArt)
        assertEquals("farm-row-turtle", gliders.rowArt)
        assertEquals(listOf("Skinning"), gliders.professionNames)
        assertTrue(gliders.id in drops.farms)
        val run = farms.first { it.id == "blackrock-depths-pickpocket-run" }
        assertEquals("farm-zone-blackrock-depths", run.zoneArt)
        // A dungeon run has no steady pace of kills, so no estimate.
        assertFalse(run.id in drops.farms)
        val named = farms.filter { !Regex("-p\\d+$").containsMatchIn(it.id) }
        assertEquals(14, named.size)
        assertTrue(named.all { it.rowArt != null })
    }

    @Test fun aDropOnlyCountsAtAPriceItSellsFor() {
        // One seller asking 2g with no sale on record proves nothing.
        assertEquals(null, FarmEarnings.sellPrice(ItemPrice(20_000.0, 20_000.0, 12, 1, null)))
        assertEquals(600.0, FarmEarnings.sellPrice(ItemPrice(600.0, 650.0, 9_000, 10, null)))
        // With sales on record, the cheapest listing is held to what the item usually sold for.
        assertEquals(7_945.0, FarmEarnings.sellPrice(ItemPrice(17_820.0, 19_992.0, 271, 54, 7_945.0)))
        assertEquals(1_400.0, FarmEarnings.sellPrice(ItemPrice(1_400.0, 1_400.0, 8, 3, 1_500.0)))
        assertEquals(null, FarmEarnings.sellPrice(null))
    }

    @Test fun goldPerHourAddsCoinDropsAndSkins() {
        val file = dataJson.decodeFromString(FarmDropFile.serializer(),
            """{"note":"n","killsPerHour":120,"farms":{"x":{"mobs":[1],"coin":100,"rest":50,"drops":[[1,0.5,200],[2,0.1,1000]],
               "skin":[[3,0.4,500]],"skinRest":10,"rare":[[9,0.0075],[8,0.001]]}}}""")
        val drops = file.farms.getValue("x")
        // Item 1 sells for more on the auction house (400 less the cut), item 2 for more at a vendor.
        val prices = mapOf(1 to 400.0, 2 to 500.0, 3 to 1000.0, 9 to 2_500_000.0, 8 to 10_000.0)
        val perKill = 100 + 50 + 190 + 100.0
        assertEquals(perKill * 120, FarmEarnings.perHour(drops, skins = false, killsPerHour = 120.0) { prices[it] }, 0.001)
        assertEquals((perKill + 10 + 380) * 120, FarmEarnings.perHour(drops, skins = true, killsPerHour = 120.0) { prices[it] }, 0.001)
        // With nothing listed, every drop falls back to its vendor price.
        assertEquals(42_000.0, FarmEarnings.perHour(drops, skins = false, killsPerHour = 120.0) { null }, 0.001)
        assertEquals(RareRecipe(item = 9, oneIn = 133, price = 2_500_000.0), FarmEarnings.rareFind(drops) { prices[it] })
        assertEquals(null, FarmEarnings.rareFind(drops) { null })
        // A recipe that sells for under 5g isn't worth a line of its own.
        assertEquals(null, FarmEarnings.rareFind(drops) { if (it == 8) 10_000.0 else null })
        assertEquals(410_000.0, FarmEarnings.rounded(413_700.0), 0.001)
        assertEquals(5_000.0, FarmEarnings.rounded(4_960.0), 0.001)
    }

    @Test fun lootNamesResolveToItems() {
        val rows = FarmLoot.rows(farm(items = listOf("cloth (Linen Cloth)", "Wool Cloth / Silk Cloth", "grey items", "Linen Cloth")),
                                 index = index())
        val matched = rows.mapNotNull { it.itemID }.size
        val names = rows.map { it.name }
        assertEquals(3, matched)
        assertEquals(listOf("Cloth", "Wool Cloth", "Silk Cloth", "Grey items"), names)
        assertNull(rows.lastOrNull()?.itemID)
    }

    @Test fun mostBundledLootHasAnItem() {
        val index = index()
        val rows = Fixture.farms().flatMap { FarmLoot.rows(it, index = index) }
        val matched = rows.count { it.itemID != null }
        assertTrue(matched >= 130)
        assertTrue(rows.size > matched)
    }

    @Test fun sectionsKeepEveryFarm() {
        val farms = Fixture.farms()
        for (grouping in listOf(FarmGrouping.Zone, FarmGrouping.Level)) {
            val total = FarmCatalog.sections(farms, grouping).sumOf { it.farms.size }
            assertEquals(farms.size, total)
        }
        val levels = FarmCatalog.sections(farms, FarmGrouping.Level).map { it.title }
        assertEquals("Level 1–19", levels.firstOrNull())
        assertEquals("Any level", levels.lastOrNull())
        val professions = FarmCatalog.sections(farms, FarmGrouping.Profession).map { it.title }
        assertTrue(professions.contains("Skinning"))
        assertFalse(professions.contains("Skinning (Optional)"))
        assertEquals("No profession needed", professions.lastOrNull())
    }

    @Test fun routesAndMissingCoordinatesDecode() {
        val farms = Fixture.farms()
        assertEquals(4, farms.count { it.route != null })
        assertEquals(1, farms.count { it.drawableRoutes.isNotEmpty() })
        assertEquals(17, farms.flatMap { it.areas }.count { it.point == null })
    }

    @Test fun mapLabelIsShortAndReadable() {
        var f = farm(items = emptyList())
        f = f.copy(mobs = listOf(FarmMob(name = "scorpions lvl 54-55", inferred = false)))
        assertEquals("Scorpions", f.mapLabel)
        f = f.copy(mobs = listOf(FarmMob(name = "Plaguebat", inferred = true)))
        assertEquals("T", f.mapLabel)
    }
}

/** Farm places */
class FarmPlaceTests {
    @Test fun spotsReadAsRoughCoordinatesWithTheGuidesWords() {
        val farms = Fixture.farms()
        val silithus = farms.first { it.id == "silithus-p75" }
        assertEquals(listOf("Around 33, 32", "Around 57, 32"), silithus.places.map { it.coordinatesLabel })
        assertEquals("scorpion spawns west/north-west of Cenarion Hold", silithus.places.first().desc)
        // A guessed position says so; a spot that was never placed shows its words alone.
        val guess = farms.flatMap { it.places }.first { it.isGuess }
        assertTrue(guess.coordinatesLabel!!.endsWith("(a guess)"))
        val unplaced = farms.first { it.id == "loch-modan-darkshore-the-barrens-north-duskwood-p42" }
        assertEquals(FarmPlace(coordinates = null, isGuess = false, desc = "Loch Modan (Alliance, 13+)"), unplaced.places.first())
        assertTrue(farms.all { it.places.isNotEmpty() })
    }

    @Test fun onlyTheBestFarmsHaveAPictureOfWhatTheyHunt() {
        val farms = Fixture.farms()
        val best = FarmCatalog.topFarms(farms)
        assertEquals(listOf("mob-scorpion", "mob-bat", "mob-raptor"), best.map { it.mobArtName })
        assertEquals(3, farms.count { it.mobArtName != null })
    }

    @Test fun gatheringRoutesReadAsCoordinatesInOrder() {
        val farms = Fixture.farms()
        val routes = farms.first { it.id == "silithus-p141" }.routeLines
        assertEquals(listOf("Herbalism route", "Mining route"), routes.map { it.title })
        assertTrue(routes.last().path.startsWith("22, 25 → 50, 22 → 80, 40"))
        // Routes the data left empty aren't listed.
        assertTrue(farms.first { it.id == "winterspring-p142" }.routeLines.isEmpty())
    }
}
