package com.tms.ahforever.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Watch list and price alerts */
class PriceAlertTests {
    private fun price(min: Double): ItemPrice =
        ItemPrice(min = min, market = min, quantity = 1, listingCount = 1, usual = null)

    @Test fun aMetAlertTellsYouOnceUntilThePriceRisesAgain() {
        var ledger = AlertLedger()
        val alerts = listOf(PriceAlert(id = 1, price = 100.0), PriceAlert(id = 2, price = 100.0))
        fun due(prices: Map<ItemID, ItemPrice>): List<ItemID> {
            val (next, due) = ledger.due(alerts, prices = prices)
            ledger = next
            return due.map { it.id }
        }
        assertEquals(listOf(1), due(mapOf(1 to price(90.0), 2 to price(150.0))))
        assertTrue("still low: no second notification", due(mapOf(1 to price(80.0), 2 to price(150.0))).isEmpty())
        assertEquals(listOf(2), due(mapOf(1 to price(120.0), 2 to price(100.0))))
        assertEquals("it rose, so it can tell you again", listOf(1), due(mapOf(1 to price(95.0), 2 to price(100.0))))
        assertTrue("sold out is not a price", due(mapOf(2 to price(100.0))).isEmpty())
    }

    @Test fun anAlertAlreadyMetWhenItIsSetStaysQuiet() {
        var ledger = AlertLedger()
        val alert = PriceAlert(id = 1, price = 100.0)
        ledger = ledger.arm(alert, currentPrice = price(90.0))
        val (afterFirst, first) = ledger.due(listOf(alert), prices = mapOf(1 to price(90.0)))
        assertTrue(first.isEmpty())
        ledger = afterFirst.arm(PriceAlert(id = 1, price = 50.0), currentPrice = price(90.0))
        val (_, second) = ledger.due(listOf(PriceAlert(id = 1, price = 50.0)), prices = mapOf(1 to price(40.0)))
        assertEquals(listOf(1), second.map { it.id })
    }

    /** What a notification says. */
    @Test fun aNotificationSaysThePriceAndTheAlert() {
        val note = AlertText.note(PriceAlert(id = 25, price = 500.0), name = "Linen Cloth", price = price(450.0), market = "PvP · Alliance")
        assertEquals("alert-25", note.id)
        assertEquals("Linen Cloth is at 4s 50c", note.title)
        assertEquals("Your alert is 5s or less · PvP · Alliance", note.body)
        assertEquals("Your alert is 5s or less", AlertText.note(PriceAlert(id = 25, price = 500.0), name = "Linen Cloth", price = price(450.0), market = null).body)
    }
}
