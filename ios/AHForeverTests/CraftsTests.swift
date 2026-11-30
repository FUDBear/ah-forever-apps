import Foundation
import Testing
@testable import AHForever

/// The Professions tool's sums. The same cases as `tools/crafts.test.mjs` and the Android app's `CraftsTests.kt`.
@Suite("Crafts")
struct CraftsTests {
    private static let alchemy = 171, tailoring = 197

    private static func recipe(_ id: Int, _ profession: Int, skill: Int, item: ItemID, makes: [Int] = [1, 1],
                               mats: [(ItemID, Int)], recipe: ItemID? = nil, cooldown: Int? = nil) -> Recipe {
        Recipe(id: id, profession: profession, skill: skill, item: item, makes: makes,
               materials: mats.map { Recipe.Material(item: $0.0, count: $0.1) }, recipe: recipe, cooldown: cooldown)
    }

    private static let book = RecipeBook(
        professions: [.init(id: alchemy, name: "Alchemy"), .init(id: tailoring, name: "Tailoring")],
        recipes: [
            recipe(1, alchemy, skill: 55, item: 100, mats: [(200, 2), (201, 1)]),
            recipe(2, alchemy, skill: 250, item: 101, mats: [(200, 10)], recipe: 300),
            recipe(3, alchemy, skill: 275, item: 102, mats: [(202, 1)], cooldown: 172_800),
            recipe(4, alchemy, skill: 100, item: 103, makes: [2, 4], mats: [(200, 1)]),
            recipe(5, alchemy, skill: 120, item: 104, mats: [(203, 1)]),
            recipe(6, alchemy, skill: 130, item: 105, mats: [(200, 1)]),
            recipe(8, alchemy, skill: 60, item: 107, mats: [(200, 3)]),
            recipe(7, tailoring, skill: 10, item: 106, mats: [(204, 1)]),
        ],
        vendor: [201: 20, 204: 100])

    /// cheapest listing, market, quantity, listings, usual price
    private static let prices: [ItemID: ItemPrice] = [
        200: .init(min: 500, market: 500, quantity: 900, listingCount: 50, usual: 600),
        201: .init(min: 80, market: 80, quantity: 40, listingCount: 12, usual: 80),
        202: .init(min: 1000, market: 1000, quantity: 10, listingCount: 10, usual: 1000),
        204: .init(min: 60, market: 60, quantity: 10, listingCount: 10, usual: 60),
        100: .init(min: 2000, market: 2000, quantity: 30, listingCount: 12, usual: 1800),
        101: .init(min: 9000, market: 9000, quantity: 5, listingCount: 5, usual: 9000),
        102: .init(min: 100_000, market: 100_000, quantity: 3, listingCount: 3, usual: 100_000),
        103: .init(min: 1000, market: 1000, quantity: 40, listingCount: 12, usual: nil),
        105: .init(min: 5000, market: 5000, quantity: 3, listingCount: 3, usual: nil),
        106: .init(min: 200, market: 200, quantity: 8, listingCount: 8, usual: 200),
        107: .init(min: 1000, market: 1000, quantity: 9, listingCount: 9, usual: 1000),
        300: .init(min: 250_000, market: 250_000, quantity: 1, listingCount: 1, usual: nil),
    ]
    private static let price: @Sendable (ItemID) -> ItemPrice? = { prices[$0] }

    private func one(_ id: Int) throws -> Craft {
        Crafts.craft(try #require(Self.book.recipes.first { $0.id == id }), book: Self.book, price: Self.price)
    }

    @Test func aMaterialCostsTheVendorsPriceOrTheCheapestListingWhicheverIsLower() throws {
        let vendor = try #require(Crafts.buyEach(201, book: Self.book, price: Self.price))   // listed at 80
        #expect(vendor.each == 20 && vendor.from == .vendor)
        let cheaper = try #require(Crafts.buyEach(204, book: Self.book, price: Self.price))  // the vendor wants 100
        #expect(cheaper.each == 60 && cheaper.from == .auction)
        let listed = try #require(Crafts.buyEach(200, book: Self.book, price: Self.price))
        #expect(listed.each == 500 && listed.from == .auction)
        #expect(Crafts.buyEach(203, book: Self.book, price: Self.price) == nil)
    }

    @Test func profitIsTheSaleAfterTheCutLessTheMaterials() throws {
        let craft = try one(1)
        #expect(craft.state == .priced)
        #expect(craft.cost == 1020)            // 2 × 500 + 1 × 20
        #expect(craft.sellEach == 1800)        // the usual price, not the 2,000 asked
        #expect(craft.income == 1710)
        #expect(craft.profit == 690)
        #expect(abs(try #require(craft.margin) - 690.0 / 1020) < 1e-9)
        #expect(craft.materials.map(\.total) == [1000, 20])
        #expect(craft.materials.map(\.from) == [.auction, .vendor])
    }

    @Test func aRecipeThatMakesTwoToFourIsCountedAtThree() throws {
        let craft = try one(4)
        #expect(craft.made == 3)
        #expect(craft.income == 2850)          // 1,000 × 3 × 0.95, trusted on 12 listings
        #expect(craft.profit == 2350)
    }

    @Test func aLossShowsAsALoss() throws {
        let craft = try one(8)
        #expect(craft.profit == -550)          // 950 back for 1,500 of materials
        #expect(try #require(craft.margin) < 0)
    }

    @Test func noPriceWhenAMaterialIsntForSaleOrTheItemHasNoPriceToTrust() throws {
        #expect(try one(5).state == .missing)
        #expect(try one(5).profit == nil)
        #expect(try one(6).state == .noSale)   // three listings and no sales on record
        #expect(try one(6).cost == 500)
        #expect(try one(6).profit == nil)
    }

    @Test func aProfessionsCraftsSortByProfitOrByMarginWithCooldownCraftsApart() {
        let byProfit = Crafts.professionCrafts(Self.book, profession: Self.alchemy, price: Self.price)
        #expect(byProfit.crafts.map(\.id) == [2, 4, 1, 8])
        #expect(byProfit.cooldowns.map(\.id) == [3])
        #expect(byProfit.cooldowns.first?.profit == 94_000)
        #expect(byProfit.unpriced == 2)
        let byMargin = Crafts.professionCrafts(Self.book, profession: Self.alchemy, sort: .margin, price: Self.price)
        #expect(byMargin.crafts.map(\.id) == [4, 2, 1, 8])
    }

    @Test func aSkillLevelLeavesOutWhatYouCantMakeYet() {
        let low = Crafts.professionCrafts(Self.book, profession: Self.alchemy, maxSkill: 100, price: Self.price)
        #expect(low.crafts.map(\.id) == [4, 1, 8])
        #expect(low.cooldowns.isEmpty)
        #expect(low.unpriced == 0)
    }

    @Test func theSummaryCountsCraftsInProfitAndNamesTheBestCooldownsLeftOut() throws {
        let summaries = Crafts.summaries(Self.book, price: Self.price)
        let alchemy = try #require(summaries.first), tailoring = try #require(summaries.last)
        #expect(summaries.count == 2)
        #expect(alchemy.name == "Alchemy" && alchemy.recipes == 7 && alchemy.inProfit == 3 && alchemy.best?.id == 2)
        #expect(tailoring.recipes == 1 && tailoring.inProfit == 1 && tailoring.best?.profit == 130)
        let nothing = try #require(Crafts.summaries(Self.book) { _ in nil }.first)
        #expect(nothing.inProfit == 0 && nothing.best == nil)
    }

    @Test func cooldownsReadAsDaysHoursOrMinutes() {
        #expect([172_800, 86_400, 36_000, 600].map(Crafts.cooldownText) == ["2 days", "day", "10 hours", "10 minutes"])
    }

    @Test func marginsAndYieldsReadPlainly() {
        #expect([4.7, 0.676, -0.24, 0, -0.001].map(Crafts.marginText) == ["+470%", "+68%", "−24%", "+0%", "+0%"])
        #expect(Crafts.makesText(Self.book.recipes[3]) == "2 to 4")
        #expect(Crafts.makesText(Self.book.recipes[0]) == "1")
    }

    // MARK: - The published file

    @Test func thePublishedRecipeListIsWhole() throws {
        let live = try Fixture.recipes()
        #expect(live.recipes.count > 1000)
        let professions = Set(live.professions.map(\.id))
        for recipe in live.recipes {
            #expect(professions.contains(recipe.profession) && !recipe.materials.isEmpty && recipe.makes.count == 2
                    && recipe.makesLow >= 1 && recipe.makesHigh >= recipe.makesLow, "recipe \(recipe.id)")
            for id in [recipe.item] + recipe.materials.map(\.item) + [recipe.recipe].compactMap({ $0 }) {
                #expect(live.names[id] != nil, "name of item \(id)")
            }
        }
        let mooncloth = try #require(live.recipes.first { live.names[$0.item] == "Mooncloth" })
        #expect(mooncloth.cooldown == 4 * 86_400)
        #expect(live.vendor.values.allSatisfy { $0 > 0 })
    }

    @Test func aRecipeBookSurvivesBeingSavedAndReadBack() throws {
        let data = try JSONEncoder().encode(Self.book)
        #expect(try JSONDecoder().decode(RecipeBook.self, from: data) == Self.book)
    }

    @Test func listChoicesSavedBeforeTheProfessionsPagesStillLoad() throws {
        let old = Data(#"{"profession":"ALL","hideBoP":true,"rareFilter":"epic","flipSort":"each"}"#.utf8)
        let preferences = try JSONDecoder().decode(ListPreferences.self, from: old)
        #expect(preferences.hideBoP && preferences.craftSort == nil && preferences.craftMaxSkill == nil)
    }

    // MARK: - Loading

    private func loader(_ transport: StubTransport, directory: URL, now: @escaping @Sendable () -> Date) -> DataLoader {
        DataLoader(baseURL: URL(string: "https://example.test/data/")!, transport: transport, cacheDirectory: directory, now: now)
    }

    @Test func theRecipeListComesFromBesideTheDataFolderAndIsKeptSixHours() async throws {
        let body = try JSONEncoder().encode(Self.book)
        let transport = StubTransport { _, _ in (200, body, ["ETag": "\"r1\""]) }
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        let clock = TestClock()
        let loader = loader(transport, directory: directory, now: { clock.now })

        let first = try await loader.recipes()
        #expect(first.source == .network && first.value == Self.book)
        #expect(transport.calls.map(\.url.absoluteString) == ["https://example.test/recipes.json"])
        #expect(DataLoader.liveRecipesURL.absoluteString == "https://forever-ah-scout.web.app/recipes.json")

        clock.advance(5 * 3_600)
        #expect(try await loader.recipes().source == .cache)
        #expect(transport.calls.count == 1)

        clock.advance(2 * 3_600)
        transport.setHandler { _, _ in (304, Data(), [:]) }
        #expect(try await loader.recipes().source == .revalidated)
        #expect(transport.calls.last?.headers["If-None-Match"] == "\"r1\"")
    }

    @Test func aRecipeListThatCantBeFetchedLeavesTheKeptOne() async throws {
        let body = try JSONEncoder().encode(Self.book)
        let transport = StubTransport { _, _ in (200, body, [:]) }
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        let clock = TestClock()
        _ = try await loader(transport, directory: directory, now: { clock.now }).recipes()

        // A new launch, a day later, with the file gone from the site.
        clock.advance(86_400)
        transport.setHandler { _, _ in (404, Data(), [:]) }
        let relaunched = loader(transport, directory: directory, now: { clock.now })
        #expect(await relaunched.cachedRecipes()?.value == Self.book)
        let kept = try await relaunched.recipes()
        #expect(kept.source == .staleCache && kept.value == Self.book)

        // With nothing kept, the failure is the answer.
        let empty = loader(transport, directory: FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString), now: { clock.now })
        await #expect(throws: DataLoaderError.http(404, "recipes.json")) { try await empty.recipes() }
    }
}

private final class TestClock: @unchecked Sendable {
    private let lock = NSLock()
    private var value = Date(timeIntervalSince1970: 2_000_000)
    var now: Date { lock.withLock { value } }
    func advance(_ seconds: TimeInterval) { lock.withLock { value += seconds } }
}
