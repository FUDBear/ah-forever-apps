import Foundation

/// The recipe list behind the Professions tool: `recipes.json` on the site, built by `tools/recipes`.
struct RecipeBook: Codable, Sendable, Equatable {
    struct Profession: Codable, Sendable, Equatable, Identifiable, Hashable {
        var id: Int
        var name: String
    }

    var professions: [Profession]
    var recipes: [Recipe]
    /// Copper for one, for materials a vendor always has in stock.
    var vendor: [ItemID: Copper]
    /// Names for every item in the list. The live item list only knows items seen on the auction house.
    var names: [ItemID: String]

    init(professions: [Profession], recipes: [Recipe], vendor: [ItemID: Copper] = [:], names: [ItemID: String] = [:]) {
        self.professions = professions
        self.recipes = recipes
        self.vendor = vendor
        self.names = names
    }

    init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        professions = try c.decode([Profession].self, forKey: .professions)
        recipes = try c.decode([Recipe].self, forKey: .recipes)
        vendor = try c.decodeIfPresent([ItemID: Copper].self, forKey: .vendor) ?? [:]
        names = try c.decodeIfPresent([ItemID: String].self, forKey: .names) ?? [:]
    }

    func profession(_ id: Int) -> Profession? { professions.first { $0.id == id } }
}

/// One thing a profession can make.
struct Recipe: Codable, Sendable, Equatable, Identifiable, Hashable {
    /// `[itemId, count]`
    struct Material: Codable, Sendable, Equatable, Hashable {
        var item: ItemID
        var count: Int

        init(item: ItemID, count: Int) {
            self.item = item
            self.count = count
        }

        init(from decoder: any Decoder) throws {
            var c = try decoder.unkeyedContainer()
            item = try c.decode(ItemID.self)
            count = try c.decode(Int.self)
        }

        func encode(to encoder: any Encoder) throws {
            var c = encoder.unkeyedContainer()
            try c.encode(item)
            try c.encode(count)
        }
    }

    /// The craft's spell id.
    var id: Int
    var profession: Int
    /// The skill level it can be learned at.
    var skill: Int
    /// The item it makes.
    var item: ItemID
    /// How many it makes: the fewest and the most, the same number twice for most recipes.
    var makes: [Int]
    var materials: [Material]
    /// The recipe item that teaches it; nil when a trainer does.
    var recipe: ItemID?
    /// Seconds between two crafts, for the few that can't be made at will.
    var cooldown: Int?

    enum CodingKeys: String, CodingKey {
        case id, skill, item, makes, recipe, cooldown
        case profession = "prof"
        case materials = "mats"
    }

    var makesLow: Int { makes.first ?? 1 }
    var makesHigh: Int { makes.count > 1 ? makes[1] : makesLow }
    /// A recipe that makes "2 to 4" is counted at 3.
    var made: Double { Double(makesLow + makesHigh) / 2 }
}

/// One recipe at today's prices.
struct Craft: Sendable, Equatable, Identifiable {
    /// `noSale`: nobody sells the finished item at a price to trust. `missing`: a material isn't for sale.
    enum State: Sendable, Equatable { case priced, noSale, missing }
    enum Source: Sendable, Equatable { case vendor, auction }

    struct Material: Sendable, Equatable {
        var item: ItemID
        var count: Int
        /// What one costs, and where; nil when it can't be bought.
        var each: Copper?
        var from: Source?
        var total: Copper?
    }

    var recipe: Recipe
    var materials: [Material]
    /// Nil when a material isn't for sale.
    var cost: Copper?
    /// What one finished item sells for; nil when its listings can't be trusted.
    var sellEach: Copper?
    var made: Double
    /// The sale after the auction house's cut.
    var income: Copper?
    /// Nil unless it is priced.
    var profit: Copper?
    var margin: Double?
    var state: State

    var id: Int { recipe.id }
}

enum CraftSort: String, Codable, CaseIterable, Sendable { case profit, margin }

/// The Professions tool's sums: what a recipe's materials cost, what the finished item sells for, and what is
/// left. The same sums are in `public/crafts.js` and the Android app's `Crafts.kt`; change all three together.
enum Crafts {
    /// What one of a material costs: a vendor's price when a vendor always has it, the cheapest listing when
    /// it's on the auction house, the lower of the two when both. Nil when it can't be bought either way.
    static func buyEach(_ item: ItemID, book: RecipeBook, price: (ItemID) -> ItemPrice?) -> (each: Copper, from: Craft.Source)? {
        let vendor = book.vendor[item], listed = price(item)?.min
        if let vendor, listed == nil || vendor <= listed! { return (vendor, .vendor) }
        return listed.map { ($0, .auction) }
    }

    /// One recipe at the prices `price` gives. The finished item counts at a price it really sells for
    /// (`FarmEarnings.sellPrice`), less the auction house's cut.
    static func craft(_ recipe: Recipe, book: RecipeBook, price: (ItemID) -> ItemPrice?) -> Craft {
        let materials = recipe.materials.map { material in
            let buy = buyEach(material.item, book: book, price: price)
            return Craft.Material(item: material.item, count: material.count, each: buy?.each, from: buy?.from,
                                  total: buy.map { $0.each * Double(material.count) })
        }
        let cost: Copper? = materials.allSatisfy { $0.total != nil } ? materials.reduce(0) { $0 + ($1.total ?? 0) } : nil
        let sellEach = FarmEarnings.sellPrice(price(recipe.item))
        let made = recipe.made
        let income = sellEach.map { $0 * made * FarmEarnings.auctionKeep }
        var profit: Copper?, margin: Double?
        if let cost, let income {
            profit = income - cost
            if cost > 0 { margin = (income - cost) / cost }
        }
        return Craft(recipe: recipe, materials: materials, cost: cost, sellEach: sellEach, made: made, income: income,
                     profit: profit, margin: margin, state: cost == nil ? .missing : income == nil ? .noSale : .priced)
    }

    /// One profession's recipes at today's prices.
    struct ProfessionCrafts: Sendable, Equatable {
        /// Can be made as often as you like.
        var crafts: [Craft]
        /// Only once per cooldown, so they are kept apart.
        var cooldowns: [Craft]
        /// How many more have no price.
        var unpriced: Int
    }

    /// `maxSkill` leaves out what can't be made yet; nil is any skill level.
    static func professionCrafts(_ book: RecipeBook, profession: Int, maxSkill: Int? = nil, sort: CraftSort = .profit,
                                 price: (ItemID) -> ItemPrice?) -> ProfessionCrafts {
        let all = book.recipes.filter { $0.profession == profession && (maxSkill == nil || $0.skill <= maxSkill!) }
            .map { craft($0, book: book, price: price) }
        let priced = all.filter { $0.state == .priced }.sorted { a, b in
            let (profitA, profitB) = (a.profit ?? 0, b.profit ?? 0), (marginA, marginB) = (a.margin ?? 0, b.margin ?? 0)
            switch sort {
            case .profit:
                if profitA != profitB { return profitA > profitB }
                if marginA != marginB { return marginA > marginB }
            case .margin:
                if marginA != marginB { return marginA > marginB }
                if profitA != profitB { return profitA > profitB }
            }
            return a.recipe.id < b.recipe.id
        }
        return ProfessionCrafts(crafts: priced.filter { $0.recipe.cooldown == nil }, cooldowns: priced.filter { $0.recipe.cooldown != nil },
                                unpriced: all.count - priced.count)
    }

    /// A profession with how many of its crafts make money right now, and the best of them.
    struct Summary: Sendable, Equatable, Identifiable {
        var id: Int
        var name: String
        var recipes: Int
        var inProfit: Int
        var best: Craft?
    }

    /// Every profession, in the file's order. Cooldown crafts don't count: a transmute you can do once every
    /// two days isn't a way to make gold all evening.
    static func summaries(_ book: RecipeBook, price: (ItemID) -> ItemPrice?) -> [Summary] {
        book.professions.map { profession in
            let winners = professionCrafts(book, profession: profession.id, price: price).crafts.filter { ($0.profit ?? 0) > 0 }
            return Summary(id: profession.id, name: profession.name, recipes: book.recipes.count { $0.profession == profession.id },
                           inProfit: winners.count, best: winners.first)
        }
    }

    /// "2 days", "day", "10 hours", "10 minutes": how often a cooldown craft can be made, to follow "once every".
    static func cooldownText(_ seconds: Int) -> String {
        func unit(_ value: Double, _ word: String) -> String {
            let n = Int(jsRound(value))
            return n == 1 ? word : "\(n) \(word)s"
        }
        if seconds >= 86_400 { return unit(Double(seconds) / 86_400, "day") }
        if seconds >= 3_600 { return unit(Double(seconds) / 3_600, "hour") }
        return unit(Double(seconds) / 60, "minute")
    }

    /// "+470%" or "−24%", to the whole percent.
    static func marginText(_ margin: Double) -> String {
        let percent = Int(jsRound(abs(margin) * 100))
        return "\(margin < 0 && percent != 0 ? "−" : "+")\(percent)%"
    }

    /// "3", or "2 to 4" for a recipe that doesn't always make the same number.
    static func makesText(_ recipe: Recipe) -> String {
        recipe.makesLow == recipe.makesHigh ? "\(recipe.makesLow)" : "\(recipe.makesLow) to \(recipe.makesHigh)"
    }
}
