package com.tms.ahforever.data

import java.time.Instant

enum class ChartRange(val rawValue: String) {
    ThreeDays("threeDays"), ThirtyDays("thirtyDays");

    val id: ChartRange get() = this

    val title: String
        get() = when (this) {
            ThreeDays -> "3 days"
            ThirtyDays -> "30 days"
        }

    val caption: String
        get() = when (this) {
            ThreeDays -> "3 days, hourly"
            ThirtyDays -> "30 days, daily"
        }

    companion object {
        /**
         * The most days of daily history a chart shows. The server sends no more than this, and anything
         * older in a file the phone saved earlier is left out too.
         */
        const val dailyLimit: Int = 30
    }
}

/** What the price chart draws. Port of the range and scale logic in `chart()` in `public/app.js`. */
data class PriceSeries(
    val points: List<Point>,
    val yDomain: ClosedFloatingPointRange<Double>,
    val gridValues: List<Copper>,
) {
    data class Point(
        val date: Instant,
        val min: Copper,
        val market: Copper,
    ) {
        val id: Instant get() = date
    }

    companion object {
        /** Points for a range, before deciding whether there are enough to draw. */
        fun points(history: ItemHistory?, range: ChartRange): List<Point> {
            if (history == null) return emptyList()
            return when (range) {
                ChartRange.ThreeDays -> history.hourly.map { point(it, unit = 3_600) }
                ChartRange.ThirtyDays -> {
                    val last = history.daily.lastOrNull()?.time ?: 0
                    history.daily.filter { last - it.time < ChartRange.dailyLimit }.map { point(it, unit = 86_400) }
                }
            }
        }

        /** Null when there are fewer than two points, which the screen explains in words. */
        fun of(history: ItemHistory?, range: ChartRange): PriceSeries? {
            val points = points(history, range)
            if (points.size < 2) return null
            val values = points.flatMap { listOf(it.min, it.market) }
            var low = values.min()
            var high = values.max()
            if (low == high) {
                low *= 0.9
                high *= 1.1
            }
            if (low == high) high = low + 1   // Every price is zero.
            val pad = (high - low) * 0.08
            val floor = maxOf(0.0, low - pad)
            val ceiling = high + pad
            val bottom = if (low - pad > 0) low else pad
            return PriceSeries(points = points, yDomain = floor..ceiling, gridValues = listOf(high, (high + bottom) / 2, bottom))
        }

        private fun point(p: HistoryPoint, unit: Long): Point =
            Point(date = Instant.ofEpochSecond(p.time.toLong() * unit), min = p.min, market = p.market)
    }
}
