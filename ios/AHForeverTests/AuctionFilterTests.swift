import Foundation
import Testing
@testable import AHForever

@Suite("Auction house filter")
struct AuctionFilterTests {
    /// items.json rows: [name, quality, class, subclass, vendor, icon, required level, item level, slot, bind].
    private let catalog: ItemCatalog = {
        let json = #"""
        {"1": ["Worn Axe", 0, 2, 0, 5, 1, 1, 2, "WEAPON", null],
         "2": ["Fiery War Axe", 3, 2, 1, 5000, 1, 30, 35, "TWOHWEAPON", 2],
         "3": ["Linen Cloth", 1, 7, 5, 13, 1, 0, 5, "NON_EQUIP", null],
         "4": ["Scalemail Boots", 1, 4, 3, 90, 1, 12, 17, "FEET", 2],
         "5": ["Scalemail Vest", 1, 4, 3, 120, 1, 12, 17, "CHEST", 2],
         "6": ["Robe of Power", 4, 4, 1, 9000, 1, 58, 64, "ROBE", 1],
         "7": ["Pattern: Red Linen Robe", 2, 9, 2, 50, 1, 0, 10, "NON_EQUIP", null],
         "8": ["Axe of the Deep Woods", 4, 2, 1, 20000, 1, 55, 62, "TWOHWEAPON", 1]}
        """#
        let raw = try! JSONDecoder().decode([String: ItemInfo].self, from: Data(json.utf8))
        return Dictionary(uniqueKeysWithValues: raw.map { (Int($0.key)!, $0.value) })
    }()

    private let prices: [ItemID: ItemPrice] = [
        1: ItemPrice(min: 10, market: 10, quantity: 3, listingCount: 3, usual: nil),
        2: ItemPrice(min: 900_000, market: 950_000, quantity: 1, listingCount: 1, usual: nil),
        3: ItemPrice(min: 40, market: 45, quantity: 400, listingCount: 30, usual: 50),
        4: ItemPrice(min: 2_000, market: 2_000, quantity: 2, listingCount: 2, usual: nil),
        5: ItemPrice(min: 3_000, market: 3_000, quantity: 1, listingCount: 1, usual: nil),
        6: ItemPrice(min: 5_000_000, market: 5_000_000, quantity: 1, listingCount: 1, usual: nil),
        7: ItemPrice(min: 500, market: 500, quantity: 5, listingCount: 5, usual: nil),
    ]

    private func ids(_ filter: AuctionFilter) -> [ItemID] {
        filter.results(catalog: catalog, prices: prices).map(\.id)
    }

    @Test func nameSearchMatchesTheOldSearch() {
        var f = AuctionFilter(text: "axe")
        f.listedOnly = false
        #expect(ids(f) == [8, 2, 1], "names starting with the text first, then listed before unlisted, then by name")
        f.listedOnly = true
        #expect(ids(f) == [2, 1], "unlisted items left out, as on the auction house")
        #expect(ids(AuctionFilter(text: "a")).isEmpty, "one letter is too short")
    }

    @Test func browsingACategoryNeedsNoText() {
        var f = AuctionFilter()
        #expect(!f.canSearch)
        f.choose(category: "Weapons")
        #expect(Set(ids(f)) == [1, 2])
        f.choose(category: "Weapons", sub: ItemCategory.named("Weapons")!.subs[1].id)
        #expect(ids(f) == [2], "Two-Handed Axes")
        f.choose(category: "Trade Goods")
        #expect(ids(f) == [3])
        f.choose(category: "Recipes")
        #expect(ids(f) == [7])
    }

    @Test func armorNarrowsBySlotAndChestIncludesRobes() {
        var f = AuctionFilter()
        f.listedOnly = false
        f.choose(category: "Armor")
        f.slot = .chest
        #expect(Set(ids(f)) == [5, 6])
        f.slot = .feet
        #expect(ids(f) == [4])
        f.choose(category: "Weapons")
        #expect(f.slot == nil, "slots only apply to armor")
    }

    @Test func levelAndRarityWorkLikeTheGame() {
        var f = AuctionFilter()
        f.minLevel = 10
        f.maxLevel = 40
        #expect(Set(ids(f)) == [2, 4, 5])
        f = AuctionFilter()
        f.minQuality = 3
        f.listedOnly = false
        #expect(Set(ids(f)) == [2, 6, 8], "Rare or better")
    }

    @Test func sortsWithUnlistedLast() {
        var f = AuctionFilter(text: "axe")
        f.listedOnly = false
        f.sort = .price
        #expect(ids(f) == [1, 2, 8])
        f.descending = true
        #expect(ids(f) == [2, 1, 8], "unlisted stays last either way")
        f.sort = .level
        f.descending = false
        #expect(ids(f) == [1, 2, 8])
        f.sort = .name
        #expect(ids(f) == [8, 2, 1])
    }

    @Test func everyCategoryHasDistinctSubs() {
        for category in ItemCategory.all {
            #expect(Set(category.subs.map(\.id)).count == category.subs.count, "\(category.name)")
        }
        #expect(AuctionFilter(minQuality: 2, listedOnly: false).extraCount == 2)
    }
}
