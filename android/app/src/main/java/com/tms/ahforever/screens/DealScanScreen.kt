package com.tms.ahforever.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tms.ahforever.app.LocalAppModel
import com.tms.ahforever.data.DealScan
import com.tms.ahforever.data.DealScanning
import com.tms.ahforever.data.ScanCandidate
import com.tms.ahforever.design.AIFailure
import com.tms.ahforever.design.AISourceTag
import com.tms.ahforever.design.AIThinking
import com.tms.ahforever.design.BurgundyButton
import com.tms.ahforever.design.ChipRow
import com.tms.ahforever.design.Feel
import com.tms.ahforever.design.GlassPanel
import com.tms.ahforever.design.ItemRow
import com.tms.ahforever.design.MoneyText
import com.tms.ahforever.design.PanelNote
import com.tms.ahforever.design.PriceLine
import com.tms.ahforever.design.RowDivider
import com.tms.ahforever.design.ScreenScaffold
import com.tms.ahforever.design.SectionHeading
import com.tms.ahforever.design.Theme
import com.tms.ahforever.design.Type
import com.tms.ahforever.design.grouped
import com.tms.ahforever.design.rememberHaptics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The best deals in one category, or across the whole market: the assistant ranks the items selling under
 * their usual price and says why. It only ranks and explains; every number shown is the app's own.
 */
@Composable
fun DealScanScreen() {
    val model = LocalAppModel.current
    val haptics = rememberHaptics()
    val tasks = rememberCoroutineScope()
    // Every scope, or only the categories when the whole-market scan has been switched off remotely.
    val scopes = DealScanning.scopes(wholeMarket = model.ai?.offersWholeMarketScan ?: true)
    var scope by remember { mutableStateOf(model.scanScope.takeIf { it in scopes } ?: DealScanning.scopes[1]) }
    var scan by remember { mutableStateOf<DealScan?>(null) }
    var isScanning by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val wholeMarket = scope == DealScanning.wholeMarket

    fun run() {
        val ai = model.ai ?: return
        if (isScanning) return
        if (scope !in scopes) scope = DealScanning.scopes[1]   // the whole market has been switched off
        val picked = scope
        val deals = model.deals
        val catalog = model.catalog
        val prices = model.snapshot?.items ?: emptyMap()
        val candidates = DealScanning.candidates(picked, deals, catalog, prices)
        failure = null
        if (candidates.isEmpty()) {
            scan = null
            failure = if (picked == DealScanning.wholeMarket) {
                "Nothing on the auction house is far enough under its usual price right now. Try a smaller discount in Settings, or check back after the next update."
            } else {
                "Nothing in $picked is far enough under its usual price right now. Try another category, or a smaller discount in Settings."
            }
            return
        }
        val notes = DealScanning.notes(picked, deals, catalog, prices)
        isScanning = true
        tasks.launch {
            try {
                scan = DealScanning.run(picked, candidates, notes, { catalog[it]?.name ?: "Item $it" }, ai)
                haptics(Feel.Selection)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                scan = null
                failure = AIFailure.message(error)
            } finally {
                isScanning = false
            }
        }
    }

    ScreenScaffold("Deal Scan", showsBack = true,
        intro = "The best deals in a category, or across the whole market, weighed for you.") {
        GlassPanel {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Where to look", style = Type.subheadline(FontWeight.SemiBold))
                ChipRow(scopes.map { it to it }, scope) { scope = it; model.scanScope = it }
                Text(if (wholeMarket) "The best few deals of every category, weighed together."
                    else "The deals in this category, by the discount and profit set in Settings.", style = Type.caption())
                BurgundyButton(if (scan == null) "Scan for Deals" else "Scan Again", icon = Icons.Rounded.Search,
                    enabled = !isScanning && model.snapshot != null) { run() }
            }
        }
        val found = scan
        val problem = failure
        if (isScanning) {
            GlassPanel { AIThinking(if (wholeMarket) "Weighing the deals across the market…" else "Weighing the deals in $scope…") }
        } else if (problem != null) {
            GlassPanel { PanelNote("No scan this time", problem) }
        } else if (found != null) {
            // The app's own notes on this part of the market, then the assistant's one sentence on what stands out.
            val read = (found.notes + found.take).filter { it.isNotEmpty() }.joinToString(" ")
            GlassPanel {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeading(if (found.scope == DealScanning.wholeMarket) "The market right now" else "${found.scope} right now")
                    if (read.isNotEmpty()) Text(read, style = Type.subheadline())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        AISourceTag(found.source)
                        Text("Prices move. Check before you buy.", style = Type.caption())
                    }
                }
            }
            GlassPanel {
                found.picks.forEachIndexed { index, pick ->
                    if (index > 0) RowDivider()
                    ItemRow(pick.id, details = {
                        PriceLine("Buy ${pick.candidate.units.grouped()} for", pick.candidate.cost)
                        Text(detail(pick.candidate, found), style = Type.caption(FontWeight.SemiBold, Theme.gold))
                        if (pick.why.isNotEmpty()) Text(pick.why, style = Type.caption())
                    }, trailing = {
                        MoneyText(pick.candidate.profit, short = true, style = Type.subheadline(FontWeight.SemiBold, Theme.good))
                    })
                }
            }
        }
    }
}

/** "46% under usual · 22 listed", with the category on a whole-market scan. */
private fun detail(candidate: ScanCandidate, scan: DealScan): String {
    val parts = mutableListOf("${candidate.percentOff}% under usual", "${candidate.listed.grouped()} listed")
    if (scan.scope == DealScanning.wholeMarket) parts.add(candidate.category)
    return parts.joinToString(" · ")
}
