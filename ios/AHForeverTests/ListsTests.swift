import Foundation
import Testing
@testable import AHForever

private func info(_ name: String) throws -> ItemInfo {
    let json = #"["\#(name)",1,7,0,0,1,0,1,"NON_EQUIP",null]"#
    return try JSONDecoder().decode(ItemInfo.self, from: Data(json.utf8))
}

private func price(_ min: Copper = 100, quantity: Int = 1) -> ItemPrice {
    ItemPrice(min: min, market: min, quantity: quantity, listingCount: 1, usual: nil)
}

private func writ(_ id: Int, prof: String = "ALCHEMY", rep: Int = 100, total: Copper? = 1000, bop: Bool = false) -> Writ {
    Writ(id: id, item: 1, count: 1, name: "W", tier: "J", rep: rep, prof: prof, npc: nil, zone: nil,
         writPrice: 1, writQty: 1, itemPrice: total, itemQty: 1, bop: bop, total: total)
}

@Suite("Search")
struct SearchTests {
    @Test func startsWithThenListedThenName() throws {
        let catalog: ItemCatalog = [1: try info("Iron Bar"), 2: try info("Bar Stool"), 3: try info("Copper Bar"),
                                    4: try info("Barrel"), 5: try info("Tin Bar")]
        let hits = Lists.search("bar", catalog: catalog, prices: [2: price(), 1: price()])
        let ids = hits.map(\.id)
        // Listed starts-with, unlisted starts-with, listed contains, unlisted contains.
        #expect(ids == [2, 4, 1, 3, 5])
    }

    @Test func ignoresCaseAndNeedsTwoLetters() throws {
        let catalog: ItemCatalog = [1: try info("Arcanite Bar")]
        #expect(Lists.search("ARCA", catalog: catalog, prices: [:]).count == 1)
        #expect(Lists.search(" a ", catalog: catalog, prices: [:]).isEmpty)
    }

    @Test func findsArcaniteInTheLiveCatalog() throws {
        let catalog = try Fixture.decode(ItemCatalog.self, "items.json")
        let prices = try Fixture.decode(Snapshot.self, "current.json").items
        let hits = Lists.search("arcanite b", catalog: catalog, prices: prices)
        #expect(hits.first?.id == 12360)
    }
}

@Suite("More lists")
struct MoreListTests {
    private func flip(_ id: Int, min: Copper, sell: Copper, profit: Copper) -> Flip {
        Flip(id: id, min: min, sell: sell, units: 1, cost: min, profit: profit, qty: 1)
    }

    @Test func itemsWithNoNameAreLeftOutOnceTheCatalogHasLoaded() throws {
        let flips = [flip(1, min: 100, sell: 110, profit: 500), flip(284_282, min: 100, sell: 200, profit: 150)]
        let catalog: ItemCatalog = [1: try info("Iron Bar")]
        #expect(Lists.named(flips, in: catalog).map(\.id) == [1])
        #expect(Lists.named([writ(1), writ(284_282)], in: catalog).map(\.id) == [1])
        // Before the catalog arrives nothing has a name yet, so nothing is hidden.
        #expect(Lists.named(flips, in: [:]).map(\.id) == [1, 284_282])
    }

    @Test func flipsSortAndFilter() {
        let flips = [flip(1, min: 100, sell: 110, profit: 500), flip(2, min: 100, sell: 200, profit: 150),
                     flip(3, min: 100, sell: 999, profit: 50)]
        let byProfit = Lists.flips(flips, settings: .init(), sort: .profit).map(\.id)
        let byEach = Lists.flips(flips, settings: .init(), sort: .each).map(\.id)
        #expect(byProfit == [1, 2])
        #expect(byEach == [2, 1])
    }

    @Test func rareFiltersAndOrder() {
        let rare = [RareFind(id: 1, min: 5, qty: 2, q: 2, why: "Recipe, only 2 up"),
                    RareFind(id: 2, min: 9, qty: 1, q: 4, why: "Epic"),
                    RareFind(id: 3, min: 1, qty: 1, q: 4, why: "First time seen"),
                    RareFind(id: 4, min: 1, qty: 1, q: 3, why: "Back after 30 days")]
        func ids(_ filter: RareFilter) -> [Int] { Lists.rare(rare, filter: filter).map(\.id) }
        #expect(ids(.all) == [2, 3, 4, 1])
        #expect(ids(.epic) == [2, 3])
        #expect(ids(.recipe) == [1])
        #expect(ids(.new) == [3, 4])
    }

    @Test func writsSortByCostPerRepAndFilter() throws {
        let writs = [writ(1, rep: 100, total: 1000), writ(2, prof: "ALCHEMY,TAILORING", rep: 200, total: 1000),
                     writ(3, total: nil), writ(4, prof: "TAILORING", rep: 100, total: 500, bop: true)]
        #expect(Lists.professions(in: writs) == ["ALCHEMY", "TAILORING"])
        let all = Lists.writs(writs, profession: ListPreferences.allProfessions, hideBoP: false)
        let allIDs = all.map(\.id)
        #expect(allIDs == [2, 4, 1, 3])
        #expect(all[0].costPer100Rep == 500)
        #expect(all[3].costPer100Rep == nil)
        let tailoring = Lists.writs(writs, profession: "TAILORING", hideBoP: true).map(\.id)
        #expect(tailoring == [2])
    }

    @Test func liveWritsPriceLast() throws {
        let writs = try Fixture.decode(Snapshot.self, "current.json").writs
        let rows = Lists.writs(writs, profession: ListPreferences.allProfessions, hideBoP: false)
        #expect(rows.count == writs.count)
        #expect(rows.suffix(12).allSatisfy { $0.costPer100Rep == nil })
    }

    @Test func metAlertsComeFirstAndKeepOrder() {
        let alerts = [PriceAlert(id: 1, price: 50), PriceAlert(id: 2, price: 500),
                      PriceAlert(id: 3, price: 50), PriceAlert(id: 4, price: 900)]
        let rows = Lists.alerts(alerts, prices: [1: price(100), 2: price(100), 4: price(100)])
        let ids = rows.map(\.id)
        #expect(ids == [2, 4, 1, 3])
        #expect(rows[0].isMet)
        #expect(!rows[3].isMet)
    }

    @Test func watchedItemsKeepTheOrderTheyWereAdded() {
        let rows = Lists.watch([3, 1, 2], prices: [1: price(100)])
        #expect(rows.map(\.id) == [3, 1, 2])
        #expect(rows[1].price?.min == 100)
        #expect(rows[0].price == nil, "not listed right now")
    }

    @Test func pricesAreTypedAsGoldSilverAndCopper() {
        #expect(CoinAmount(12_345).gold == "1")
        #expect(CoinAmount(12_345).silver == "23")
        #expect(CoinAmount(12_345).copper == "45")
        #expect(CoinAmount(5) == { var a = CoinAmount(); a.copper = "5"; return a }(), "5 copper is not 0.0005 gold")
        #expect(CoinAmount(nil) == CoinAmount())
        var typed = CoinAmount()
        typed.gold = "2"
        typed.copper = "7"
        #expect(typed.total == 20_007, "a blank box is none of that coin")
        #expect(CoinAmount(typed.total) == typed)
        #expect(CoinAmount.cleaned("1a2.3", digits: 2) == "12", "digits only, two for silver and copper")
        let s = DealSettings.parsed(discount: "40", dealProfit: 1_050, flipProfit: 0)
        #expect(s.discount == 40)
        #expect(s.dealProfit == 1_050)
        #expect(s.flipProfit == 0)
    }

    @Test func settingsFormLimits() {
        let s = DealSettings.parsed(discount: "200", dealProfitGold: "1,5", flipProfitGold: "-3")
        #expect(s == DealSettings(discount: 90, dealProfit: 15_000, flipProfit: 0))
        let blank = DealSettings.parsed(discount: "", dealProfitGold: "", flipProfitGold: "")
        #expect(blank == DealSettings())
        #expect(DealSettings.parsed(discount: "1", dealProfitGold: "0", flipProfitGold: "0").discount == 5)
    }
}

@Suite("Farms")
struct FarmTests {
    private func index() throws -> LootIndex {
        LootIndex(catalog: try Fixture.decode(ItemCatalog.self, "items.json"),
                  prices: try Fixture.decode(Snapshot.self, "current.json").items)
    }

    private func farm(items: [String]) -> Farm {
        Farm(id: "x", title: "T", category: "C", zone: "Z", faction: nil,
             items: items.map { FarmItem(name: $0, vendor: nil) })
    }

    @Test func purposeSaysWhatTheFarmIsAndWhatItPays() {
        var scorpions = farm(items: [])
        scorpions.category = "Raw Gold + Skinning"
        scorpions.mobs = [FarmMob(name: "scorpions lvl 54-55", inferred: false), FarmMob(name: "Stonelash Scorpid", inferred: true)]
        #expect(FarmPurpose.sentences(for: scorpions) == [
            "Target: Scorpions.",
            "What you get: coin and loot that sells straight to a vendor and leather from skinning the kills.",
        ])

        var felcloth = farm(items: [])
        felcloth.category = "CLOTH/FELCLOTH"
        #expect(FarmPurpose.sentences(for: felcloth) == ["What you get: felcloth, a high-level tailoring cloth."])

        var route = farm(items: [])
        route.category = "Gathering route (Herbalism/Mining)"
        #expect(FarmPurpose.sentences(for: route) == [
            "A gathering route: follow the path below and pick up every node on the way.",
            "What you get: ore from the veins nearby and herbs.",
        ])

        var misc = farm(items: [])
        misc.category = "MISC"
        #expect(FarmPurpose.sentences(for: misc).isEmpty)
    }

    @Test func bestSellerIsTheDearestListedDrop() {
        #expect(FarmPurpose.bestSeller([("Rugged Leather", 1720), ("Huge Venom Sac", 1500)])
            == "Worth the most right now: Rugged Leather, at 17s 20c on the auction house.")
        #expect(FarmPurpose.bestSeller([]) == nil)
    }

    @Test func bestFarmsRankByGoldPerHourOnePerZone() throws {
        let file = try JSONDecoder().decode(FarmDropFile.self, from: Data("""
            {"killsPerHour":100,"farms":{"a":{"coin":100,"rest":0,"drops":[[1,1,10]]},"b":{"coin":300,"rest":0,"drops":[]},
             "c":{"coin":200,"rest":0,"drops":[]},"h":{"coin":900,"rest":0,"drops":[]}}}
            """.utf8))
        let farms = [
            Farm(id: "a", title: "T", category: "Cloth", level: 10, zone: "One", faction: "Both"),
            Farm(id: "b", title: "T", category: "Raw Gold", level: 20, zone: "One", faction: "Both"),
            Farm(id: "c", title: "T", category: "Raw Gold", level: 30, zone: "Two", faction: "Both"),
            Farm(id: "h", title: "T", category: "Raw Gold", level: 40, zone: "Three", faction: "Horde"),
            // No drop table, so it can't be ranked by gold.
            Farm(id: "n", title: "T", category: "Raw Gold", level: 60, zone: "Four", faction: "Both"),
        ]
        let unlisted: (ItemID) -> Copper? = { _ in nil }
        let listed: (ItemID) -> Copper? = { $0 == 1 ? 2_000 : nil }

        // Nothing on the auction house: coin decides, and the second farm in a zone is left out.
        let plain = FarmCatalog.bestFarms(farms, drops: file, price: unlisted)
        #expect(plain.map(\.id) == ["b", "c"])
        #expect(plain.map(\.perHour) == [30_000, 20_000])
        // A drop that sells well lifts its farm past the one next to it.
        let priced = FarmCatalog.bestFarms(farms, drops: file, price: listed)
        #expect(priced.map(\.id) == ["a", "c"])
        #expect(priced.first?.perHour == 200_000)
        let horde = FarmCatalog.bestFarms(farms, drops: file, faction: "Horde", price: unlisted)
        #expect(horde.map(\.id) == ["h", "b", "c"])
        // Before prices load the list goes by level and shows no figures.
        let waiting = FarmCatalog.bestFarms(farms, drops: file, price: nil)
        #expect(waiting.map(\.id) == ["n", "c", "b"])
        #expect(waiting.allSatisfy { $0.perHour == nil })
    }

    @Test func aSwitchedOffFarmIsLeftOutWithItsDropTable() throws {
        let rest = #""areas":[],"mobs":[],"items":[],"professions":[]"#
        let farms = #"{"farms":[{"id":"a","title":"A","category":"Raw Gold","zone":"One","rowArt":"farm-row-bat","zoneArt":null,\#(rest)},"# +
            #"{"id":"b","title":"B","category":"Raw Gold","zone":"Two",\#(rest)},{"id":"c","title":"C","category":"Raw Gold","zone":"Three",\#(rest)}]}"#
        let drops = #"{"killsPerHour":120,"farms":{"a":{"coin":1,"rest":0,"drops":[]},"b":{"coin":2,"rest":0,"drops":[]}}}"#
        var feed = FarmFeed(farms: farms, drops: drops, active: ["a": true, "b": false], artBase: "https://example.com/art", version: 3)
        let shown = try feed.resolved()
        // "b" is switched off; "c" has no switch, which means on.
        #expect(shown.farms.map(\.id) == ["a", "c"])
        #expect(shown.farms.first?.rowArt == "farm-row-bat")
        #expect(shown.farms.first?.zoneArt == nil)
        #expect(shown.drops?.farms.keys.sorted() == ["a"])
        #expect(shown.artFolder?.absoluteString == "https://example.com/art/app/")
        // A drop table that can't be read only costs the estimates; a list that can't be read is refused.
        feed.drops = "not json"
        #expect(try feed.resolved().drops == nil)
        feed.farms = "not json"
        #expect(throws: (any Error).self) { try feed.resolved() }
        // Picture names come from the server, so only plain ones are used.
        #expect(FarmArt.isSafe("farm-zone-un-goro-crater"))
        #expect(!FarmArt.isSafe("../secrets"))
        #expect(!FarmArt.isSafe(""))
    }

    @Test @MainActor func theFarmListComesFromItsSourceAndIsKeptForNextTime() async throws {
        struct Source: FarmSource {
            var feed: FarmFeed?
            func fetch() async throws -> FarmFeed {
                guard let feed else { throw CocoaError(.fileNoSuchFile) }
                return feed
            }
        }
        let list = #"{"farms":[{"id":"a","title":"A","category":"Raw Gold","zone":"One","areas":[],"mobs":[],"items":[],"professions":[]}]}"#
        let cache = FarmFeedCache(file: FileManager.default.temporaryDirectory.appendingPathComponent("farm-feed-\(UUID().uuidString).json"))
        defer { try? FileManager.default.removeItem(at: cache.file) }
        let online = AppModel(defaults: UserDefaults(suiteName: UUID().uuidString)!, farmSource: Source(feed: FarmFeed(farms: list)), farmCache: cache)
        #expect(online.farms.isEmpty)
        await online.refreshFarms()
        #expect(online.farms.map(\.id) == ["a"])
        // The next launch has no connection: the kept list shows, and a failed fetch leaves it alone.
        let offline = AppModel(defaults: UserDefaults(suiteName: UUID().uuidString)!, farmSource: Source(feed: nil), farmCache: cache)
        #expect(offline.farms.map(\.id) == ["a"])
        await offline.refreshFarms()
        #expect(offline.farms.map(\.id) == ["a"])
        // A list that can't be read never replaces a good one.
        let broken = AppModel(defaults: UserDefaults(suiteName: UUID().uuidString)!, farmSource: Source(feed: FarmFeed(farms: "oops")), farmCache: cache)
        await broken.refreshFarms()
        #expect(broken.farms.map(\.id) == ["a"])
        #expect(cache.load()?.farms == list)
    }

    @Test func farmsFromOtherSourcesFindTheirPicturesAndEstimates() throws {
        let farms = try Fixture.farms()
        let drops = try Fixture.farmDrops()
        // A guide farm is named after its zone and page; the others take the picture of the zone they name.
        #expect(farms.first { $0.id == "un-goro-crater-p73" }?.zoneArt == "farm-zone-un-goro-crater")
        let gliders = try #require(farms.first { $0.id == "tanaris-surf-gliders" })
        #expect(gliders.zoneArt == "farm-zone-tanaris")
        #expect(gliders.rowArt == "farm-row-turtle")
        #expect(gliders.professionNames == ["Skinning"])
        #expect(drops.farms[gliders.id] != nil)
        let run = try #require(farms.first { $0.id == "blackrock-depths-pickpocket-run" })
        #expect(run.zoneArt == "farm-zone-blackrock-depths")
        // A dungeon run has no steady pace of kills, so no estimate.
        #expect(drops.farms[run.id] == nil)
        let named = farms.filter { !$0.id.contains(#/-p\d+$/#) }
        #expect(named.count == 14)
        #expect(named.allSatisfy { $0.rowArt != nil })
    }

    @Test func aDropOnlyCountsAtAPriceItSellsFor() {
        // One seller asking 2g with no sale on record proves nothing.
        #expect(FarmEarnings.sellPrice(ItemPrice(min: 20_000, market: 20_000, quantity: 12, listingCount: 1, usual: nil)) == nil)
        #expect(FarmEarnings.sellPrice(ItemPrice(min: 600, market: 650, quantity: 9_000, listingCount: 10, usual: nil)) == 600)
        // With sales on record, the cheapest listing is held to what the item usually sold for.
        #expect(FarmEarnings.sellPrice(ItemPrice(min: 17_820, market: 19_992, quantity: 271, listingCount: 54, usual: 7_945)) == 7_945)
        #expect(FarmEarnings.sellPrice(ItemPrice(min: 1_400, market: 1_400, quantity: 8, listingCount: 3, usual: 1_500)) == 1_400)
        #expect(FarmEarnings.sellPrice(nil) == nil)
    }

    @Test func goldPerHourAddsCoinDropsAndSkins() throws {
        let file = try JSONDecoder().decode(FarmDropFile.self, from: Data("""
            {"killsPerHour":120,"farms":{"x":{"coin":100,"rest":50,"drops":[[1,0.5,200],[2,0.1,1000]],
             "skin":[[3,0.4,500]],"skinRest":10,"rare":[[9,0.0075],[8,0.001]]}}}
            """.utf8))
        let drops = try #require(file.farms["x"])
        // Item 1 sells for more on the auction house (400 less the cut), item 2 for more at a vendor.
        let prices: [ItemID: Copper] = [1: 400, 2: 500, 3: 1000, 9: 2_500_000, 8: 10_000]
        let listed: (ItemID) -> Copper? = { prices[$0] }
        let unlisted: (ItemID) -> Copper? = { _ in nil }
        let perKill: Copper = 100 + 50 + 190 + 100
        let plain: Copper = FarmEarnings.perHour(drops, skins: false, killsPerHour: 120, price: listed)
        #expect(abs(plain - perKill * 120) < 0.001)
        let skinned: Copper = FarmEarnings.perHour(drops, skins: true, killsPerHour: 120, price: listed)
        let withSkins: Copper = perKill + 10 + 380
        #expect(abs(skinned - withSkins * 120) < 0.001)
        // With nothing listed, every drop falls back to its vendor price.
        let vendorOnly: Copper = FarmEarnings.perHour(drops, skins: false, killsPerHour: 120, price: unlisted)
        #expect(abs(vendorOnly - 42_000) < 0.001)

        let rare = try #require(FarmEarnings.rareFind(drops, price: listed))
        #expect(rare.item == 9)
        #expect(rare.oneIn == 133)
        #expect(rare.price == 2_500_000)
        #expect(FarmEarnings.rareFind(drops, price: unlisted) == nil)
        // A recipe that sells for under 5g isn't worth a line of its own.
        let cheap: (ItemID) -> Copper? = { $0 == 8 ? 10_000 : nil }
        #expect(FarmEarnings.rareFind(drops, price: cheap) == nil)
        #expect(FarmEarnings.rounded(413_700) == 410_000)
        #expect(FarmEarnings.rounded(4_960) == 5_000)
    }

    @Test func lootNamesResolveToItems() throws {
        let rows = FarmLoot.rows(for: farm(items: ["cloth (Linen Cloth)", "Wool Cloth / Silk Cloth", "grey items", "Linen Cloth"]),
                                 index: try index())
        let matched = rows.compactMap(\.itemID).count
        let names = rows.map(\.name)
        #expect(matched == 3)
        #expect(names == ["Cloth", "Wool Cloth", "Silk Cloth", "Grey items"])
        #expect(rows.last?.itemID == nil)
    }

    @Test func mostBundledLootHasAnItem() throws {
        let index = try index()
        let rows = try Fixture.farms().flatMap { FarmLoot.rows(for: $0, index: index) }
        let matched = rows.filter { $0.itemID != nil }.count
        #expect(matched >= 130)
        #expect(rows.count > matched)
    }

    @Test func sectionsKeepEveryFarm() throws {
        let farms = try Fixture.farms()
        for grouping in [FarmGrouping.zone, .level] {
            let total = FarmCatalog.sections(farms, by: grouping).reduce(0) { $0 + $1.farms.count }
            #expect(total == farms.count)
        }
        let levels = FarmCatalog.sections(farms, by: .level).map(\.title)
        #expect(levels.first == "Level 1–19")
        #expect(levels.last == "Any level")
        let professions = FarmCatalog.sections(farms, by: .profession).map(\.title)
        #expect(professions.contains("Skinning"))
        #expect(!professions.contains("Skinning (Optional)"))
        #expect(professions.last == "No profession needed")
    }

    @Test func routesAndMissingCoordinatesDecode() throws {
        let farms = try Fixture.farms()
        #expect(farms.filter { $0.route != nil }.count == 4)
        #expect(farms.filter { !$0.drawableRoutes.isEmpty }.count == 1)
        #expect(farms.flatMap(\.areas).filter { $0.point == nil }.count == 17)
    }

    @Test func mapLabelIsShortAndReadable() {
        var f = farm(items: [])
        f.mobs = [FarmMob(name: "scorpions lvl 54-55", inferred: false)]
        #expect(f.mapLabel == "Scorpions")
        f.mobs = [FarmMob(name: "Plaguebat", inferred: true)]
        #expect(f.mapLabel == "T")
    }
}

@Suite("Farm places")
struct FarmPlaceTests {
    @Test func spotsReadAsRoughCoordinatesWithTheGuidesWords() throws {
        let farms = try Fixture.farms()
        let silithus = try #require(farms.first { $0.id == "silithus-p75" })
        #expect(silithus.places.map(\.coordinatesLabel) == ["Around 33, 32", "Around 57, 32"])
        #expect(silithus.places.first?.desc == "scorpion spawns west/north-west of Cenarion Hold")
        // A guessed position says so; a spot that was never placed shows its words alone.
        let guess = try #require(farms.flatMap(\.places).first { $0.isGuess })
        #expect(guess.coordinatesLabel?.hasSuffix("(a guess)") == true)
        let unplaced = try #require(farms.first { $0.id == "loch-modan-darkshore-the-barrens-north-duskwood-p42" })
        #expect(unplaced.places.first == FarmPlace(coordinates: nil, isGuess: false, desc: "Loch Modan (Alliance, 13+)"))
        #expect(farms.allSatisfy { !$0.places.isEmpty })
    }

    @Test func onlyTheBestFarmsHaveAPictureOfWhatTheyHunt() throws {
        let farms = try Fixture.farms()
        let best = FarmCatalog.topFarms(farms)
        #expect(best.map(\.mobArtName) == ["mob-scorpion", "mob-bat", "mob-raptor"])
        #expect(farms.filter { $0.mobArtName != nil }.count == 3)
    }

    @Test func gatheringRoutesReadAsCoordinatesInOrder() throws {
        let farms = try Fixture.farms()
        let routes = try #require(farms.first { $0.id == "silithus-p141" }).routeLines
        #expect(routes.map(\.title) == ["Herbalism route", "Mining route"])
        #expect(routes.last?.path.hasPrefix("22, 25 → 50, 22 → 80, 40") == true)
        // Routes the data left empty aren't listed.
        #expect(try #require(farms.first { $0.id == "winterspring-p142" }).routeLines.isEmpty)
    }
}
