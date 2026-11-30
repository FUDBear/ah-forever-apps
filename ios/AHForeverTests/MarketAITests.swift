import Foundation
import Testing
@testable import AHForever

/// Answers with whatever the test hands it, and remembers what it was asked.
private final class FakeEngine: AIEngine, @unchecked Sendable {
    var reply: String
    var source: AISource?
    var failure: (any Error)?
    private(set) var prompts: [String] = []
    private(set) var routes: [AIRoute] = []
    let hasDeviceModel = true

    init(_ reply: String, source: AISource? = .device) {
        self.reply = reply
        self.source = source
    }

    func answer(_ prompt: String, instructions: String, route: AIRoute) async throws -> AIAnswer {
        prompts.append(prompt)
        routes.append(route)
        if let failure { throw failure }
        return AIAnswer(text: reply, source: source)
    }
}

/// `[name, quality, class, subclass, vendor, icon, required level, item level, slot, bind]`
private func info(_ name: String, quality: Int = 1, classID: Int = 7, subclassID: Int = 0, level: Int = 1,
                  slot: String = "NON_EQUIP", vendor: Int = 0) throws -> ItemInfo {
    let json = #"["\#(name)",\#(quality),\#(classID),\#(subclassID),\#(vendor),1,\#(level),1,"\#(slot)",null]"#
    return try JSONDecoder().decode(ItemInfo.self, from: Data(json.utf8))
}

private func price(_ min: Copper, quantity: Int = 5, usual: Copper? = nil) -> ItemPrice {
    ItemPrice(min: min, market: min, quantity: quantity, listingCount: 2, usual: usual)
}

@Suite("Cloud model names")
struct CloudModelTests {
    @Test func aRemoteNameReplacesTheBuiltInOneOnlyWhenItLooksLikeAModel() {
        #expect(CloudModel.quick.name(remote: nil) == "gemini-3.5-flash-lite")
        #expect(CloudModel.planning.name(remote: "") == "gemini-3.8-flash")
        #expect(CloudModel.planning.name(remote: " gemini-4.0-pro\n") == "gemini-4.0-pro")
        #expect(CloudModel.quick.name(remote: "off") == CloudModel.quick.builtIn)
        #expect(CloudModel.quick.name(remote: "gemini-3.5 flash") == CloudModel.quick.builtIn)
        #expect(CloudModel.allCases.map(\.rawValue) == ["ai_quick_model", "ai_planning_model"])
    }
}

@Suite("Reading a request's own words")
struct RequestFactsTests {
    @Test func addsUpEveryCoinNamed() {
        #expect(RequestFacts("swords under 5 gold").maxPrice == 50_000)
        #expect(RequestFacts("a ring under 2g 50s").maxPrice == 25_000)
        #expect(RequestFacts("bandages for 20s or less").maxPrice == 2_000)
        #expect(RequestFacts("herbs at 1.5 silver and 20 copper").maxPrice == 170)
        #expect(RequestFacts("2 swords for a level 30 character").maxPrice == nil)
    }

    @Test func readsLevelsTheWaysPeopleWriteThem() {
        func levels(_ text: String) -> [Int?] {
            let facts = RequestFacts(text)
            return [facts.minLevel, facts.maxLevel]
        }
        #expect(levels("cloth chest under level 30") == [nil, 30])
        #expect(levels("gloves for a level 40 rogue") == [nil, 40])
        #expect(levels("mail between level 20 and 30") == [20, 30])
        #expect(levels("maces lvl 30-40") == [30, 40])
        #expect(levels("mace level 40 to level 30") == [30, 40])
        #expect(levels("plate boots level 45+") == [45, nil])
        #expect(levels("at least level 50 axes") == [50, nil])
        #expect(levels("swords under 5 gold") == [nil, nil])
    }

    @Test func flagsLevelsItCouldNotRead() {
        #expect(RequestFacts("a wand, I'm 15 levels in").hasUnreadLevel)
        #expect(!RequestFacts("something to level blacksmithing").hasUnreadLevel)
        #expect(!RequestFacts("gloves for a level 40 rogue").hasUnreadLevel)
    }

    @Test func readsRarityFromItsNameOrColour() {
        #expect(RequestFacts("green cloth chest").rarity == 2)
        #expect(RequestFacts("Blue swords").rarity == 3)
        #expect(RequestFacts("purple axe").rarity == 4)
        #expect(RequestFacts("uncommon rings").rarity == 2)
        #expect(RequestFacts("common herbs").rarity == 1)
        #expect(RequestFacts("copper ore").rarity == nil)
    }

    @Test func readsWhereItIsWorn() {
        #expect(RequestFacts("leather gloves").slot == .hands)
        #expect(RequestFacts("mail shoulders").slot == .shoulder)
        #expect(RequestFacts("plate boots").slot == .feet)
        #expect(RequestFacts("a ring for my mage").slot == .finger)
        #expect(RequestFacts("cloaks").slot == .back)
        #expect(RequestFacts("two handed swords").slot == nil)
        #expect(RequestFacts("healing potions").slot == nil)
    }

    @Test func readsCheapAndExpensive() {
        #expect(RequestFacts("cheapest bags").wantsCheap)
        #expect(RequestFacts("most expensive epic daggers").wantsExpensive)
        #expect(!RequestFacts("most expensive epic daggers").wantsCheap)
        #expect(!RequestFacts("copper ore").wantsCheap)
    }

    @Test func takesThePriceOutOfWhatTheModelSees() {
        #expect(RequestFacts("a ring for a level 30 mage under 2g 50s").withoutPrice == "a ring for a level 30 mage")
        #expect(RequestFacts("Blue swords under 5 gold").withoutPrice == "Blue swords")
        #expect(RequestFacts("a cloak for under 1g").withoutPrice == "a cloak")
        #expect(RequestFacts("copper ore").withoutPrice == "copper ore")
        #expect(RequestFacts("under 5 silver").withoutPrice.isEmpty)
    }
}

@Suite("Ask: plain words into a search")
struct AskSearchTests {
    private func kind(_ filter: AuctionFilter) -> String? { filter.categoryValue?.sub(filter.sub)?.name }

    @Test func theModelPicksTheKindAndTheRequestGivesTheRest() throws {
        let filter = try AskSearch.filter(
            from: #"{"kind": "Armor > Cloth", "name": null, "minLevel": null, "maxLevel": 12}"#,
            request: "cheap green cloth chest under level 30 for under 2g 50s")
        #expect(filter.text.isEmpty)
        #expect(filter.category == "Armor")
        #expect(kind(filter) == "Cloth")
        #expect(filter.slot == .chest)
        #expect(filter.minLevel == nil)
        // The level written in the request wins over the model's.
        #expect(filter.maxLevel == 30)
        #expect(filter.minQuality == 2)
        #expect(filter.maxPrice == 25_000)
        #expect(filter.sort == .price)
        #expect(!filter.descending)
    }

    @Test func numbersTheModelMakesUpAreIgnored() throws {
        let filter = try AskSearch.filter(
            from: #"{"kind": "Armor > Shields", "name": null, "minLevel": 1, "maxLevel": 40, "rarity": "epic", "maxPriceGold": 10, "price": 3, "slot": "chest", "highestFirst": true}"#,
            request: "a shield for my warrior")
        #expect(filter == { var f = AuctionFilter(); f.choose(category: "Armor", sub: ItemCategory.named("Armor")?.subs.first { $0.name == "Shields" }?.id); return f }())
    }

    @Test func theModelsLevelsCountOnlyWhenTheRequestsCouldNotBeRead() throws {
        let reply = #"{"kind": "Weapons > Wands", "name": null, "minLevel": null, "maxLevel": 15}"#
        #expect(try AskSearch.filter(from: reply, request: "a wand, I'm 15 levels in").maxLevel == 15)
        #expect(try AskSearch.filter(from: reply, request: "a wand for my priest").maxLevel == nil)
    }

    @Test func readsAReplyWrappedInACodeFenceAndChatter() throws {
        let filter = try AskSearch.filter(from: """
        Sure! Here's the search:
        ```json
        {"kind": "consumables > POTIONS", "name": "swiftness"}
        ```
        """, request: "swiftness potions")
        #expect(filter.text == "swiftness")
        #expect(filter.category == "Consumables")
        #expect(kind(filter) == "Potions")
    }

    @Test func salvagesAReplyThatWasCutOff() throws {
        let filter = try AskSearch.filter(
            from: #"```json { "kind": "Weapons > Daggers", "name": null, "maxLevel": 60, "price": 2000000000000000000000000000000"#,
            request: "daggers")
        #expect(kind(filter) == "Daggers")
    }

    @Test func aTypeUnderTheWrongHeadingIsPutRight() throws {
        let food = try AskSearch.filter(from: #"{"kind": "Trade Goods > Food & Drink"}"#, request: "food for my pet")
        #expect(food.category == "Consumables")
        #expect(kind(food) == "Food & Drink")
        // "Cloth" is a type of both armor and trade goods, so a made-up heading can't be put right.
        #expect(throws: MarketAIError.unreadable) { try AskSearch.filter(from: #"{"kind": "Mounts > Cloth"}"#, request: "cloth") }
        let trade = try AskSearch.filter(from: #"{"kind": "Trade Goods > Horses"}"#, request: "horses")
        #expect(trade.category == "Trade Goods")
        #expect(trade.sub == nil)
    }

    @Test func aNameIsKeptOnlyIfAnItemHasItAndItAddsSomething() throws {
        let catalog: ItemCatalog = [1: try info("Minor Healing Potion", classID: 0, subclassID: 1), 2: try info("Plate Boots of Might", classID: 4, subclassID: 4),
                                    3: try info("Linen Bag", classID: 1), 4: try info("Small Ammo Pouch", classID: 11, subclassID: 3)]
        let knows = AskSearch.nameChecker(catalog)
        func name(_ reply: String, _ request: String) throws -> String {
            try AskSearch.filter(from: reply, request: request, knows: knows).text
        }
        // A real name that narrows the search.
        #expect(try name(#"{"kind": "Consumables > Potions", "name": "healing"}"#, "cheap healing potions") == "healing")
        // The request handed back as a name.
        #expect(try name(#"{"kind": "Weapons > Daggers", "name": "most expensive epic daggers"}"#, "most expensive epic daggers").isEmpty)
        // A real name that only repeats the type and slot already chosen.
        #expect(try name(#"{"kind": "Armor > Plate", "name": "plate boots"}"#, "plate boots").isEmpty)
        #expect(try name(#"{"kind": "Containers > Bags", "name": "Bags"}"#, "bags").isEmpty)
        // Plural of a real name.
        #expect(try name(#"{"kind": null, "name": "linen bags"}"#, "linen bags") == "linen bag")
        // A real name, but of nothing in the category chosen.
        #expect(try name(#"{"kind": "Projectiles > Bullets", "name": "ammo"}"#, "ammo for my gun").isEmpty)
        #expect(try name(#"{"kind": "Quivers > Ammo Pouches", "name": "small"}"#, "a small ammo pouch") == "small")
    }

    @Test func jewelleryAndCloaksDropTheArmorType() throws {
        let ring = try AskSearch.filter(from: #"{"kind": "Armor > Librams", "name": null}"#, request: "a ring for a level 30 mage")
        #expect(ring.category == "Armor")
        #expect(ring.sub == nil)
        #expect(ring.slot == .finger)
        #expect(ring.maxLevel == 30)
        let gloves = try AskSearch.filter(from: #"{"kind": "Armor > Leather", "name": null}"#, request: "leather gloves")
        #expect(kind(gloves) == "Leather")
        #expect(gloves.slot == .hands)
        // Somewhere it's worn means armor even when the model said otherwise.
        let boots = try AskSearch.filter(from: #"{"kind": "Weapons > Guns", "name": null}"#, request: "boots")
        #expect(boots.category == "Armor")
        #expect(boots.slot == .feet)
    }

    @Test func mostExpensiveSortsHighestFirst() throws {
        let filter = try AskSearch.filter(from: #"{"kind": "Weapons > Daggers"}"#, request: "most expensive epic daggers")
        #expect(filter.sort == .price)
        #expect(filter.descending)
        #expect(filter.minQuality == 4)
    }

    @Test func aReplyThatSaysNothingIsUnreadable() {
        #expect(throws: MarketAIError.unreadable) { try AskSearch.filter(from: "I can't help with that.", request: "hello") }
        #expect(throws: MarketAIError.unreadable) { try AskSearch.filter(from: #"{"name": null, "kind": null}"#, request: "hello") }
        #expect(throws: MarketAIError.unreadable) { try AskSearch.filter(from: #"{"name": "a"}"#, request: "a") }
    }

    @Test func theInstructionsNameEveryKindAndFitAnOnDeviceModel() {
        let text = AskSearch.instructions
        #expect(AskSearch.kinds.count == ItemCategory.all.count + ItemCategory.all.map(\.subs.count).reduce(0, +))
        for kind in AskSearch.kinds {
            #expect(text.contains("\n\(kind)\n"))
        }
        // Every example's kind is one the app has.
        #expect(text.contains(#""kind": "Consumables > Potions""#) && AskSearch.kinds.contains("Consumables > Potions"))
        // Apple's on-device model takes about 4,000 tokens in all; at roughly four characters a token this
        // leaves most of it for the question and the answer.
        #expect(text.count < 5_000)
    }

    @Test func askShowsTheModelTheRequestWithoutItsPrice() async throws {
        let engine = FakeEngine(#"{"kind": "Trade Goods > Herbs", "name": null}"#, source: .device)
        let result = try await AskSearch.ask("  cheap herbs under 10 silver ", using: engine)
        #expect(engine.prompts == ["Request: cheap herbs"])
        #expect(engine.routes == [.deviceFirst])
        #expect(result.source == .device)
        #expect(result.filter.categoryValue?.sub(result.filter.sub)?.name == "Herbs")
        #expect(result.filter.maxPrice == 1_000)
        #expect(result.filter.sort == .price)
    }

    @Test func anItemNameOrABarePriceNeedsNoModel() async throws {
        let engine = FakeEngine("never asked")
        let knows = AskSearch.nameChecker([1: try info("Copper Ore")])
        let named = try await AskSearch.ask("copper ore", knows: knows, using: engine)
        #expect(named.filter.text == "copper ore")
        #expect(named.source == nil)
        let priced = try await AskSearch.ask("under 5 silver", knows: knows, using: engine)
        #expect(priced.filter.maxPrice == 500)
        #expect(priced.source == nil)
        #expect(engine.prompts.isEmpty)
    }

    @Test func anUnreadableAnswerIsAskedOnceMoreTheOtherModelFirst() async throws {
        let engine = FakeEngine("I'd be happy to help!")
        await #expect(throws: MarketAIError.unreadable) { try await AskSearch.ask("swords", using: engine) }
        #expect(engine.routes == [.deviceFirst, .cloudFirst])
    }

    @Test func summarySaysWhatTheSearchBecame() throws {
        let filter = try AskSearch.filter(from: #"{"kind": "Armor > Cloth", "name": "silk"}"#,
                                          request: "green silk cloth chest under level 30 under 2 gold")
        #expect(AskSearch.summary(of: filter) == "\u{201C}silk\u{201D} · Cloth · Chest · Uncommon or better · up to level 30 · under 2g")
        var levels = AuctionFilter()
        levels.minLevel = 10
        levels.maxLevel = 20
        #expect(AskSearch.summary(of: levels) == "level 10–20")
    }
}

@Suite("Search price limit")
struct PriceLimitTests {
    @Test func keepsOnlyListedItemsAtOrUnderTheLimit() throws {
        let catalog: ItemCatalog = [1: try info("Linen Bag", classID: 1), 2: try info("Wool Bag", classID: 1),
                                    3: try info("Silk Bag", classID: 1), 4: try info("Rune Bag", classID: 1)]
        var filter = AuctionFilter()
        filter.choose(category: "Containers")
        filter.maxPrice = 500
        filter.listedOnly = false
        filter.sort = .price
        let hits = filter.results(catalog: catalog, prices: [1: price(200), 2: price(500), 3: price(501)])
        // The unlisted bag has no price, so it can't be under any limit.
        #expect(hits.map(\.id) == [1, 2])
    }

    @Test func aLimitAloneIsEnoughToSearch() {
        var filter = AuctionFilter()
        #expect(!filter.canSearch)
        filter.maxPrice = 100
        #expect(filter.canSearch)
    }
}

@Suite("Price read")
struct ItemInsightTests {
    /// Hourly points whose lowest price and quantity run from the first value to the last.
    private func history(prices: [Copper], quantities: [Int]? = nil) -> ItemHistory {
        ItemHistory(hourly: prices.enumerated().map { index, low in
            HistoryPoint(time: index, min: low, market: low, quantity: quantities?[index] ?? 10)
        }, daily: [])
    }

    @Test func cheapAgainstUsualIsATimeToBuyAndDearATimeToSell() {
        let cheap = ItemInsight.read(price: price(8_000, quantity: 60, usual: 10_000), vendor: 0, history: nil)
        #expect(cheap == PriceRead(verdict: .buy, notes: ["It's selling 20% below its usual price."]))
        let dear = ItemInsight.read(price: price(19_000, quantity: 60, usual: 10_000), vendor: 0, history: nil)
        #expect(dear == PriceRead(verdict: .sell, notes: ["It's selling 90% above its usual price."]))
        let fair = ItemInsight.read(price: price(10_900, quantity: 60, usual: 10_000), vendor: 0, history: nil)
        #expect(fair == PriceRead(verdict: .fair, notes: ["It's selling close to its usual price."]))
    }

    @Test func withNoUsualPriceTheLastThreeDaysDecide() {
        let range = history(prices: [100, 200, 300, 400, 500, 600, 700, 800, 900, 1_000, 900, 800])
        #expect(ItemInsight.read(price: price(150, quantity: 9), vendor: 0, history: range).verdict == .buy)
        #expect(ItemInsight.read(price: price(950, quantity: 9), vendor: 0, history: range).verdict == .sell)
        #expect(ItemInsight.read(price: price(500, quantity: 9), vendor: 0, history: range).verdict == .fair)
        let none = ItemInsight.read(price: price(500, quantity: 9), vendor: 0, history: nil)
        #expect(none == PriceRead(verdict: .unclear, notes: ["There isn't enough price history yet to say what it usually sells for."]))
    }

    @Test func notesCoverTrendSupplyVendorAndThinSupply() {
        let read = ItemInsight.read(price: price(1_000, quantity: 2, usual: 1_000), vendor: 950,
                                    history: history(prices: [1_250, 1_000], quantities: [40, 10]))
        #expect(read.notes == [
            "It's selling close to its usual price.",
            "The price has fallen 20% over the last 3 days.",
            "There is 75% less listed than 3 days ago, which tends to push the price up.",
            "A vendor pays nearly as much as it costs, so there's little to lose buying it.",
            "Only 2 are listed, so one sale can change the price a lot.",
        ])
        let under = ItemInsight.read(price: price(900, quantity: 50, usual: 1_000), vendor: 950,
                                     history: history(prices: [800, 900], quantities: [10, 30]))
        #expect(under.notes == [
            "It's selling close to its usual price.",
            "The price has risen 13% over the last 3 days.",
            "There is 200% more listed than 3 days ago, which tends to push the price down.",
            "A vendor pays more than this costs, so it can be sold to a vendor at a profit.",
        ])
    }

    @Test func noNoteStatesAPrice() {
        let read = ItemInsight.read(price: price(123_456, quantity: 1, usual: 500_000), vendor: 120_000,
                                    history: history(prices: [200_000, 123_456], quantities: [10, 1]))
        #expect(read.notes.count == 5)
        #expect(!MarketAI.inventsNumbers(read.plainText, given: "75% 38% 90% 3 1"))
    }

    @Test func promptGivesTheVerdictAndNotes() {
        let read = PriceRead(verdict: .sell, notes: ["It's selling 90% above its usual price.", "Only 1 is listed."])
        #expect(ItemInsight.prompt(name: "Iron Bar", read: read) == """
        Item: Iron Bar
        Verdict: A good time to sell
        Notes:
        - It's selling 90% above its usual price.
        - Only 1 is listed.
        """)
    }

    @Test func anAnswerMustKeepTheFiguresAndTheVerdict() {
        let read = PriceRead(verdict: .sell, notes: ["It's selling 90% above its usual price.", "The price has risen 20% over the last 3 days."])
        let prompt = ItemInsight.prompt(name: "Iron Bar", read: read)
        #expect(ItemInsight.isFaithful("It's well above usual, 90% over, after rising 20% in 3 days. A good time to sell.", to: read, given: prompt))
        // A price the notes never gave.
        #expect(!ItemInsight.isFaithful("It's selling for 2g 15s, which is 90% above usual.", to: read, given: prompt))
        // A percentage of its own.
        #expect(!ItemInsight.isFaithful("It's 95% above usual.", to: read, given: prompt))
        // The opposite advice.
        #expect(!ItemInsight.isFaithful("At 90% above usual it's a good time to buy.", to: read, given: prompt))
        #expect(!ItemInsight.isFaithful("It's 90% above usual, so it's a good time to purchase one.", to: read, given: prompt))
        let fair = PriceRead(verdict: .fair, notes: ["It's selling close to its usual price."])
        let fairPrompt = ItemInsight.prompt(name: "Iron Bar", read: fair)
        #expect(ItemInsight.isFaithful("It's a fair price to buy or sell right now.", to: fair, given: fairPrompt))
        #expect(!ItemInsight.isFaithful("It's near its usual price, a great time to list yours.", to: fair, given: fairPrompt))
    }

    @Test func explainUsesAFaithfulAnswerAndSaysWhereItRan() async {
        let read = PriceRead(verdict: .buy, notes: ["It's selling 20% below its usual price."])
        let engine = FakeEngine("\n  It's 20% under its usual price, so it's worth picking up.  \n", source: .device)
        let answer = await ItemInsight.explain(name: "Iron Bar", read: read, using: engine)
        #expect(answer == AIAnswer(text: "It's 20% under its usual price, so it's worth picking up.", source: .device))
        #expect(engine.routes == [.deviceFirst])
    }

    @Test func explainFallsBackToTheNotesWhenNoAnswerCanBeTrusted() async {
        let read = PriceRead(verdict: .buy, notes: ["It's selling 20% below its usual price.", "Only 1 is listed."])
        let engine = FakeEngine("It's selling for 5s, which is a steal.")
        let unfaithful = await ItemInsight.explain(name: "Iron Bar", read: read, using: engine)
        #expect(unfaithful == AIAnswer(text: "It's selling 20% below its usual price. Only 1 is listed.", source: nil))
        #expect(engine.routes == [.deviceFirst, .cloudFirst])
        engine.failure = AIUnavailable()
        let failed = await ItemInsight.explain(name: "Iron Bar", read: read, using: engine)
        #expect(failed.text == read.plainText)
        #expect(failed.source == nil)
    }
}

@Suite("Made-up figures")
struct InventedNumberTests {
    @Test func pricesAndPercentagesMustMatchInFull() {
        let given = "It costs 2g 15s now, 20% below usual. Buy 8 over the last 3 days."
        #expect(!MarketAI.inventsNumbers("At 2g 15s it is 20% under usual, after 3 days.", given: given))
        #expect(MarketAI.inventsNumbers("At 2g it is a bargain.", given: given))
        #expect(MarketAI.inventsNumbers("It is 15% under usual.", given: given))
        #expect(MarketAI.inventsNumbers("It sells for 1.1g.", given: given))
        #expect(MarketAI.inventsNumbers("Buy 9 of them.", given: given))
        #expect(!MarketAI.inventsNumbers("Buy 8 of them.", given: given))
        #expect(!MarketAI.inventsNumbers("No figures at all.", given: given))
        #expect(!MarketAI.inventsNumbers("It costs 1,250g.", given: "Price: 1,250g"))
    }
}

@Suite("Market brief")
struct MarketBriefTests {
    private func deal(_ id: Int, cost: Copper, profit: Copper) -> ScoredDeal {
        ScoredDeal(deal: Deal(id: id, min: 1, usual: 2, qty: 1, cheap: []), units: 3, cost: cost, profit: profit, percentOff: 40)
    }

    private func flip(_ id: Int, cost: Copper, profit: Copper) -> Flip {
        Flip(id: id, min: 1, sell: 2, units: 4, cost: cost, profit: profit, qty: 4)
    }

    private func reset(_ id: Int, cost: Copper, profit: Copper) -> ResetCandidate {
        ResetCandidate(id: id, min: 1, usual: 2, sell: 1, qty: 9, units: 9, cost: cost, profit: profit, floor: cost / 2)
    }

    @Test func offersOnlyWhatTheBudgetReachesOncePerItem() {
        let options = MarketBriefing.opportunities(
            budget: 10_000,
            deals: [deal(1, cost: 4_000, profit: 900), deal(2, cost: 20_000, profit: 9_000), deal(3, cost: 100, profit: 0)],
            flips: [flip(1, cost: 500, profit: 50), flip(4, cost: 600, profit: 60)],
            resets: [reset(5, cost: 10_000, profit: 2_000), reset(6, cost: 10_001, profit: 5_000)])
        #expect(options.map(\.id) == [1, 4, 5])
        #expect(options.map(\.action) == [.buy, .flip, .reset])
        #expect(options[2].floor == 5_000)
    }

    @Test func listsAreCappedSoThePromptStaysSmall() {
        let deals = (1...40).map { deal($0, cost: 100, profit: 10) }
        let flips = (41...80).map { flip($0, cost: 100, profit: 10) }
        let resets = (81...120).map { reset($0, cost: 100, profit: 10) }
        let options = MarketBriefing.opportunities(budget: 1_000_000, deals: deals, flips: flips, resets: resets)
        #expect(options.count == 24)
        let prompt = MarketBriefing.prompt(budget: 1_000_000, opportunities: options) { "Some Fairly Long Item Name \($0)" }
        #expect((prompt + MarketBriefing.instructions).count < 6_000)
    }

    @Test func promptGivesEachOpportunityItsNumbers() {
        let options = MarketBriefing.opportunities(budget: 50_000, deals: [deal(1, cost: 4_000, profit: 900)],
                                                   flips: [flip(2, cost: 600, profit: 60)],
                                                   resets: [reset(3, cost: 10_000, profit: 2_000)])
        let prompt = MarketBriefing.prompt(budget: 50_000, opportunities: options) { ["", "Iron Bar", "Wool Cloth", "Copper Ore"][$0] }
        #expect(prompt == """
        Budget: 5g

        Opportunities:
        id 1, buy, Iron Bar: buy 3 for 40s, expected profit 9s, 40% under usual
        id 2, flip, Wool Cloth: buy 4 for 6s, certain profit 60c
        id 3, reset, Copper Ore: buy 9 for 1g, expected profit 20s, a vendor would still pay 50s
        """)
    }

    @Test func briefKeepsTheAppsNumbersAndDropsInventedOrRepeatedPicks() throws {
        let options = MarketBriefing.opportunities(budget: 50_000, deals: [deal(1, cost: 4_000, profit: 900)],
                                                   flips: [flip(2, cost: 600, profit: 60)], resets: [])
        let brief = try MarketBriefing.brief(from: """
        ```json
        {"summary": " Flip first, then the bars. ", "picks": [
          {"id": 2, "why": "Certain money."}, {"id": "1", "why": "It's 40% under usual."},
          {"id": 99, "why": "Made up."}, {"id": 2, "why": "Again."}, {"why": "No id."}]}
        ```
        """, opportunities: options, budget: 50_000)
        #expect(brief.summary == "Flip first, then the bars.")
        #expect(brief.picks.map(\.id) == [2, 1])
        #expect(brief.picks.map(\.opportunity.action) == [.flip, .buy])
        #expect(brief.picks[0].why == "Certain money.")
        // A reason with a figure in it is dropped; the row shows the real figures anyway.
        #expect(brief.picks[1].why.isEmpty)
        #expect(brief.cost == 4_600)
        #expect(brief.profit == 960)
    }

    @Test func briefNeverGoesOverBudgetOrPastFivePicks() throws {
        let deals = (1...8).map { deal($0, cost: 3_000, profit: 100) }
        let options = MarketBriefing.opportunities(budget: 10_000, deals: deals, flips: [], resets: [])
        let all = (1...8).map { #"{"id": \#($0), "why": "ok"}"# }.joined(separator: ",")
        let tight = try MarketBriefing.brief(from: #"{"summary": "Plan.", "picks": [\#(all)]}"#, opportunities: options, budget: 10_000)
        #expect(tight.picks.map(\.id) == [1, 2, 3])
        #expect(tight.cost <= 10_000)
        let roomy = try MarketBriefing.brief(from: #"{"summary": "Plan.", "picks": [\#(all)]}"#, opportunities: options, budget: 1_000_000)
        #expect(roomy.picks.count == MarketBriefing.maxPicks)
    }

    @Test func aSummaryWithFiguresOrNoneAtAllIsReplacedAndNoPicksIsUnreadable() throws {
        let options = MarketBriefing.opportunities(budget: 50_000, deals: [deal(1, cost: 4_000, profit: 900)], flips: [], resets: [])
        let made = try MarketBriefing.brief(from: #"{"summary": "Spend 10g 1s on bars.", "picks": [{"id": 1}]}"#, opportunities: options, budget: 50_000)
        #expect(made.summary == MarketBriefing.plainSummary)
        let missing = try MarketBriefing.brief(from: #"{"picks": [{"id": 1}]}"#, opportunities: options, budget: 50_000)
        #expect(missing.summary == MarketBriefing.plainSummary)
        #expect(throws: MarketAIError.unreadable) {
            try MarketBriefing.brief(from: #"{"summary": "Nothing fits.", "picks": [{"id": 99}]}"#, opportunities: options, budget: 50_000)
        }
        #expect(throws: MarketAIError.unreadable) { try MarketBriefing.brief(from: "no plan", opportunities: options, budget: 50_000) }
    }

    @Test func anUnreadablePlanIsAskedForOnceMoreFromTheOtherModel() async throws {
        let options = MarketBriefing.opportunities(budget: 50_000, deals: [deal(1, cost: 4_000, profit: 900)], flips: [], resets: [])
        let engine = FakeEngine("Here is my plan: buy things.")
        await #expect(throws: MarketAIError.unreadable) {
            try await MarketBriefing.write(budget: 50_000, opportunities: options, name: { _ in "Iron Bar" }, using: engine)
        }
        #expect(engine.routes == [.cloudFirst, .deviceFirst])
    }

    @Test func writeAsksTheCloudFirstAndPassesOnWhereItRan() async throws {
        let options = MarketBriefing.opportunities(budget: 50_000, deals: [deal(1, cost: 4_000, profit: 900)], flips: [], resets: [])
        let engine = FakeEngine(#"{"summary": "Buy the bars.", "picks": [{"id": 1, "why": "Cheap."}]}"#, source: .cloud)
        let brief = try await MarketBriefing.write(budget: 50_000, opportunities: options, name: { _ in "Iron Bar" }, using: engine)
        #expect(engine.routes == [.cloudFirst])
        #expect(engine.prompts.first?.contains("id 1, buy, Iron Bar") == true)
        #expect(brief.source == .cloud)
        #expect(brief.picks.map(\.id) == [1])
    }
}

@Suite("Deal scan")
struct DealScanTests {
    private func deal(_ id: Int, cost: Copper = 4_000, profit: Copper = 900) -> ScoredDeal {
        ScoredDeal(deal: Deal(id: id, min: 1, usual: 2, qty: 1, cheap: []), units: 3, cost: cost, profit: profit, percentOff: 40)
    }

    /// Three pieces of armor, an ore, a sword with no usual price yet, and something outside every category.
    private func market() throws -> (catalog: ItemCatalog, prices: [ItemID: ItemPrice], deals: [ScoredDeal]) {
        let catalog: ItemCatalog = [
            1: try info("Robe", quality: 3, classID: 4, subclassID: 1, vendor: 500),
            2: try info("Vest", quality: 2, classID: 4, subclassID: 2),
            3: try info("Hood", quality: 2, classID: 4, subclassID: 1),
            4: try info("Ore", classID: 7, subclassID: 7),
            5: try info("Blade", quality: 2, classID: 2, subclassID: 7),
            6: try info("Oddity", classID: 99, subclassID: 0),
        ]
        let prices: [ItemID: ItemPrice] = [
            1: price(600, quantity: 2, usual: 1_000), 2: price(900, quantity: 10, usual: 1_000),
            3: price(500, quantity: 1, usual: 1_000), 4: price(700, quantity: 50, usual: 1_000),
        ]
        return (catalog, prices, [1, 4, 2, 6, 5, 3].map { deal($0) })
    }

    @Test func aCategoryScanKeepsTheAppsOrderAndNumbers() throws {
        let m = try market()
        let armor = DealScanning.candidates(scope: "Armor", deals: m.deals, catalog: m.catalog, prices: m.prices)
        #expect(armor.map(\.id) == [1, 2, 3])
        #expect(armor[0] == ScanCandidate(id: 1, category: "Armor", quality: 3, units: 3, cost: 4_000, profit: 900,
                                          percentOff: 40, listed: 2, vendorBack: 1_500))
        // The whole market takes every category, and leaves out what belongs to none.
        let all = DealScanning.candidates(scope: DealScanning.wholeMarket, deals: m.deals, catalog: m.catalog, prices: m.prices)
        #expect(all.map(\.id) == [1, 4, 2, 5, 3])
        #expect(all.map(\.category) == ["Armor", "Trade Goods", "Armor", "Weapons", "Armor"])
        // With no price on record, the deal's own count of listings stands in.
        #expect(all[3].listed == 1)
        #expect(DealScanning.scopes.first == DealScanning.wholeMarket)
        #expect(DealScanning.scopes.contains("Recipes"))
        // Switched off remotely, the whole market isn't offered; the categories all are.
        #expect(DealScanning.scopes(wholeMarket: true) == DealScanning.scopes)
        #expect(DealScanning.scopes(wholeMarket: false) == Array(DealScanning.scopes.dropFirst()))
        #expect(FakeEngine("").offersWholeMarketScan)
    }

    @Test func theWholeMarketTakesOnlyTheBestFewOfEachCategory() throws {
        var catalog: ItemCatalog = [:]
        for id in 1...8 { catalog[id] = try info("Robe \(id)", classID: 4, subclassID: 1) }
        catalog[9] = try info("Ore", classID: 7, subclassID: 7)
        let deals = (1...9).map { deal($0) }
        let all = DealScanning.candidates(scope: DealScanning.wholeMarket, deals: deals, catalog: catalog, prices: [:])
        #expect(all.map(\.id) == [1, 2, 3, 9])
        let armor = DealScanning.candidates(scope: "Armor", deals: deals, catalog: catalog, prices: [:])
        #expect(armor.count == 8)
    }

    @Test func theNotesAreWorkedOutFromThePrices() throws {
        let m = try market()
        #expect(DealScanning.notes(scope: "Armor", deals: m.deals, catalog: m.catalog, prices: m.prices) == [
            "67% of the items listed in Armor are selling at least 15% under their usual price.",
            "More of the deals are in Cloth than anywhere else.",
            "67% of the deals have 3 or fewer listed, so their usual price is less certain.",
        ])
        #expect(DealScanning.notes(scope: DealScanning.wholeMarket, deals: m.deals, catalog: m.catalog, prices: m.prices) == [
            "75% of the items listed on the auction house are selling at least 15% under their usual price.",
            "More of the deals are in Armor than anywhere else.",
            "60% of the deals have 3 or fewer listed, so their usual price is less certain.",
        ])
        #expect(DealScanning.notes(scope: "Recipes", deals: m.deals, catalog: m.catalog, prices: m.prices).isEmpty)
    }

    @Test func thePromptGivesEachDealItsNumbers() throws {
        let m = try market()
        let candidates = DealScanning.candidates(scope: "Armor", deals: m.deals, catalog: m.catalog, prices: m.prices)
        let prompt = DealScanning.prompt(scope: "Armor", notes: ["A note."], candidates: candidates) { m.catalog[$0]?.name ?? "?" }
        let lines = prompt.components(separatedBy: "\n")
        #expect(lines.prefix(3) == ["Part of the market: Armor", "Notes:", "- A note."])
        #expect(lines.contains("id 1, Rare, Robe: buy 3 for 40s, 40% under usual, expected profit 9s, 2 listed, a vendor would pay back 15s"))
        #expect(lines.contains("id 2, Uncommon, Vest: buy 3 for 40s, 40% under usual, expected profit 9s, 10 listed"))
    }

    @Test func aReplyOnlyRanksAndExplains() throws {
        let m = try market()
        let candidates = DealScanning.candidates(scope: "Armor", deals: m.deals, catalog: m.catalog, prices: m.prices)
        let reply = #"""
        Here you go: {"take": "The cloth pieces stand out.", "picks": [
          {"id": 3, "why": "A vendor covers most of it."}, {"id": 99, "why": "Made up."}, {"id": "1", "why": "Earns 9s."},
          {"id": 3, "why": "Again."}, {"id": 2.0, "why": "Twenty-three are listed."}]}
        """#
        let read = try DealScanning.scan(from: reply, candidates: candidates)
        #expect(read.take == "The cloth pieces stand out.")
        #expect(read.picks.map(\.id) == [3, 1, 2])
        #expect(read.picks.map(\.why) == ["A vendor covers most of it.", "", ""])
        #expect(read.picks[1].candidate.profit == 900)
        // A sentence in lower case with no full stop is tidied.
        let untidy = try DealScanning.scan(from: #"{"take": "cloth stands out", "picks": [{"id": 1, "why": "a vendor covers it!"}]}"#, candidates: candidates)
        #expect(untidy.take == "Cloth stands out.")
        #expect(untidy.picks.map(\.why) == ["A vendor covers it!"])
        // A take with a figure in it is dropped; the picks stand.
        let figured = try DealScanning.scan(from: #"{"take": "Two of these are 40% off.", "picks": [{"id": 1}]}"#, candidates: candidates)
        #expect(figured.take.isEmpty)
        #expect(figured.picks.map(\.id) == [1])
        #expect(throws: MarketAIError.unreadable) { try DealScanning.scan(from: #"{"take": "Nothing.", "picks": [{"id": 99}]}"#, candidates: candidates) }
        #expect(throws: MarketAIError.unreadable) { try DealScanning.scan(from: "no scan", candidates: candidates) }
    }

    @Test func noMoreThanFivePicksAreKept() throws {
        var catalog: ItemCatalog = [:]
        for id in 1...8 { catalog[id] = try info("Robe \(id)", classID: 4, subclassID: 1) }
        let candidates = DealScanning.candidates(scope: "Armor", deals: (1...8).map { deal($0) }, catalog: catalog, prices: [:])
        let all = (1...8).map { #"{"id": \#($0)}"# }.joined(separator: ",")
        let read = try DealScanning.scan(from: #"{"picks": [\#(all)]}"#, candidates: candidates)
        #expect(read.picks.count == DealScanning.maxPicks)
    }

    @Test func aCategoryGoesToThePhoneFirstAndTheWholeMarketToTheCloud() async throws {
        let m = try market()
        let name: @Sendable (ItemID) -> String = { _ in "Robe" }
        let armor = DealScanning.candidates(scope: "Armor", deals: m.deals, catalog: m.catalog, prices: m.prices)
        let phone = FakeEngine(#"{"take": "Cloth stands out.", "picks": [{"id": 1, "why": "Safe."}]}"#, source: .device)
        let scan = try await DealScanning.run(scope: "Armor", candidates: armor, notes: ["A note."], name: name, using: phone)
        #expect(phone.routes == [.deviceFirst])
        #expect(phone.prompts.first?.contains("id 1, Rare, Robe") == true)
        #expect(scan == DealScan(scope: "Armor", notes: ["A note."], take: "Cloth stands out.",
                                 picks: [ScanPick(candidate: armor[0], why: "Safe.")], source: .device))

        let all = DealScanning.candidates(scope: DealScanning.wholeMarket, deals: m.deals, catalog: m.catalog, prices: m.prices)
        let cloud = FakeEngine(#"{"picks": [{"id": 4}]}"#, source: .cloud)
        let market = try await DealScanning.run(scope: DealScanning.wholeMarket, candidates: all, notes: [], name: name, using: cloud)
        #expect(cloud.routes == [.cloudFirst])
        #expect(market.source == .cloud)
        #expect(market.picks.map(\.id) == [4])
    }

    @Test func anUnreadableScanIsAskedForOnceMoreFromTheOtherModel() async throws {
        let m = try market()
        let armor = DealScanning.candidates(scope: "Armor", deals: m.deals, catalog: m.catalog, prices: m.prices)
        let engine = FakeEngine("These all look good to me.")
        await #expect(throws: MarketAIError.unreadable) {
            try await DealScanning.run(scope: "Armor", candidates: armor, notes: [], name: { _ in "Robe" }, using: engine)
        }
        #expect(engine.routes == [.deviceFirst, .cloudFirst])
    }
}

@Suite("Numbers in a sentence")
struct StatesNumberTests {
    @Test func digitsAndSpelledOutNumbersCountButOneDoesNot() {
        #expect(MarketAI.statesNumber("about 3 left"))
        #expect(MarketAI.statesNumber("Twenty-three listings back it up."))
        #expect(MarketAI.statesNumber("Fourteen sold"))
        #expect(!MarketAI.statesNumber("One of the safest buys here."))
        #expect(!MarketAI.statesNumber("A vendor covers most of the cost."))
        #expect(!MarketAI.statesNumber("Often tens of sellers compete."))
    }
}

/// Counts how often each model and the permission were asked.
private actor Calls {
    private(set) var device = 0, cloud = 0, asked = 0
    func onDevice() { device += 1 }
    func inCloud() { cloud += 1 }
    func ask() { asked += 1 }
}

@Suite("Keeping the cloud behind permission")
struct AIRoutingTests {
    private struct Broken: Error {}

    /// Runs a request with a phone model that answers, fails or is missing, and a cloud that always answers.
    private func run(_ route: AIRoute, device: Bool? = true, allow: Bool, calls: Calls) async throws -> AIAnswer {
        var onDevice: (@Sendable () async throws -> String)?
        if let works = device {
            onDevice = {
                await calls.onDevice()
                guard works else { throw Broken() }
                return "phone"
            }
        }
        return try await AIRouting.answer(
            route: route, device: onDevice,
            cloud: { await calls.inCloud(); return "cloud" },
            mayUseCloud: { await calls.ask(); return allow })
    }

    @Test func anAnswerFromThePhoneNeverRaisesTheQuestion() async throws {
        let calls = Calls()
        let answer = try await run(.deviceFirst, allow: false, calls: calls)
        #expect(answer == AIAnswer(text: "phone", source: .device))
        #expect(await calls.asked == 0)
        #expect(await calls.cloud == 0)
    }

    @Test func theCloudIsAskedOnlyAfterAYes() async throws {
        let calls = Calls()
        let answer = try await run(.deviceFirst, device: false, allow: true, calls: calls)
        #expect(answer == AIAnswer(text: "cloud", source: .cloud))
        #expect(await calls.asked == 1)
        #expect(await calls.cloud == 1)
    }

    @Test func aNoSendsNothingAndSaysTheCloudIsOff() async {
        for device in [false, nil] as [Bool?] {
            let calls = Calls()
            await #expect(throws: CloudNotAllowed()) {
                try await run(.deviceFirst, device: device, allow: false, calls: calls)
            }
            #expect(await calls.cloud == 0)
        }
    }

    @Test func aCloudFirstJobFallsBackToThePhoneAfterANo() async throws {
        let calls = Calls()
        let answer = try await run(.cloudFirst, allow: false, calls: calls)
        #expect(answer.source == .device)
        #expect(await calls.asked == 1)
        #expect(await calls.cloud == 0)
    }

    @Test func withNoModelAtAllTheAssistantIsUnavailable() async {
        await #expect(throws: AIUnavailable()) {
            try await AIRouting.answer(route: .deviceFirst, device: nil, cloud: nil, mayUseCloud: { true })
        }
    }
}

@Suite("The answer about cloud answers")
@MainActor
struct CloudPermissionTests {
    @Test func theFirstRequestWaitsForAnAnswerAndLaterOnesDoNotAsk() async {
        let defaults = UserDefaults(suiteName: UUID().uuidString)!
        let permission = CloudPermission(defaults: defaults)
        #expect(permission.isAllowed == nil)
        async let first = permission.request()
        while !permission.isAsking { await Task.yield() }
        permission.answer(true)
        #expect(await first)
        #expect(!permission.isAsking)
        #expect(await permission.request())
        #expect(!permission.isAsking)
        // The answer is kept for the next launch.
        #expect(CloudPermission(defaults: defaults).isAllowed == true)
    }

    @Test func aNoIsKeptAndTheSwitchCanChangeIt() async {
        let defaults = UserDefaults(suiteName: UUID().uuidString)!
        let permission = CloudPermission(defaults: defaults)
        async let first = permission.request()
        while !permission.isAsking { await Task.yield() }
        permission.answer(false)
        #expect(await first == false)
        #expect(await CloudPermission(defaults: defaults).request() == false)
        permission.answer(true)
        #expect(await CloudPermission(defaults: defaults).request())
    }

    @Test func aQuestionClosedUnansweredSendsNothingAndIsAskedAgain() async {
        let permission = CloudPermission(defaults: UserDefaults(suiteName: UUID().uuidString)!)
        async let first = permission.request()
        while !permission.isAsking { await Task.yield() }
        permission.closedUnanswered()
        #expect(await first == false)
        #expect(permission.isAllowed == nil)
    }
}
