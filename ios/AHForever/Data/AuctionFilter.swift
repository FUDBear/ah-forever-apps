import Foundation

// MARK: - Categories

/// The auction house's item categories, built from each item's class and subclass in items.json.
/// The IDs are Blizzard's; the groups follow the in-game browse list so players find things where
/// they expect them.
struct ItemCategory: Sendable, Hashable, Identifiable {
    struct Sub: Sendable, Hashable, Identifiable {
        var name: String
        var classID: Int
        var subclassIDs: Set<Int>
        var id: String { "\(classID):\(subclassIDs.sorted().map(String.init).joined(separator: ","))" }

        func contains(_ info: ItemInfo) -> Bool { info.classID == classID && subclassIDs.contains(info.subclassID) }
    }

    var name: String
    var subs: [Sub]
    /// Armor can also be narrowed by where it's worn.
    var hasSlots = false
    var id: String { name }

    func contains(_ info: ItemInfo) -> Bool { subs.contains { $0.contains(info) } }
    func sub(_ id: String?) -> Sub? { subs.first { $0.id == id } }

    private static func sub(_ name: String, _ classID: Int, _ subclassIDs: Int...) -> Sub {
        Sub(name: name, classID: classID, subclassIDs: Set(subclassIDs))
    }

    static let all: [ItemCategory] = [
        ItemCategory(name: "Weapons", subs: [
            sub("One-Handed Axes", 2, 0), sub("Two-Handed Axes", 2, 1), sub("Bows", 2, 2), sub("Guns", 2, 3),
            sub("One-Handed Maces", 2, 4), sub("Two-Handed Maces", 2, 5), sub("Polearms", 2, 6),
            sub("One-Handed Swords", 2, 7), sub("Two-Handed Swords", 2, 8), sub("Staves", 2, 10),
            sub("Fist Weapons", 2, 13), sub("Daggers", 2, 15), sub("Thrown", 2, 16), sub("Crossbows", 2, 18),
            sub("Wands", 2, 19), sub("Fishing Poles", 2, 20), sub("Miscellaneous", 2, 14),
        ]),
        ItemCategory(name: "Armor", subs: [
            sub("Cloth", 4, 1), sub("Leather", 4, 2), sub("Mail", 4, 3), sub("Plate", 4, 4), sub("Shields", 4, 6),
            sub("Librams", 4, 7), sub("Idols", 4, 8), sub("Totems", 4, 9), sub("Miscellaneous", 4, 0),
        ], hasSlots: true),
        ItemCategory(name: "Containers", subs: [
            sub("Bags", 1, 0), sub("Soul Bags", 1, 1), sub("Herb Bags", 1, 2), sub("Enchanting Bags", 1, 3),
            sub("Reagent Bags", 1, 11),
        ]),
        ItemCategory(name: "Consumables", subs: [
            sub("Food & Drink", 0, 5), sub("Potions", 0, 1), sub("Elixirs", 0, 2), sub("Flasks", 0, 3),
            sub("Scrolls", 0, 4), sub("Bandages", 0, 7), sub("Item Enhancements", 0, 6),
            sub("Explosives & Devices", 0, 0, 14), sub("Other", 0, 8),
        ]),
        ItemCategory(name: "Trade Goods", subs: [
            sub("Cloth", 7, 5), sub("Leather", 7, 6), sub("Metal & Stone", 7, 7), sub("Herbs", 7, 9),
            sub("Meat", 7, 8), sub("Elemental", 7, 10), sub("Enchanting", 7, 12), sub("Parts", 7, 1),
            sub("Gems & Other", 7, 11),
        ]),
        ItemCategory(name: "Projectiles", subs: [sub("Arrows", 6, 2), sub("Bullets", 6, 3)]),
        ItemCategory(name: "Quivers", subs: [sub("Quivers", 11, 2), sub("Ammo Pouches", 11, 3)]),
        ItemCategory(name: "Recipes", subs: [
            sub("Alchemy", 9, 6), sub("Blacksmithing", 9, 4), sub("Cooking", 9, 5), sub("Enchanting", 9, 8),
            sub("Engineering", 9, 3), sub("First Aid", 9, 7), sub("Fishing", 9, 9), sub("Leatherworking", 9, 1),
            sub("Tailoring", 9, 2), sub("Books", 9, 0),
        ]),
        ItemCategory(name: "Reagents", subs: [sub("Reagents", 5, 0), sub("Class Reagents", 15, 1)]),
        ItemCategory(name: "Miscellaneous", subs: [
            sub("Junk", 15, 0), sub("Pets", 15, 2), sub("Other", 15, 4), sub("Quest Items", 12, 0), sub("Keys", 13, 0),
        ]),
    ]

    static func named(_ name: String?) -> ItemCategory? { all.first { $0.name == name } }
}

/// Where a piece of armor is worn, from items.json's inventory type.
enum ArmorSlot: String, CaseIterable, Sendable, Identifiable {
    case head, neck, shoulder, back, chest, shirt, tabard, wrist, hands, waist, legs, feet, finger, trinket, offHand

    var id: String { rawValue }

    var title: String {
        switch self {
        case .offHand: "Held in Off-hand"
        default: rawValue.capitalized
        }
    }

    var inventoryTypes: Set<String> {
        switch self {
        case .head: ["HEAD"]
        case .neck: ["NECK"]
        case .shoulder: ["SHOULDER"]
        case .back: ["CLOAK"]
        case .chest: ["CHEST", "ROBE"]
        case .shirt: ["BODY"]
        case .tabard: ["TABARD"]
        case .wrist: ["WRIST"]
        case .hands: ["HAND"]
        case .waist: ["WAIST"]
        case .legs: ["LEGS"]
        case .feet: ["FEET"]
        case .finger: ["FINGER"]
        case .trinket: ["TRINKET"]
        case .offHand: ["HOLDABLE"]
        }
    }
}

// MARK: - Filter

/// The auction house search: a name, a category, and the usual level, rarity and slot filters.
struct AuctionFilter: Sendable, Equatable {
    enum Sort: String, CaseIterable, Sendable, Identifiable {
        case relevance, price, level, quantity, name
        var id: String { rawValue }
        var title: String {
            switch self {
            case .relevance: "Best match"
            case .price: "Price"
            case .level: "Level"
            case .quantity: "Quantity"
            case .name: "Name"
            }
        }
    }

    static let maxLevel = 60
    static let qualityNames = ["Poor", "Common", "Uncommon", "Rare", "Epic"]

    var text = ""
    var category: String?
    var sub: String?
    var slot: ArmorSlot?
    /// Required level to use the item; nil means no limit.
    var minLevel: Int?
    var maxLevel: Int?
    /// This rarity or better, like the game's rarity menu; nil is all.
    var minQuality: Int?
    /// The most to pay for one. Set by asking in plain words ("under 2 gold"); only listed items can match.
    var maxPrice: Copper?
    var listedOnly = true
    var sort = Sort.relevance
    var descending = false

    var trimmedText: String { text.trimmingCharacters(in: .whitespacesAndNewlines) }
    var categoryValue: ItemCategory? { ItemCategory.named(category) }

    /// Anything beyond the name, so browsing a category works with no text at all.
    var hasNarrowing: Bool {
        category != nil || minLevel != nil || maxLevel != nil || minQuality != nil || maxPrice != nil
    }

    /// The name is long enough, or a filter narrows the list.
    var canSearch: Bool { trimmedText.count >= Lists.minimumSearchLength || hasNarrowing }

    /// How many filters beyond name and category are on, for the Filters button.
    var extraCount: Int {
        [minLevel != nil || maxLevel != nil, minQuality != nil, slot != nil, !listedOnly].filter { $0 }.count
    }

    mutating func choose(category name: String?, sub subID: String? = nil) {
        category = name
        sub = subID
        if ItemCategory.named(name)?.hasSlots != true { slot = nil }
    }

    func matches(_ info: ItemInfo, listed: Bool) -> Bool {
        if listedOnly, !listed { return false }
        if let cat = categoryValue {
            if let sub = cat.sub(sub) { if !sub.contains(info) { return false } } else if !cat.contains(info) { return false }
            if let slot, cat.hasSlots, !slot.inventoryTypes.contains(info.inventoryType) { return false }
        }
        if let minLevel, info.requiredLevel < minLevel { return false }
        if let maxLevel, info.requiredLevel > maxLevel { return false }
        if let minQuality, info.quality < minQuality { return false }
        return true
    }

    /// The matching items, sorted. Name matches that start with the text come first under "Best match".
    func results(catalog: ItemCatalog, prices: [ItemID: ItemPrice]) -> [SearchHit] {
        guard canSearch else { return [] }
        let needle = trimmedText.lowercased()
        let useText = needle.count >= Lists.minimumSearchLength
        var hits: [SearchHit] = []
        for (id, info) in catalog {
            guard matches(info, listed: prices[id] != nil) else { continue }
            if let maxPrice {
                guard let price = prices[id], price.min <= maxPrice else { continue }
            }
            let name = info.name.lowercased()
            var rank = prices[id] == nil ? 1 : 0
            if useText {
                guard let range = name.range(of: needle) else { continue }
                if range.lowerBound != name.startIndex { rank += 2 }
            }
            hits.append(SearchHit(id: id, rank: rank, name: name))
        }

        func byName(_ a: SearchHit, _ b: SearchHit) -> Bool {
            if a.name != b.name { return a.name.localizedCompare(b.name) == .orderedAscending }
            return a.id < b.id
        }
        // Unlisted items have no price or quantity; they always go last.
        func compare<T: Comparable>(_ a: SearchHit, _ b: SearchHit, _ value: (SearchHit) -> T?) -> Bool {
            switch (value(a), value(b)) {
            case let (x?, y?) where x != y: return descending ? x > y : x < y
            case (_?, nil): return true
            case (nil, _?): return false
            default: return byName(a, b)
            }
        }
        return hits.sorted { a, b in
            switch sort {
            case .relevance: a.rank != b.rank ? a.rank < b.rank : byName(a, b)
            case .price: compare(a, b) { prices[$0.id]?.min }
            case .quantity: compare(a, b) { prices[$0.id]?.quantity }
            case .level: compare(a, b) { catalog[$0.id]?.requiredLevel }
            case .name: descending ? byName(b, a) : byName(a, b)
            }
        }
    }
}
