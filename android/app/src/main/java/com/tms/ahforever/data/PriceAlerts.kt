package com.tms.ahforever.data

import kotlinx.serialization.Required
import kotlinx.serialization.Serializable

/**
 * "Tell me when this is listed at or under this price." Optional: watching an item needs no price.
 * An alert always belongs to a watched item, and goes when the item leaves the watch list.
 */
@Serializable
data class PriceAlert(
    val id: ItemID,
    val price: Copper,
) {
    fun isMet(price: ItemPrice?): Boolean {
        if (price == null) return false
        return price.min <= this.price
    }
}

/** One alert with the item's current price, for the Price Alerts list. */
data class AlertRow(
    val alert: PriceAlert,
    val price: ItemPrice?,
) {
    val id: ItemID get() = alert.id
    val isMet: Boolean get() = alert.isMet(price)
}

/** One watched item with its current price. */
data class WatchRow(
    val id: ItemID,
    val price: ItemPrice?,
)

/**
 * Remembers which alerts have already sent a notification, so a price that stays low tells you once.
 * An alert is ready to tell you again after the price has gone back above it.
 */
@Serializable
data class AlertLedger(
    @Required val told: Set<ItemID> = emptySet(),
) {
    /**
     * The alerts that have just been met and haven't sent a notification yet, with the ledger to keep
     * afterwards: it marks them as sent, re-arms alerts whose price has risen again, and forgets alerts that
     * no longer exist.
     */
    fun due(alerts: List<PriceAlert>, prices: Map<ItemID, ItemPrice>): Pair<AlertLedger, List<PriceAlert>> {
        val due = ArrayList<PriceAlert>()
        val stillTold = LinkedHashSet<ItemID>()
        for (alert in alerts) {
            if (!alert.isMet(prices[alert.id])) continue
            if (!told.contains(alert.id)) due.add(alert)
            stillTold.add(alert.id)
        }
        return AlertLedger(told = stillTold) to due
    }

    /**
     * A new or changed alert starts fresh. One that's already met when it's set stays quiet, since the
     * person setting it can see the price in front of them.
     */
    fun arm(alert: PriceAlert, currentPrice: ItemPrice?): AlertLedger =
        AlertLedger(told = if (alert.isMet(currentPrice)) told + alert.id else told - alert.id)

    fun forget(id: ItemID): AlertLedger = AlertLedger(told = told - id)
}

/** A notification to show on the phone. */
data class AlertNote(
    val id: String,
    val title: String,
    val body: String,
)

/** Whether the phone will show this app's notifications. */
enum class AlertPermission {
    NotAsked, Allowed, Denied
}

/** Sends price-alert notifications. The app uses the phone's notification centre; tests use a stand-in. */
interface AlertNotifying {
    suspend fun permission(): AlertPermission

    /** Asks the person to allow notifications, if they haven't been asked yet. */
    suspend fun requestPermission(): AlertPermission

    fun post(notes: List<AlertNote>)
}

object AlertText {
    /** "Linen Cloth is at 31c" / "Your alert is 40c or less · PvP · Alliance". */
    fun note(alert: PriceAlert, name: String, price: ItemPrice, market: String?): AlertNote {
        val now = MoneyParts.of(price.min)?.text() ?: ""
        val wanted = MoneyParts.of(alert.price)?.text() ?: ""
        val place = market?.let { " · $it" } ?: ""
        return AlertNote(id = "alert-${alert.id}", title = "$name is at $now", body = "Your alert is $wanted or less$place")
    }
}
