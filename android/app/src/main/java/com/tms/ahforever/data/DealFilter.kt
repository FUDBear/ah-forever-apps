package com.tms.ahforever.data

import kotlinx.serialization.Required
import kotlinx.serialization.Serializable

/** The user's thresholds, with the web app's defaults. Profits are in copper. */
@Serializable
data class DealSettings(
    @Required val discount: Double = 30.0,
    @Required val dealProfit: Copper = 1000.0,
    @Required val flipProfit: Copper = 100.0,
) {
    companion object
}

data class ScoredDeal(
    val deal: Deal,
    val units: Int,
    val cost: Copper,
    val profit: Copper,
    val percentOff: Int,
) {
    val id: ItemID get() = deal.id
}

/** Deal maths from `docs/DATA.md`, ported from `deals()` and `buyable()` in `public/app.js`. */
object DealFilter {
    const val auctionHouseCut: Double = 0.05

    /** How many units can be bought at or under a price, and what they cost together. */
    data class Buyable(val units: Int, val cost: Copper)

    fun buyable(cheap: List<CheapListing>, limit: Copper): Buyable {
        var units = 0
        var cost: Copper = 0.0
        for (listing in cheap) {
            if (listing.unitPrice > limit) break
            units += listing.quantity
            cost += listing.unitPrice * listing.quantity.toDouble()
        }
        return Buyable(units, cost)
    }

    /** Poor (grey) items are never shown as deals: they only sell to vendors, whatever their "usual" price. */
    const val poorQuality: Int = 0

    fun apply(
        deals: List<Deal>,
        settings: DealSettings = DealSettings(),
        quality: (ItemID) -> Int? = { null },
    ): List<ScoredDeal> {
        val kept = ArrayList<ScoredDeal>()
        for (deal in deals) {
            if (quality(deal.id) == poorQuality) continue
            val limit = deal.usual * (1 - settings.discount / 100)
            if (deal.min > limit) continue
            val (units, cost) = buyable(deal.cheap, limit)
            if (units == 0) continue
            val profit = units.toDouble() * deal.usual * (1 - auctionHouseCut) - cost
            if (profit < settings.dealProfit) continue
            val off = jsRound((1 - deal.min / deal.usual) * 100).toInt()
            kept.add(ScoredDeal(deal = deal, units = units, cost = cost, profit = profit, percentOff = off))
        }
        // Highest profit first; ties keep the server's order.
        return kept.sortedWith { a, b -> if (a.profit != b.profit) (if (a.profit > b.profit) -1 else 1) else 0 }
    }

    fun flips(flips: List<Flip>, settings: DealSettings = DealSettings()): List<Flip> =
        flips.filter { it.profit >= settings.flipProfit }
}
