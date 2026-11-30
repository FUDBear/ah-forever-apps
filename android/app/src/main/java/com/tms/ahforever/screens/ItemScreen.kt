package com.tms.ahforever.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tms.ahforever.app.AppModel
import com.tms.ahforever.app.LocalAppModel
import com.tms.ahforever.app.LocalNavigator
import com.tms.ahforever.app.Route
import com.tms.ahforever.data.AIAnswer
import com.tms.ahforever.data.AlertPermission
import com.tms.ahforever.data.ChartRange
import com.tms.ahforever.data.CoinAmount
import com.tms.ahforever.data.Deal
import com.tms.ahforever.data.ItemHistory
import com.tms.ahforever.data.ItemID
import com.tms.ahforever.data.ItemInsight
import com.tms.ahforever.data.Money
import com.tms.ahforever.data.PriceRead
import com.tms.ahforever.data.PriceSeries
import com.tms.ahforever.data.Writ
import com.tms.ahforever.design.AISourceTag
import com.tms.ahforever.design.AIThinking
import com.tms.ahforever.design.AdKind
import com.tms.ahforever.design.AdSlot
import com.tms.ahforever.design.BackButton
import com.tms.ahforever.design.BurgundyButton
import com.tms.ahforever.design.ChartPoint
import com.tms.ahforever.design.ChartSkeleton
import com.tms.ahforever.design.CoinEntry
import com.tms.ahforever.design.Feel
import com.tms.ahforever.design.GlassButton
import com.tms.ahforever.design.GlassPanel
import com.tms.ahforever.design.ItemIcon
import com.tms.ahforever.design.MoneyText
import com.tms.ahforever.design.PriceChart
import com.tms.ahforever.design.ScreenPage
import com.tms.ahforever.design.SectionHeading
import com.tms.ahforever.design.SegmentPicker
import com.tms.ahforever.design.Theme
import com.tms.ahforever.design.Type
import com.tms.ahforever.design.grouped
import com.tms.ahforever.design.hex
import com.tms.ahforever.design.rememberHaptics
import com.tms.ahforever.design.tap
import kotlinx.coroutines.launch

@Composable
fun ItemScreen(itemID: ItemID) {
    val model = LocalAppModel.current
    val navigator = LocalNavigator.current
    val haptics = rememberHaptics()
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val item = model.item(itemID)
    val price = model.price(itemID)
    val alert = model.alert(itemID)

    var range by rememberSaveable { mutableStateOf(ChartRange.ThreeDays) }
    var history by remember { mutableStateOf<ItemHistory?>(null) }
    var isLoadingHistory by remember { mutableStateOf(true) }
    var alertAmount by remember { mutableStateOf(CoinAmount.of(alert?.price)) }
    // The app's verdict on the price, shown at once, and the assistant's explanation of it when it arrives.
    var priceRead by remember { mutableStateOf<PriceRead?>(null) }
    var insight by remember { mutableStateOf<AIAnswer?>(null) }
    var isReading by remember { mutableStateOf(false) }

    LaunchedEffect(itemID) {
        isLoadingHistory = true
        history = model.history(itemID)
        isLoadingHistory = false
    }

    // Back sits above the page and fades as the page scrolls under it.
    ScreenPage(buttons = {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) { BackButton { navigator.pop() } }
    }) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SummaryPanel(model, itemID)
            // With nothing listed there are no prices to read.
            val ai = model.ai
            if (ai != null && price != null) {
                InsightPanel(priceRead, insight, isReading, canRead = !isLoadingHistory) {
                    if (isReading) return@InsightPanel
                    val read = ItemInsight.read(price, model.catalog[itemID]?.vendorSell ?: 0.0, history)
                    priceRead = read
                    isReading = true
                    scope.launch {
                        insight = ItemInsight.explain(item.name, read, ai)
                        isReading = false
                    }
                }
            }
            ChartPanel(history, range, isLoadingHistory) { range = it }
            AdSlot(AdKind.Box)
            model.dealCandidate(itemID)?.takeIf { it.cheap.isNotEmpty() }?.let { CheapestPanel(it) }
            model.writ(itemID)?.let { WritPanel(model, it) }

            // Following an item needs no price: it just joins the watch list.
            if (model.isWatching(itemID)) {
                GlassButton("Remove from Watch List", Modifier.align(Alignment.CenterHorizontally)) {
                    model.setWatching(itemID, false)
                    alertAmount = CoinAmount.of(model.alert(itemID)?.price)
                }
            } else {
                BurgundyButton("Add to Watch List") {
                    model.setWatching(itemID, true)
                    haptics(Feel.Selection)
                }
            }

            // A price to be told about by a phone notification. Setting one also watches the item.
            GlassPanel {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Price alert", style = Type.body(FontWeight.SemiBold))
                        Text("Your phone tells you when it's listed at or under this.", style = Type.footnote(color = Theme.muted))
                    }
                    CoinEntry(alertAmount, { alertAmount = it }, label = "Alert price")
                    if (alert != null && alert.isMet(price)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.CheckCircle, null, tint = Theme.good, modifier = Modifier.size(16.dp))
                            Text("Listed at or under your alert right now", style = Type.footnote(FontWeight.SemiBold, Theme.good))
                        }
                    }
                    if (alert != null && model.alertPermission == AlertPermission.Denied) {
                        Text("Notifications are off for AH Forever, so this alert can't reach you. Turn them on in the phone's Settings.",
                            style = Type.footnote(color = Theme.cream))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(if (alert == null) "Set Alert" else "Update Alert") {
                            if (alertAmount.total > 0) {
                                model.setAlert(itemID, alertAmount.total)
                                focus.clearFocus()
                                haptics(Feel.Selection)
                            }
                        }
                        if (alert != null) {
                            GlassButton("Remove Alert", color = Theme.muted) {
                                model.removeAlert(itemID)
                                alertAmount = CoinAmount()
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Whether now is a good time to buy or sell. The app works out the verdict from the numbers; the
 * assistant only puts the reasons into a couple of sentences.
 */
@Composable
private fun InsightPanel(read: PriceRead?, insight: AIAnswer?, isReading: Boolean, canRead: Boolean, onRead: () -> Unit) {
    GlassPanel {
        if (read == null) {
            // The read leans on the price history, so it waits for it.
            Row(Modifier.fillMaxWidth().tap(enabled = canRead, onClick = onRead).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = Theme.gold, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("Is now a good time?", style = Type.subheadline(FontWeight.SemiBold))
                    Text("A quick read of this item's prices", style = Type.caption())
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = Theme.gold, modifier = Modifier.size(18.dp))
            }
            return@GlassPanel
        }
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = Theme.gold, modifier = Modifier.size(18.dp))
                Text(read.verdict.title, style = Type.subheadline(FontWeight.Bold, Theme.gold), modifier = Modifier.semantics { heading() })
            }
            if (isReading) {
                AIThinking("Putting it into words…")
            } else if (insight != null) {
                Text(insight.text, style = Type.subheadline())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    AISourceTag(insight.source)
                    Text("A guess, not a promise", style = Type.caption())
                }
            }
        }
    }
}

@Composable
private fun SummaryPanel(model: AppModel, itemID: ItemID) {
    val item = model.item(itemID)
    val price = model.price(itemID)
    val links = LocalUriHandler.current
    GlassPanel {
        Box {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ItemIcon(item, size = 72.dp, cornerRadius = 12.dp)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BasicText(
                        item.name,
                        style = Theme.cinzel(23, FontWeight.ExtraBold, Theme.qualityName(item.quality)).copy(shadow = Shadow(Color.Black, Offset(0f, 2f), 2f)),
                        autoSize = TextAutoSize.StepBased(minFontSize = 17.sp, maxFontSize = 23.sp, stepSize = 1.sp),
                        maxLines = 3,
                        modifier = Modifier.padding(end = 22.dp).semantics { heading() },
                    )
                    if (price != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Stat("Lowest") { MoneyText(price.min, style = Type.subheadline(FontWeight.Bold, Theme.gold)) }
                            Stat("Market") { MoneyText(price.market, style = Type.subheadline(FontWeight.SemiBold)) }
                            Stat("Usual") {
                                val usual = price.usual
                                if (usual != null) MoneyText(usual, style = Type.subheadline(FontWeight.SemiBold))
                                else Text("too few sales", style = Type.subheadline(color = Theme.muted))
                            }
                            Stat("Listed") { Text(price.quantity.grouped(), style = Type.subheadline(FontWeight.SemiBold)) }
                        }
                    } else {
                        Text("Nobody is selling this right now.", style = Type.subheadline(color = Theme.muted))
                    }
                }
            }
            // The item on Wowhead, as a small link in the card's corner.
            Box(
                Modifier.align(Alignment.TopEnd).padding(8.dp).size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                    .border(1.dp, Theme.goldTrim.copy(alpha = 0.5f), CircleShape)
                    .tap { runCatching { links.openUri(item.wowheadURL) } }
                    .semantics { contentDescription = "Open on Wowhead" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Link, null, tint = Theme.gold, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Type.subheadline(color = Theme.muted))
        Spacer(Modifier.weight(1f).widthIn(min = 8.dp))
        value()
    }
}

@Composable
private fun ChartPanel(history: ItemHistory?, range: ChartRange, isLoading: Boolean, onRange: (ChartRange) -> Unit) {
    GlassPanel {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeading("Price history")
            SegmentPicker(ChartRange.entries.map { it to it.title }, range, onSelect = onRange)
            Box(Modifier.fillMaxWidth().height(140.dp), contentAlignment = Alignment.Center) {
                val series = remember(history, range) { PriceSeries.of(history, range) }
                if (series != null) {
                    val points = remember(series) { series.points.map { ChartPoint(it.date.toEpochMilli(), it.min, it.market) } }
                    PriceChart(points, series.yDomain.start, series.yDomain.endInclusive, series.gridValues, { Money.axisLabel(it) })
                } else if (isLoading) {
                    ChartSkeleton()
                } else {
                    val count = PriceSeries.points(history, range).size
                    Text("${if (count == 1) "One price point so far." else "No history yet."} History builds up with every hourly snapshot.",
                        style = Type.subheadline(color = Theme.muted), textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 12.dp))
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LegendLine("Lowest", Theme.gold, dashed = false)
                LegendLine("Market", Theme.marketBlue, dashed = true)
                Spacer(Modifier.weight(1f))
                Text(range.caption, style = Type.footnote(color = hex(0xE9DCC0)))
            }
        }
    }
}

@Composable
private fun LegendLine(title: String, color: Color, dashed: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Canvas(Modifier.width(15.dp).height(2.dp)) {
            drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx(),
                pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())) else null)
        }
        Text(title, style = Type.footnote(color = hex(0xE9DCC0)))
    }
}

@Composable
private fun CheapestPanel(deal: Deal) {
    GlassPanel {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeading("Cheapest listings")
            for (listing in deal.cheap.take(6)) {
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${listing.quantity} ×", style = Type.subheadline(color = Theme.muted))
                    MoneyText(listing.unitPrice)
                    Spacer(Modifier.weight(1f))
                    MoneyText(listing.unitPrice * listing.quantity, style = Type.subheadline(FontWeight.SemiBold))
                }
            }
        }
    }
}

@Composable
private fun WritPanel(model: AppModel, writ: Writ) {
    val navigator = LocalNavigator.current
    val wanted = model.item(writ.item)
    GlassPanel {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeading("Writ")
            Text(writDescription(writ), style = Type.subheadline(color = Theme.muted))
            Row(Modifier.fillMaxWidth().tap { navigator.push(Route.Item(writ.item)) }, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ItemIcon(wanted, size = 36.dp, cornerRadius = 7.dp)
                Text(writ.name, style = Type.subheadline(FontWeight.SemiBold, Theme.qualityName(wanted.quality)), maxLines = 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                val itemPrice = writ.itemPrice
                if (itemPrice != null) MoneyText(itemPrice) else Text("not listed", style = Type.subheadline(color = Theme.muted))
                Icon(Icons.Rounded.ChevronRight, null, tint = Theme.gold, modifier = Modifier.size(16.dp))
            }
        }
    }
}

private fun writDescription(writ: Writ): String {
    var text = "${writ.tierName} ${writ.professionName} writ for ${writ.rep} rep: ${writ.count}× ${writ.name}"
    if (writ.bop) text += " (Binds when picked up, so craft it yourself)"
    text += "."
    val npc = writ.npc
    if (!npc.isNullOrEmpty()) {
        text += " Turn in to $npc"
        val zone = writ.zone
        if (!zone.isNullOrEmpty()) text += " in $zone"
        text += "."
    }
    return text
}
