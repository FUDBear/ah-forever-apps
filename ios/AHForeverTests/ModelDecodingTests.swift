import Foundation
import Testing
@testable import AHForever

@Suite("Decoding the live JSON")
struct ModelDecodingTests {
    @Test func currentMetaAndLists() throws {
        let s = try Fixture.decode(Snapshot.self, "current.json")
        #expect(s.meta.label == "PvP · Alliance")
        #expect(s.meta.house == 110)
        #expect(s.meta.shardCount == 64)
        #expect(s.meta.itemCount == s.items.count)
        #expect(s.meta.updatedDate == Date(timeIntervalSince1970: 1_795_037_104))
        #expect(s.flips.count == 232)
        #expect(s.rare.count == 230)
        #expect(s.writs.count == 147)
    }

    @Test func fixtureIsStillLearningPrices() throws {
        let s = try Fixture.decode(Snapshot.self, "current.json")
        #expect(s.meta.snapshots == 2)
        #expect(s.meta.isLearningPrices)
        #expect(s.deals.isEmpty)
        #expect(s.items.values.allSatisfy { $0.usual == nil })
    }

    @Test func itemPriceArray() throws {
        let s = try Fixture.decode(Snapshot.self, "current.json")
        #expect(s.items[12360] == ItemPrice(min: 474_791, market: 484_484, quantity: 45, listingCount: 43, usual: nil))
    }

    @Test func writsKeepNullPrices() throws {
        let writs = try Fixture.decode(Snapshot.self, "current.json").writs
        #expect(writs.first?.name == "Elixir of Ogre's Strength")
        #expect(writs.first?.tierName == "Journeyman")
        #expect(writs.first?.professionName == "Alchemy")
        #expect(writs.filter { $0.total == nil }.count == 12)
        #expect(writs.filter { $0.itemPrice == nil }.count == 12)
    }

    @Test func itemCatalogEntries() throws {
        let items = try Fixture.decode(ItemCatalog.self, "items.json")
        #expect(items.count == 6644)
        let bar = try #require(items[12360])
        #expect(bar.name == "Arcanite Bar")
        #expect(bar.quality == 2)
        #expect(bar.classID == 7)
        #expect(bar.vendorSell == 5000)
        #expect(bar.iconFileID == 134459)
        #expect(bar.bindType == nil)
        #expect(items.values.filter { $0.bindType != nil }.count == 150)
    }

    @Test func catalogItemFallsBackForUnknownIDs() {
        let item = CatalogItem(id: 99, info: nil)
        #expect(item.name == "Item #99")
        #expect(item.quality == 1)
        #expect(item.iconURL.absoluteString == "https://render.worldofwarcraft.com/forever-us/icons/56/134400.jpg")
        #expect(item.wowheadURL.absoluteString == "https://www.wowhead.com/forever/item=99")
    }

    @Test func historyShardHoldsItem() throws {
        #expect(DataLoader.shard(for: 12360, shardCount: 64) == 8)
        let shard = try Fixture.decode(HistoryShard.self, "hist/8.json")
        let history = try #require(shard[12360])
        #expect(history.hourly.first == HistoryPoint(time: 498_620, min: 459_899, market: 494_484, quantity: 42))
        #expect(history.hourly.count == 2)
        #expect(history.daily.first == HistoryPoint(time: 20_775, min: 459_899, market: 489_484, quantity: 45))
        #expect(try Fixture.decode(HistoryShard.self, "hist/0.json").count == 100)
    }

    @Test func fractionalPricesDecode() throws {
        let json = #"{"meta":{"updated":1,"built":2,"label":"x","region":"us","ruleset":1,"house":1,"listings":1,"units":1,"itemCount":1},"items":{"7":[12.34,15.5,3,2,20.25]},"deals":[{"id":7,"min":12.34,"usual":20.25,"qty":3,"cheap":[[12.34,3]]}]}"#
        let s = try JSONDecoder().decode(Snapshot.self, from: Data(json.utf8))
        #expect(s.items[7]?.min == 12.34)
        #expect(s.items[7]?.usual == 20.25)
        #expect(s.deals.first?.cheap.first == CheapListing(unitPrice: 12.34, quantity: 3))
        #expect(s.meta.shardCount == 64)
        #expect(s.meta.isLearningPrices)
        #expect(s.flips.isEmpty)
    }

    @Test func arraysRoundTrip() throws {
        let original = try Fixture.decode(Snapshot.self, "current.json")
        let again = try JSONDecoder().decode(Snapshot.self, from: JSONEncoder().encode(original))
        #expect(again == original)
        let items = try Fixture.decode(ItemCatalog.self, "items.json")
        #expect(try JSONDecoder().decode(ItemCatalog.self, from: JSONEncoder().encode(items)) == items)
    }

    @Test func alertIsMetAtOrUnderItsPrice() {
        let alert = PriceAlert(id: 1, price: 100)
        #expect(alert.isMet(ItemPrice(min: 100, market: 1, quantity: 1, listingCount: 1, usual: nil)))
        #expect(!alert.isMet(ItemPrice(min: 101, market: 1, quantity: 1, listingCount: 1, usual: nil)))
        #expect(!alert.isMet(nil))
    }

    @Test func bundledFarmsSkipHordeAndUseOneZoneEach() throws {
        let farms = try Fixture.farms()
        #expect(farms.count == 105)
        let top = FarmCatalog.topFarms(farms)
        let zones = top.map(\.zone)
        let allSuit = top.allSatisfy { $0.suits("Alliance") }
        #expect(zones == ["Silithus", "Eastern Plaguelands", "Un'Goro Crater"])
        #expect(allSuit)
        let horde = Farm(id: "x", title: "T", category: "Raw Gold", level: 7, zone: "Z", faction: "Horde")
        #expect(!horde.suits("Alliance"))
        #expect(horde.suits("Horde"))
        #expect(horde.suits(nil))
        #expect(!Farm(id: "y", title: "T", category: "C", zone: "Z", faction: "Skyborne race (starting zone)").suits(nil))
        let hordeTop = FarmCatalog.topFarms(farms, faction: "Horde").allSatisfy { $0.suits("Horde") }
        #expect(hordeTop)
    }
}
