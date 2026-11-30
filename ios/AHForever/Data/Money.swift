import Foundation

/// JavaScript's `Math.round`, so results match the web app (halves go up, even for negatives).
func jsRound(_ value: Double) -> Double { (value + 0.5).rounded(.down) }

/// Gold, silver and copper split out for display with coin images. Port of `money()` in `public/app.js`.
struct MoneyParts: Equatable, Sendable {
    var isNegative = false
    var gold: Int?
    var silver: Int?
    var copper: Int?

    /// Returns nil for missing or non-finite values, which the UI shows as a dash.
    init?(_ value: Copper?, short: Bool = false) {
        guard let value, value.isFinite else { return nil }
        let rounded = jsRound(value)
        isNegative = rounded < 0
        let total = Int(abs(rounded))
        let g = total / 10_000
        let s = (total % 10_000) / 100
        let c = total % 100

        if g != 0 { gold = g }
        if s != 0, !(short && g >= 100) { silver = s }
        if (c != 0 && !(short && g != 0)) || (gold == nil && silver == nil) { copper = c }
    }

    func text(locale: Locale = .current) -> String {
        var parts: [String] = []
        if let gold { parts.append("\(gold.formatted(.number.locale(locale)))g") }
        if let silver { parts.append("\(silver)s") }
        if let copper { parts.append("\(copper)c") }
        return (isNegative ? "−" : "") + parts.joined(separator: " ")
    }

    /// Spoken form, since the coins are images.
    var accessibilityText: String {
        var parts: [String] = []
        if let gold { parts.append("\(gold) gold") }
        if let silver { parts.append("\(silver) silver") }
        if let copper { parts.append("\(copper) copper") }
        return (isNegative ? "minus " : "") + parts.joined(separator: " ")
    }
}

/// A price typed the way the game takes it: gold, silver and copper in their own boxes.
struct CoinAmount: Equatable, Sendable {
    var gold = ""
    var silver = ""
    var copper = ""

    init() {}

    /// Splits a price into its coins. A coin with none of it stays blank.
    init(_ value: Copper?) {
        guard let value, value.isFinite, value > 0 else { return }
        let total = Int(jsRound(value))
        let g = total / 10_000
        let s = (total % 10_000) / 100
        let c = total % 100
        if g > 0 { gold = String(g) }
        if s > 0 { silver = String(s) }
        if c > 0 { copper = String(c) }
    }

    /// The whole price in copper. A blank box counts as none of that coin.
    var total: Copper {
        let g = Int(gold) ?? 0
        let s = Int(silver) ?? 0
        let c = Int(copper) ?? 0
        return Double(g * 10_000 + s * 100 + c)
    }

    /// Keeps only digits: up to six of gold, and two each of silver and copper, as 100 of either is the next coin up.
    static func cleaned(_ text: String, digits: Int) -> String {
        String(text.filter { $0.isASCII && $0.isNumber }.prefix(digits))
    }
}

enum Money {
    /// Compact chart-axis label, `plain()` in the web app.
    static func axisLabel(_ copper: Copper) -> String {
        let gold = copper / 10_000
        if gold >= 1 {
            return gold >= 100 ? "\(Int(jsRound(gold)))g" : "\(gold.formatted(.number.precision(.fractionLength(1)).locale(Locale(identifier: "en_US"))))g"
        }
        return copper >= 100 ? "\(Int(jsRound(copper / 100)))s" : "\(Int(jsRound(copper)))c"
    }

    /// Reads a typed gold amount such as "1.5" or "1,5" into copper. Nil unless it is above zero.
    static func copper(fromGoldText text: String) -> Copper? {
        let cleaned = text.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: ",", with: ".")
        guard let gold = Double(cleaned), gold > 0, gold.isFinite else { return nil }
        return jsRound(gold * 10_000)
    }

    /// Copper back to the text shown in the alert price field.
    static func goldText(fromCopper copper: Copper) -> String {
        let gold = (copper / 10_000 * 10_000).rounded() / 10_000
        return gold.formatted(.number.precision(.fractionLength(0...4)).grouping(.never).locale(Locale(identifier: "en_US")))
    }
}

enum RelativeAge {
    /// "just now", "11 min ago", "1 hr 38 min ago", "7 hr ago", "4 days ago": `ago()` in the web app.
    /// Hours and days are whole ones already passed, never rounded up: 98 minutes is "1 hr 38 min", not
    /// "2 hr". For the first few hours the minutes are given too, since prices are about an hour apart.
    static func text(since date: Date, now: Date = .now) -> String {
        let minutes = Int(jsRound(now.timeIntervalSince(date) / 60))
        if minutes < 1 { return "just now" }
        if minutes < 60 { return "\(minutes) min ago" }
        let (hours, rest) = (minutes / 60, minutes % 60)
        if hours < 6 { return rest == 0 ? "\(hours) hr ago" : "\(hours) hr \(rest) min ago" }
        if hours < 48 { return "\(hours) hr ago" }
        return "\(hours / 24) days ago"
    }
}
