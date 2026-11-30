package com.tms.ahforever.data

import java.time.Instant
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Deal maths */
class DealFilterTests {
    private fun deal(id: Int, min: Copper, usual: Copper, cheap: List<Pair<Copper, Int>>): Deal =
        Deal(id = id, min = min, usual = usual, qty = cheap.sumOf { it.second },
             cheap = cheap.map { CheapListing(unitPrice = it.first, quantity = it.second) })

    @Test fun worksTheDocumentedExample() {
        // limit = 10000 × 0.7 = 7000. Buy 2 at 5000 and 1 at 7000; the 8000 listing is over the limit.
        val d = deal(1, min = 5000.0, usual = 10_000.0, cheap = listOf(5000.0 to 2, 7000.0 to 1, 8000.0 to 9))
        val scored = DealFilter.apply(listOf(d)).first()
        assertEquals(3, scored.units)
        assertEquals(17_000.0, scored.cost, 0.0)
        assertEquals(3 * 10_000 * 0.95 - 17_000, scored.profit, 0.0)
        assertEquals(50, scored.percentOff)
    }

    @Test fun skipsWhenLowestIsOverTheLimit() {
        assertTrue(DealFilter.apply(listOf(deal(1, min = 7001.0, usual = 10_000.0, cheap = listOf(7001.0 to 5)))).isEmpty())
    }

    @Test fun keepsAPriceExactlyAtTheLimit() {
        assertEquals(1, DealFilter.apply(listOf(deal(1, min = 700.0, usual = 1000.0, cheap = listOf(700.0 to 10))),
                                         settings = DealSettings(discount = 30.0, dealProfit = 0.0, flipProfit = 0.0)).size)
    }

    @Test fun dropsDealsUnderTheProfitFloor() {
        // 1 × 10000 × 0.95 − 7000 = 2500
        val d = deal(1, min = 7000.0, usual = 10_000.0, cheap = listOf(7000.0 to 1))
        assertEquals(1, DealFilter.apply(listOf(d), settings = DealSettings(discount = 30.0, dealProfit = 2500.0, flipProfit = 0.0)).size)
        assertTrue(DealFilter.apply(listOf(d), settings = DealSettings(discount = 30.0, dealProfit = 2501.0, flipProfit = 0.0)).isEmpty())
    }

    @Test fun dropsDealsWithNothingToBuy() {
        assertTrue(DealFilter.apply(listOf(deal(1, min = 100.0, usual = 10_000.0, cheap = emptyList()))).isEmpty())
    }

    @Test fun sortsByProfitAndKeepsServerOrderOnTies() {
        val result = DealFilter.apply(listOf(
            deal(1, min = 5000.0, usual = 10_000.0, cheap = listOf(5000.0 to 1)),
            deal(2, min = 5000.0, usual = 10_000.0, cheap = listOf(5000.0 to 4)),
            deal(3, min = 5000.0, usual = 10_000.0, cheap = listOf(5000.0 to 1)),
        ))
        val ids = result.map { it.id }
        assertEquals(listOf(2, 1, 3), ids)
    }

    @Test fun raisingTheDiscountTightensTheList() {
        val d = deal(1, min = 6000.0, usual = 10_000.0, cheap = listOf(6000.0 to 5))
        assertEquals(1, DealFilter.apply(listOf(d), settings = DealSettings(discount = 40.0, dealProfit = 0.0, flipProfit = 0.0)).size)
        assertTrue(DealFilter.apply(listOf(d), settings = DealSettings(discount = 41.0, dealProfit = 0.0, flipProfit = 0.0)).isEmpty())
    }

    @Test fun greyItemsAreNeverDeals() {
        val grey = deal(1, min = 100.0, usual = 10_000.0, cheap = listOf(100.0 to 50))
        val white = deal(2, min = 100.0, usual = 10_000.0, cheap = listOf(100.0 to 50))
        val unknown = deal(3, min = 100.0, usual = 10_000.0, cheap = listOf(100.0 to 50))
        val quality: (ItemID) -> Int? = { mapOf(1 to 0, 2 to 1)[it] }
        val ids = DealFilter.apply(listOf(grey, white, unknown), quality = quality).map { it.id }
        assertEquals(listOf(2, 3), ids)
    }

    @Test fun liveFixtureHasNoDealsYet() {
        assertTrue(DealFilter.apply(Fixture.decode<Snapshot>("current.json").deals).isEmpty())
    }

    @Test fun flipsUseTheirOwnFloor() {
        val flips = Fixture.decode<Snapshot>("current.json").flips
        val kept = DealFilter.flips(flips)
        assertTrue(kept.all { it.profit >= 100 })
        assertEquals(flips.count { it.profit >= 100 }, kept.size)
        assertTrue(kept.size < flips.size)
    }
}

/** Money formatting */
class MoneyTests {
    private val us = Locale.US

    private fun text(c: Copper?, short: Boolean = false): String? = MoneyParts.of(c, short = short)?.text(locale = us)

    @Test fun fullForm() {
        assertEquals("47g 47s 91c", text(474_791.0))
        assertEquals("1g", text(10_000.0))
        assertEquals("1g 1c", text(10_001.0))
        assertEquals("1s", text(100.0))
        assertEquals("5c", text(5.0))
        assertEquals("0c", text(0.0))
        assertEquals("1,234g 56s 78c", text(12_345_678.0))
    }

    @Test fun shortFormDropsCopperOnceThereIsGold() {
        assertEquals("47g 47s", text(474_791.0, short = true))
        assertEquals("1g", text(10_001.0, short = true))
        assertEquals("1s 99c", text(199.0, short = true))
    }

    @Test fun shortFormDropsSilverAt100Gold() {
        assertEquals("99g 99s", text(999_999.0, short = true))
        assertEquals("100g", text(1_009_999.0, short = true))
    }

    @Test fun roundsLikeTheWebApp() {
        assertEquals("2c", text(1.5))
        assertEquals("12c", text(12.34))
        assertEquals("−2c", text(-2.5))
        assertEquals("1s", text(99.5))
    }

    @Test fun negativeAndMissing() {
        assertEquals("−1g 50s", text(-15_000.0))
        assertNull(text(null))
        assertNull(text(Double.POSITIVE_INFINITY))
        assertNull(text(Double.NaN))
    }

    @Test fun accessibilityReadsCoinNames() {
        assertEquals("47 gold 47 silver 91 copper", MoneyParts.of(474_791.0)?.accessibilityText)
    }

    @Test fun axisLabels() {
        assertEquals("150g", Money.axisLabel(1_500_000.0))
        assertEquals("48.0g", Money.axisLabel(480_000.0))
        assertEquals("44s", Money.axisLabel(4_400.0))
        assertEquals("40c", Money.axisLabel(40.0))
    }

    @Test fun goldInput() {
        assertEquals(15_000.0, Money.copper(fromGoldText = "1.5"))
        assertEquals(15_000.0, Money.copper(fromGoldText = " 1,5 "))
        assertNull(Money.copper(fromGoldText = "0"))
        assertNull(Money.copper(fromGoldText = "-1"))
        assertNull(Money.copper(fromGoldText = "abc"))
        assertEquals("1.5", Money.goldText(fromCopper = 15_000.0))
        assertEquals("45", Money.goldText(fromCopper = 450_000.0))
    }

    @Test fun relativeAge() {
        val now = Instant.ofEpochSecond(1_000_000)
        fun ago(s: Long): String = RelativeAge.text(since = now.minusSeconds(s), now = now)
        assertEquals("just now", ago(10))
        assertEquals("11 min ago", ago(11 * 60))
        assertEquals("3 hr ago", ago(3 * 3600))
        // Never rounded up: 98 minutes is not "2 hr".
        assertEquals("1 hr 38 min ago", ago(98 * 60))
        assertEquals("1 hr 59 min ago", ago(119 * 60))
        assertEquals("5 hr 59 min ago", ago(5 * 3600 + 59 * 60))
        assertEquals("6 hr ago", ago(6 * 3600 + 59 * 60))
        assertEquals("3 days ago", ago(95 * 3600))
        assertEquals("47 hr ago", ago(47 * 3600))
        assertEquals("3 days ago", ago(72 * 3600))
    }
}

/** Price chart data */
class PriceSeriesTests {
    private fun history(days: Int): ItemHistory =
        ItemHistory(hourly = listOf(HistoryPoint(time = 10, min = 100.0, market = 120.0, quantity = 1),
                                    HistoryPoint(time = 11, min = 80.0, market = 110.0, quantity = 1)),
                    daily = (0 until days).map { HistoryPoint(time = 1000 + it, min = 100.0, market = 200.0, quantity = 1) })

    @Test fun threeDaysUsesHourlyPoints() {
        val s = PriceSeries.of(history(days = 0), range = ChartRange.ThreeDays)!!
        assertEquals(2, s.points.size)
        assertEquals(Instant.ofEpochSecond(36_000), s.points[0].date)
        assertEquals(80 - 40 * 0.08, s.yDomain.start, 0.0)
        assertEquals(120 + 40 * 0.08, s.yDomain.endInclusive, 0.0)
        assertEquals(120.0, s.gridValues.first(), 0.0)
        assertEquals(80.0, s.gridValues.last(), 0.0)
    }

    @Test fun thirtyDaysKeepsTheLastThirtyAndNothingOlder() {
        val series = PriceSeries.of(history(days = 200), range = ChartRange.ThirtyDays)!!
        assertEquals(30, series.points.size)
        // Days 1000 to 1199 were given; the chart starts at day 1170.
        assertEquals(Instant.ofEpochSecond(1170L * 86_400), series.points.first().date)
        assertEquals(listOf("3 days", "30 days"), ChartRange.entries.map { it.title })
    }

    @Test fun flatPricesStillGetARange() {
        val flat = ItemHistory(hourly = listOf(HistoryPoint(time = 1, min = 100.0, market = 100.0, quantity = 1),
                                               HistoryPoint(time = 2, min = 100.0, market = 100.0, quantity = 1)))
        val s = PriceSeries.of(flat, range = ChartRange.ThreeDays)!!
        assertTrue(s.yDomain.contains(100.0))
        assertTrue(s.yDomain.start < 100)
    }

    @Test fun needsTwoPoints() {
        assertNull(PriceSeries.of(null, range = ChartRange.ThreeDays))
        val shard = Fixture.decode<HistoryShard>("hist/8.json")
        assertNotNull(PriceSeries.of(shard[12360], range = ChartRange.ThreeDays))
        assertNull(PriceSeries.of(shard[12360], range = ChartRange.ThirtyDays))
        assertEquals(1, PriceSeries.points(shard[12360], range = ChartRange.ThirtyDays).size)
    }
}
