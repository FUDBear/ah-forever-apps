package com.tms.ahforever.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Answers with whatever the test hands it, and remembers what it was asked. */
private class FakeEngine(var reply: String, var source: AISource? = AISource.Device) : AIEngine {
    var failure: Exception? = null
    val prompts = ArrayList<String>()
    val routes = ArrayList<AIRoute>()
    override val hasDeviceModel = true

    override suspend fun answer(prompt: String, instructions: String, route: AIRoute): AIAnswer {
        prompts.add(prompt)
        routes.add(route)
        failure?.let { throw it }
        return AIAnswer(text = reply, source = source)
    }
}

private fun info(name: String, quality: Int = 1, classID: Int = 7, subclassID: Int = 0, level: Int = 1, slot: String = "NON_EQUIP",
                 vendor: Int = 0): ItemInfo =
    dataJson.decodeFromString<ItemInfo>("""["$name",$quality,$classID,$subclassID,$vendor,1,$level,1,"$slot",null]""")

private fun price(min: Copper, quantity: Int = 5, usual: Copper? = null): ItemPrice =
    ItemPrice(min = min, market = min, quantity = quantity, listingCount = 2, usual = usual)

private fun assertUnreadable(block: () -> Unit) {
    try {
        block()
        fail("expected the answer to be unreadable")
    } catch (error: MarketAIError) {
        assertSame(MarketAIError.Unreadable, error)
    }
}

/** Cloud model names */
class CloudModelTests {
    @Test fun aRemoteNameReplacesTheBuiltInOneOnlyWhenItLooksLikeAModel() {
        assertEquals("gemini-3.5-flash-lite", CloudModel.Quick.name(remote = null))
        assertEquals("gemini-3.8-flash", CloudModel.Planning.name(remote = ""))
        assertEquals("gemini-4.0-pro", CloudModel.Planning.name(remote = " gemini-4.0-pro\n"))
        assertEquals(CloudModel.Quick.builtIn, CloudModel.Quick.name(remote = "off"))
        assertEquals(CloudModel.Quick.builtIn, CloudModel.Quick.name(remote = "gemini-3.5 flash"))
        assertEquals(listOf("ai_quick_model", "ai_planning_model"), CloudModel.entries.map { it.rawValue })
    }
}

/** Reading a request's own words */
class RequestFactsTests {
    @Test fun addsUpEveryCoinNamed() {
        assertEquals(50_000.0, RequestFacts.of("swords under 5 gold").maxPrice)
        assertEquals(25_000.0, RequestFacts.of("a ring under 2g 50s").maxPrice)
        assertEquals(2_000.0, RequestFacts.of("bandages for 20s or less").maxPrice)
        assertEquals(170.0, RequestFacts.of("herbs at 1.5 silver and 20 copper").maxPrice)
        assertNull(RequestFacts.of("2 swords for a level 30 character").maxPrice)
    }

    @Test fun readsLevelsTheWaysPeopleWriteThem() {
        fun levels(text: String): List<Int?> {
            val facts = RequestFacts.of(text)
            return listOf(facts.minLevel, facts.maxLevel)
        }
        assertEquals(listOf(null, 30), levels("cloth chest under level 30"))
        assertEquals(listOf(null, 40), levels("gloves for a level 40 rogue"))
        assertEquals(listOf(20, 30), levels("mail between level 20 and 30"))
        assertEquals(listOf(30, 40), levels("maces lvl 30-40"))
        assertEquals(listOf(30, 40), levels("mace level 40 to level 30"))
        assertEquals(listOf(45, null), levels("plate boots level 45+"))
        assertEquals(listOf(50, null), levels("at least level 50 axes"))
        assertEquals(listOf(null, null), levels("swords under 5 gold"))
    }

    @Test fun flagsLevelsItCouldNotRead() {
        assertTrue(RequestFacts.of("a wand, I'm 15 levels in").hasUnreadLevel)
        assertFalse(RequestFacts.of("something to level blacksmithing").hasUnreadLevel)
        assertFalse(RequestFacts.of("gloves for a level 40 rogue").hasUnreadLevel)
    }

    @Test fun readsRarityFromItsNameOrColour() {
        assertEquals(2, RequestFacts.of("green cloth chest").rarity)
        assertEquals(3, RequestFacts.of("Blue swords").rarity)
        assertEquals(4, RequestFacts.of("purple axe").rarity)
        assertEquals(2, RequestFacts.of("uncommon rings").rarity)
        assertEquals(1, RequestFacts.of("common herbs").rarity)
        assertNull(RequestFacts.of("copper ore").rarity)
    }

    @Test fun readsWhereItIsWorn() {
        assertEquals(ArmorSlot.Hands, RequestFacts.of("leather gloves").slot)
        assertEquals(ArmorSlot.Shoulder, RequestFacts.of("mail shoulders").slot)
        assertEquals(ArmorSlot.Feet, RequestFacts.of("plate boots").slot)
        assertEquals(ArmorSlot.Finger, RequestFacts.of("a ring for my mage").slot)
        assertEquals(ArmorSlot.Back, RequestFacts.of("cloaks").slot)
        assertNull(RequestFacts.of("two handed swords").slot)
        assertNull(RequestFacts.of("healing potions").slot)
    }

    @Test fun readsCheapAndExpensive() {
        assertTrue(RequestFacts.of("cheapest bags").wantsCheap)
        assertTrue(RequestFacts.of("most expensive epic daggers").wantsExpensive)
        assertFalse(RequestFacts.of("most expensive epic daggers").wantsCheap)
        assertFalse(RequestFacts.of("copper ore").wantsCheap)
    }

    @Test fun takesThePriceOutOfWhatTheModelSees() {
        assertEquals("a ring for a level 30 mage", RequestFacts.of("a ring for a level 30 mage under 2g 50s").withoutPrice)
        assertEquals("Blue swords", RequestFacts.of("Blue swords under 5 gold").withoutPrice)
        assertEquals("a cloak", RequestFacts.of("a cloak for under 1g").withoutPrice)
        assertEquals("copper ore", RequestFacts.of("copper ore").withoutPrice)
        assertTrue(RequestFacts.of("under 5 silver").withoutPrice.isEmpty())
    }
}

/** Ask: plain words into a search */
class AskSearchTests {
    private fun kind(filter: AuctionFilter): String? = filter.categoryValue?.sub(filter.sub)?.name

    @Test fun theModelPicksTheKindAndTheRequestGivesTheRest() {
        val filter = AskSearch.filter(
            reply = """{"kind": "Armor > Cloth", "name": null, "minLevel": null, "maxLevel": 12}""",
            request = "cheap green cloth chest under level 30 for under 2g 50s")
        assertTrue(filter.text.isEmpty())
        assertEquals("Armor", filter.category)
        assertEquals("Cloth", kind(filter))
        assertEquals(ArmorSlot.Chest, filter.slot)
        assertNull(filter.minLevel)
        // The level written in the request wins over the model's.
        assertEquals(30, filter.maxLevel)
        assertEquals(2, filter.minQuality)
        assertEquals(25_000.0, filter.maxPrice)
        assertEquals(AuctionFilter.Sort.Price, filter.sort)
        assertFalse(filter.descending)
    }

    @Test fun numbersTheModelMakesUpAreIgnored() {
        val filter = AskSearch.filter(
            reply = """{"kind": "Armor > Shields", "name": null, "minLevel": 1, "maxLevel": 40, "rarity": "epic", "maxPriceGold": 10, "price": 3, "slot": "chest", "highestFirst": true}""",
            request = "a shield for my warrior")
        assertEquals(AuctionFilter().choose(category = "Armor", sub = ItemCategory.named("Armor")?.subs?.firstOrNull { it.name == "Shields" }?.id), filter)
    }

    @Test fun theModelsLevelsCountOnlyWhenTheRequestsCouldNotBeRead() {
        val reply = """{"kind": "Weapons > Wands", "name": null, "minLevel": null, "maxLevel": 15}"""
        assertEquals(15, AskSearch.filter(reply = reply, request = "a wand, I'm 15 levels in").maxLevel)
        assertNull(AskSearch.filter(reply = reply, request = "a wand for my priest").maxLevel)
    }

    @Test fun readsAReplyWrappedInACodeFenceAndChatter() {
        val filter = AskSearch.filter(reply = """
            |Sure! Here's the search:
            |```json
            |{"kind": "consumables > POTIONS", "name": "swiftness"}
            |```
        """.trimMargin(), request = "swiftness potions")
        assertEquals("swiftness", filter.text)
        assertEquals("Consumables", filter.category)
        assertEquals("Potions", kind(filter))
    }

    @Test fun salvagesAReplyThatWasCutOff() {
        val filter = AskSearch.filter(
            reply = """```json { "kind": "Weapons > Daggers", "name": null, "maxLevel": 60, "price": 2000000000000000000000000000000""",
            request = "daggers")
        assertEquals("Daggers", kind(filter))
    }

    @Test fun aTypeUnderTheWrongHeadingIsPutRight() {
        val food = AskSearch.filter(reply = """{"kind": "Trade Goods > Food & Drink"}""", request = "food for my pet")
        assertEquals("Consumables", food.category)
        assertEquals("Food & Drink", kind(food))
        // "Cloth" is a type of both armor and trade goods, so a made-up heading can't be put right.
        assertUnreadable { AskSearch.filter(reply = """{"kind": "Mounts > Cloth"}""", request = "cloth") }
        val trade = AskSearch.filter(reply = """{"kind": "Trade Goods > Horses"}""", request = "horses")
        assertEquals("Trade Goods", trade.category)
        assertNull(trade.sub)
    }

    @Test fun aNameIsKeptOnlyIfAnItemHasItAndItAddsSomething() {
        val catalog: ItemCatalog = mapOf(1 to info("Minor Healing Potion", classID = 0, subclassID = 1), 2 to info("Plate Boots of Might", classID = 4, subclassID = 4),
                                         3 to info("Linen Bag", classID = 1), 4 to info("Small Ammo Pouch", classID = 11, subclassID = 3))
        val knows = AskSearch.nameChecker(catalog)
        fun name(reply: String, request: String): String = AskSearch.filter(reply = reply, request = request, knows = knows).text
        // A real name that narrows the search.
        assertEquals("healing", name("""{"kind": "Consumables > Potions", "name": "healing"}""", "cheap healing potions"))
        // The request handed back as a name.
        assertTrue(name("""{"kind": "Weapons > Daggers", "name": "most expensive epic daggers"}""", "most expensive epic daggers").isEmpty())
        // A real name that only repeats the type and slot already chosen.
        assertTrue(name("""{"kind": "Armor > Plate", "name": "plate boots"}""", "plate boots").isEmpty())
        assertTrue(name("""{"kind": "Containers > Bags", "name": "Bags"}""", "bags").isEmpty())
        // Plural of a real name.
        assertEquals("linen bag", name("""{"kind": null, "name": "linen bags"}""", "linen bags"))
        // A real name, but of nothing in the category chosen.
        assertTrue(name("""{"kind": "Projectiles > Bullets", "name": "ammo"}""", "ammo for my gun").isEmpty())
        assertEquals("small", name("""{"kind": "Quivers > Ammo Pouches", "name": "small"}""", "a small ammo pouch"))
    }

    @Test fun jewelleryAndCloaksDropTheArmorType() {
        val ring = AskSearch.filter(reply = """{"kind": "Armor > Librams", "name": null}""", request = "a ring for a level 30 mage")
        assertEquals("Armor", ring.category)
        assertNull(ring.sub)
        assertEquals(ArmorSlot.Finger, ring.slot)
        assertEquals(30, ring.maxLevel)
        val gloves = AskSearch.filter(reply = """{"kind": "Armor > Leather", "name": null}""", request = "leather gloves")
        assertEquals("Leather", kind(gloves))
        assertEquals(ArmorSlot.Hands, gloves.slot)
        // Somewhere it's worn means armor even when the model said otherwise.
        val boots = AskSearch.filter(reply = """{"kind": "Weapons > Guns", "name": null}""", request = "boots")
        assertEquals("Armor", boots.category)
        assertEquals(ArmorSlot.Feet, boots.slot)
    }

    @Test fun mostExpensiveSortsHighestFirst() {
        val filter = AskSearch.filter(reply = """{"kind": "Weapons > Daggers"}""", request = "most expensive epic daggers")
        assertEquals(AuctionFilter.Sort.Price, filter.sort)
        assertTrue(filter.descending)
        assertEquals(4, filter.minQuality)
    }

    @Test fun aReplyThatSaysNothingIsUnreadable() {
        assertUnreadable { AskSearch.filter(reply = "I can't help with that.", request = "hello") }
        assertUnreadable { AskSearch.filter(reply = """{"name": null, "kind": null}""", request = "hello") }
        assertUnreadable { AskSearch.filter(reply = """{"name": "a"}""", request = "a") }
    }

    @Test fun theInstructionsNameEveryKindAndFitAnOnDeviceModel() {
        val text = AskSearch.instructions
        assertEquals(ItemCategory.all.size + ItemCategory.all.sumOf { it.subs.size }, AskSearch.kinds.size)
        for (kind in AskSearch.kinds) {
            assertTrue(kind, text.contains("\n$kind\n"))
        }
        // Every example's kind is one the app has.
        assertTrue(text.contains(""""kind": "Consumables > Potions"""") && AskSearch.kinds.contains("Consumables > Potions"))
        // A phone's on-device model takes about 4,000 tokens in all; at roughly four characters a token this
        // leaves most of it for the question and the answer.
        assertTrue(text.length < 5_000)
    }

    @Test fun askShowsTheModelTheRequestWithoutItsPrice() = runTest {
        val engine = FakeEngine("""{"kind": "Trade Goods > Herbs", "name": null}""", source = AISource.Device)
        val result = AskSearch.ask("  cheap herbs under 10 silver ", engine = engine)
        assertEquals(listOf("Request: cheap herbs"), engine.prompts)
        assertEquals(listOf(AIRoute.DeviceFirst), engine.routes)
        assertEquals(AISource.Device, result.source)
        assertEquals("Herbs", result.filter.categoryValue?.sub(result.filter.sub)?.name)
        assertEquals(1_000.0, result.filter.maxPrice)
        assertEquals(AuctionFilter.Sort.Price, result.filter.sort)
    }

    @Test fun anItemNameOrABarePriceNeedsNoModel() = runTest {
        val engine = FakeEngine("never asked")
        val knows = AskSearch.nameChecker(mapOf(1 to info("Copper Ore")))
        val named = AskSearch.ask("copper ore", knows = knows, engine = engine)
        assertEquals("copper ore", named.filter.text)
        assertNull(named.source)
        val priced = AskSearch.ask("under 5 silver", knows = knows, engine = engine)
        assertEquals(500.0, priced.filter.maxPrice)
        assertNull(priced.source)
        assertTrue(engine.prompts.isEmpty())
    }

    @Test fun anUnreadableAnswerIsAskedOnceMoreTheOtherModelFirst() = runTest {
        val engine = FakeEngine("I'd be happy to help!")
        try {
            AskSearch.ask("swords", engine = engine)
            fail("expected the answer to be unreadable")
        } catch (error: MarketAIError) {
            assertSame(MarketAIError.Unreadable, error)
        }
        assertEquals(listOf(AIRoute.DeviceFirst, AIRoute.CloudFirst), engine.routes)
    }

    @Test fun summarySaysWhatTheSearchBecame() {
        val filter = AskSearch.filter(reply = """{"kind": "Armor > Cloth", "name": "silk"}""",
                                      request = "green silk cloth chest under level 30 under 2 gold")
        assertEquals("“silk” · Cloth · Chest · Uncommon or better · up to level 30 · under 2g", AskSearch.summary(filter))
        val levels = AuctionFilter(minLevel = 10, maxLevel = 20)
        assertEquals("level 10–20", AskSearch.summary(levels))
    }
}

/** Search price limit */
class PriceLimitTests {
    @Test fun keepsOnlyListedItemsAtOrUnderTheLimit() {
        val catalog: ItemCatalog = mapOf(1 to info("Linen Bag", classID = 1), 2 to info("Wool Bag", classID = 1),
                                         3 to info("Silk Bag", classID = 1), 4 to info("Rune Bag", classID = 1))
        val filter = AuctionFilter().choose(category = "Containers").copy(maxPrice = 500.0, listedOnly = false, sort = AuctionFilter.Sort.Price)
        val hits = filter.results(catalog = catalog, prices = mapOf(1 to price(200.0), 2 to price(500.0), 3 to price(501.0)))
        // The unlisted bag has no price, so it can't be under any limit.
        assertEquals(listOf(1, 2), hits.map { it.id })
    }

    @Test fun aLimitAloneIsEnoughToSearch() {
        var filter = AuctionFilter()
        assertFalse(filter.canSearch)
        filter = filter.copy(maxPrice = 100.0)
        assertTrue(filter.canSearch)
    }
}

/** Price read */
class ItemInsightTests {
    /** Hourly points whose lowest price and quantity run from the first value to the last. */
    private fun history(prices: List<Copper>, quantities: List<Int>? = null): ItemHistory =
        ItemHistory(hourly = prices.mapIndexed { index, low ->
            HistoryPoint(time = index, min = low, market = low, quantity = quantities?.get(index) ?: 10)
        }, daily = emptyList())

    @Test fun cheapAgainstUsualIsATimeToBuyAndDearATimeToSell() {
        val cheap = ItemInsight.read(price = price(8_000.0, quantity = 60, usual = 10_000.0), vendor = 0.0, history = null)
        assertEquals(PriceRead(verdict = PriceRead.Verdict.Buy, notes = listOf("It's selling 20% below its usual price.")), cheap)
        val dear = ItemInsight.read(price = price(19_000.0, quantity = 60, usual = 10_000.0), vendor = 0.0, history = null)
        assertEquals(PriceRead(verdict = PriceRead.Verdict.Sell, notes = listOf("It's selling 90% above its usual price.")), dear)
        val fair = ItemInsight.read(price = price(10_900.0, quantity = 60, usual = 10_000.0), vendor = 0.0, history = null)
        assertEquals(PriceRead(verdict = PriceRead.Verdict.Fair, notes = listOf("It's selling close to its usual price.")), fair)
    }

    @Test fun withNoUsualPriceTheLastThreeDaysDecide() {
        val range = history(prices = listOf(100.0, 200.0, 300.0, 400.0, 500.0, 600.0, 700.0, 800.0, 900.0, 1_000.0, 900.0, 800.0))
        assertEquals(PriceRead.Verdict.Buy, ItemInsight.read(price = price(150.0, quantity = 9), vendor = 0.0, history = range).verdict)
        assertEquals(PriceRead.Verdict.Sell, ItemInsight.read(price = price(950.0, quantity = 9), vendor = 0.0, history = range).verdict)
        assertEquals(PriceRead.Verdict.Fair, ItemInsight.read(price = price(500.0, quantity = 9), vendor = 0.0, history = range).verdict)
        val none = ItemInsight.read(price = price(500.0, quantity = 9), vendor = 0.0, history = null)
        assertEquals(PriceRead(verdict = PriceRead.Verdict.Unclear, notes = listOf("There isn't enough price history yet to say what it usually sells for.")), none)
    }

    @Test fun notesCoverTrendSupplyVendorAndThinSupply() {
        val read = ItemInsight.read(price = price(1_000.0, quantity = 2, usual = 1_000.0), vendor = 950.0,
                                    history = history(prices = listOf(1_250.0, 1_000.0), quantities = listOf(40, 10)))
        assertEquals(listOf(
            "It's selling close to its usual price.",
            "The price has fallen 20% over the last 3 days.",
            "There is 75% less listed than 3 days ago, which tends to push the price up.",
            "A vendor pays nearly as much as it costs, so there's little to lose buying it.",
            "Only 2 are listed, so one sale can change the price a lot.",
        ), read.notes)
        val under = ItemInsight.read(price = price(900.0, quantity = 50, usual = 1_000.0), vendor = 950.0,
                                     history = history(prices = listOf(800.0, 900.0), quantities = listOf(10, 30)))
        assertEquals(listOf(
            "It's selling close to its usual price.",
            "The price has risen 13% over the last 3 days.",
            "There is 200% more listed than 3 days ago, which tends to push the price down.",
            "A vendor pays more than this costs, so it can be sold to a vendor at a profit.",
        ), under.notes)
    }

    @Test fun noNoteStatesAPrice() {
        val read = ItemInsight.read(price = price(123_456.0, quantity = 1, usual = 500_000.0), vendor = 120_000.0,
                                    history = history(prices = listOf(200_000.0, 123_456.0), quantities = listOf(10, 1)))
        assertEquals(5, read.notes.size)
        assertFalse(MarketAI.inventsNumbers(read.plainText, source = "75% 38% 90% 3 1"))
    }

    @Test fun promptGivesTheVerdictAndNotes() {
        val read = PriceRead(verdict = PriceRead.Verdict.Sell, notes = listOf("It's selling 90% above its usual price.", "Only 1 is listed."))
        assertEquals("""
            |Item: Iron Bar
            |Verdict: A good time to sell
            |Notes:
            |- It's selling 90% above its usual price.
            |- Only 1 is listed.
        """.trimMargin(), ItemInsight.prompt(name = "Iron Bar", read = read))
    }

    @Test fun anAnswerMustKeepTheFiguresAndTheVerdict() {
        val read = PriceRead(verdict = PriceRead.Verdict.Sell, notes = listOf("It's selling 90% above its usual price.", "The price has risen 20% over the last 3 days."))
        val prompt = ItemInsight.prompt(name = "Iron Bar", read = read)
        assertTrue(ItemInsight.isFaithful("It's well above usual, 90% over, after rising 20% in 3 days. A good time to sell.", read = read, prompt = prompt))
        // A price the notes never gave.
        assertFalse(ItemInsight.isFaithful("It's selling for 2g 15s, which is 90% above usual.", read = read, prompt = prompt))
        // A percentage of its own.
        assertFalse(ItemInsight.isFaithful("It's 95% above usual.", read = read, prompt = prompt))
        // The opposite advice.
        assertFalse(ItemInsight.isFaithful("At 90% above usual it's a good time to buy.", read = read, prompt = prompt))
        assertFalse(ItemInsight.isFaithful("It's 90% above usual, so it's a good time to purchase one.", read = read, prompt = prompt))
        val fair = PriceRead(verdict = PriceRead.Verdict.Fair, notes = listOf("It's selling close to its usual price."))
        val fairPrompt = ItemInsight.prompt(name = "Iron Bar", read = fair)
        assertTrue(ItemInsight.isFaithful("It's a fair price to buy or sell right now.", read = fair, prompt = fairPrompt))
        assertFalse(ItemInsight.isFaithful("It's near its usual price, a great time to list yours.", read = fair, prompt = fairPrompt))
    }

    @Test fun explainUsesAFaithfulAnswerAndSaysWhereItRan() = runTest {
        val read = PriceRead(verdict = PriceRead.Verdict.Buy, notes = listOf("It's selling 20% below its usual price."))
        val engine = FakeEngine("\n  It's 20% under its usual price, so it's worth picking up.  \n", source = AISource.Device)
        val answer = ItemInsight.explain(name = "Iron Bar", read = read, engine = engine)
        assertEquals(AIAnswer(text = "It's 20% under its usual price, so it's worth picking up.", source = AISource.Device), answer)
        assertEquals(listOf(AIRoute.DeviceFirst), engine.routes)
    }

    @Test fun explainFallsBackToTheNotesWhenNoAnswerCanBeTrusted() = runTest {
        val read = PriceRead(verdict = PriceRead.Verdict.Buy, notes = listOf("It's selling 20% below its usual price.", "Only 1 is listed."))
        val engine = FakeEngine("It's selling for 5s, which is a steal.")
        val unfaithful = ItemInsight.explain(name = "Iron Bar", read = read, engine = engine)
        assertEquals(AIAnswer(text = "It's selling 20% below its usual price. Only 1 is listed.", source = null), unfaithful)
        assertEquals(listOf(AIRoute.DeviceFirst, AIRoute.CloudFirst), engine.routes)
        engine.failure = AIUnavailable()
        val failed = ItemInsight.explain(name = "Iron Bar", read = read, engine = engine)
        assertEquals(read.plainText, failed.text)
        assertNull(failed.source)
    }
}

/** Made-up figures */
class InventedNumberTests {
    @Test fun pricesAndPercentagesMustMatchInFull() {
        val given = "It costs 2g 15s now, 20% below usual. Buy 8 over the last 3 days."
        assertFalse(MarketAI.inventsNumbers("At 2g 15s it is 20% under usual, after 3 days.", source = given))
        assertTrue(MarketAI.inventsNumbers("At 2g it is a bargain.", source = given))
        assertTrue(MarketAI.inventsNumbers("It is 15% under usual.", source = given))
        assertTrue(MarketAI.inventsNumbers("It sells for 1.1g.", source = given))
        assertTrue(MarketAI.inventsNumbers("Buy 9 of them.", source = given))
        assertFalse(MarketAI.inventsNumbers("Buy 8 of them.", source = given))
        assertFalse(MarketAI.inventsNumbers("No figures at all.", source = given))
        assertFalse(MarketAI.inventsNumbers("It costs 1,250g.", source = "Price: 1,250g"))
    }
}

/** Market brief */
class MarketBriefTests {
    private fun deal(id: Int, cost: Copper, profit: Copper): ScoredDeal =
        ScoredDeal(deal = Deal(id = id, min = 1.0, usual = 2.0, qty = 1, cheap = emptyList()), units = 3, cost = cost, profit = profit, percentOff = 40)

    private fun flip(id: Int, cost: Copper, profit: Copper): Flip =
        Flip(id = id, min = 1.0, sell = 2.0, units = 4, cost = cost, profit = profit, qty = 4)

    private fun reset(id: Int, cost: Copper, profit: Copper): ResetCandidate =
        ResetCandidate(id = id, min = 1.0, usual = 2.0, sell = 1.0, qty = 9, units = 9, cost = cost, profit = profit, floor = cost / 2)

    @Test fun offersOnlyWhatTheBudgetReachesOncePerItem() {
        val options = MarketBriefing.opportunities(
            budget = 10_000.0,
            deals = listOf(deal(1, cost = 4_000.0, profit = 900.0), deal(2, cost = 20_000.0, profit = 9_000.0), deal(3, cost = 100.0, profit = 0.0)),
            flips = listOf(flip(1, cost = 500.0, profit = 50.0), flip(4, cost = 600.0, profit = 60.0)),
            resets = listOf(reset(5, cost = 10_000.0, profit = 2_000.0), reset(6, cost = 10_001.0, profit = 5_000.0)))
        assertEquals(listOf(1, 4, 5), options.map { it.id })
        assertEquals(listOf(Opportunity.Action.Buy, Opportunity.Action.Flip, Opportunity.Action.Reset), options.map { it.action })
        assertEquals(5_000.0, options[2].floor)
    }

    @Test fun listsAreCappedSoThePromptStaysSmall() {
        val deals = (1..40).map { deal(it, cost = 100.0, profit = 10.0) }
        val flips = (41..80).map { flip(it, cost = 100.0, profit = 10.0) }
        val resets = (81..120).map { reset(it, cost = 100.0, profit = 10.0) }
        val options = MarketBriefing.opportunities(budget = 1_000_000.0, deals = deals, flips = flips, resets = resets)
        assertEquals(24, options.size)
        val prompt = MarketBriefing.prompt(budget = 1_000_000.0, opportunities = options) { "Some Fairly Long Item Name $it" }
        assertTrue((prompt + MarketBriefing.instructions).length < 6_000)
    }

    @Test fun promptGivesEachOpportunityItsNumbers() {
        val options = MarketBriefing.opportunities(budget = 50_000.0, deals = listOf(deal(1, cost = 4_000.0, profit = 900.0)),
                                                   flips = listOf(flip(2, cost = 600.0, profit = 60.0)),
                                                   resets = listOf(reset(3, cost = 10_000.0, profit = 2_000.0)))
        val prompt = MarketBriefing.prompt(budget = 50_000.0, opportunities = options) { listOf("", "Iron Bar", "Wool Cloth", "Copper Ore")[it] }
        assertEquals("""
            |Budget: 5g
            |
            |Opportunities:
            |id 1, buy, Iron Bar: buy 3 for 40s, expected profit 9s, 40% under usual
            |id 2, flip, Wool Cloth: buy 4 for 6s, certain profit 60c
            |id 3, reset, Copper Ore: buy 9 for 1g, expected profit 20s, a vendor would still pay 50s
        """.trimMargin(), prompt)
    }

    @Test fun briefKeepsTheAppsNumbersAndDropsInventedOrRepeatedPicks() {
        val options = MarketBriefing.opportunities(budget = 50_000.0, deals = listOf(deal(1, cost = 4_000.0, profit = 900.0)),
                                                   flips = listOf(flip(2, cost = 600.0, profit = 60.0)), resets = emptyList())
        val brief = MarketBriefing.brief(reply = """
            |```json
            |{"summary": " Flip first, then the bars. ", "picks": [
            |  {"id": 2, "why": "Certain money."}, {"id": "1", "why": "It's 40% under usual."},
            |  {"id": 99, "why": "Made up."}, {"id": 2, "why": "Again."}, {"why": "No id."}]}
            |```
        """.trimMargin(), opportunities = options, budget = 50_000.0)
        assertEquals("Flip first, then the bars.", brief.summary)
        assertEquals(listOf(2, 1), brief.picks.map { it.id })
        assertEquals(listOf(Opportunity.Action.Flip, Opportunity.Action.Buy), brief.picks.map { it.opportunity.action })
        assertEquals("Certain money.", brief.picks[0].why)
        // A reason with a figure in it is dropped; the row shows the real figures anyway.
        assertTrue(brief.picks[1].why.isEmpty())
        assertEquals(4_600.0, brief.cost, 0.0)
        assertEquals(960.0, brief.profit, 0.0)
    }

    @Test fun briefNeverGoesOverBudgetOrPastFivePicks() {
        val deals = (1..8).map { deal(it, cost = 3_000.0, profit = 100.0) }
        val options = MarketBriefing.opportunities(budget = 10_000.0, deals = deals, flips = emptyList(), resets = emptyList())
        val all = (1..8).joinToString(",") { """{"id": $it, "why": "ok"}""" }
        val tight = MarketBriefing.brief(reply = """{"summary": "Plan.", "picks": [$all]}""", opportunities = options, budget = 10_000.0)
        assertEquals(listOf(1, 2, 3), tight.picks.map { it.id })
        assertTrue(tight.cost <= 10_000)
        val roomy = MarketBriefing.brief(reply = """{"summary": "Plan.", "picks": [$all]}""", opportunities = options, budget = 1_000_000.0)
        assertEquals(MarketBriefing.maxPicks, roomy.picks.size)
    }

    @Test fun aSummaryWithFiguresOrNoneAtAllIsReplacedAndNoPicksIsUnreadable() {
        val options = MarketBriefing.opportunities(budget = 50_000.0, deals = listOf(deal(1, cost = 4_000.0, profit = 900.0)), flips = emptyList(), resets = emptyList())
        val made = MarketBriefing.brief(reply = """{"summary": "Spend 10g 1s on bars.", "picks": [{"id": 1}]}""", opportunities = options, budget = 50_000.0)
        assertEquals(MarketBriefing.plainSummary, made.summary)
        val missing = MarketBriefing.brief(reply = """{"picks": [{"id": 1}]}""", opportunities = options, budget = 50_000.0)
        assertEquals(MarketBriefing.plainSummary, missing.summary)
        assertUnreadable {
            MarketBriefing.brief(reply = """{"summary": "Nothing fits.", "picks": [{"id": 99}]}""", opportunities = options, budget = 50_000.0)
        }
        assertUnreadable { MarketBriefing.brief(reply = "no plan", opportunities = options, budget = 50_000.0) }
    }

    @Test fun anUnreadablePlanIsAskedForOnceMoreFromTheOtherModel() = runTest {
        val options = MarketBriefing.opportunities(budget = 50_000.0, deals = listOf(deal(1, cost = 4_000.0, profit = 900.0)), flips = emptyList(), resets = emptyList())
        val engine = FakeEngine("Here is my plan: buy things.")
        try {
            MarketBriefing.write(budget = 50_000.0, opportunities = options, name = { "Iron Bar" }, engine = engine)
            fail("expected the plan to be unreadable")
        } catch (error: MarketAIError) {
            assertSame(MarketAIError.Unreadable, error)
        }
        assertEquals(listOf(AIRoute.CloudFirst, AIRoute.DeviceFirst), engine.routes)
    }

    @Test fun writeAsksTheCloudFirstAndPassesOnWhereItRan() = runTest {
        val options = MarketBriefing.opportunities(budget = 50_000.0, deals = listOf(deal(1, cost = 4_000.0, profit = 900.0)), flips = emptyList(), resets = emptyList())
        val engine = FakeEngine("""{"summary": "Buy the bars.", "picks": [{"id": 1, "why": "Cheap."}]}""", source = AISource.Cloud)
        val brief = MarketBriefing.write(budget = 50_000.0, opportunities = options, name = { "Iron Bar" }, engine = engine)
        assertEquals(listOf(AIRoute.CloudFirst), engine.routes)
        assertEquals(true, engine.prompts.firstOrNull()?.contains("id 1, buy, Iron Bar"))
        assertEquals(AISource.Cloud, brief.source)
        assertEquals(listOf(1), brief.picks.map { it.id })
    }
}

/** Deal scan */
class DealScanTests {
    private fun deal(id: Int, cost: Copper = 4_000.0, profit: Copper = 900.0): ScoredDeal =
        ScoredDeal(deal = Deal(id = id, min = 1.0, usual = 2.0, qty = 1, cheap = emptyList()), units = 3, cost = cost, profit = profit, percentOff = 40)

    /** Three pieces of armor, an ore, a sword with no usual price yet, and something outside every category. */
    private class Market(val catalog: ItemCatalog, val prices: Map<ItemID, ItemPrice>, val deals: List<ScoredDeal>)

    private fun market(): Market = Market(
        catalog = mapOf(
            1 to info("Robe", quality = 3, classID = 4, subclassID = 1, vendor = 500),
            2 to info("Vest", quality = 2, classID = 4, subclassID = 2),
            3 to info("Hood", quality = 2, classID = 4, subclassID = 1),
            4 to info("Ore", classID = 7, subclassID = 7),
            5 to info("Blade", quality = 2, classID = 2, subclassID = 7),
            6 to info("Oddity", classID = 99, subclassID = 0),
        ),
        prices = mapOf(
            1 to price(600.0, quantity = 2, usual = 1_000.0), 2 to price(900.0, quantity = 10, usual = 1_000.0),
            3 to price(500.0, quantity = 1, usual = 1_000.0), 4 to price(700.0, quantity = 50, usual = 1_000.0),
        ),
        deals = listOf(1, 4, 2, 6, 5, 3).map { deal(it) },
    )

    @Test fun aCategoryScanKeepsTheAppsOrderAndNumbers() {
        val m = market()
        val armor = DealScanning.candidates(scope = "Armor", deals = m.deals, catalog = m.catalog, prices = m.prices)
        assertEquals(listOf(1, 2, 3), armor.map { it.id })
        assertEquals(ScanCandidate(id = 1, category = "Armor", quality = 3, units = 3, cost = 4_000.0, profit = 900.0,
            percentOff = 40, listed = 2, vendorBack = 1_500.0), armor[0])
        // The whole market takes every category, and leaves out what belongs to none.
        val all = DealScanning.candidates(scope = DealScanning.wholeMarket, deals = m.deals, catalog = m.catalog, prices = m.prices)
        assertEquals(listOf(1, 4, 2, 5, 3), all.map { it.id })
        assertEquals(listOf("Armor", "Trade Goods", "Armor", "Weapons", "Armor"), all.map { it.category })
        // With no price on record, the deal's own count of listings stands in.
        assertEquals(1, all[3].listed)
        assertEquals(DealScanning.wholeMarket, DealScanning.scopes.first())
        assertTrue(DealScanning.scopes.contains("Recipes"))
        // Switched off remotely, the whole market isn't offered; the categories all are.
        assertEquals(DealScanning.scopes, DealScanning.scopes(wholeMarket = true))
        assertEquals(DealScanning.scopes.drop(1), DealScanning.scopes(wholeMarket = false))
        assertTrue(FakeEngine("").offersWholeMarketScan)
    }

    @Test fun theWholeMarketTakesOnlyTheBestFewOfEachCategory() {
        val catalog = HashMap<ItemID, ItemInfo>()
        for (id in 1..8) catalog[id] = info("Robe $id", classID = 4, subclassID = 1)
        catalog[9] = info("Ore", classID = 7, subclassID = 7)
        val deals = (1..9).map { deal(it) }
        val all = DealScanning.candidates(scope = DealScanning.wholeMarket, deals = deals, catalog = catalog, prices = emptyMap())
        assertEquals(listOf(1, 2, 3, 9), all.map { it.id })
        val armor = DealScanning.candidates(scope = "Armor", deals = deals, catalog = catalog, prices = emptyMap())
        assertEquals(8, armor.size)
    }

    @Test fun theNotesAreWorkedOutFromThePrices() {
        val m = market()
        assertEquals(listOf(
            "67% of the items listed in Armor are selling at least 15% under their usual price.",
            "More of the deals are in Cloth than anywhere else.",
            "67% of the deals have 3 or fewer listed, so their usual price is less certain.",
        ), DealScanning.notes(scope = "Armor", deals = m.deals, catalog = m.catalog, prices = m.prices))
        assertEquals(listOf(
            "75% of the items listed on the auction house are selling at least 15% under their usual price.",
            "More of the deals are in Armor than anywhere else.",
            "60% of the deals have 3 or fewer listed, so their usual price is less certain.",
        ), DealScanning.notes(scope = DealScanning.wholeMarket, deals = m.deals, catalog = m.catalog, prices = m.prices))
        assertTrue(DealScanning.notes(scope = "Recipes", deals = m.deals, catalog = m.catalog, prices = m.prices).isEmpty())
    }

    @Test fun thePromptGivesEachDealItsNumbers() {
        val m = market()
        val candidates = DealScanning.candidates(scope = "Armor", deals = m.deals, catalog = m.catalog, prices = m.prices)
        val prompt = DealScanning.prompt(scope = "Armor", notes = listOf("A note."), candidates = candidates) { m.catalog[it]?.name ?: "?" }
        val lines = prompt.split("\n")
        assertEquals(listOf("Part of the market: Armor", "Notes:", "- A note."), lines.take(3))
        assertTrue(lines.contains("id 1, Rare, Robe: buy 3 for 40s, 40% under usual, expected profit 9s, 2 listed, a vendor would pay back 15s"))
        assertTrue(lines.contains("id 2, Uncommon, Vest: buy 3 for 40s, 40% under usual, expected profit 9s, 10 listed"))
    }

    @Test fun aReplyOnlyRanksAndExplains() {
        val m = market()
        val candidates = DealScanning.candidates(scope = "Armor", deals = m.deals, catalog = m.catalog, prices = m.prices)
        val reply = """
        Here you go: {"take": "The cloth pieces stand out.", "picks": [
          {"id": 3, "why": "A vendor covers most of it."}, {"id": 99, "why": "Made up."}, {"id": "1", "why": "Earns 9s."},
          {"id": 3, "why": "Again."}, {"id": 2.0, "why": "Twenty-three are listed."}]}
        """
        val read = DealScanning.scan(reply = reply, candidates = candidates)
        assertEquals("The cloth pieces stand out.", read.take)
        assertEquals(listOf(3, 1, 2), read.picks.map { it.id })
        assertEquals(listOf("A vendor covers most of it.", "", ""), read.picks.map { it.why })
        assertEquals(900.0, read.picks[1].candidate.profit, 0.0)
        // A sentence in lower case with no full stop is tidied.
        val untidy = DealScanning.scan(reply = """{"take": "cloth stands out", "picks": [{"id": 1, "why": "a vendor covers it!"}]}""", candidates = candidates)
        assertEquals("Cloth stands out.", untidy.take)
        assertEquals(listOf("A vendor covers it!"), untidy.picks.map { it.why })
        // A take with a figure in it is dropped; the picks stand.
        val figured = DealScanning.scan(reply = """{"take": "Two of these are 40% off.", "picks": [{"id": 1}]}""", candidates = candidates)
        assertTrue(figured.take.isEmpty())
        assertEquals(listOf(1), figured.picks.map { it.id })
        assertUnreadable { DealScanning.scan(reply = """{"take": "Nothing.", "picks": [{"id": 99}]}""", candidates = candidates) }
        assertUnreadable { DealScanning.scan(reply = "no scan", candidates = candidates) }
    }

    @Test fun noMoreThanFivePicksAreKept() {
        val catalog = HashMap<ItemID, ItemInfo>()
        for (id in 1..8) catalog[id] = info("Robe $id", classID = 4, subclassID = 1)
        val candidates = DealScanning.candidates(scope = "Armor", deals = (1..8).map { deal(it) }, catalog = catalog, prices = emptyMap())
        val all = (1..8).joinToString(",") { """{"id": $it}""" }
        val read = DealScanning.scan(reply = """{"picks": [$all]}""", candidates = candidates)
        assertEquals(DealScanning.maxPicks, read.picks.size)
    }

    @Test fun aCategoryGoesToThePhoneFirstAndTheWholeMarketToTheCloud() = runTest {
        val m = market()
        val armor = DealScanning.candidates(scope = "Armor", deals = m.deals, catalog = m.catalog, prices = m.prices)
        val phone = FakeEngine("""{"take": "Cloth stands out.", "picks": [{"id": 1, "why": "Safe."}]}""", source = AISource.Device)
        val scan = DealScanning.run(scope = "Armor", candidates = armor, notes = listOf("A note."), name = { "Robe" }, engine = phone)
        assertEquals(listOf(AIRoute.DeviceFirst), phone.routes)
        assertTrue(phone.prompts.first().contains("id 1, Rare, Robe"))
        assertEquals(DealScan(scope = "Armor", notes = listOf("A note."), take = "Cloth stands out.",
            picks = listOf(ScanPick(candidate = armor[0], why = "Safe.")), source = AISource.Device), scan)

        val all = DealScanning.candidates(scope = DealScanning.wholeMarket, deals = m.deals, catalog = m.catalog, prices = m.prices)
        val cloud = FakeEngine("""{"picks": [{"id": 4}]}""", source = AISource.Cloud)
        val market = DealScanning.run(scope = DealScanning.wholeMarket, candidates = all, notes = emptyList(), name = { "Robe" }, engine = cloud)
        assertEquals(listOf(AIRoute.CloudFirst), cloud.routes)
        assertEquals(AISource.Cloud, market.source)
        assertEquals(listOf(4), market.picks.map { it.id })
    }

    @Test fun anUnreadableScanIsAskedForOnceMoreFromTheOtherModel() = runTest {
        val m = market()
        val armor = DealScanning.candidates(scope = "Armor", deals = m.deals, catalog = m.catalog, prices = m.prices)
        val engine = FakeEngine("These all look good to me.")
        try {
            DealScanning.run(scope = "Armor", candidates = armor, notes = emptyList(), name = { "Robe" }, engine = engine)
            fail("expected the scan to be unreadable")
        } catch (error: MarketAIError) {
            assertSame(MarketAIError.Unreadable, error)
        }
        assertEquals(listOf(AIRoute.DeviceFirst, AIRoute.CloudFirst), engine.routes)
    }
}

/** Numbers in a sentence */
class StatesNumberTests {
    @Test fun digitsAndSpelledOutNumbersCountButOneDoesNot() {
        assertTrue(MarketAI.statesNumber("about 3 left"))
        assertTrue(MarketAI.statesNumber("Twenty-three listings back it up."))
        assertTrue(MarketAI.statesNumber("Fourteen sold"))
        assertFalse(MarketAI.statesNumber("One of the safest buys here."))
        assertFalse(MarketAI.statesNumber("A vendor covers most of the cost."))
        assertFalse(MarketAI.statesNumber("Often tens of sellers compete."))
    }
}

/** Keeping the cloud behind permission. */
class AIRoutingTests {
    private class Calls(var device: Int = 0, var cloud: Int = 0, var asked: Int = 0)

    /** Runs a request with a phone model that answers, fails or is missing, and a cloud that always answers. */
    private suspend fun run(route: AIRoute, device: Boolean? = true, allow: Boolean, calls: Calls): AIAnswer = AIRouting.answer(
        route = route,
        device = device?.let { works -> { calls.device += 1; if (works) "phone" else throw IllegalStateException("broken") } },
        cloud = { calls.cloud += 1; "cloud" },
        mayUseCloud = { calls.asked += 1; allow },
    )

    @Test
    fun anAnswerFromThePhoneNeverRaisesTheQuestion() = runTest {
        val calls = Calls()
        assertEquals(AIAnswer("phone", AISource.Device), run(AIRoute.DeviceFirst, allow = false, calls = calls))
        assertEquals(0, calls.asked)
        assertEquals(0, calls.cloud)
    }

    @Test
    fun theCloudIsAskedOnlyAfterAYes() = runTest {
        val calls = Calls()
        assertEquals(AIAnswer("cloud", AISource.Cloud), run(AIRoute.DeviceFirst, device = false, allow = true, calls = calls))
        assertEquals(1, calls.asked)
        assertEquals(1, calls.cloud)
    }

    @Test
    fun aNoSendsNothingAndSaysTheCloudIsOff() = runTest {
        for (device in listOf(false, null)) {
            val calls = Calls()
            try {
                run(AIRoute.DeviceFirst, device = device, allow = false, calls = calls)
                fail("expected the cloud to be refused")
            } catch (error: CloudNotAllowed) {
                // expected
            }
            assertEquals(0, calls.cloud)
        }
    }

    @Test
    fun aCloudFirstJobFallsBackToThePhoneAfterANo() = runTest {
        val calls = Calls()
        assertEquals(AISource.Device, run(AIRoute.CloudFirst, allow = false, calls = calls).source)
        assertEquals(1, calls.asked)
        assertEquals(0, calls.cloud)
    }

    @Test
    fun withNoModelAtAllTheAssistantIsUnavailable() = runTest {
        try {
            AIRouting.answer(AIRoute.DeviceFirst, device = null, cloud = null, mayUseCloud = { true })
            fail("expected the assistant to be unavailable")
        } catch (error: AIUnavailable) {
            // expected
        }
    }
}
