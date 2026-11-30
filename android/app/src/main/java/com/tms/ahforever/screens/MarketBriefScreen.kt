package com.tms.ahforever.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tms.ahforever.app.LocalAppModel
import com.tms.ahforever.data.CoinAmount
import com.tms.ahforever.data.Copper
import com.tms.ahforever.data.MarketBrief
import com.tms.ahforever.data.MarketBriefing
import com.tms.ahforever.data.ResetSort
import com.tms.ahforever.design.AIFailure
import com.tms.ahforever.design.AISourceTag
import com.tms.ahforever.design.AIThinking
import com.tms.ahforever.design.BurgundyButton
import com.tms.ahforever.design.CoinFieldRow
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
 * A plan for one evening of trading: the assistant picks from this hour's deals, flips and resets to fit a budget.
 * It only chooses and explains; every number shown is the app's own.
 */
@Composable
fun MarketBriefScreen() {
    val model = LocalAppModel.current
    val haptics = rememberHaptics()
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var amount by remember { mutableStateOf(CoinAmount.of(model.briefBudget)) }
    var brief by remember { mutableStateOf<MarketBrief?>(null) }
    var briefBudget by remember { mutableStateOf<Copper>(0.0) }
    var isWriting by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }

    fun write() {
        val ai = model.ai ?: return
        if (isWriting) return
        val budget = amount.total
        val options = MarketBriefing.opportunities(budget, model.deals, model.flipRows, model.resetRows(ResetSort.Profit))
        focus.clearFocus()
        failure = null
        model.briefBudget = budget
        if (options.isEmpty()) {
            brief = null
            failure = "Nothing on the auction house right now fits that budget. Try a bigger one, or check back after the next update."
            return
        }
        val catalog = model.catalog
        isWriting = true
        scope.launch {
            try {
                val written = MarketBriefing.write(budget, options, { catalog[it]?.name ?: "Item $it" }, ai)
                briefBudget = budget
                brief = written
                haptics(Feel.Selection)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                brief = null
                failure = AIFailure.message(error)
            } finally {
                isWriting = false
            }
        }
    }

    ScreenScaffold("Market Brief", showsBack = true,
        intro = "A plan for tonight, picked from this hour's deals, vendor flips and resets to fit your gold.") {
        GlassPanel {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                CoinFieldRow("Gold to spend", "The plan never spends more than this", amount) { amount = it }
                BurgundyButton(if (brief == null) "Write My Brief" else "Write It Again", icon = Icons.Rounded.AutoAwesome,
                    enabled = !isWriting && amount.total > 0 && model.snapshot != null) { write() }
            }
        }
        val plan = brief
        val problem = failure
        if (isWriting) {
            GlassPanel { AIThinking("Weighing tonight's deals, flips and resets…") }
        } else if (problem != null) {
            GlassPanel { PanelNote("No brief this time", problem) }
        } else if (plan != null) {
            GlassPanel {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeading("Tonight's plan")
                    Text(plan.summary, style = Type.subheadline())
                    if (plan.picks.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Total("Spend") { MoneyText(plan.cost, style = Type.subheadline(FontWeight.SemiBold)) }
                            Total("Left over") { MoneyText(briefBudget - plan.cost, style = Type.subheadline(FontWeight.SemiBold)) }
                            Total("Could make") { MoneyText(plan.profit, style = Type.subheadline(FontWeight.Bold, Theme.good)) }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        AISourceTag(plan.source)
                        Text("Prices move. Check before you buy.", style = Type.caption())
                    }
                }
            }
            if (plan.picks.isNotEmpty()) {
                GlassPanel {
                    plan.picks.forEachIndexed { index, pick ->
                        if (index > 0) RowDivider()
                        ItemRow(pick.id, details = {
                            Text(pick.opportunity.action.title, style = Type.caption(FontWeight.SemiBold, Theme.gold))
                            PriceLine("Buy ${pick.opportunity.units.grouped()} for", pick.opportunity.cost)
                            if (pick.why.isNotEmpty()) Text(pick.why, style = Type.caption())
                        }, trailing = {
                            MoneyText(pick.opportunity.profit, short = true, style = Type.subheadline(FontWeight.SemiBold, Theme.good))
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun Total(label: String, value: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Type.subheadline(color = Theme.muted))
        Spacer(Modifier.weight(1f))
        value()
    }
}
