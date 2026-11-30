import Foundation

enum FlipSort: String, Codable, CaseIterable, Sendable { case profit, each }
enum RareFilter: String, Codable, CaseIterable, Sendable { case all, epic, recipe, new }
/// Most profit; least to lose if it doesn't sell (risk as a share of the cost); or cheapest to start.
enum ResetSort: String, CaseIterable, Sendable { case profit, safest, cheapest }

/// Remembered list choices, `state.ui` in the web app.
struct ListPreferences: Codable, Equatable, Sendable {
    static let allProfessions = "ALL"

    var profession = ListPreferences.allProfessions
    var hideBoP = false
    var rareFilter = RareFilter.all
    var flipSort = FlipSort.profit
    /// The Professions pages. Optional, so choices saved before these existed still load; nil is the usual
    /// order (most profit) and any skill level.
    var craftSort: CraftSort?
    var craftMaxSkill: Int?
}

extension DealSettings {
    /// Reads the settings form with the web app's limits and fallbacks. Profit fields are typed in gold.
    static func parsed(discount: String, dealProfitGold: String, flipProfitGold: String) -> DealSettings {
        func number(_ text: String, fallback: Double) -> Double {
            let cleaned = text.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: ",", with: ".")
            guard let value = Double(cleaned), value.isFinite else { return fallback }
            return value
        }
        return DealSettings(
            discount: min(90, max(5, jsRound(number(discount, fallback: 30)))),
            dealProfit: max(0, jsRound(number(dealProfitGold, fallback: 0.1) * 10_000)),
            flipProfit: max(0, jsRound(number(flipProfitGold, fallback: 0.01) * 10_000))
        )
    }

    /// The settings form as the app shows it: a typed percentage, and profits entered as gold, silver and copper.
    static func parsed(discount: String, dealProfit: Copper, flipProfit: Copper) -> DealSettings {
        var settings = parsed(discount: discount, dealProfitGold: "", flipProfitGold: "")
        settings.dealProfit = max(0, dealProfit)
        settings.flipProfit = max(0, flipProfit)
        return settings
    }
}

struct SearchHit: Sendable, Equatable, Identifiable {
    var id: ItemID
    var rank: Int
    var name: String
}

struct WritRow: Sendable, Equatable, Identifiable {
    var writ: Writ
    /// Cost per 100 reputation; nil when the wanted item can't be priced.
    var costPer100Rep: Copper?
    var id: ItemID { writ.id }
}

/// The list logic from the `TABS` object in `public/app.js`.
enum Lists {
    static let minimumSearchLength = 2

    /// Starts-with matches first, then listed items before unlisted, then by name.
    static func search(_ query: String, catalog: ItemCatalog, prices: [ItemID: ItemPrice]) -> [SearchHit] {
        let needle = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard needle.count >= minimumSearchLength else { return [] }
        var hits: [SearchHit] = []
        for (id, info) in catalog {
            let name = info.name.lowercased()
            guard let range = name.range(of: needle) else { continue }
            let rank = (range.lowerBound == name.startIndex ? 0 : 2) + (prices[id] == nil ? 1 : 0)
            hits.append(SearchHit(id: id, rank: rank, name: name))
        }
        return hits.sorted {
            if $0.rank != $1.rank { return $0.rank < $1.rank }
            if $0.name != $1.name { return $0.name.localizedCompare($1.name) == .orderedAscending }
            return $0.id < $1.id
        }
    }

    /// Reset candidates making at least the smallest deal profit, sorted.
    /// Rows for items the catalog has a name for. An item it doesn't know shows as "Item #284282" with no
    /// icon, which tells nobody what it is, so the lists leave those out. Until the catalog has loaded,
    /// nothing is left out. A watched item stays on the watch list either way.
    static func named<Row: Identifiable>(_ rows: [Row], in catalog: ItemCatalog) -> [Row] where Row.ID == ItemID {
        catalog.isEmpty ? rows : rows.filter { catalog[$0.id] != nil }
    }

    static func resets(_ resets: [ResetCandidate], settings: DealSettings, sort: ResetSort) -> [ResetCandidate] {
        let kept = resets.filter { $0.profit >= settings.dealProfit }
        return stableSorted(kept) { a, b in
            switch sort {
            case .profit: a.profit > b.profit
            case .safest: a.risk / max(a.cost, 1) < b.risk / max(b.cost, 1)
            case .cheapest: a.cost < b.cost
            }
        }
    }

    static func flips(_ flips: [Flip], settings: DealSettings, sort: FlipSort) -> [Flip] {
        stableSorted(DealFilter.flips(flips, settings: settings)) { a, b in
            switch sort {
            case .profit: a.profit > b.profit
            case .each: a.sell - a.min > b.sell - b.min
            }
        }
    }

    static func rare(_ rare: [RareFind], filter: RareFilter) -> [RareFind] {
        let kept = rare.filter { find in
            switch filter {
            case .all: true
            case .epic: find.q >= 4
            case .recipe: find.why.contains("Recipe")
            case .new: find.why.contains("First time") || find.why.contains("Back after")
            }
        }
        return stableSorted(kept) { a, b in
            if a.q != b.q { return a.q > b.q }
            if a.qty != b.qty { return a.qty < b.qty }
            return a.min > b.min
        }
    }

    static func professions(in writs: [Writ]) -> [String] {
        Set(writs.flatMap { $0.prof.split(separator: ",").map(String.init) }).sorted()
    }

    /// Cheapest reputation first. Writs that can't be fully priced go last.
    static func writs(_ writs: [Writ], profession: String, hideBoP: Bool) -> [WritRow] {
        let rows = writs
            .filter { writ in
                (profession == ListPreferences.allProfessions || writ.prof.split(separator: ",").contains(Substring(profession)))
                    && !(hideBoP && writ.bop)
            }
            .map { writ in
                WritRow(writ: writ, costPer100Rep: writ.total.map { $0 / Double(writ.rep) * 100 })
            }
        return stableSorted(rows) { ($0.costPer100Rep ?? .infinity) < ($1.costPer100Rep ?? .infinity) }
    }

    /// Watched items in the order they were added.
    static func watch(_ ids: [ItemID], prices: [ItemID: ItemPrice]) -> [WatchRow] {
        ids.map { WatchRow(id: $0, price: prices[$0]) }
    }

    /// Alerts that are met first, otherwise in the order they were set.
    static func alerts(_ alerts: [PriceAlert], prices: [ItemID: ItemPrice]) -> [AlertRow] {
        let rows = alerts.map { AlertRow(alert: $0, price: prices[$0.id]) }
        return stableSorted(rows) { $0.isMet && !$1.isMet }
    }

    private static func stableSorted<T>(_ items: [T], by areInOrder: (T, T) -> Bool) -> [T] {
        items.enumerated()
            .sorted { a, b in
                if areInOrder(a.element, b.element) { return true }
                if areInOrder(b.element, a.element) { return false }
                return a.offset < b.offset
            }
            .map(\.element)
    }
}
