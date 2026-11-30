import Foundation

// The app's AI features, kept apart from any particular model so they can be tested without one.
// Each feature builds a prompt from data already on the phone and reads the model's reply back into app types.
// The models themselves are reached through Firebase AI Logic (see `FirebaseAIEngine`).

/// Where an answer was worked out.
enum AISource: String, Sendable, Equatable {
    /// Apple's model on the phone: private, free, and works offline.
    case device
    /// Gemini in the cloud, for longer reasoning or phones without an on-device model.
    case cloud

    var label: String {
        switch self {
        case .device: "On this iPhone"
        case .cloud: "In the cloud"
        }
    }
}

/// Which model a feature would rather use. The other one is the fallback.
enum AIRoute: Sendable, Equatable {
    /// Short, private jobs: try the phone's model, fall back to the cloud.
    case deviceFirst
    /// Jobs that weigh a lot of market data: try the cloud, fall back to the phone when offline.
    case cloudFirst
}

/// The cloud models, by job. Each has a name built into the app and a Firebase Remote Config key that can
/// replace it, so a model can be swapped without shipping a new version (see `remoteconfig.template.json`).
enum CloudModel: String, CaseIterable, Sendable {
    /// Quick and cheap: reading a search request, or two sentences about one item.
    case quick = "ai_quick_model"
    /// Weighs a few dozen opportunities against a budget.
    case planning = "ai_planning_model"

    var builtIn: String {
        switch self {
        case .quick: "gemini-3.5-flash-lite"
        case .planning: "gemini-3.8-flash"
        }
    }

    /// The name to use, given what Remote Config holds for this model. A remote name is used only if it
    /// looks like a Gemini model; anything else keeps the built-in one.
    func name(remote: String?) -> String {
        let name = (remote ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return name.range(of: "^gemini-[a-z0-9.-]+$", options: .regularExpression) != nil ? name : builtIn
    }
}

struct AIAnswer: Sendable, Equatable {
    var text: String
    /// Nil when the model didn't say which one answered.
    var source: AISource?
}

/// Something that can answer a prompt. The app's is Firebase AI Logic; tests use a scripted one.
protocol AIEngine: Sendable {
    /// Whether the phone has an on-device model ready, for telling the user what to expect.
    var hasDeviceModel: Bool { get }
    func answer(_ prompt: String, instructions: String, route: AIRoute) async throws -> AIAnswer
    /// Whether the Deal scan should offer the whole market. It can be turned off remotely, because a
    /// whole-market scan always goes to the cloud first.
    var offersWholeMarketScan: Bool { get }
}

extension AIEngine {
    var offersWholeMarketScan: Bool { true }
}

enum MarketAIError: LocalizedError, Equatable {
    case unreadable

    var errorDescription: String? {
        switch self {
        case .unreadable: "The answer came back in a form the app couldn't read. Try asking again."
        }
    }
}

/// Neither model could answer.
struct AIUnavailable: LocalizedError, Equatable {
    var errorDescription: String? { "The assistant isn't available right now. Try again in a moment." }
}

/// Only the cloud could have answered, and the person hasn't said it may be asked.
struct CloudNotAllowed: LocalizedError, Equatable {
    var errorDescription: String? { "This one needs the cloud, and cloud answers are off. You can turn them on in Settings." }
}

/// Tries the phone's model and the cloud in the order a feature asks for, and keeps the cloud behind the
/// person's permission.
enum AIRouting {
    /// `device` and `cloud` are nil when there is no such model to ask. `mayUseCloud` is only asked when the
    /// cloud's turn comes, so a request the phone answers itself never raises the question, and the cloud
    /// is never called unless it says yes.
    static func answer(route: AIRoute,
                       device: (@Sendable () async throws -> String)?,
                       cloud: (@Sendable () async throws -> String)?,
                       mayUseCloud: @Sendable () async -> Bool) async throws -> AIAnswer {
        let order: [AISource] = route == .deviceFirst ? [.device, .cloud] : [.cloud, .device]
        var failure: (any Error)?
        var wasRefused = false
        for source in order {
            do {
                switch source {
                case .device:
                    guard let device else { continue }
                    return AIAnswer(text: try await device(), source: .device)
                case .cloud:
                    guard let cloud else { continue }
                    guard await mayUseCloud() else {
                        wasRefused = true
                        continue
                    }
                    return AIAnswer(text: try await cloud(), source: .cloud)
                }
            } catch {
                if Task.isCancelled || error is CancellationError { throw error }
                failure = error
            }
        }
        // Without the cloud the phone was the only one to ask, so that is what to say, whatever went wrong on it.
        if wasRefused { throw CloudNotAllowed() }
        throw failure ?? AIUnavailable()
    }
}

enum MarketAI {
    /// Pulls the JSON object out of a reply, which models often wrap in a code fence or a sentence.
    static func jsonObject(in reply: String) -> [String: Any]? {
        guard let start = reply.firstIndex(of: "{"), let end = reply.lastIndex(of: "}"), start < end else { return nil }
        let data = Data(reply[start...end].utf8)
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }

    /// A reply's top-level fields. When the JSON is broken, usually because a small model ran on until it was
    /// cut off, the fields it did finish are still read.
    static func fields(in reply: String) -> [String: Any]? {
        if let json = jsonObject(in: reply) { return json }
        guard let regex = try? NSRegularExpression(pattern: #""(\w+)"\s*:\s*(?:"([^"]*)"|(-?\d{1,9}(?:\.\d{1,6})?)(?![\d.])|(null|true|false))"#)
        else { return nil }
        var found: [String: Any] = [:]
        for match in regex.matches(in: reply, range: NSRange(reply.startIndex..., in: reply)) {
            func group(_ index: Int) -> String? { Range(match.range(at: index), in: reply).map { String(reply[$0]) } }
            guard let key = group(1), found[key] == nil else { continue }
            if let text = group(2) { found[key] = text }
            else if let number = group(3).flatMap(Double.init) { found[key] = number }
            else if let word = group(4), word != "null" { found[key] = word == "true" }
            else { found[key] = NSNull() }
        }
        return found.isEmpty ? nil : found
    }

    /// Whether some writing states a figure that isn't in what the model was given. The models are told not to
    /// do sums or make up figures; this is how the app holds them to it. Prices and percentages have to match
    /// one that was given in full, so "2g" doesn't pass for "2g 15s"; other numbers just have to appear.
    static func inventsNumbers(_ text: String, given source: String) -> Bool {
        func figures(_ text: String) -> (exact: Set<String>, loose: Set<String>) {
            var rest = text.replacingOccurrences(of: #"(?<=\d),(?=\d)"#, with: "", options: .regularExpression)
            var exact = Set<String>()
            for pattern in [#"\d+g(?: \d+s)?(?: \d+c)?\b|\d+s(?: \d+c)?\b|\d+c\b"#, #"\d+(?:\.\d+)?%"#] {
                while let range = rest.range(of: pattern, options: .regularExpression) {
                    exact.insert(String(rest[range]))
                    rest.replaceSubrange(range, with: " ")
                }
            }
            return (exact, Set(rest.split { !$0.isNumber }.map(String.init)))
        }
        let (written, given) = (figures(text), figures(source))
        let everyDigit = Set(source.split { !$0.isNumber }.map(String.init))
        return !written.exact.isSubset(of: given.exact) || !written.loose.isSubset(of: everyDigit)
    }

    /// Whether some writing states a number at all, in digits or spelled out ("twenty-three listings").
    /// Reasons are shown beside the app's own figures, so a number in one can only repeat them or get them
    /// wrong. "One" is left alone: it is far more often a word than a count.
    static func statesNumber(_ text: String) -> Bool {
        text.contains(where: \.isNumber) || text.range(of: numberWord, options: [.regularExpression, .caseInsensitive]) != nil
    }

    private static let numberWord = #"\b(?:two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|(?:thir|four|fif|six|seven|eigh|nine)teen|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|hundred|thousand|million)\b"#

    /// "3g 20s", for prompts.
    static func money(_ copper: Copper?) -> String {
        MoneyParts(copper)?.text(locale: Locale(identifier: "en_US")) ?? "none"
    }
}

// MARK: - Ask: plain words into a search

/// A search worked out from a question such as "cheap green cloth chest under 2 gold for level 20".
struct AskResult: Sendable, Equatable {
    var filter: AuctionFilter
    var source: AISource?
}

/// What a request says outright, read by the app itself: a price limit, levels, a rarity, where it's worn.
/// Small models are good at working out what kind of item someone means and bad at leaving numbers alone, so
/// the numbers in a search only ever come from here. The model never gets to invent one.
struct RequestFacts: Sendable, Equatable {
    var maxPrice: Copper?
    var minLevel: Int?
    var maxLevel: Int?
    /// The request talks about levels in a way the patterns here didn't catch, so the model's reading is used.
    var hasUnreadLevel = false
    /// An index into `AuctionFilter.qualityNames`.
    var rarity: Int?
    var slot: ArmorSlot?
    var wantsCheap = false
    var wantsExpensive = false
    /// The request without its price, which is all the model is shown: a model that never sees a price has
    /// nothing to get wrong about it.
    var withoutPrice = ""

    private static let coin = #"\d+(?:[.,]\d+)?\s*(?:gold|silver|copper|g|s|c)\b"#
    private static let level = #"(?:level|lvl|lv)s?\.?"#

    private static let rarities: [(String, Int)] = [
        ("poor|gr[ae]y", 0), ("common|white", 1), ("uncommon|green", 2), ("rare|blue", 3), ("epic|purple", 4),
    ]

    private static let slots: [(String, ArmorSlot)] = [
        ("head|helm|helmet|hat|hood|cap|crown|circlet", .head),
        ("neck|necklace|amulet|pendant|choker", .neck),
        ("shoulder|shoulderpad|pauldron|spaulder|mantle", .shoulder),
        ("cloak|cape|back", .back),
        ("chest|chestpiece|robe|tunic|vest|breastplate|jerkin|hauberk", .chest),
        ("shirt", .shirt),
        ("tabard", .tabard),
        ("wrist|bracer|bracelet|cuff|wristguard|binding", .wrist),
        ("hand|glove|gauntlet|mitt|handguard", .hands),
        ("waist|belt|girdle|sash", .waist),
        ("leg|pant|legging|kilt|legguard|trouser", .legs),
        ("feet|foot|boot|shoe|sandal|slipper|sabaton", .feet),
        ("finger|ring|band", .finger),
        ("trinket", .trinket),
        ("off-?hand", .offHand),
    ]

    init() {}

    init(_ request: String) {
        let text = request.lowercased()

        // "under 2 gold", "2g 50s", "50 silver": every coin amount named adds up to the limit.
        var price: Copper = 0
        for match in Self.matches(#"(\d+(?:[.,]\d+)?)\s*(gold|silver|copper|g|s|c)\b"#, in: text) {
            guard let amount = Double(match[1].replacingOccurrences(of: ",", with: ".")) else { continue }
            switch match[2].first {
            case "g": price += amount * 10_000
            case "s": price += amount * 100
            default: price += amount
            }
        }
        if price > 0 { maxPrice = jsRound(price) }
        let pricePhrase = #"(?:\b(?:for\s+)?(?:under|below|less than|at most|no more than|cheaper than|up to|max|maximum)\s+)?(?:\#(Self.coin)\s*(?:and\s+)?)+(?:(?:each|or less|max)\b)?"#
        withoutPrice = request.replacingOccurrences(of: pricePhrase, with: " ", options: [.regularExpression, .caseInsensitive])
            .split(whereSeparator: \.isWhitespace).joined(separator: " ")
            .trimmingCharacters(in: CharacterSet(charactersIn: " ,.;:-"))

        let level = Self.level
        if let range = Self.matches(#"\#(level)\s*(\d{1,2})\s*(?:-|–|to|and|through)\s*(?:\#(level)\s*)?(\d{1,2})\b"#, in: text).first
            ?? Self.matches(#"between\s+\#(level)\s*(\d{1,2})\s+and\s+(?:\#(level)\s*)?(\d{1,2})\b"#, in: text).first,
            let low = Int(range[1]), let high = Int(range[2]) {
            minLevel = min(low, high)
            maxLevel = max(low, high)
        } else if let atLeast = Self.matches(#"(?:at least|over|above|from|minimum|min)\s+\#(level)\s*(\d{1,2})\b"#, in: text).first
            ?? Self.matches(#"\#(level)\s*(\d{1,2})\s*(?:\+|and up|and above|or higher|or above)"#, in: text).first {
            minLevel = Int(atLeast[1])
        } else if let upTo = Self.matches(#"\#(level)\s*(\d{1,2})\b"#, in: text).first {
            // "under level 30" and "for a level 40 rogue" both mean things usable at that level.
            maxLevel = Int(upTo[1])
        } else {
            hasUnreadLevel = !Self.matches(#"\b\#(level)\b"#, in: text).isEmpty && text.contains(where: \.isNumber)
        }

        rarity = Self.rarities.first { !Self.matches(#"\b(?:\#($0.0))\b"#, in: text).isEmpty }?.1
        slot = Self.slots.first { !Self.matches(#"\b(?:\#($0.0))s?\b"#, in: text).isEmpty }?.1
        wantsExpensive = !Self.matches(#"\b(?:expensive|priciest|highest|costliest|dearest)\b"#, in: text).isEmpty
        wantsCheap = !wantsExpensive
            && !Self.matches(#"\b(?:cheap|cheaper|cheapest|lowest|bargain|bargains|inexpensive|affordable|budget)\b"#, in: text).isEmpty
    }

    /// Whether a word says where something is worn or how rare it is, so it adds nothing as part of a name.
    static func isSlotOrRarityWord(_ word: String) -> Bool {
        let patterns = slots.map(\.0) + rarities.map(\.0)
        return patterns.contains { !matches(#"^(?:\#($0))s?$"#, in: word).isEmpty }
    }

    /// Each match as its capture groups, the whole match first.
    private static func matches(_ pattern: String, in text: String) -> [[String]] {
        guard let regex = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]) else { return [] }
        return regex.matches(in: text, range: NSRange(text.startIndex..., in: text)).map { match in
            (0..<match.numberOfRanges).map { Range(match.range(at: $0), in: text).map { String(text[$0]) } ?? "" }
        }
    }
}

enum AskSearch {
    /// Every kind of item the search can browse, as "Category > Type" lines the model picks one of.
    static let kinds: [String] = ItemCategory.all.flatMap { category in
        [category.name] + category.subs.map { "\(category.name) > \($0.name)" }
    }

    /// Small enough for an on-device model: the kinds the app knows, the exact shape to answer in, and a few
    /// worked examples, which a small model follows far better than rules alone.
    static var instructions: String {
        """
        You turn a player's request into a search of a fantasy game's auction house. Reply with one JSON object \
        and nothing else. Use null for anything the request does not mention.

        "kind": the one line from the list of kinds that fits best, copied exactly, or null.
        "name": only when they name one specific item, such as "copper ore": those words. Otherwise null. Never \
        put the kind, a colour, a level or a price in the name.
        "minLevel", "maxLevel": the level needed to use the item, 1 to 60, only if they give a level. "for a \
        level 40 character" is maxLevel. "at least level 50" is minLevel.

        Kinds:
        \(kinds.joined(separator: "\n"))

        Examples:
        Request: cheap healing potions
        {"kind": "Consumables > Potions", "name": "healing", "minLevel": null, "maxLevel": null}
        Request: blue leather gloves for a level 40 rogue
        {"kind": "Armor > Leather", "name": null, "minLevel": null, "maxLevel": 40}
        Request: what herbs are for sale
        {"kind": "Trade Goods > Herbs", "name": null, "minLevel": null, "maxLevel": null}
        Request: iron bar
        {"kind": null, "name": "iron bar", "minLevel": null, "maxLevel": null}
        Request: most expensive epic two handed swords
        {"kind": "Weapons > Two-Handed Swords", "name": null, "minLevel": null, "maxLevel": null}
        Request: something to carry more stuff
        {"kind": "Containers > Bags", "name": null, "minLevel": null, "maxLevel": null}
        """
    }

    static func prompt(for question: String) -> String {
        "Request: \(question.trimmingCharacters(in: .whitespacesAndNewlines))"
    }

    /// Tells whether an item is called something. Given a filter, only items of its category and type count.
    typealias NameCheck = @Sendable (String, AuctionFilter?) -> Bool

    /// Whether any item's name contains some text, for telling a real item name from a paraphrase. "Ammo" is
    /// a real name, but not of any bullet, so on top of Bullets it would find nothing.
    static func nameChecker(_ catalog: ItemCatalog) -> NameCheck {
        let items = Array(catalog.values)
        let names = items.map { $0.name.lowercased() }
        return { text, filter in
            let needle = text.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            guard needle.count >= Lists.minimumSearchLength else { return false }
            let category = filter?.categoryValue, sub = category?.sub(filter?.sub)
            return names.indices.contains { index in
                guard names[index].contains(needle) else { return false }
                guard let category else { return true }
                return sub?.contains(items[index]) ?? category.contains(items[index])
            }
        }
    }

    /// Builds the search from the model's reply and the request itself. The model says what kind of item is
    /// meant and whether an item was named; price, rarity and slot come from the request's own words, and so
    /// do levels whenever they're written plainly. A name is kept only if some item really has it.
    static func filter(from reply: String, request: String, knows: NameCheck? = nil) throws -> AuctionFilter {
        let facts = RequestFacts(request)
        // A request that is only a price ("anything under 5 silver") never reaches a model.
        guard let json = MarketAI.fields(in: reply) ?? (facts.withoutPrice.isEmpty ? [:] : nil) else { throw MarketAIError.unreadable }
        var filter = AuctionFilter()
        func text(_ key: String) -> String? {
            guard let value = (json[key] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !value.isEmpty, value.lowercased() != "null" else { return nil }
            return value
        }
        func number(_ key: String) -> Int? {
            if let value = json[key] as? Int { return value }
            if let value = json[key] as? Double { return Int(value) }
            return (json[key] as? String).flatMap { Int($0) }
        }
        func same(_ a: String, _ b: String) -> Bool { a.caseInsensitiveCompare(b) == .orderedSame }

        if let kind = text("kind") {
            let parts = kind.split(separator: ">").map { $0.trimmingCharacters(in: .whitespaces) }
            let category = ItemCategory.all.first { same($0.name, parts[0]) }
            if parts.count > 1, let sub = category?.subs.first(where: { same($0.name, parts[1]) }) {
                filter.choose(category: category?.name, sub: sub.id)
            } else if parts.count > 1, let home = Self.onlyCategory(withType: parts[1]) {
                // The right type under the wrong heading, such as "Trade Goods > Food & Drink".
                filter.choose(category: home.0.name, sub: home.1.id)
            } else if let category {
                filter.choose(category: category.name)
            }
        }
        // Somewhere it's worn means armor, whatever else was understood.
        if let slot = facts.slot {
            // Rings, necklaces, trinkets, cloaks and the like aren't cloth, leather, mail or plate.
            let hasMaterial = [.head, .shoulder, .chest, .wrist, .hands, .waist, .legs, .feet].contains(slot)
            if filter.categoryValue?.hasSlots != true || !hasMaterial { filter.choose(category: "Armor") }
            filter.slot = slot
        }
        if let name = text("name") {
            // Models like to hand the request back as a "name". Keep it only if an item is really called that.
            let singular = name.lowercased().hasSuffix("s") ? String(name.dropLast()) : name
            if Self.addsNothing(name, to: filter) {
                // "Plate boots" as a name on top of Plate and Feet would hide every boot not called that.
            } else if let knows {
                if knows(name, filter) { filter.text = name } else if knows(singular, filter) { filter.text = singular }
            } else {
                filter.text = name
            }
        }

        let levels = 1...AuctionFilter.maxLevel
        let minLevel = facts.hasUnreadLevel ? number("minLevel") : facts.minLevel
        let maxLevel = facts.hasUnreadLevel ? number("maxLevel") : facts.maxLevel
        if let minLevel, levels.contains(minLevel), minLevel > 1 { filter.minLevel = minLevel }
        if let maxLevel, levels.contains(maxLevel), maxLevel < AuctionFilter.maxLevel { filter.maxLevel = maxLevel }
        if let low = filter.minLevel, let high = filter.maxLevel, low > high { filter.minLevel = nil }

        if let rarity = facts.rarity, rarity > 0 { filter.minQuality = rarity }
        filter.maxPrice = facts.maxPrice
        // Cheapest first whenever price is the point; most expensive first only when asked.
        if facts.wantsCheap || facts.wantsExpensive || facts.maxPrice != nil { filter.sort = .price }
        filter.descending = facts.wantsExpensive
        guard filter.canSearch else { throw MarketAIError.unreadable }
        return filter
    }

    /// The one category with a type of this name. Nil for names several share, like Cloth or Leather.
    private static func onlyCategory(withType name: String) -> (ItemCategory, ItemCategory.Sub)? {
        let homes = ItemCategory.all.compactMap { category in
            category.subs.first { $0.name.caseInsensitiveCompare(name) == .orderedSame }.map { (category, $0) }
        }
        return homes.count == 1 ? homes[0] : nil
    }

    /// Every word of the name only repeats the category, type, slot or rarity already chosen.
    private static func addsNothing(_ name: String, to filter: AuctionFilter) -> Bool {
        func words(_ text: String) -> [String] {
            text.lowercased().split { !$0.isLetter }.map { $0.hasSuffix("s") ? String($0.dropLast()) : String($0) }
        }
        guard let category = filter.categoryValue else { return false }
        let chosen = Set(words(category.name) + words(category.sub(filter.sub)?.name ?? ""))
        return words(name).allSatisfy { chosen.contains($0) || RequestFacts.isSlotOrRarityWord($0) }
    }

    /// Turns a request into a search. Something that is simply an item's name needs no model at all.
    static func ask(_ question: String, knows: NameCheck? = nil,
                    using engine: any AIEngine) async throws -> AskResult {
        let question = question.trimmingCharacters(in: .whitespacesAndNewlines)
        if let knows, knows(question, nil) {
            var filter = AuctionFilter()
            filter.text = question
            return AskResult(filter: filter, source: nil)
        }
        let wanted = RequestFacts(question).withoutPrice
        if wanted.isEmpty { return AskResult(filter: try filter(from: "", request: question, knows: knows), source: nil) }
        func attempt(_ route: AIRoute) async throws -> AskResult {
            let answer = try await engine.answer(prompt(for: wanted), instructions: instructions, route: route)
            return AskResult(filter: try filter(from: answer.text, request: question, knows: knows), source: answer.source)
        }
        do {
            return try await attempt(.deviceFirst)
        } catch MarketAIError.unreadable {
            // A small model now and then rambles instead of answering. Ask once more, the other model first.
            return try await attempt(.cloudFirst)
        }
    }

    /// "Armor · Cloth · Chest · Uncommon or better · up to level 20 · under 2g": what the search became.
    static func summary(of filter: AuctionFilter) -> String {
        var parts: [String] = []
        if !filter.trimmedText.isEmpty { parts.append("\u{201C}\(filter.trimmedText)\u{201D}") }
        if let category = filter.categoryValue {
            parts.append(category.sub(filter.sub)?.name ?? category.name)
            if let slot = filter.slot { parts.append(slot.title) }
        }
        if let quality = filter.minQuality, AuctionFilter.qualityNames.indices.contains(quality) {
            parts.append("\(AuctionFilter.qualityNames[quality]) or better")
        }
        switch (filter.minLevel, filter.maxLevel) {
        case let (min?, max?): parts.append("level \(min)–\(max)")
        case let (min?, nil): parts.append("level \(min)+")
        case let (nil, max?): parts.append("up to level \(max)")
        default: break
        }
        if let price = filter.maxPrice { parts.append("under \(MarketAI.money(price))") }
        return parts.joined(separator: " · ")
    }
}

// MARK: - Price read: is now a good time?

/// What the app makes of an item's price, worked out from its numbers. The model never decides this.
struct PriceRead: Sendable, Equatable {
    enum Verdict: String, Sendable {
        case buy, sell, fair, unclear

        var title: String {
            switch self {
            case .buy: "A good time to buy"
            case .sell: "A good time to sell"
            case .fair: "A fair price right now"
            case .unclear: "Too early to say"
            }
        }
    }

    var verdict: Verdict
    /// The reasons, each a full sentence, most important first. They give percentages but no prices: the
    /// prices are on the page already, and a model handed several will sooner or later swap them round.
    var notes: [String]

    /// The notes as they are, for when no model can put them better.
    var plainText: String { notes.joined(separator: " ") }
}

enum ItemInsight {
    static let instructions = """
    You help a player trading on a fantasy game's auction house. You are given the verdict on an item's price \
    and the notes behind it. Explain the verdict to the player in two short, friendly sentences, using only the \
    notes. Keep every percentage exactly as written, and do not state any price or any other number. Do not \
    change the verdict or give other advice. No lists, no headings.
    """

    /// Below or above the usual price by this much is worth acting on.
    static let notable = 0.15

    /// The verdict and its reasons. Cheap against the usual price is a time to buy, dear a time to sell; with
    /// no usual price yet, where it sits in the last three days' range decides.
    static func read(price: ItemPrice, vendor: Copper, history: ItemHistory?) -> PriceRead {
        func percent(_ change: Double) -> Int { Int((abs(change) * 100).rounded()) }
        let hourly = history?.hourly ?? []
        let lows = hourly.map(\.min)
        var verdict = PriceRead.Verdict.unclear
        var notes: [String] = []

        if let usual = price.usual, usual > 0 {
            let change = price.min / usual - 1
            if change <= -notable {
                verdict = .buy
                notes.append("It's selling \(percent(change))% below its usual price.")
            } else if change >= notable {
                verdict = .sell
                notes.append("It's selling \(percent(change))% above its usual price.")
            } else {
                verdict = .fair
                notes.append("It's selling close to its usual price.")
            }
        } else if hourly.count >= 12, let low = lows.min(), let high = lows.max(), high > low {
            let place = (price.min - low) / (high - low)
            if place <= 0.2 {
                verdict = .buy
                notes.append("It's near its lowest price of the last 3 days.")
            } else if place >= 0.8 {
                verdict = .sell
                notes.append("It's near its highest price of the last 3 days.")
            } else {
                verdict = .fair
                notes.append("It's in the middle of where its price has been over the last 3 days.")
            }
        } else {
            notes.append("There isn't enough price history yet to say what it usually sells for.")
        }

        if hourly.count > 1, let first = hourly.first, let last = hourly.last {
            if first.min > 0 {
                let change = last.min / first.min - 1
                if abs(change) >= 0.1 {
                    notes.append("The price has \(change > 0 ? "risen" : "fallen") \(percent(change))% over the last 3 days.")
                }
            }
            if first.quantity > 0 {
                let change = Double(last.quantity) / Double(first.quantity) - 1
                if change >= 0.25 {
                    notes.append("There is \(percent(change))% more listed than 3 days ago, which tends to push the price down.")
                } else if change <= -0.25 {
                    notes.append("There is \(percent(change))% less listed than 3 days ago, which tends to push the price up.")
                }
            }
        }
        if vendor > 0, price.min < vendor {
            notes.append("A vendor pays more than this costs, so it can be sold to a vendor at a profit.")
        } else if vendor > 0, price.min <= vendor * 1.15 {
            notes.append("A vendor pays nearly as much as it costs, so there's little to lose buying it.")
        }
        if price.quantity <= 3 {
            notes.append(price.quantity == 1 ? "Only 1 is listed, so one sale can change the price a lot."
                         : "Only \(price.quantity) are listed, so one sale can change the price a lot.")
        }
        return PriceRead(verdict: verdict, notes: notes)
    }

    static func prompt(name: String, read: PriceRead) -> String {
        (["Item: \(name)", "Verdict: \(read.verdict.title)", "Notes:"] + read.notes.map { "- \($0)" }).joined(separator: "\n")
    }

    /// The model may only reword. An answer that adds a figure or argues for another verdict is thrown out.
    static func isFaithful(_ text: String, to read: PriceRead, given prompt: String) -> Bool {
        let lowered = text.lowercased()
        if MarketAI.inventsNumbers(text, given: prompt) { return false }
        func advises(_ words: String) -> Bool {
            lowered.range(of: #"\btime to (?:\#(words))\b"#, options: .regularExpression) != nil
        }
        if read.verdict != .buy, advises("buy|purchase|pick|grab|stock up") { return false }
        if read.verdict != .sell, advises("sell|list|cash") { return false }
        return true
    }

    /// The read in the model's words. If neither model gives a faithful answer, the notes stand as they are,
    /// so there is always something true to show.
    static func explain(name: String, read: PriceRead, using engine: any AIEngine) async -> AIAnswer {
        let prompt = prompt(name: name, read: read)
        for route in [AIRoute.deviceFirst, .cloudFirst] {
            guard !Task.isCancelled, let answer = try? await engine.answer(prompt, instructions: instructions, route: route) else { continue }
            let text = answer.text.trimmingCharacters(in: .whitespacesAndNewlines)
            if !text.isEmpty, isFaithful(text, to: read, given: prompt) { return AIAnswer(text: text, source: answer.source) }
        }
        return AIAnswer(text: read.plainText, source: nil)
    }
}

// MARK: - Brief: what to do with a budget tonight

/// Something the brief can recommend, with its numbers already worked out by the app.
struct Opportunity: Sendable, Equatable, Identifiable {
    enum Action: String, Sendable {
        case buy, flip, reset

        var title: String {
            switch self {
            case .buy: "Buy under price, resell"
            case .flip: "Buy, sell to a vendor"
            case .reset: "Buy up, relist higher"
            }
        }
    }

    var id: ItemID
    var action: Action
    var units: Int
    var cost: Copper
    var profit: Copper
    /// What a vendor would pay back if a reset doesn't sell.
    var floor: Copper?
    var percentOff: Int?
}

struct BriefPick: Sendable, Equatable, Identifiable {
    var opportunity: Opportunity
    var why: String
    var id: ItemID { opportunity.id }
}

struct MarketBrief: Sendable, Equatable {
    var summary: String
    var picks: [BriefPick]
    var source: AISource?

    var cost: Copper { picks.reduce(0) { $0 + $1.opportunity.cost } }
    var profit: Copper { picks.reduce(0) { $0 + $1.opportunity.profit } }
}

enum MarketBriefing {
    static let maxPicks = 5

    static let instructions = """
    You plan one evening of trading for a player on a fantasy game's auction house. You get their budget and a \
    list of opportunities with the numbers already worked out. Pick up to five that fit the budget together and \
    make the most money for the least risk. Reply with one JSON object and nothing else:
    {"summary": "two plain sentences on the plan, with no numbers in them", "picks": [{"id": item id as a \
    number, "why": "one short sentence with no numbers in it"}]}
    "buy" means buy under the usual price and resell, which can take a while. "flip" means buy and sell to a \
    vendor, which is certain. "reset" means buy every cheap listing of a material and relist higher, the \
    riskiest. Only use ids from the list, best pick first. Never spend more than the budget in total.
    """

    /// What the budget can reach right now: the best of each list, one entry per item, few enough to fit an
    /// on-device model too.
    static func opportunities(budget: Copper, deals: [ScoredDeal], flips: [Flip], resets: [ResetCandidate]) -> [Opportunity] {
        var all: [Opportunity] = []
        all += deals.filter { $0.cost <= budget && $0.profit > 0 }.prefix(10).map {
            Opportunity(id: $0.id, action: .buy, units: $0.units, cost: $0.cost, profit: $0.profit, percentOff: $0.percentOff)
        }
        all += flips.filter { $0.cost <= budget && $0.profit > 0 }.prefix(6).map {
            Opportunity(id: $0.id, action: .flip, units: $0.units, cost: $0.cost, profit: $0.profit)
        }
        all += resets.filter { $0.cost <= budget && $0.profit > 0 }.prefix(8).map {
            Opportunity(id: $0.id, action: .reset, units: $0.units, cost: $0.cost, profit: $0.profit, floor: $0.floor)
        }
        var seen = Set<ItemID>()
        return all.filter { seen.insert($0.id).inserted }
    }

    static func prompt(budget: Copper, opportunities: [Opportunity], name: (ItemID) -> String) -> String {
        var lines = ["Budget: \(MarketAI.money(budget))", "", "Opportunities:"]
        for item in opportunities {
            var line = "id \(item.id), \(item.action.rawValue), \(name(item.id)): buy \(item.units) for \(MarketAI.money(item.cost)), "
            switch item.action {
            case .buy: line += "expected profit \(MarketAI.money(item.profit)), \(item.percentOff ?? 0)% under usual"
            case .flip: line += "certain profit \(MarketAI.money(item.profit))"
            case .reset: line += "expected profit \(MarketAI.money(item.profit)), a vendor would still pay \(MarketAI.money(item.floor))"
            }
            lines.append(line)
        }
        return lines.joined(separator: "\n")
    }

    /// Said in place of a summary the model left out or filled with figures of its own.
    static let plainSummary = "These are the picks that fit your gold, best first."

    /// Reads the plan. The model only chooses and explains; the numbers stay the app's own. Picks it made up
    /// are dropped, so is anything that would take the plan over budget, and so is any sentence with a figure
    /// in it.
    static func brief(from reply: String, opportunities: [Opportunity], budget: Copper) throws -> MarketBrief {
        guard let json = MarketAI.jsonObject(in: reply) else { throw MarketAIError.unreadable }
        // The screen shows every figure itself, so a sentence with one in it only risks being wrong.
        func grounded(_ value: Any?) -> String? {
            guard let text = (value as? String)?.trimmingCharacters(in: .whitespacesAndNewlines), !text.isEmpty,
                  !MarketAI.statesNumber(text) else { return nil }
            return text
        }
        let offered = Dictionary(uniqueKeysWithValues: opportunities.map { ($0.id, $0) })
        var seen = Set<ItemID>()
        var spent: Copper = 0
        var picks: [BriefPick] = []
        for pick in (json["picks"] as? [[String: Any]]) ?? [] where picks.count < maxPicks {
            let raw = (pick["id"] as? Int) ?? (pick["id"] as? Double).map { Int($0) } ?? (pick["id"] as? String).flatMap { Int($0) }
            guard let raw, let opportunity = offered[raw], seen.insert(raw).inserted, spent + opportunity.cost <= budget else { continue }
            spent += opportunity.cost
            picks.append(BriefPick(opportunity: opportunity, why: grounded(pick["why"]) ?? ""))
        }
        guard !picks.isEmpty else { throw MarketAIError.unreadable }
        return MarketBrief(summary: grounded(json["summary"]) ?? plainSummary, picks: picks)
    }

    static func write(budget: Copper, opportunities: [Opportunity], name: @Sendable (ItemID) -> String,
                      using engine: any AIEngine) async throws -> MarketBrief {
        let text = prompt(budget: budget, opportunities: opportunities, name: name)
        func attempt(_ route: AIRoute) async throws -> MarketBrief {
            let answer = try await engine.answer(text, instructions: instructions, route: route)
            var brief = try brief(from: answer.text, opportunities: opportunities, budget: budget)
            brief.source = answer.source
            return brief
        }
        do {
            return try await attempt(.cloudFirst)
        } catch MarketAIError.unreadable {
            return try await attempt(.deviceFirst)
        }
    }
}

// MARK: - Scan: the best deals in one category, or across the whole market

/// A deal the scan can pick, with its numbers already worked out by the app.
struct ScanCandidate: Sendable, Equatable, Identifiable {
    var id: ItemID
    /// The browse category it belongs to, such as "Armor".
    var category: String
    var quality: Int
    var units: Int
    var cost: Copper
    var profit: Copper
    var percentOff: Int
    /// How many are up for sale in all.
    var listed: Int
    /// What a vendor would pay for the units bought.
    var vendorBack: Copper
}

struct ScanPick: Sendable, Equatable, Identifiable {
    var candidate: ScanCandidate
    var why: String
    var id: ItemID { candidate.id }
}

struct DealScan: Sendable, Equatable {
    var scope: String
    /// What the numbers say about this part of the market, in the app's own words.
    var notes: [String]
    /// The model's one sentence on what stands out, or empty.
    var take: String
    var picks: [ScanPick]
    var source: AISource?
}

enum DealScanning {
    static let wholeMarket = "Whole market"
    /// What a scan can cover: the whole market, or one of the in-game browse categories.
    static let scopes = [wholeMarket] + ItemCategory.all.map(\.name)
    /// The Remote Config key that turns the whole-market scan off (see `remoteconfig.template.json`).
    static let wholeMarketSwitch = "ai_whole_market_scan"

    /// The scopes to offer: every one, or only the categories when the whole market is switched off.
    static func scopes(wholeMarket offered: Bool) -> [String] {
        offered ? scopes : Array(scopes.dropFirst())
    }
    static let maxPicks = 5
    /// One category's deals fit an on-device model. The whole market takes the best few of every category.
    private static let candidateLimit = 10, perCategory = 3, marketLimit = 24
    /// With this few listed, an item's usual price rests on very little.
    private static let thin = 3

    static let instructions = """
    You scout a fantasy game's auction house for a trader. You get notes on one part of the market and a list \
    of items selling under their usual price, with the numbers already worked out. Pick the five best to buy \
    and resell, or all of them if there are fewer than five, weighing profit against risk. With very few \
    listed, the usual price is less certain. With many listed, there are more sellers to compete with. An item \
    a vendor would buy back for most of its cost is safe. Say nothing about demand or how fast an item sells: \
    the list doesn't show it. Reply with one JSON object and nothing else:
    {"take": "one plain sentence on what stands out among these deals, with no numbers in it, not even spelled \
    out", "picks": [{"id": item id as a number, "why": "one short sentence with no numbers in it, not even \
    spelled out"}]}
    Only use ids from the list, best pick first.
    """

    private static func category(of info: ItemInfo) -> ItemCategory? { ItemCategory.all.first { $0.contains(info) } }
    private static func inScope(_ scope: String, _ category: ItemCategory?) -> Bool {
        guard let category else { return false }
        return scope == wholeMarket || category.name == scope
    }

    /// The deals a scan weighs. `deals` is the app's own list, most profit first, so the settings already apply.
    static func candidates(scope: String, deals: [ScoredDeal], catalog: ItemCatalog, prices: [ItemID: ItemPrice]) -> [ScanCandidate] {
        var rows: [ScanCandidate] = []
        for deal in deals {
            guard let info = catalog[deal.id], let category = category(of: info), inScope(scope, category) else { continue }
            rows.append(ScanCandidate(id: deal.id, category: category.name, quality: info.quality, units: deal.units,
                                      cost: deal.cost, profit: deal.profit, percentOff: deal.percentOff,
                                      listed: prices[deal.id]?.quantity ?? deal.deal.qty,
                                      vendorBack: info.vendorSell * Double(deal.units)))
        }
        guard scope == wholeMarket else { return Array(rows.prefix(candidateLimit)) }
        var taken: [String: Int] = [:]
        return Array(rows.filter { row in
            taken[row.category, default: 0] += 1
            return taken[row.category, default: 0] <= perCategory
        }.prefix(marketLimit))
    }

    /// What the numbers say about this part of the market, in sentences the screen shows as they are. They are
    /// worked out here and given to the model as background; it never counts anything, and it isn't asked to
    /// reword them: a small model turned "16% of the items are selling under their usual price" into "a 16%
    /// discount on many items".
    static func notes(scope: String, deals: [ScoredDeal], catalog: ItemCatalog, prices: [ItemID: ItemPrice]) -> [String] {
        func percent(_ part: Int, of whole: Int) -> Int { Int((Double(part) / Double(whole) * 100).rounded()) }
        let place = scope == wholeMarket ? "on the auction house" : "in \(scope)"
        var known = 0, under = 0
        for (id, info) in catalog {
            guard let price = prices[id], let usual = price.usual, usual > 0, inScope(scope, category(of: info)) else { continue }
            known += 1
            if price.min <= usual * (1 - ItemInsight.notable) { under += 1 }
        }
        var notes: [String] = []
        if known > 0 {
            notes.append("\(percent(under, of: known))% of the items listed \(place) are selling at least \(Int((ItemInsight.notable * 100).rounded()))% under their usual price.")
        }
        var counts: [String: Int] = [:]
        var mine = 0, thinCount = 0
        for deal in deals {
            guard let info = catalog[deal.id], let category = category(of: info), inScope(scope, category) else { continue }
            mine += 1
            let key = scope == wholeMarket ? category.name : category.subs.first { $0.contains(info) }?.name ?? category.name
            counts[key, default: 0] += 1
            if (prices[deal.id]?.quantity ?? deal.deal.qty) <= thin { thinCount += 1 }
        }
        if mine > 0 {
            if let top = counts.sorted(by: { $0.value != $1.value ? $0.value > $1.value : $0.key < $1.key }).first,
               counts.count > 1, Double(top.value) / Double(mine) >= 0.3 {
                notes.append("More of the deals are in \(top.key) than anywhere else.")
            }
            if Double(thinCount) / Double(mine) >= 0.4 {
                notes.append("\(percent(thinCount, of: mine))% of the deals have \(thin) or fewer listed, so their usual price is less certain.")
            }
        }
        return notes
    }

    static func prompt(scope: String, notes: [String], candidates: [ScanCandidate], name: (ItemID) -> String) -> String {
        var lines = ["Part of the market: \(scope)", "Notes:"] + notes.map { "- \($0)" } + ["", "Items under their usual price:"]
        for item in candidates {
            let quality = AuctionFilter.qualityNames.indices.contains(item.quality) ? AuctionFilter.qualityNames[item.quality] : "Common"
            var line = "id \(item.id), \(quality), \(name(item.id)): buy \(item.units) for \(MarketAI.money(item.cost)), "
            line += "\(item.percentOff)% under usual, expected profit \(MarketAI.money(item.profit)), \(item.listed) listed"
            if item.vendorBack > 0 { line += ", a vendor would pay back \(MarketAI.money(item.vendorBack))" }
            lines.append(line)
        }
        return lines.joined(separator: "\n")
    }

    /// Reads the scan. The model only ranks and explains: picks it made up are dropped, and so is any sentence
    /// of its own with a number in it, since the screen shows every figure itself.
    static func scan(from reply: String, candidates: [ScanCandidate]) throws -> (take: String, picks: [ScanPick]) {
        guard let json = MarketAI.jsonObject(in: reply) else { throw MarketAIError.unreadable }
        func grounded(_ value: Any?) -> String {
            guard let text = (value as? String)?.trimmingCharacters(in: .whitespacesAndNewlines), !text.isEmpty,
                  !MarketAI.statesNumber(text) else { return "" }
            // The quick model often answers in lower case with no full stop, so its sentences are tidied to read as one.
            let sentence = text.prefix(1).uppercased() + text.dropFirst()
            return sentence.hasSuffix(".") || sentence.hasSuffix("!") || sentence.hasSuffix("?") ? sentence : sentence + "."
        }
        let offered = Dictionary(candidates.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        var seen = Set<ItemID>()
        var picks: [ScanPick] = []
        for pick in (json["picks"] as? [[String: Any]]) ?? [] where picks.count < maxPicks {
            let raw = (pick["id"] as? Int) ?? (pick["id"] as? Double).map { Int($0) } ?? (pick["id"] as? String).flatMap { Int($0) }
            guard let raw, let candidate = offered[raw], seen.insert(raw).inserted else { continue }
            picks.append(ScanPick(candidate: candidate, why: grounded(pick["why"])))
        }
        guard !picks.isEmpty else { throw MarketAIError.unreadable }
        return (grounded(json["take"]), picks)
    }

    /// One category goes to the phone's own model first: it is a short list, and nothing leaves the phone. The
    /// whole market is a long one, so it goes to the cloud first. Either way the other model is the fallback.
    static func run(scope: String, candidates: [ScanCandidate], notes: [String], name: @Sendable (ItemID) -> String,
                    using engine: any AIEngine) async throws -> DealScan {
        let text = prompt(scope: scope, notes: notes, candidates: candidates, name: name)
        let order: [AIRoute] = scope == wholeMarket ? [.cloudFirst, .deviceFirst] : [.deviceFirst, .cloudFirst]
        func attempt(_ route: AIRoute) async throws -> DealScan {
            let answer = try await engine.answer(text, instructions: instructions, route: route)
            let read = try scan(from: answer.text, candidates: candidates)
            return DealScan(scope: scope, notes: notes, take: read.take, picks: read.picks, source: answer.source)
        }
        do {
            return try await attempt(order[0])
        } catch MarketAIError.unreadable {
            return try await attempt(order[1])
        }
    }
}
