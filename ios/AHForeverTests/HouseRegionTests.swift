import Foundation
import Testing
@testable import AHForever

@Suite("Houses by region")
struct HouseRegionTests {
    private func list(_ json: String) throws -> HouseList {
        try JSONDecoder().decode(HouseList.self, from: Data(json.utf8))
    }

    private let multi = #"""
    {"region": "us", "legacy": "pvp-alliance",
     "regions": [{"key": "us", "name": "Americas & Oceania", "short": "US"}, {"key": "eu", "name": "Europe", "short": "EU"},
                 {"key": "kr", "name": "Korea", "short": "KR"}, {"key": "tw", "name": "Taiwan", "short": "TW"}],
     "rulesets": [{"key": "pvp", "name": "PvP", "confirmed": false}, {"key": "rp1", "name": "Roleplay market 1", "confirmed": false}],
     "houses": [
       {"key": "pvp-alliance", "region": "us", "ruleset": "pvp", "rulesetName": "PvP", "faction": "Alliance", "house": 110, "label": "PvP · Alliance", "confirmed": false},
       {"key": "rp1-horde", "region": "us", "ruleset": "rp1", "rulesetName": "Roleplay market 1", "faction": "Horde", "house": 120, "label": "Roleplay market 1 · Horde", "confirmed": false},
       {"key": "eu-pvp-alliance", "region": "eu", "ruleset": "pvp", "rulesetName": "PvP", "faction": "Alliance", "house": 110, "label": "PvP · Alliance", "confirmed": false},
       {"key": "kr-pvp-horde", "region": "kr", "ruleset": "pvp", "rulesetName": "PvP", "faction": "Horde", "house": 113, "label": "PvP · Horde", "confirmed": false}]}
    """#

    @Test func eachRegionShowsOnlyItsOwnHouses() throws {
        let l = try list(multi)
        #expect(l.availableRegions.map(\.key) == ["us", "eu", "kr"], "Taiwan has no houses in this list")
        let pvp = l.rulesets[0], rp1 = l.rulesets[1]
        #expect(l.houses(in: pvp).map(\.key) == ["pvp-alliance"])
        #expect(l.houses(in: pvp, region: "eu").map(\.key) == ["eu-pvp-alliance"])
        #expect(l.houses(in: rp1, region: "kr").isEmpty, "Korea has no Roleplay market")
        #expect(l.displayLabel(of: l.house("eu-pvp-alliance")!) == "EU · PvP · Alliance")
        #expect(l.displayLabel(of: l.house("pvp-alliance")!) == "PvP · Alliance")
    }

    @Test func pickerOpensOnTheChosenHouseElseThePhonesRegion() throws {
        let l = try list(multi)
        #expect(l.startingRegion(selected: l.house("kr-pvp-horde")) == "kr")
        #expect(l.startingRegion(selected: nil, locale: Locale(identifier: "de_DE")) == "eu")
        #expect(l.startingRegion(selected: nil, locale: Locale(identifier: "en_AU")) == "us")
        #expect(l.startingRegion(selected: nil, locale: Locale(identifier: "zh_TW")) == "us", "no Taiwan houses here, so the first region")
        #expect(HouseList.region(for: "TW") == "tw")
        #expect(HouseList.region(for: "GB") == "eu")
        #expect(HouseList.region(for: nil) == "us")
    }

    @Test func housesFromBeforeRegionsAreUS() throws {
        let l = try list(#"""
        {"region": "us", "rulesets": [{"key": "pvp", "name": "PvP", "confirmed": false}],
         "houses": [{"key": "pvp-horde", "ruleset": "pvp", "rulesetName": "PvP", "faction": "Horde", "house": 113, "label": "PvP · Horde", "confirmed": false}]}
        """#)
        #expect(l.availableRegions == [.us])
        #expect(l.houses(in: l.rulesets[0]).count == 1)
        #expect(l.displayLabel(of: l.houses[0]) == "PvP · Horde")
    }

    @Test func snapshotLabelsNameTheRegionOutsideTheUS() {
        var meta = Snapshot.Meta(updated: 0, built: 0, label: "Normal · Horde", region: "eu", ruleset: "Normal", house: 114,
                                 listings: 1, units: 1, itemCount: 1)
        #expect(meta.displayLabel == "EU · Normal · Horde")
        meta.region = "us"
        #expect(meta.displayLabel == "Normal · Horde")
    }
}

@Suite("Choosing a region first")
@MainActor
struct RegionChoiceTests {
    private static let multi = #"""
    {"region": "us", "regions": [{"key": "us", "name": "Americas & Oceania", "short": "US"}, {"key": "eu", "name": "Europe", "short": "EU"}],
     "rulesets": [{"key": "pvp", "name": "PvP", "confirmed": false}],
     "houses": [
       {"key": "pvp-alliance", "region": "us", "ruleset": "pvp", "rulesetName": "PvP", "faction": "Alliance", "house": 110, "label": "PvP · Alliance", "confirmed": false},
       {"key": "eu-pvp-alliance", "region": "eu", "ruleset": "pvp", "rulesetName": "PvP", "faction": "Alliance", "house": 110, "label": "PvP · Alliance", "confirmed": false}]}
    """#
    private static let usOnly = #"""
    {"region": "us", "rulesets": [{"key": "pvp", "name": "PvP", "confirmed": false}],
     "houses": [{"key": "pvp-alliance", "ruleset": "pvp", "rulesetName": "PvP", "faction": "Alliance", "house": 110, "label": "PvP · Alliance", "confirmed": false}]}
    """#

    private func model(houses: String, savedHouse: String? = nil, chose: Bool = false) -> AppModel {
        let defaults = UserDefaults(suiteName: UUID().uuidString)!
        if let savedHouse { defaults.set(savedHouse, forKey: "ahf.house") }
        if chose { defaults.set(true, forKey: "ahf.regionChosen") }
        let body = Data(houses.utf8)
        let transport = StubTransport { url, _ in url.lastPathComponent == "houses.json" ? (200, body, [:]) : (404, Data(), [:]) }
        let loader = DataLoader(baseURL: URL(string: "https://example.test/data/")!, transport: transport,
                                cacheDirectory: FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString))
        return AppModel(loader: loader, defaults: defaults)
    }

    @Test func newUsersMustPickBeforeUsingTheApp() async {
        let m = model(houses: Self.multi)
        await m.refresh()
        #expect(m.needsHouseChoice)
        #expect(m.isPickingHouse)
        m.isPickingHouse = false
        await m.refresh()
        #expect(m.isPickingHouse, "closing the picker doesn't get around it")
        m.selectHouse("eu-pvp-alliance")
        #expect(!m.needsHouseChoice)
        #expect(m.selectedHouse?.region == "eu")
    }

    @Test func peopleWhoPickedBeforeRegionsAreAskedOnce() async {
        let m = model(houses: Self.multi, savedHouse: "pvp-alliance")
        await m.refresh()
        #expect(m.needsHouseChoice, "they only ever saw US houses")
        m.selectHouse("pvp-alliance")
        #expect(!m.needsHouseChoice, "picking the same house again counts")
        let again = model(houses: Self.multi, savedHouse: "pvp-alliance", chose: true)
        await again.refresh()
        #expect(!again.needsHouseChoice)
        #expect(!again.isPickingHouse)
    }

    @Test func aServerWithOneRegionOnlyNeedsAHouse() async {
        let m = model(houses: Self.usOnly, savedHouse: "pvp-alliance")
        await m.refresh()
        #expect(!m.needsHouseChoice)
        let fresh = model(houses: Self.usOnly)
        await fresh.refresh()
        #expect(fresh.needsHouseChoice)
    }
}
