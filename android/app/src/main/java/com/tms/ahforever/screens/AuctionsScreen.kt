package com.tms.ahforever.screens

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tms.ahforever.app.AppModel
import com.tms.ahforever.app.LocalAppModel
import com.tms.ahforever.app.LocalNavigator
import com.tms.ahforever.app.Route
import com.tms.ahforever.data.RelativeAge
import com.tms.ahforever.data.ScoredDeal
import com.tms.ahforever.design.AdKind
import com.tms.ahforever.design.AdSlot
import com.tms.ahforever.design.DiscountBadge
import com.tms.ahforever.design.GlassButton
import com.tms.ahforever.design.GlassPanel
import com.tms.ahforever.design.ItemIcon
import com.tms.ahforever.design.MoneyText
import com.tms.ahforever.design.PanelNote
import com.tms.ahforever.design.RibbonDye
import com.tms.ahforever.design.RowDivider
import com.tms.ahforever.design.ScreenPage
import com.tms.ahforever.design.SectionHeading
import com.tms.ahforever.design.SkeletonRows
import com.tms.ahforever.design.Theme
import com.tms.ahforever.design.Type
import com.tms.ahforever.design.drawRibbonStandIn
import com.tms.ahforever.design.drawStretched
import com.tms.ahforever.design.hex
import com.tms.ahforever.design.ribbonImage
import com.tms.ahforever.design.tap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/** The banner's colors for each side, as in the game: Alliance blue, Horde red and Blackwater yellow. */
private enum class BannerFaction(val dye: RibbonDye, /** The seal buttons, top to bottom. */ val seal: List<Color>,
                                 /** The dark edge under the lettering, like the red ribbon's. */ val shadow: Color) {
    Alliance(RibbonDye.Alliance, listOf(hex(0x2F5DB0), hex(0x10265A)), hex(0x081634)),
    Horde(RibbonDye.Horde, listOf(hex(0xA42A26), Theme.burgundyDark), hex(0x3A0808)),
    Neutral(RibbonDye.Neutral, listOf(hex(0xC2902A), hex(0x6A4710)), hex(0x3A2604)),
}

private val ribbonHeight = 76.dp
/** How many watched items show on Auctions before the rest move behind "See all". */
private const val WATCH_PREVIEW = 5

/** The first tab: your market and what's listed under its usual price. Search opens from the magnifying glass. */
@Composable
fun AuctionsScreen() {
    val model = LocalAppModel.current
    // The market banner stays above the page and fades as the lists scroll under it.
    ScreenPage(onRefresh = { model.refresh(force = true) }, banner = { Header(model) }) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp).padding(top = 2.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (model.watchList.isNotEmpty()) WatchPanel(model)
            DealsPanel(model)
        }
    }
}

/** Whose auction house is picked: the banner takes that faction's color. */
private fun faction(model: AppModel): BannerFaction {
    val name = model.selectedHouse?.faction ?: model.snapshot?.meta?.label ?: ""
    return when {
        name.contains("Horde", ignoreCase = true) -> BannerFaction.Horde
        name.contains("Blackwater", ignoreCase = true) -> BannerFaction.Neutral
        else -> BannerFaction.Alliance
    }
}

/**
 * The market on a ribbon banner, like the other screens' titles, with the price alerts and search
 * as gold-rimmed seals on its ends.
 */
@Composable
private fun Header(model: AppModel) {
    val faction = faction(model)
    Crossfade(faction, Modifier.padding(top = 6.dp).fillMaxWidth().height(ribbonHeight), label = "ribbon") { side ->
        val ribbon = ribbonImage(side.dye)
        Box(Modifier.fillMaxSize().drawBehind { if (ribbon != null) drawStretched(ribbon, 0.19f) else drawRibbonStandIn() })
    }
    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(ribbonHeight), contentAlignment = Alignment.Center) {
        MarketButton(model, faction, Modifier.padding(horizontal = 74.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            val hits = model.alertsMetCount
            Box {
                SealButton(Route.Alerts, Icons.Outlined.Notifications, if (hits > 0) "Price alerts, $hits met" else "Price alerts", faction)
                // A green dot when an item is at or under its alert price.
                if (hits > 0) {
                    Box(Modifier.align(Alignment.TopEnd).offset(x = (-2).dp, y = 2.dp).size(12.dp).clip(CircleShape)
                        .background(Theme.good).border(1.5.dp, Theme.ink, CircleShape))
                }
            }
            SealButton(Route.Search, Icons.Rounded.Search, "Search", faction)
        }
    }
}

/** A round seal in the faction's color with a gold rim, sitting on the ribbon, that opens another page. */
@Composable
private fun SealButton(route: Route, icon: ImageVector, label: String, faction: BannerFaction) {
    val navigator = LocalNavigator.current
    Box(
        Modifier.size(44.dp).padding(2.dp).shadow(4.dp, CircleShape).clip(CircleShape)
            .background(Brush.verticalGradient(faction.seal))
            .border(2.dp, Theme.goldTrim, CircleShape)
            .tap { navigator.push(route) }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().padding(4.dp).border(1.dp, Theme.goldDeep.copy(alpha = 0.7f), CircleShape))
        Icon(icon, null, tint = Theme.cream, modifier = Modifier.size(20.dp))
    }
}

/**
 * Which market the prices are from and how fresh they are, lettered like the ribbon titles.
 * Tapping it opens the market picker.
 */
@Composable
private fun MarketButton(model: AppModel, faction: BannerFaction, modifier: Modifier = Modifier) {
    val now by produceState(Instant.now()) {
        while (true) { delay(30_000); value = Instant.now() }
    }
    val canPick = model.houseList != null
    Column(
        modifier.fillMaxWidth().clip(CircleShape).tap(enabled = canPick) { model.isPickingHouse = true }
            .semantics(mergeDescendants = true) { if (canPick) stateDescription = "Choose your auction house" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            BasicText(
                model.snapshot?.meta?.displayLabel ?: "Your market",
                style = Theme.cinzel(17, FontWeight.ExtraBold, Theme.cream).copy(shadow = Shadow(faction.shadow, Offset(0f, 5f), 3f)),
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 17.sp, stepSize = 1.sp),
                modifier = Modifier.weight(1f, fill = false),
            )
            if (canPick) Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Theme.cream, modifier = Modifier.size(16.dp))
        }
        Text(freshness(model, now), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = Type.caption2(FontWeight.SemiBold, Theme.cream.copy(alpha = 0.85f)).copy(shadow = Shadow(faction.shadow, Offset(0f, 2f), 4f)))
    }
}

private fun freshness(model: AppModel, now: Instant): String {
    val meta = model.snapshot?.meta
        ?: return if (model.phase is AppModel.Phase.Failed) "Couldn't load prices" else "Loading prices…"
    val age = RelativeAge.text(meta.updatedDate, now)
    if (model.isOffline) return "Offline · prices from $age"
    if (Duration.between(meta.updatedDate, now).seconds > 3 * 3_600) return "These prices are ${age.replace(" ago", "")} old"
    return "Updated $age"
}

/** What you're watching, above the deals, in the order you added them. */
@Composable
private fun WatchPanel(model: AppModel) {
    val navigator = LocalNavigator.current
    val rows = model.watchRows
    GlassPanel {
        SectionHeading("Watch list", Modifier.padding(horizontal = 14.dp).padding(top = 12.dp))
        rows.take(WATCH_PREVIEW).forEachIndexed { index, row ->
            if (index > 0) RowDivider()
            WatchItemRow(row)
        }
        if (rows.size > WATCH_PREVIEW) {
            RowDivider()
            Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).tap { navigator.push(Route.Watch) },
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                Text("See all ${rows.size} watched", style = Type.footnote(FontWeight.SemiBold, Theme.gold))
                Icon(Icons.Rounded.ChevronRight, null, tint = Theme.gold, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun DealsPanel(model: AppModel) {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    GlassPanel {
        SectionHeading("Under usual price", Modifier.padding(horizontal = 14.dp).padding(top = 12.dp))
        val deals = model.deals.take(20)
        val snapshot = model.snapshot
        val phase = model.phase
        if (snapshot != null) {
            if (deals.isEmpty()) {
                if (snapshot.meta.isLearningPrices) {
                    PanelNote("Still learning prices",
                        "Deals need a few hours of price history to know what's normal. ${snapshot.meta.snapshots ?: 0} of 3 hourly snapshots so far.")
                } else {
                    PanelNote("No deals right now", "Nothing is far enough under what it usually sells for.")
                }
            } else {
                if (model.isShowingSampleDeals) {
                    Text("Sample rows for layout, not real deals", style = Type.caption(),
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 2.dp))
                }
                deals.forEachIndexed { index, deal ->
                    if (index > 0) RowDivider()
                    // One ad card partway down the list, never at the top.
                    if (index == 10) {
                        AdSlot(AdKind.ListCard, Modifier.padding(vertical = 10.dp))
                        RowDivider()
                    }
                    DealRow(model, deal) { navigator.push(Route.Item(deal.id)) }
                }
            }
        } else if (phase is AppModel.Phase.Failed) {
            PanelNote("Couldn't load the AH data", "Check your connection and try again. (${phase.message})")
            GlassButton("Try Again", Modifier.align(Alignment.CenterHorizontally).padding(bottom = 14.dp)) {
                scope.launch { model.refresh(force = true) }
            }
        } else {
            SkeletonRows(count = 5, badge = true)
        }
    }
}

@Composable
private fun DealRow(model: AppModel, deal: ScoredDeal, onClick: () -> Unit) {
    val item = model.item(deal.id)
    Row(Modifier.fillMaxWidth().tap(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ItemIcon(item)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.name, style = Type.body(FontWeight.SemiBold, Theme.qualityName(item.quality)), maxLines = 2, overflow = TextOverflow.Ellipsis)
            MoneyText(deal.deal.min, short = true)
        }
        DiscountBadge(deal.percentOff)
    }
}
