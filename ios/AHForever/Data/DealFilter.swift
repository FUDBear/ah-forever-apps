import Foundation

/// The user's thresholds, with the web app's defaults. Profits are in copper.
struct DealSettings: Codable, Sendable, Equatable {
    var discount: Double = 30
    var dealProfit: Copper = 1000
    var flipProfit: Copper = 100
}

struct ScoredDeal: Sendable, Equatable, Identifiable {
    var deal: Deal
    var units: Int
    var cost: Copper
    var profit: Copper
    var percentOff: Int

    var id: ItemID { deal.id }
}

/// Deal maths from `docs/DATA.md`, ported from `deals()` and `buyable()` in `public/app.js`.
enum DealFilter {
    static let auctionHouseCut = 0.05

    static func buyable(_ cheap: [CheapListing], limit: Copper) -> (units: Int, cost: Copper) {
        var units = 0
        var cost: Copper = 0
        for listing in cheap {
            if listing.unitPrice > limit { break }
            units += listing.quantity
            cost += listing.unitPrice * Double(listing.quantity)
        }
        return (units, cost)
    }

    /// Poor (grey) items are never shown as deals: they only sell to vendors, whatever their "usual" price.
    static let poorQuality = 0

    static func apply(_ deals: [Deal], settings: DealSettings = .init(),
                      quality: (ItemID) -> Int? = { _ in nil }) -> [ScoredDeal] {
        var kept: [(offset: Int, deal: ScoredDeal)] = []
        for (offset, deal) in deals.enumerated() {
            if quality(deal.id) == poorQuality { continue }
            let limit = deal.usual * (1 - settings.discount / 100)
            if deal.min > limit { continue }
            let (units, cost) = buyable(deal.cheap, limit: limit)
            if units == 0 { continue }
            let profit = Double(units) * deal.usual * (1 - auctionHouseCut) - cost
            if profit < settings.dealProfit { continue }
            let off = Int(jsRound((1 - deal.min / deal.usual) * 100))
            kept.append((offset, ScoredDeal(deal: deal, units: units, cost: cost, profit: profit, percentOff: off)))
        }
        // Highest profit first; ties keep the server's order.
        return kept
            .sorted { $0.deal.profit != $1.deal.profit ? $0.deal.profit > $1.deal.profit : $0.offset < $1.offset }
            .map(\.deal)
    }

    static func flips(_ flips: [Flip], settings: DealSettings = .init()) -> [Flip] {
        flips.filter { $0.profit >= settings.flipProfit }
    }
}
