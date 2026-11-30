import Foundation

enum ChartRange: String, CaseIterable, Identifiable, Sendable {
    case threeDays, thirtyDays

    /// The most days of daily history a chart shows. The server sends no more than this, and anything
    /// older in a file the phone saved earlier is left out too.
    static let dailyLimit = 30

    var id: Self { self }

    var title: String {
        switch self {
        case .threeDays: "3 days"
        case .thirtyDays: "30 days"
        }
    }

    var caption: String {
        switch self {
        case .threeDays: "3 days, hourly"
        case .thirtyDays: "30 days, daily"
        }
    }
}

/// What the price chart draws. Port of the range and scale logic in `chart()` in `public/app.js`.
struct PriceSeries: Sendable, Equatable {
    struct Point: Sendable, Equatable, Identifiable {
        var date: Date
        var min: Copper
        var market: Copper
        var id: Date { date }
    }

    var points: [Point]
    var yDomain: ClosedRange<Double>
    var gridValues: [Copper]

    /// Points for a range, before deciding whether there are enough to draw.
    static func points(_ history: ItemHistory?, range: ChartRange) -> [Point] {
        guard let history else { return [] }
        switch range {
        case .threeDays:
            return history.hourly.map { point($0, unit: 3_600) }
        case .thirtyDays:
            let last = history.daily.last?.time ?? 0
            return history.daily.filter { last - $0.time < ChartRange.dailyLimit }.map { point($0, unit: 86_400) }
        }
    }

    /// Nil when there are fewer than two points, which the screen explains in words.
    init?(_ history: ItemHistory?, range: ChartRange) {
        let points = Self.points(history, range: range)
        guard points.count >= 2 else { return nil }
        let values = points.flatMap { [$0.min, $0.market] }
        var low = values.min()!
        var high = values.max()!
        if low == high {
            low *= 0.9
            high *= 1.1
        }
        if low == high { high = low + 1 }   // Every price is zero.
        let pad = (high - low) * 0.08
        let floor = Swift.max(0, low - pad)
        let ceiling = high + pad
        let bottom = low - pad > 0 ? low : pad
        self.points = points
        yDomain = floor...ceiling
        gridValues = [high, (high + bottom) / 2, bottom]
    }

    private static func point(_ p: HistoryPoint, unit: TimeInterval) -> Point {
        Point(date: Date(timeIntervalSince1970: TimeInterval(p.time) * unit), min: p.min, market: p.market)
    }
}
