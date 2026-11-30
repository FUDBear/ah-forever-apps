import Foundation

/// `data/houses.json`: every auction house the server builds. Each region (US, EU, KR, TW) has its own
/// houses; in each, every ruleset has its own market, split into Alliance, Horde and the neutral Blackwater house.
struct HouseList: Codable, Sendable, Equatable {
    struct Region: Codable, Sendable, Equatable, Identifiable, Hashable {
        var key: String
        var name: String
        var short: String
        var id: String { key }

        static let us = Region(key: "us", name: "Americas & Oceania", short: "US")
    }

    struct Ruleset: Codable, Sendable, Equatable, Identifiable {
        var key: String
        var name: String
        /// False while the server's ruleset-to-market mapping is a best guess.
        var confirmed: Bool
        var id: String { key }
    }

    /// The home region, whose houses have plain keys. Older servers only built this one.
    var region: String?
    /// The house that `data/current.json` still serves, for older clients.
    var legacy: String?
    /// Missing from servers that only built US houses.
    var regions: [Region]?
    var rulesets: [Ruleset]
    var houses: [House]

    var homeRegion: String { region ?? Region.us.key }

    func regionKey(of house: House) -> String { house.region ?? homeRegion }

    /// The regions that have at least one house, in the server's order.
    var availableRegions: [Region] {
        let known = regions ?? [Region.us]
        let used = Set(houses.map(regionKey(of:)))
        let list = known.filter { used.contains($0.key) }
        return list.isEmpty ? [known.first ?? .us] : list
    }

    func houses(in ruleset: Ruleset, region: String? = nil) -> [House] {
        let region = region ?? homeRegion
        return houses.filter { $0.ruleset == ruleset.key && regionKey(of: $0) == region }
    }

    /// The region to open the picker on: the chosen house's, else the one that fits the phone's region setting.
    func startingRegion(selected: House?, locale: Locale = .current) -> String {
        let keys = Set(availableRegions.map(\.key))
        if let selected { return regionKey(of: selected) }
        let guess = Self.region(for: locale.region?.identifier)
        return keys.contains(guess) ? guess : (availableRegions.first?.key ?? homeRegion)
    }

    /// Blizzard's region for a country: Korea and Taiwan have their own; Europe, the Middle East, Africa and
    /// Russia play on EU; everyone else (the Americas, Oceania, Southeast Asia) on US.
    static func region(for country: String?) -> String {
        guard let country = country?.uppercased() else { return "us" }
        if country == "KR" { return "kr" }
        if ["TW", "HK", "MO"].contains(country) { return "tw" }
        return euCountries.contains(country) ? "eu" : "us"
    }

    private static let euCountries: Set<String> = [
        "AD", "AL", "AT", "BA", "BE", "BG", "BY", "CH", "CY", "CZ", "DE", "DK", "EE", "ES", "FI", "FO", "FR", "GB",
        "GG", "GI", "GR", "HR", "HU", "IE", "IM", "IS", "IT", "JE", "LI", "LT", "LU", "LV", "MC", "MD", "ME", "MK",
        "MT", "NL", "NO", "PL", "PT", "RO", "RS", "RU", "SE", "SI", "SK", "SM", "UA", "VA", "XK",
        "AE", "BH", "EG", "IL", "IQ", "JO", "KW", "LB", "MA", "OM", "QA", "SA", "TN", "TR", "ZA",
    ]

    /// "EU · PvP · Horde" outside the home region, the plain label in it.
    func displayLabel(of house: House) -> String {
        let region = regionKey(of: house)
        guard region != homeRegion else { return house.label }
        let short = regions?.first { $0.key == region }?.short ?? region.uppercased()
        return "\(short) · \(house.label)"
    }

    func house(_ key: String?) -> House? {
        guard let key else { return nil }
        return houses.first { $0.key == key }
    }

    var hasUnconfirmedRulesets: Bool { rulesets.contains { !$0.confirmed } }
}

struct House: Codable, Sendable, Equatable, Identifiable, Hashable {
    var key: String
    /// nil on servers from before regions: a house in the home region.
    var region: String?
    var ruleset: String
    var rulesetName: String
    var faction: String
    var house: Int
    var label: String
    var confirmed: Bool
    var updated: Double?
    var listings: Int?

    var id: String { key }

    /// Farms worth showing to someone on this house: their own faction's, plus ones open to both.
    var farmFaction: String? {
        faction == "Alliance" || faction == "Horde" ? faction : nil
    }
}
