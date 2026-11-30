import Foundation

/// The farm list as it is published: names, numbers, locations and picture names only. The guide's
/// free-text notes are never published, so they can't reach the UI.
struct FarmFile: Decodable, Sendable {
    var farms: [Farm]
}

/// What the app downloads from Firestore (document `content/farms`) and keeps for the next launch. Farms are
/// not packed into the app, so they can be added, changed or switched off without a new version.
///
/// The list and the drop table travel as JSON text, exactly as `tools/farms-publish` writes them, and each
/// farm has an on/off switch that can be flipped in the Firebase console.
struct FarmFeed: Codable, Sendable, Equatable {
    /// `{"farms": [...]}` as JSON text.
    var farms: String
    /// The drop table (`data/farm-drops.json`) as JSON text.
    var drops: String?
    /// Farm id to on/off. A farm with no switch is on.
    var active: [String: Bool] = [:]
    /// Where the pictures are, such as "https://example.web.app/art/". Phone-size ones are under "app/".
    var artBase: String?
    var version: Int?

    struct Resolved: Sendable {
        var farms: [Farm]
        var drops: FarmDropFile?
        /// The folder the phone-size pictures are in.
        var artFolder: URL?
    }

    /// The farms that are switched on, with their drop tables. Throws if the list can't be read; a drop
    /// table that can't be read only costs the gold-per-hour estimates.
    func resolved() throws -> Resolved {
        let all = try JSONDecoder().decode(FarmFile.self, from: Data(farms.utf8)).farms
        let shown = all.filter { active[$0.id] != false }
        var table = drops.flatMap { try? JSONDecoder().decode(FarmDropFile.self, from: Data($0.utf8)) }
        let ids = Set(shown.map(\.id))
        if let all = table?.farms { table?.farms = all.filter { ids.contains($0.key) } }
        let folder = artBase.flatMap { URL(string: $0.hasSuffix("/") ? $0 : $0 + "/") }?.appendingPathComponent("app", isDirectory: true)
        return Resolved(farms: shown, drops: table, artFolder: folder)
    }
}

/// Where the farm list comes from. The app's is Firestore; tests hand in their own.
protocol FarmSource: Sendable {
    func fetch() async throws -> FarmFeed
}

struct FarmPoint: Decodable, Sendable, Equatable {
    var x: Double
    var y: Double
}

extension FarmPoint {
    /// "33, 32": the zone's own 0 to 100 map coordinates, as the game shows them.
    var text: String { "\(Int(x.rounded())), \(Int(y.rounded()))" }
}

/// One line of a farm's "Where" list.
struct FarmPlace: Sendable, Equatable {
    /// "33, 32", or nil when the spot was never placed. Every position in the data is approximate.
    var coordinates: String?
    /// The position was worked out from a description, not read off a map.
    var isGuess: Bool
    var desc: String

    /// "Around 33, 32", or "Around 52, 40 (a guess)".
    var coordinatesLabel: String? {
        coordinates.map { isGuess ? "Around \($0) (a guess)" : "Around \($0)" }
    }
}

/// One gathering route: its name and the coordinates to walk, in order.
struct FarmRouteLine: Sendable, Equatable {
    var title: String
    var path: String
}

struct FarmArea: Decodable, Sendable, Equatable {
    var desc: String?
    var x: Double?
    var y: Double?
    var confidence: String?

    var point: FarmPoint? {
        guard let x, let y else { return nil }
        return FarmPoint(x: x, y: y)
    }

    var isGuess: Bool { confidence == "guess" }
}

struct FarmMob: Decodable, Sendable, Equatable {
    var name: String
    var inferred: Bool
}

struct FarmItem: Decodable, Sendable, Equatable {
    var name: String
    var vendor: Copper?
}

struct Farm: Decodable, Sendable, Equatable, Identifiable {
    var id: String
    var title: String
    var category: String
    var level: Int?
    var zone: String
    var faction: String?
    /// The wide picture behind this farm's row in a list (what the farm hunts, close up), and the picture of
    /// the land it is in, across the top of its page: file names such as "farm-row-bat" and
    /// "farm-zone-duskwood". Farms that share a target or a zone share a picture, and a farm whose picture
    /// hasn't been made names none. The pictures are downloaded, not packed into the app.
    var rowArt: String?
    var zoneArt: String?
    var areas: [FarmArea] = []
    var mobs: [FarmMob] = []
    var items: [FarmItem] = []
    var professions: [String] = []
    var suggestedLevel: Int?
    var route: [String: [FarmPoint]]?

    /// Open to a player of `playerFaction` ("Alliance", "Horde", or nil for neutral): not the other
    /// faction's, and never tied to one race's starting zone.
    func suits(_ playerFaction: String?) -> Bool {
        guard let faction else { return true }
        if faction.hasPrefix("Both") { return true }
        guard faction.hasPrefix("Alliance") || faction.hasPrefix("Horde") else { return false }
        return playerFaction.map { faction.hasPrefix($0) } ?? true
    }

    var displayTitle: String {
        title == title.uppercased() ? title.lowercased().capitalized : title
    }

    var displayCategory: String {
        category == category.uppercased() ? category.lowercased().capitalized : category
    }

    /// Zone without the bracketed notes in the data.
    var displayZone: String {
        zone.components(separatedBy: " (").first ?? zone
    }

    var levelValue: Int? { level ?? suggestedLevel }

    /// Gathering routes that actually have a path. Some entries in the data are empty.
    var drawableRoutes: [(name: String, points: [FarmPoint])] {
        (route ?? [:])
            .filter { $0.value.count > 1 }
            .sorted { $0.key < $1.key }
            .map { (name: $0.key, points: $0.value) }
    }

    /// "Skinning", "Mining": tidied so "mining" and "Mining (optional)" group together.
    var professionNames: [String] {
        var seen = Set<String>()
        return professions
            .map { ($0.components(separatedBy: " (").first ?? $0).trimmingCharacters(in: .whitespaces).capitalized }
            .filter { seen.insert($0).inserted }
    }

    /// The farm's spots as lines for its "Where" list, in the guide's order.
    var places: [FarmPlace] {
        areas.compactMap { area in
            // One entry says the guide had no map for it, which means nothing to a reader here.
            let desc = (area.desc ?? "").replacingOccurrences(of: ", no map", with: "").trimmingCharacters(in: .whitespaces)
            let coordinates = area.point?.text
            guard !desc.isEmpty || coordinates != nil else { return nil }
            return FarmPlace(coordinates: coordinates, isGuess: area.isGuess, desc: desc)
        }
    }

    /// Gathering routes as lists of coordinates to walk in order: "Mining route", "22, 25 → 50, 22 → 80, 40".
    var routeLines: [FarmRouteLine] {
        drawableRoutes.map { route in
            let name = route.name.components(separatedBy: "_").first ?? route.name
            return FarmRouteLine(title: name.prefix(1).uppercased() + name.dropFirst() + " route",
                                 path: route.points.map(\.text).joined(separator: " → "))
        }
    }

    /// The picture of what this farm hunts, by its file name in the art kit (`design/assets`). Only the three
    /// farms listed as the best ones have a picture; the art is original, not the game's.
    var mobArtName: String? {
        switch id {
        case "silithus-p75": "mob-scorpion"
        case "eastern-plaguelands-p74": "mob-bat"
        case "un-goro-crater-p73": "mob-raptor"
        default: nil
        }
    }

    /// A short name for the farm in a list: the first mob the guide names, or the farm's title.
    var mapLabel: String {
        guard let mob = mobs.first(where: { !$0.inferred })?.name else { return displayTitle }
        let plain = (mob.components(separatedBy: " (").first ?? mob)
            .components(separatedBy: " lvl").first ?? mob
        return plain.prefix(1).uppercased() + plain.dropFirst()
    }
}

/// The drop table (`data/farm-drops.json` in the repository): what one kill at a farm is worth on average, worked out from the open cmangos
/// Classic database (drop chances, skinning and coin). Farms the estimate doesn't suit are not in it.
struct FarmDropFile: Decodable, Sendable {
    var killsPerHour: Double
    var farms: [String: FarmDrops]

}

struct FarmDrops: Decodable, Sendable, Equatable {
    /// `[item id, average number per kill, vendor price in copper]`
    struct Drop: Decodable, Sendable, Equatable {
        var item: ItemID
        var perKill: Double
        var vendor: Copper

        init(item: ItemID, perKill: Double, vendor: Copper) {
            self.item = item
            self.perKill = perKill
            self.vendor = vendor
        }

        init(from decoder: Decoder) throws {
            var c = try decoder.unkeyedContainer()
            item = try c.decode(ItemID.self)
            perKill = try c.decode(Double.self)
            vendor = try c.decode(Copper.self)
        }
    }

    /// A recipe, as `[item id, chance per kill]`. Shown apart and never averaged in.
    struct Rare: Decodable, Sendable, Equatable {
        var item: ItemID
        var chance: Double

        init(item: ItemID, chance: Double) {
            self.item = item
            self.chance = chance
        }

        init(from decoder: Decoder) throws {
            var c = try decoder.unkeyedContainer()
            item = try c.decode(ItemID.self)
            chance = try c.decode(Double.self)
        }
    }

    /// Coin per kill, and everything not listed below at vendor price.
    var coin: Copper = 0
    var rest: Copper = 0
    var drops: [Drop] = []
    var skin: [Drop]?
    var skinRest: Copper?
    var rare: [Rare]?
}

/// A farm's gold per hour: an estimate from average drops, a fixed kill pace and today's prices.
enum FarmEarnings {
    /// A drop sells on the auction house (less the house's cut) when that beats the vendor.
    static let auctionKeep = 0.95

    /// With no sale on record, an item needs this many listings before its cheapest one is believed.
    static let listingsToTrust = 10

    /// What a drop can be expected to sell for on the auction house, or nil when the listings don't show it
    /// sells at all. One seller asking 2g for a bat's ear would otherwise put that farm at the top.
    /// With sales on record it's the cheapest listing, held to what the item usually sold for.
    static func sellPrice(_ price: ItemPrice?) -> Copper? {
        guard let price else { return nil }
        if let usual = price.usual { return min(price.min, usual) }
        return price.listingCount >= listingsToTrust ? price.min : nil
    }

    /// Copper per hour. `skins` adds the skinning table, for farms that list Skinning.
    static func perHour(_ drops: FarmDrops, skins: Bool, killsPerHour: Double, price: (ItemID) -> Copper?) -> Copper {
        func worth(_ list: [FarmDrops.Drop]) -> Copper {
            list.reduce(0) { sum, drop in
                sum + drop.perKill * max(drop.vendor, (price(drop.item) ?? 0) * auctionKeep)
            }
        }
        var perKill = drops.coin + drops.rest + worth(drops.drops)
        if skins { perKill += (drops.skinRest ?? 0) + worth(drops.skin ?? []) }
        return perKill * killsPerHour
    }

    /// Copper per hour for `farm`, or nil when it has no drop table. Skinning counts when the farm lists it.
    static func perHour(_ farm: Farm, in file: FarmDropFile, price: (ItemID) -> Copper?) -> Copper? {
        guard let drops = file.farms[farm.id] else { return nil }
        return perHour(drops, skins: farm.professionNames.contains("Skinning"), killsPerHour: file.killsPerHour, price: price)
    }

    /// A recipe has to sell for at least this (5g) to be worth a line of its own.
    static let rareWorthMentioning: Copper = 50_000

    /// The recipe worth the most on the auction house right now, with its odds as "1 in N kills".
    static func rareFind(_ drops: FarmDrops, price: (ItemID) -> Copper?) -> (item: ItemID, oneIn: Int, price: Copper)? {
        (drops.rare ?? [])
            .compactMap { rare in price(rare.item).map { (item: rare.item, oneIn: Int((1 / rare.chance).rounded()), price: $0) } }
            .filter { $0.price >= rareWorthMentioning }
            .max { $0.price < $1.price }
    }

    /// "About 41g": whole gold from 1g up, so the figure doesn't look more exact than it is.
    static func rounded(_ copper: Copper) -> Copper {
        copper >= 10_000 ? (copper / 10_000).rounded() * 10_000 : (copper / 100).rounded() * 100
    }
}

/// A short explanation of a farm in the app's own words, built from its category and its first named mob.
/// Nothing here is the guide's text.
enum FarmPurpose {
    /// What kind of farm it is, for the ones that aren't "kill these mobs".
    private static let leads: [(word: String, text: String)] = [
        ("gathering route", "A gathering route: follow the path below and pick up every node on the way."),
        ("fishing", "A fishing spot."),
        ("dungeon", "A dungeon farm: clear the mobs named below, then reset and go again."),
        ("vendor pattern", "A recipe that a vendor here sells in limited supply. Buy it and resell it on the auction house."),
    ]

    /// What a farm pays out, by the words in its category: the words that bring a line in, the words that
    /// keep it out, and the line.
    private static let gets: [(any: [String], none: [String], text: String)] = [
        (["raw gold", "vendor trash"], [], "coin and loot that sells straight to a vendor"),
        (["felcloth"], [], "felcloth, a high-level tailoring cloth"),
        (["cloth"], ["felcloth"], "cloth to sell on the auction house"),
        (["green", "boe"], [], "green items to sell or disenchant"),
        (["skinning"], [], "leather from skinning the kills"),
        (["mining"], [], "ore from the veins nearby"),
        (["herbalism"], [], "herbs"),
        (["essence"], [], "elemental essences for high-level crafting"),
        (["pearl"], [], "pearls, a crafting material that sells on the auction house"),
        (["material", "mats"], ["pearl"], "crafting materials that sell on the auction house"),
        (["quest item"], [], "quest items that other players buy"),
        (["pet"], [], "a rare companion pet"),
        (["formula", "recipe"], [], "a rare recipe that sells for a lot"),
    ]

    /// What you do at the farm, then what you get from it. Empty when the category says nothing useful.
    static func sentences(for farm: Farm) -> [String] {
        let category = farm.category.lowercased()
        var sentences: [String] = []
        if let lead = leads.first(where: { category.contains($0.word) }) {
            sentences.append(lead.text)
        } else if farm.mobs.contains(where: { !$0.inferred }) {
            sentences.append("Target: \(farm.mapLabel).")
        }
        let got = gets.filter { line in
            line.any.contains(where: category.contains) && !line.none.contains(where: category.contains)
        }.map(\.text)
        if let last = got.last {
            let list = got.count == 1 ? last : got.dropLast().joined(separator: ", ") + " and " + last
            sentences.append("What you get: \(list).")
        }
        return sentences
    }

    /// The drop with the highest price on the auction house right now, as a sentence.
    static func bestSeller(_ listed: [(name: String, price: Copper)]) -> String? {
        guard let best = listed.max(by: { $0.price < $1.price }), let money = MoneyParts(best.price) else { return nil }
        return "Worth the most right now: \(best.name), at \(money.text()) on the auction house."
    }
}

enum FarmGrouping: String, CaseIterable, Sendable {
    case zone, level, profession

    var title: String { rawValue.capitalized }
}

struct FarmSection: Sendable, Equatable, Identifiable {
    var title: String
    var farms: [Farm]
    var id: String { title }
}

/// A row under "Best farms": the farm, and its gold per hour (rounded as shown) when the list is ranked by it.
struct RankedFarm: Sendable, Equatable, Identifiable {
    var farm: Farm
    var perHour: Copper?
    var id: String { farm.id }
}

enum FarmCatalog {
    /// The farms that pay the most an hour at today's prices, one per zone so the list isn't three spots in
    /// the same place. Only farms with a drop table can be ranked; with no drop table or no prices yet
    /// (`price` is nil) the list is `topFarms` and carries no figures.
    static func bestFarms(_ farms: [Farm], drops: FarmDropFile?, faction: String? = "Alliance", count: Int = 3,
                          price: ((ItemID) -> Copper?)?) -> [RankedFarm] {
        guard let drops, let price else { return topFarms(farms, faction: faction, count: count).map { RankedFarm(farm: $0) } }
        var zones = Set<String>()
        let ranked = farms.enumerated()
            .compactMap { offset, farm -> (offset: Int, farm: Farm, perHour: Copper)? in
                guard farm.suits(faction), let perHour = FarmEarnings.perHour(farm, in: drops, price: price) else { return nil }
                return (offset, farm, perHour)
            }
            .sorted { a, b in a.perHour != b.perHour ? a.perHour > b.perHour : a.offset < b.offset }
            .filter { zones.insert($0.farm.zone).inserted }
            .prefix(count)
            .map { RankedFarm(farm: $0.farm, perHour: FarmEarnings.rounded($0.perHour)) }
        return ranked.isEmpty ? topFarms(farms, faction: faction, count: count).map { RankedFarm(farm: $0) } : ranked
    }

    /// The stand-in for `bestFarms` before prices load: raw-gold farms, highest level first, one per zone.
    static func topFarms(_ farms: [Farm], faction: String? = "Alliance", count: Int = 3) -> [Farm] {
        var zones = Set<String>()
        return farms.enumerated()
            .filter { $0.element.suits(faction) && $0.element.category.hasPrefix("Raw Gold") && $0.element.level != nil }
            .sorted { a, b in
                let (la, lb) = (a.element.level ?? 0, b.element.level ?? 0)
                return la != lb ? la > lb : a.offset < b.offset
            }
            .map(\.element)
            .filter { zones.insert($0.zone).inserted }
            .prefix(count)
            .map { $0 }
    }

    static func sections(_ farms: [Farm], by grouping: FarmGrouping) -> [FarmSection] {
        let byLevel: (Farm, Farm) -> Bool = { a, b in
            let (la, lb) = (a.levelValue ?? .max, b.levelValue ?? .max)
            return la != lb ? la < lb : a.displayTitle < b.displayTitle
        }
        switch grouping {
        case .zone:
            return Dictionary(grouping: farms, by: \.displayZone)
                .map { FarmSection(title: $0.key, farms: $0.value.sorted(by: byLevel)) }
                .sorted { $0.title < $1.title }
        case .level:
            let bands: [(String, ClosedRange<Int>)] = [("Level 1–19", 0...19), ("Level 20–39", 20...39),
                                                       ("Level 40–49", 40...49), ("Level 50–60", 50...Int.max - 1)]
            var sections = bands.map { band in
                FarmSection(title: band.0, farms: farms.filter { $0.levelValue.map(band.1.contains) ?? false }.sorted(by: byLevel))
            }
            sections.append(FarmSection(title: "Any level", farms: farms.filter { $0.levelValue == nil }.sorted(by: byLevel)))
            return sections.filter { !$0.farms.isEmpty }
        case .profession:
            var sections = Set(farms.flatMap(\.professionNames)).sorted().map { name in
                FarmSection(title: name, farms: farms.filter { $0.professionNames.contains(name) }.sorted(by: byLevel))
            }
            let none = farms.filter(\.professionNames.isEmpty).sorted(by: byLevel)
            if !none.isEmpty { sections.append(FarmSection(title: "No profession needed", farms: none)) }
            return sections
        }
    }
}

// MARK: - Loot with live prices

/// Finds auction items by exact name. When several items share a name, the listed one wins.
struct LootIndex: Sendable {
    private var ids: [String: ItemID] = [:]

    init(catalog: ItemCatalog, prices: [ItemID: ItemPrice]) {
        for (id, info) in catalog {
            let key = info.name.lowercased()
            guard let current = ids[key] else {
                ids[key] = id
                continue
            }
            let (new, old) = (prices[id]?.quantity ?? 0, prices[current]?.quantity ?? 0)
            if new > old || (new == old && id < current) { ids[key] = id }
        }
    }

    func item(named name: String) -> ItemID? { ids[name.trimmingCharacters(in: .whitespaces).lowercased()] }
}

struct FarmLootRow: Sendable, Equatable, Identifiable {
    var id: String
    var name: String
    var itemID: ItemID?
    var vendor: Copper?
}

enum FarmLoot {
    /// Turns the farm's loot names into rows. Handles "cloth (Linen Cloth)" and "Wool Cloth / Silk Cloth";
    /// general entries such as "grey items" stay as plain rows with no price.
    static func rows(for farm: Farm, index: LootIndex) -> [FarmLootRow] {
        var rows: [FarmLootRow] = []
        var seenItems = Set<ItemID>()

        func add(_ name: String, _ item: ItemID?, vendor: Copper?, key: String) {
            if let item, !seenItems.insert(item).inserted { return }
            rows.append(FarmLootRow(id: key, name: tidy(name), itemID: item, vendor: vendor))
        }

        for (position, entry) in farm.items.enumerated() {
            let key = "\(position)"
            if let whole = resolve(entry.name, index) {
                add(entry.name, whole, vendor: entry.vendor, key: key)
                continue
            }
            let parts = entry.name.components(separatedBy: " / ")
            let found = parts.map { resolve($0, index) }
            if found.contains(where: { $0 != nil }) {
                for (offset, part) in parts.enumerated() {
                    add(part, found[offset], vendor: entry.vendor, key: "\(key)-\(offset)")
                }
            } else {
                add(entry.name, nil, vendor: entry.vendor, key: key)
            }
        }
        return rows
    }

    private static func resolve(_ name: String, _ index: LootIndex) -> ItemID? {
        if let exact = index.item(named: name) { return exact }
        if let open = name.firstIndex(of: "("), let close = name[open...].firstIndex(of: ")") {
            let inner = String(name[name.index(after: open)..<close])
            return index.item(named: inner) ?? index.item(named: String(name[..<open]))
        }
        return nil
    }

    private static func tidy(_ name: String) -> String {
        let plain = (name.components(separatedBy: " (").first ?? name).trimmingCharacters(in: .whitespaces)
        return plain.prefix(1).uppercased() + plain.dropFirst()
    }
}
