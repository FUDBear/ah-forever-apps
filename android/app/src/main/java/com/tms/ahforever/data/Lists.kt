package com.tms.ahforever.data

import kotlinx.serialization.Required
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class FlipSort(val rawValue: String) {
    @SerialName("profit") Profit("profit"),
    @SerialName("each") Each("each"),
}

@Serializable
enum class RareFilter(val rawValue: String) {
    @SerialName("all") All("all"),
    @SerialName("epic") Epic("epic"),
    @SerialName("recipe") Recipe("recipe"),
    @SerialName("new") New("new"),
}

/** Most profit; least to lose if it doesn't sell (risk as a share of the cost); or cheapest to start. */
enum class ResetSort(val rawValue: String) {
    Profit("profit"),
    Safest("safest"),
    Cheapest("cheapest"),
}

/** Remembered list choices, `state.ui` in the web app. */
@Serializable
data class ListPreferences(
    @Required val profession: String = allProfessions,
    @Required val hideBoP: Boolean = false,
    @Required val rareFilter: RareFilter = RareFilter.All,
    @Required val flipSort: FlipSort = FlipSort.Profit,
) {
    companion object {
        const val allProfessions: String = "ALL"
    }
}

/** Reads the settings form with the web app's limits and fallbacks. Profit fields are typed in gold. */
fun DealSettings.Companion.parsed(discount: String, dealProfitGold: String, flipProfitGold: String): DealSettings {
    fun number(text: String, fallback: Double): Double {
        val cleaned = text.trimmingWhitespaces().replace(",", ".")
        val value = swiftDouble(cleaned)
        return if (value == null || !value.isFinite()) fallback else value
    }
    return DealSettings(
        discount = minOf(90.0, maxOf(5.0, jsRound(number(discount, fallback = 30.0)))),
        dealProfit = maxOf(0.0, jsRound(number(dealProfitGold, fallback = 0.1) * 10_000)),
        flipProfit = maxOf(0.0, jsRound(number(flipProfitGold, fallback = 0.01) * 10_000)),
    )
}

/** The settings form as the app shows it: a typed percentage, and profits entered as gold, silver and copper. */
fun DealSettings.Companion.parsed(discount: String, dealProfit: Copper, flipProfit: Copper): DealSettings =
    parsed(discount = discount, dealProfitGold = "", flipProfitGold = "")
        .copy(dealProfit = maxOf(0.0, dealProfit), flipProfit = maxOf(0.0, flipProfit))

data class SearchHit(
    val id: ItemID,
    val rank: Int,
    val name: String,
)

data class WritRow(
    val writ: Writ,
    /** Cost per 100 reputation; null when the wanted item can't be priced. */
    val costPer100Rep: Copper?,
) {
    val id: ItemID get() = writ.id
}

/** The list logic from the `TABS` object in `public/app.js`. */
object Lists {
    const val minimumSearchLength: Int = 2

    /** Starts-with matches first, then listed items before unlisted, then by name. */
    fun search(query: String, catalog: ItemCatalog, prices: Map<ItemID, ItemPrice>): List<SearchHit> {
        val needle = query.trimmingWhitespacesAndNewlines().lowercase()
        if (needle.characterCount < minimumSearchLength) return emptyList()
        val hits = ArrayList<SearchHit>()
        for ((id, info) in catalog) {
            val name = info.name.lowercase()
            val at = name.indexOf(needle)
            if (at < 0) continue
            val rank = (if (at == 0) 0 else 2) + (if (prices[id] == null) 1 else 0)
            hits.add(SearchHit(id = id, rank = rank, name = name))
        }
        val order = LocalizedOrder()
        return hits.sortedWith { a, b ->
            when {
                a.rank != b.rank -> a.rank.compareTo(b.rank)
                a.name != b.name -> order.compare(a.name, b.name)
                else -> a.id.compareTo(b.id)
            }
        }
    }

    /**
     * Rows for items the catalog has a name for. An item it doesn't know shows as "Item #284282" with no
     * icon, which tells nobody what it is, so the lists leave those out. Until the catalog has loaded,
     * nothing is left out. A watched item stays on the watch list either way.
     */
    fun <Row> named(rows: List<Row>, catalog: ItemCatalog, id: (Row) -> ItemID): List<Row> =
        if (catalog.isEmpty()) rows else rows.filter { catalog.containsKey(id(it)) }

    /** Reset candidates making at least the smallest deal profit, sorted. */
    fun resets(resets: List<ResetCandidate>, settings: DealSettings, sort: ResetSort): List<ResetCandidate> {
        val kept = resets.filter { it.profit >= settings.dealProfit }
        return stableSorted(kept) { a, b ->
            when (sort) {
                ResetSort.Profit -> a.profit > b.profit
                ResetSort.Safest -> a.risk / maxOf(a.cost, 1.0) < b.risk / maxOf(b.cost, 1.0)
                ResetSort.Cheapest -> a.cost < b.cost
            }
        }
    }

    fun flips(flips: List<Flip>, settings: DealSettings, sort: FlipSort): List<Flip> =
        stableSorted(DealFilter.flips(flips, settings = settings)) { a, b ->
            when (sort) {
                FlipSort.Profit -> a.profit > b.profit
                FlipSort.Each -> a.sell - a.min > b.sell - b.min
            }
        }

    fun rare(rare: List<RareFind>, filter: RareFilter): List<RareFind> {
        val kept = rare.filter { find ->
            when (filter) {
                RareFilter.All -> true
                RareFilter.Epic -> find.q >= 4
                RareFilter.Recipe -> find.why.contains("Recipe")
                RareFilter.New -> find.why.contains("First time") || find.why.contains("Back after")
            }
        }
        return stableSorted(kept) { a, b ->
            if (a.q != b.q) a.q > b.q
            else if (a.qty != b.qty) a.qty < b.qty
            else a.min > b.min
        }
    }

    fun professions(writs: List<Writ>): List<String> =
        writs.flatMap { it.prof.splitOmittingEmpty(',') }.toSet().sorted()

    /** Cheapest reputation first. Writs that can't be fully priced go last. */
    fun writs(writs: List<Writ>, profession: String, hideBoP: Boolean): List<WritRow> {
        val rows = writs
            .filter { writ ->
                (profession == ListPreferences.allProfessions || writ.prof.splitOmittingEmpty(',').contains(profession)) &&
                    !(hideBoP && writ.bop)
            }
            .map { writ -> WritRow(writ = writ, costPer100Rep = writ.total?.let { it / writ.rep.toDouble() * 100 }) }
        return stableSorted(rows) { a, b ->
            (a.costPer100Rep ?: Double.POSITIVE_INFINITY) < (b.costPer100Rep ?: Double.POSITIVE_INFINITY)
        }
    }

    /** Watched items in the order they were added. */
    fun watch(ids: List<ItemID>, prices: Map<ItemID, ItemPrice>): List<WatchRow> =
        ids.map { WatchRow(id = it, price = prices[it]) }

    /** Alerts that are met first, otherwise in the order they were set. */
    fun alerts(alerts: List<PriceAlert>, prices: Map<ItemID, ItemPrice>): List<AlertRow> {
        val rows = alerts.map { AlertRow(alert = it, price = prices[it.id]) }
        return stableSorted(rows) { a, b -> a.isMet && !b.isMet }
    }

    private fun <T> stableSorted(items: List<T>, areInOrder: (T, T) -> Boolean): List<T> =
        items.sortedWith { a, b ->
            when {
                areInOrder(a, b) -> -1
                areInOrder(b, a) -> 1
                else -> 0
            }
        }
}
