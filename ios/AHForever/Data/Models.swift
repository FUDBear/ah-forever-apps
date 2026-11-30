import Foundation

typealias ItemID = Int

/// Prices are in copper. The server rounds them to two decimals, so they are not always whole numbers.
typealias Copper = Double

// MARK: - current.json

struct Snapshot: Codable, Sendable, Equatable {
    struct Meta: Codable, Sendable, Equatable {
        var updated: Double
        var built: Double
        var label: String
        var region: String
        /// A number in files from before multi-house support, the ruleset's name after.
        var ruleset: String
        var house: Int
        var listings: Int
        var units: Int
        var itemCount: Int
        var snapshots: Int?
        var historyStart: Int?
        var shards: Int?
        var key: String?
        var faction: String?

        /// "EU · PvP · Horde" outside the US, the plain label in it.
        var displayLabel: String { region.lowercased() == "us" ? label : "\(region.uppercased()) · \(label)" }

        init(updated: Double, built: Double, label: String, region: String, ruleset: String, house: Int, listings: Int,
             units: Int, itemCount: Int, snapshots: Int? = nil, historyStart: Int? = nil, shards: Int? = nil,
             key: String? = nil, faction: String? = nil) {
            (self.updated, self.built, self.label, self.region, self.ruleset, self.house) = (updated, built, label, region, ruleset, house)
            (self.listings, self.units, self.itemCount) = (listings, units, itemCount)
            (self.snapshots, self.historyStart, self.shards, self.key, self.faction) = (snapshots, historyStart, shards, key, faction)
        }

        enum CodingKeys: String, CodingKey {
            case updated, built, label, region, ruleset, house, listings, units, itemCount, snapshots, historyStart, shards, key, faction
        }

        init(from decoder: any Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            updated = try c.decode(Double.self, forKey: .updated)
            built = try c.decode(Double.self, forKey: .built)
            label = try c.decode(String.self, forKey: .label)
            region = try c.decode(String.self, forKey: .region)
            if let number = try? c.decode(Int.self, forKey: .ruleset) {
                ruleset = String(number)
            } else {
                ruleset = try c.decodeIfPresent(String.self, forKey: .ruleset) ?? ""
            }
            house = try c.decode(Int.self, forKey: .house)
            listings = try c.decode(Int.self, forKey: .listings)
            units = try c.decode(Int.self, forKey: .units)
            itemCount = try c.decode(Int.self, forKey: .itemCount)
            snapshots = try c.decodeIfPresent(Int.self, forKey: .snapshots)
            historyStart = try c.decodeIfPresent(Int.self, forKey: .historyStart)
            shards = try c.decodeIfPresent(Int.self, forKey: .shards)
            key = try c.decodeIfPresent(String.self, forKey: .key)
            faction = try c.decodeIfPresent(String.self, forKey: .faction)
        }

        var updatedDate: Date { Date(timeIntervalSince1970: updated / 1000) }
        var shardCount: Int { max(shards ?? 64, 1) }
        /// Deals need a few hourly snapshots of sales before "usual" prices exist.
        var isLearningPrices: Bool { (snapshots ?? 0) < 3 }
    }

    var meta: Meta
    var items: [ItemID: ItemPrice]
    var deals: [Deal]
    var flips: [Flip]
    var rare: [RareFind]
    var resets: [ResetCandidate]
    var writs: [Writ]

    init(meta: Meta, items: [ItemID: ItemPrice] = [:], deals: [Deal] = [], flips: [Flip] = [],
         rare: [RareFind] = [], resets: [ResetCandidate] = [], writs: [Writ] = []) {
        self.meta = meta
        self.items = items
        self.deals = deals
        self.flips = flips
        self.rare = rare
        self.resets = resets
        self.writs = writs
    }

    init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        meta = try c.decode(Meta.self, forKey: .meta)
        items = try c.decodeIfPresent([ItemID: ItemPrice].self, forKey: .items) ?? [:]
        deals = try c.decodeIfPresent([Deal].self, forKey: .deals) ?? []
        flips = try c.decodeIfPresent([Flip].self, forKey: .flips) ?? []
        rare = try c.decodeIfPresent([RareFind].self, forKey: .rare) ?? []
        // Servers from before resets leave them out.
        resets = try c.decodeIfPresent([ResetCandidate].self, forKey: .resets) ?? []
        writs = try c.decodeIfPresent([Writ].self, forKey: .writs) ?? []
    }
}

/// `[min, market, quantity, listingCount, usual|null]`
struct ItemPrice: Codable, Sendable, Equatable {
    var min: Copper
    var market: Copper
    var quantity: Int
    var listingCount: Int
    var usual: Copper?

    init(min: Copper, market: Copper, quantity: Int, listingCount: Int, usual: Copper?) {
        self.min = min
        self.market = market
        self.quantity = quantity
        self.listingCount = listingCount
        self.usual = usual
    }

    init(from decoder: any Decoder) throws {
        var c = try decoder.unkeyedContainer()
        min = try c.decode(Copper.self)
        market = try c.decode(Copper.self)
        quantity = try c.decode(Int.self)
        listingCount = try c.decode(Int.self)
        usual = try c.decodeIfPresent(Copper.self)
    }

    func encode(to encoder: any Encoder) throws {
        var c = encoder.unkeyedContainer()
        try c.encode(min)
        try c.encode(market)
        try c.encode(quantity)
        try c.encode(listingCount)
        try c.encode(usual)
    }
}

/// `[unitPrice, quantity]`
struct CheapListing: Codable, Sendable, Equatable {
    var unitPrice: Copper
    var quantity: Int

    init(unitPrice: Copper, quantity: Int) {
        self.unitPrice = unitPrice
        self.quantity = quantity
    }

    init(from decoder: any Decoder) throws {
        var c = try decoder.unkeyedContainer()
        unitPrice = try c.decode(Copper.self)
        quantity = try c.decode(Int.self)
    }

    func encode(to encoder: any Encoder) throws {
        var c = encoder.unkeyedContainer()
        try c.encode(unitPrice)
        try c.encode(quantity)
    }
}

struct Deal: Codable, Sendable, Equatable, Identifiable {
    var id: ItemID
    var min: Copper
    var usual: Copper
    var qty: Int
    var cheap: [CheapListing]
}

struct Flip: Codable, Sendable, Equatable, Identifiable {
    var id: ItemID
    var min: Copper
    var sell: Copper
    var units: Int
    var cost: Copper
    var profit: Copper
    var qty: Int
}

/// A material selling near its vendor price that usually sells for more: buy every unit under 80% of the
/// usual price (`units` for `cost`), relist at `usual`, and earn `profit` after the 5% cut. If they don't
/// sell, a vendor still pays `floor`. `qty` is everything listed.
struct ResetCandidate: Codable, Sendable, Equatable, Identifiable {
    var id: ItemID
    var min: Copper
    var usual: Copper
    var sell: Copper
    var qty: Int
    var units: Int
    var cost: Copper
    var profit: Copper
    var floor: Copper

    /// The most that could be lost: what it costs, less what a vendor would pay back.
    var risk: Copper { max(cost - floor, 0) }
}

struct RareFind: Codable, Sendable, Equatable, Identifiable {
    var id: ItemID
    var min: Copper
    var qty: Int
    var q: Int
    var why: String
}

struct Writ: Codable, Sendable, Equatable, Identifiable {
    var id: ItemID
    var item: ItemID
    var count: Int
    var name: String
    var tier: String
    var rep: Int
    var prof: String
    var npc: String?
    var zone: String?
    var writPrice: Copper
    var writQty: Int
    var itemPrice: Copper?
    var itemQty: Int
    var bop: Bool
    var total: Copper?

    var tierName: String { ["J": "Journeyman", "E": "Expert", "A": "Artisan"][tier] ?? tier }

    var professionName: String {
        prof.split(separator: ",").map { $0.lowercased().capitalized }.joined(separator: " / ")
    }
}

// MARK: - items.json

/// `[name, quality, classId, subclassId, vendorSell, iconFileId, requiredLevel, itemLevel, inventoryType, bindType|null]`
struct ItemInfo: Codable, Sendable, Equatable {
    var name: String
    var quality: Int
    var classID: Int
    var subclassID: Int
    var vendorSell: Copper
    var iconFileID: Int
    var requiredLevel: Int
    var itemLevel: Int
    var inventoryType: String
    var bindType: Int?

    init(from decoder: any Decoder) throws {
        var c = try decoder.unkeyedContainer()
        name = try c.decode(String.self)
        quality = try c.decode(Int.self)
        classID = try c.decode(Int.self)
        subclassID = try c.decode(Int.self)
        vendorSell = try c.decode(Copper.self)
        iconFileID = try c.decode(Int.self)
        requiredLevel = try c.decode(Int.self)
        itemLevel = try c.decode(Int.self)
        inventoryType = try c.decode(String.self)
        bindType = try c.decodeIfPresent(Int.self)
    }

    func encode(to encoder: any Encoder) throws {
        var c = encoder.unkeyedContainer()
        try c.encode(name)
        try c.encode(quality)
        try c.encode(classID)
        try c.encode(subclassID)
        try c.encode(vendorSell)
        try c.encode(iconFileID)
        try c.encode(requiredLevel)
        try c.encode(itemLevel)
        try c.encode(inventoryType)
        try c.encode(bindType)
    }
}

typealias ItemCatalog = [ItemID: ItemInfo]

/// An item as the screens use it. Unknown ids still get a usable row, as in the web app.
struct CatalogItem: Sendable, Equatable, Identifiable, Hashable {
    static let fallbackIconID = 134400

    var id: ItemID
    var name: String
    var quality: Int
    var iconFileID: Int?

    init(id: ItemID, info: ItemInfo?) {
        self.id = id
        name = info?.name ?? "Item #\(id)"
        quality = info?.quality ?? 1
        iconFileID = info?.iconFileID
    }

    var iconURL: URL { Self.iconURL(iconFileID) }
    var wowheadURL: URL { URL(string: "https://www.wowhead.com/forever/item=\(id)")! }

    static func iconURL(_ fileID: Int?) -> URL {
        let id = (fileID ?? 0) == 0 ? fallbackIconID : fileID!
        return URL(string: "https://render.worldofwarcraft.com/forever-us/icons/56/\(id).jpg")!
    }

    /// Two letters for the stand-in shown until (or instead of) the remote icon.
    var initials: String {
        let words = name.split(whereSeparator: { !$0.isLetter && !$0.isNumber })
        let letters = words.count > 1 ? words.prefix(2).compactMap(\.first).map(String.init).joined() : String(name.prefix(2))
        return letters.uppercased()
    }
}

// MARK: - hist/{n}.json

/// `[hour or day, min, market, quantity]`
struct HistoryPoint: Codable, Sendable, Equatable {
    var time: Int
    var min: Copper
    var market: Copper
    var quantity: Int

    init(time: Int, min: Copper, market: Copper, quantity: Int) {
        self.time = time
        self.min = min
        self.market = market
        self.quantity = quantity
    }

    init(from decoder: any Decoder) throws {
        var c = try decoder.unkeyedContainer()
        time = try c.decode(Int.self)
        min = try c.decode(Copper.self)
        market = try c.decode(Copper.self)
        quantity = try c.decode(Int.self)
    }

    func encode(to encoder: any Encoder) throws {
        var c = encoder.unkeyedContainer()
        try c.encode(time)
        try c.encode(min)
        try c.encode(market)
        try c.encode(quantity)
    }
}

struct ItemHistory: Codable, Sendable, Equatable {
    var hourly: [HistoryPoint]
    var daily: [HistoryPoint]

    enum CodingKeys: String, CodingKey {
        case hourly = "h"
        case daily = "d"
    }

    init(hourly: [HistoryPoint] = [], daily: [HistoryPoint] = []) {
        self.hourly = hourly
        self.daily = daily
    }

    init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        hourly = try c.decodeIfPresent([HistoryPoint].self, forKey: .hourly) ?? []
        daily = try c.decodeIfPresent([HistoryPoint].self, forKey: .daily) ?? []
    }
}

typealias HistoryShard = [ItemID: ItemHistory]

