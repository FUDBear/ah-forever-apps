package com.tms.ahforever.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/** JavaScript's `Math.round`, so results match the web app (halves go up, even for negatives). */
fun jsRound(value: Double): Double = floor(value + 0.5)

/** Gold, silver and copper split out for display with coin images. Port of `money()` in `public/app.js`. */
data class MoneyParts(
    val isNegative: Boolean = false,
    val gold: Int? = null,
    val silver: Int? = null,
    val copper: Int? = null,
) {
    /** Gold is grouped the way `locale` writes numbers; a US-English phone writes "1,234g". */
    fun text(locale: Locale = Locale.US): String {
        val parts = ArrayList<String>()
        if (gold != null) parts.add("${String.format(locale, "%,d", gold)}g")
        if (silver != null) parts.add("${silver}s")
        if (copper != null) parts.add("${copper}c")
        return (if (isNegative) "−" else "") + parts.joinToString(" ")
    }

    /** Spoken form, since the coins are images. */
    val accessibilityText: String
        get() {
            val parts = ArrayList<String>()
            if (gold != null) parts.add("$gold gold")
            if (silver != null) parts.add("$silver silver")
            if (copper != null) parts.add("$copper copper")
            return (if (isNegative) "minus " else "") + parts.joinToString(" ")
        }

    companion object {
        /** Returns null for missing or non-finite values, which the UI shows as a dash. */
        fun of(value: Copper?, short: Boolean = false): MoneyParts? {
            if (value == null || !value.isFinite()) return null
            val rounded = jsRound(value)
            val total = abs(rounded).toLong()
            val g = total / 10_000
            val s = (total % 10_000) / 100
            val c = total % 100

            val gold = if (g != 0L) g.coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else null
            val silver = if (s != 0L && !(short && g >= 100)) s.toInt() else null
            val copper = if ((c != 0L && !(short && g != 0L)) || (gold == null && silver == null)) c.toInt() else null
            return MoneyParts(isNegative = rounded < 0, gold = gold, silver = silver, copper = copper)
        }
    }
}

/** A price typed the way the game takes it: gold, silver and copper in their own boxes. */
data class CoinAmount(
    val gold: String = "",
    val silver: String = "",
    val copper: String = "",
) {
    /** The whole price in copper. A blank box counts as none of that coin. */
    val total: Copper
        get() {
            val g = swiftInt(gold) ?: 0
            val s = swiftInt(silver) ?: 0
            val c = swiftInt(copper) ?: 0
            return (g * 10_000 + s * 100 + c).toDouble()
        }

    companion object {
        /** Splits a price into its coins. A coin with none of it stays blank. */
        fun of(value: Copper?): CoinAmount {
            if (value == null || !value.isFinite() || value <= 0) return CoinAmount()
            val total = jsRound(value).toLong()
            val g = total / 10_000
            val s = (total % 10_000) / 100
            val c = total % 100
            return CoinAmount(
                gold = if (g > 0) g.toString() else "",
                silver = if (s > 0) s.toString() else "",
                copper = if (c > 0) c.toString() else "",
            )
        }

        /** Keeps only digits: up to six of gold, and two each of silver and copper, as 100 of either is the next coin up. */
        fun cleaned(text: String, digits: Int): String = text.filter { it in '0'..'9' }.take(digits)
    }
}

object Money {
    /** Compact chart-axis label, `plain()` in the web app. */
    fun axisLabel(copper: Copper): String {
        val gold = copper / 10_000
        if (gold >= 1) {
            return if (gold >= 100) "${jsRound(gold).toLong()}g" else "${decimal(gold, 1, 1)}g"
        }
        return if (copper >= 100) "${jsRound(copper / 100).toLong()}s" else "${jsRound(copper).toLong()}c"
    }

    /** Reads a typed gold amount such as "1.5" or "1,5" into copper. Null unless it is above zero. */
    fun copper(fromGoldText: String): Copper? {
        val cleaned = fromGoldText.trimmingWhitespaces().replace(",", ".")
        val gold = swiftDouble(cleaned) ?: return null
        if (!(gold > 0) || !gold.isFinite()) return null
        return jsRound(gold * 10_000)
    }

    /** Copper back to the text shown in the alert price field. */
    fun goldText(fromCopper: Copper): String {
        val gold = roundHalfAway(fromCopper / 10_000 * 10_000) / 10_000
        return decimal(gold, 0, 4)
    }

    /**
     * A number with a set count of decimals, a point for the decimal mark and no grouping. A half rounds to the
     * even digit, going by the number as it's normally written, so 1.85 is "1.8".
     */
    private fun decimal(value: Double, minimumFraction: Int, maximumFraction: Int): String {
        if (value.isNaN()) return "NaN"
        if (value.isInfinite()) return if (value > 0) "∞" else "-∞"
        var rounded = BigDecimal(value.toString()).setScale(maximumFraction, RoundingMode.HALF_EVEN)
        if (minimumFraction < maximumFraction) {
            rounded = rounded.stripTrailingZeros()
            if (rounded.scale() < minimumFraction) rounded = rounded.setScale(minimumFraction)
        }
        // A negative amount too small to show is still written with its sign.
        val sign = if (rounded.signum() == 0 && (value < 0 || 1 / value < 0)) "-" else ""
        return sign + rounded.toPlainString()
    }
}

object RelativeAge {
    /**
     * "just now", "11 min ago", "1 hr 38 min ago", "7 hr ago", "4 days ago": `ago()` in the web app.
     * Hours and days are whole ones already passed, never rounded up: 98 minutes is "1 hr 38 min", not
     * "2 hr". For the first few hours the minutes are given too, since prices are about an hour apart.
     */
    fun text(since: Instant, now: Instant = Instant.now()): String {
        val minutes = jsRound(secondsBetween(since, now) / 60).toLong()
        if (minutes < 1) return "just now"
        if (minutes < 60) return "$minutes min ago"
        val hours = minutes / 60
        val rest = minutes % 60
        if (hours < 6) return if (rest == 0L) "$hours hr ago" else "$hours hr $rest min ago"
        if (hours < 48) return "$hours hr ago"
        return "${hours / 24} days ago"
    }
}
