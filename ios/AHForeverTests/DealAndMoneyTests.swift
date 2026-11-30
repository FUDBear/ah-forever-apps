import Foundation
import Testing
@testable import AHForever

@Suite("Deal maths")
struct DealFilterTests {
    private func deal(_ id: Int, min: Copper, usual: Copper, cheap: [(Copper, Int)]) -> Deal {
        Deal(id: id, min: min, usual: usual, qty: cheap.reduce(0) { $0 + $1.1 },
             cheap: cheap.map { CheapListing(unitPrice: $0.0, quantity: $0.1) })
    }

    @Test func worksTheDocumentedExample() throws {
        // limit = 10000 × 0.7 = 7000. Buy 2 at 5000 and 1 at 7000; the 8000 listing is over the limit.
        let d = deal(1, min: 5000, usual: 10_000, cheap: [(5000, 2), (7000, 1), (8000, 9)])
        let scored = try #require(DealFilter.apply([d]).first)
        #expect(scored.units == 3)
        #expect(scored.cost == 17_000)
        #expect(scored.profit == 3 * 10_000 * 0.95 - 17_000)
        #expect(scored.percentOff == 50)
    }

    @Test func skipsWhenLowestIsOverTheLimit() {
        #expect(DealFilter.apply([deal(1, min: 7001, usual: 10_000, cheap: [(7001, 5)])]).isEmpty)
    }

    @Test func keepsAPriceExactlyAtTheLimit() {
        #expect(DealFilter.apply([deal(1, min: 700, usual: 1000, cheap: [(700, 10)])],
                                 settings: .init(discount: 30, dealProfit: 0, flipProfit: 0)).count == 1)
    }

    @Test func dropsDealsUnderTheProfitFloor() {
        // 1 × 10000 × 0.95 − 7000 = 2500
        let d = deal(1, min: 7000, usual: 10_000, cheap: [(7000, 1)])
        #expect(DealFilter.apply([d], settings: .init(discount: 30, dealProfit: 2500, flipProfit: 0)).count == 1)
        #expect(DealFilter.apply([d], settings: .init(discount: 30, dealProfit: 2501, flipProfit: 0)).isEmpty)
    }

    @Test func dropsDealsWithNothingToBuy() {
        #expect(DealFilter.apply([deal(1, min: 100, usual: 10_000, cheap: [])]).isEmpty)
    }

    @Test func sortsByProfitAndKeepsServerOrderOnTies() {
        let result = DealFilter.apply([
            deal(1, min: 5000, usual: 10_000, cheap: [(5000, 1)]),
            deal(2, min: 5000, usual: 10_000, cheap: [(5000, 4)]),
            deal(3, min: 5000, usual: 10_000, cheap: [(5000, 1)]),
        ])
        let ids = result.map(\.id)
        #expect(ids == [2, 1, 3])
    }

    @Test func raisingTheDiscountTightensTheList() {
        let d = deal(1, min: 6000, usual: 10_000, cheap: [(6000, 5)])
        #expect(DealFilter.apply([d], settings: .init(discount: 40, dealProfit: 0, flipProfit: 0)).count == 1)
        #expect(DealFilter.apply([d], settings: .init(discount: 41, dealProfit: 0, flipProfit: 0)).isEmpty)
    }

    @Test func greyItemsAreNeverDeals() {
        let grey = deal(1, min: 100, usual: 10_000, cheap: [(100, 50)])
        let white = deal(2, min: 100, usual: 10_000, cheap: [(100, 50)])
        let unknown = deal(3, min: 100, usual: 10_000, cheap: [(100, 50)])
        let quality: (ItemID) -> Int? = { [1: 0, 2: 1][$0] }
        let ids = DealFilter.apply([grey, white, unknown], quality: quality).map(\.id)
        #expect(ids == [2, 3])
    }

    @Test func liveFixtureHasNoDealsYet() throws {
        #expect(DealFilter.apply(try Fixture.decode(Snapshot.self, "current.json").deals).isEmpty)
    }

    @Test func flipsUseTheirOwnFloor() throws {
        let flips = try Fixture.decode(Snapshot.self, "current.json").flips
        let kept = DealFilter.flips(flips)
        #expect(kept.allSatisfy { $0.profit >= 100 })
        #expect(kept.count == flips.filter { $0.profit >= 100 }.count)
        #expect(kept.count < flips.count)
    }
}

@Suite("Money formatting")
struct MoneyTests {
    private let us = Locale(identifier: "en_US")

    private func text(_ c: Copper?, short: Bool = false) -> String? {
        MoneyParts(c, short: short)?.text(locale: us)
    }

    @Test func fullForm() {
        #expect(text(474_791) == "47g 47s 91c")
        #expect(text(10_000) == "1g")
        #expect(text(10_001) == "1g 1c")
        #expect(text(100) == "1s")
        #expect(text(5) == "5c")
        #expect(text(0) == "0c")
        #expect(text(12_345_678) == "1,234g 56s 78c")
    }

    @Test func shortFormDropsCopperOnceThereIsGold() {
        #expect(text(474_791, short: true) == "47g 47s")
        #expect(text(10_001, short: true) == "1g")
        #expect(text(199, short: true) == "1s 99c")
    }

    @Test func shortFormDropsSilverAt100Gold() {
        #expect(text(999_999, short: true) == "99g 99s")
        #expect(text(1_009_999, short: true) == "100g")
    }

    @Test func roundsLikeTheWebApp() {
        #expect(text(1.5) == "2c")
        #expect(text(12.34) == "12c")
        #expect(text(-2.5) == "−2c")
        #expect(text(99.5) == "1s")
    }

    @Test func negativeAndMissing() {
        #expect(text(-15_000) == "−1g 50s")
        #expect(text(nil) == nil)
        #expect(text(.infinity) == nil)
        #expect(text(.nan) == nil)
    }

    @Test func accessibilityReadsCoinNames() {
        #expect(MoneyParts(474_791)?.accessibilityText == "47 gold 47 silver 91 copper")
    }

    @Test func axisLabels() {
        #expect(Money.axisLabel(1_500_000) == "150g")
        #expect(Money.axisLabel(480_000) == "48.0g")
        #expect(Money.axisLabel(4_400) == "44s")
        #expect(Money.axisLabel(40) == "40c")
    }

    @Test func goldInput() {
        #expect(Money.copper(fromGoldText: "1.5") == 15_000)
        #expect(Money.copper(fromGoldText: " 1,5 ") == 15_000)
        #expect(Money.copper(fromGoldText: "0") == nil)
        #expect(Money.copper(fromGoldText: "-1") == nil)
        #expect(Money.copper(fromGoldText: "abc") == nil)
        #expect(Money.goldText(fromCopper: 15_000) == "1.5")
        #expect(Money.goldText(fromCopper: 450_000) == "45")
    }

    @Test func relativeAge() {
        let now = Date(timeIntervalSince1970: 1_000_000)
        func ago(_ s: TimeInterval) -> String { RelativeAge.text(since: now.addingTimeInterval(-s), now: now) }
        #expect(ago(10) == "just now")
        #expect(ago(11 * 60) == "11 min ago")
        #expect(ago(3 * 3600) == "3 hr ago")
        // Never rounded up: 98 minutes is not "2 hr".
        #expect(ago(98 * 60) == "1 hr 38 min ago")
        #expect(ago(119 * 60) == "1 hr 59 min ago")
        #expect(ago(5 * 3600 + 59 * 60) == "5 hr 59 min ago")
        #expect(ago(6 * 3600 + 59 * 60) == "6 hr ago")
        #expect(ago(95 * 3600) == "3 days ago")
        #expect(ago(47 * 3600) == "47 hr ago")
        #expect(ago(72 * 3600) == "3 days ago")
    }
}

@Suite("Price chart data")
struct PriceSeriesTests {
    private func history(days: Int) -> ItemHistory {
        ItemHistory(hourly: [HistoryPoint(time: 10, min: 100, market: 120, quantity: 1),
                             HistoryPoint(time: 11, min: 80, market: 110, quantity: 1)],
                    daily: (0..<days).map { HistoryPoint(time: 1000 + $0, min: 100, market: 200, quantity: 1) })
    }

    @Test func threeDaysUsesHourlyPoints() throws {
        let s = try #require(PriceSeries(history(days: 0), range: .threeDays))
        #expect(s.points.count == 2)
        #expect(s.points[0].date == Date(timeIntervalSince1970: 36_000))
        #expect(s.yDomain.lowerBound == 80 - 40 * 0.08)
        #expect(s.yDomain.upperBound == 120 + 40 * 0.08)
        #expect(s.gridValues.first == 120)
        #expect(s.gridValues.last == 80)
    }

    @Test func thirtyDaysKeepsTheLastThirtyAndNothingOlder() throws {
        let series = try #require(PriceSeries(history(days: 200), range: .thirtyDays))
        #expect(series.points.count == 30)
        // Days 1000 to 1199 were given; the chart starts at day 1170.
        #expect(series.points.first?.date == Date(timeIntervalSince1970: 1170 * 86_400))
        #expect(ChartRange.allCases.map(\.title) == ["3 days", "30 days"])
    }

    @Test func flatPricesStillGetARange() throws {
        let flat = ItemHistory(hourly: [HistoryPoint(time: 1, min: 100, market: 100, quantity: 1),
                                        HistoryPoint(time: 2, min: 100, market: 100, quantity: 1)])
        let s = try #require(PriceSeries(flat, range: .threeDays))
        #expect(s.yDomain.contains(100))
        #expect(s.yDomain.lowerBound < 100)
    }

    @Test func needsTwoPoints() throws {
        #expect(PriceSeries(nil, range: .threeDays) == nil)
        let shard = try Fixture.decode(HistoryShard.self, "hist/8.json")
        #expect(PriceSeries(shard[12360], range: .threeDays) != nil)
        #expect(PriceSeries(shard[12360], range: .thirtyDays) == nil)
        #expect(PriceSeries.points(shard[12360], range: .thirtyDays).count == 1)
    }
}
