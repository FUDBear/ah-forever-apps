import Foundation
import Testing
@testable import AHForever

@Suite("Reset candidates")
struct ResetTests {
    private func snapshot(_ json: String) throws -> Snapshot {
        try JSONDecoder().decode(Snapshot.self, from: Data(json.utf8))
    }

    private let meta = #""meta": {"updated": 0, "built": 0, "label": "PvP · Alliance", "region": "us", "ruleset": "PvP", "house": 110, "listings": 1, "units": 1, "itemCount": 1}"#

    @Test func readsResetsAndToleratesOlderServers() throws {
        let s = try snapshot("{\(meta), \"resets\": [{\"id\": 2589, \"min\": 30, \"usual\": 60, \"sell\": 13, \"qty\": 900, \"units\": 400, \"cost\": 14000, \"profit\": 8800, \"floor\": 5200}]}")
        #expect(s.resets.count == 1)
        #expect(s.resets[0].risk == 8800, "cost less what a vendor pays back")
        #expect(try snapshot("{\(meta)}").resets.isEmpty)
    }

    @Test func keepsTheProfitableOnesAndSortsThreeWays() {
        func reset(_ id: ItemID, cost: Copper, profit: Copper, floor: Copper) -> ResetCandidate {
            ResetCandidate(id: id, min: 10, usual: 20, sell: 5, qty: 100, units: 50, cost: cost, profit: profit, floor: floor)
        }
        let all = [
            reset(1, cost: 50_000, profit: 30_000, floor: 10_000),  // big, risky
            reset(2, cost: 10_000, profit: 6_000, floor: 9_000),    // small, nearly all back from a vendor
            reset(3, cost: 20_000, profit: 500, floor: 5_000),      // under the smallest deal profit
        ]
        let settings = DealSettings(discount: 30, dealProfit: 1_000, flipProfit: 100)
        #expect(Lists.resets(all, settings: settings, sort: .profit).map(\.id) == [1, 2])
        #expect(Lists.resets(all, settings: settings, sort: .safest).map(\.id) == [2, 1])
        #expect(Lists.resets(all, settings: settings, sort: .cheapest).map(\.id) == [2, 1])
    }
}
