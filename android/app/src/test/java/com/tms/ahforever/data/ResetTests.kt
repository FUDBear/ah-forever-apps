package com.tms.ahforever.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reset candidates */
class ResetTests {
    private fun snapshot(json: String): Snapshot = dataJson.decodeFromString<Snapshot>(json)

    private val meta = """"meta": {"updated": 0, "built": 0, "label": "PvP · Alliance", "region": "us", "ruleset": "PvP", "house": 110, "listings": 1, "units": 1, "itemCount": 1}"""

    @Test fun readsResetsAndToleratesOlderServers() {
        val s = snapshot("""{$meta, "resets": [{"id": 2589, "min": 30, "usual": 60, "sell": 13, "qty": 900, "units": 400, "cost": 14000, "profit": 8800, "floor": 5200}]}""")
        assertEquals(1, s.resets.size)
        assertEquals("cost less what a vendor pays back", 8800.0, s.resets[0].risk, 0.0)
        assertTrue(snapshot("{$meta}").resets.isEmpty())
    }

    @Test fun keepsTheProfitableOnesAndSortsThreeWays() {
        fun reset(id: ItemID, cost: Copper, profit: Copper, floor: Copper): ResetCandidate =
            ResetCandidate(id = id, min = 10.0, usual = 20.0, sell = 5.0, qty = 100, units = 50, cost = cost, profit = profit, floor = floor)
        val all = listOf(
            reset(1, cost = 50_000.0, profit = 30_000.0, floor = 10_000.0),  // big, risky
            reset(2, cost = 10_000.0, profit = 6_000.0, floor = 9_000.0),    // small, nearly all back from a vendor
            reset(3, cost = 20_000.0, profit = 500.0, floor = 5_000.0),      // under the smallest deal profit
        )
        val settings = DealSettings(discount = 30.0, dealProfit = 1_000.0, flipProfit = 100.0)
        assertEquals(listOf(1, 2), Lists.resets(all, settings = settings, sort = ResetSort.Profit).map { it.id })
        assertEquals(listOf(2, 1), Lists.resets(all, settings = settings, sort = ResetSort.Safest).map { it.id })
        assertEquals(listOf(2, 1), Lists.resets(all, settings = settings, sort = ResetSort.Cheapest).map { it.id })
    }
}
