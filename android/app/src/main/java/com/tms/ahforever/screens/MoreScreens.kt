package com.tms.ahforever.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import com.tms.ahforever.design.artImage
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Hardware
import androidx.compose.material.icons.rounded.HistoryEdu
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Paid
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tms.ahforever.app.openNotificationSettings
import com.tms.ahforever.app.LocalAppModel
import com.tms.ahforever.app.LocalMembership
import com.tms.ahforever.app.LocalNavigator
import com.tms.ahforever.app.Membership
import com.tms.ahforever.app.Route
import com.tms.ahforever.data.AlertPermission
import com.tms.ahforever.data.CoinAmount
import com.tms.ahforever.data.DealSettings
import com.tms.ahforever.data.Farm
import com.tms.ahforever.data.FlipSort
import com.tms.ahforever.data.ListPreferences
import com.tms.ahforever.data.Lists
import com.tms.ahforever.data.RankedFarm
import com.tms.ahforever.data.RareFilter
import com.tms.ahforever.data.ResetSort
import com.tms.ahforever.data.Snapshot
import com.tms.ahforever.data.WritRow
import com.tms.ahforever.data.parsed
import com.tms.ahforever.design.Ads
import com.tms.ahforever.design.BurgundyButton
import com.tms.ahforever.design.CloudAnswersPanel
import com.tms.ahforever.design.CoinFieldRow
import com.tms.ahforever.design.FilterSummary
import com.tms.ahforever.design.GlassButton
import com.tms.ahforever.design.GlassMenuButton
import com.tms.ahforever.design.GlassPanel
import com.tms.ahforever.design.InfoSheet
import com.tms.ahforever.design.ItemRow
import com.tms.ahforever.design.MenuAction
import com.tms.ahforever.design.MenuChoice
import com.tms.ahforever.design.MenuDivider
import com.tms.ahforever.design.MoneyText
import com.tms.ahforever.design.NumberFieldRow
import com.tms.ahforever.design.PagedPanel
import com.tms.ahforever.design.PanelNote
import com.tms.ahforever.design.PriceLine
import com.tms.ahforever.design.ProfitText
import com.tms.ahforever.design.RowDivider
import com.tms.ahforever.design.ScreenScaffold
import com.tms.ahforever.design.SectionHeading
import com.tms.ahforever.design.SkeletonBar
import com.tms.ahforever.design.SkeletonRows
import com.tms.ahforever.design.Theme
import com.tms.ahforever.design.Type
import com.tms.ahforever.design.grouped
import com.tms.ahforever.design.hex
import com.tms.ahforever.design.skeletonShimmer
import com.tms.ahforever.design.tap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

/** The tools for making gold beyond buying under price: where to farm, and what to flip, hunt or turn in. */
@Composable
fun ToolsScreen() {
    val model = LocalAppModel.current
    val navigator = LocalNavigator.current
    ScreenScaffold("Tools") {
        val best = model.bestFarms
        if (best.isNotEmpty()) {
            // The three farms that pay the most an hour at today's prices.
            GlassPanel {
                SectionHeading("Best farms", Modifier.padding(horizontal = 14.dp).padding(top = 12.dp))
                best.forEachIndexed { index, ranked ->
                    if (index > 0) RowDivider()
                    FarmRankRow(ranked) { navigator.push(Route.Farm(ranked.farm.id)) }
                }
            }
        }
        GlassPanel {
            val loaded = model.snapshot != null
            fun count(value: Int?, noun: String) = value?.let { "${it.grouped()} $noun" }
            if (model.ai != null) {
                ToolLink(Route.Scan, "Deal scan", Icons.Rounded.Search, "The best deals in a category, weighed for you")
                RowDivider()
                ToolLink(Route.Brief, "Market brief", Icons.Rounded.AutoAwesome, "A plan for tonight, fitted to your gold")
                RowDivider()
            }
            val watched = model.watchList.size
            ToolLink(Route.Watch, "Watch list", Icons.Rounded.Visibility, if (watched > 0) "$watched watched" else "Keep an eye on the items you trade")
            RowDivider()
            val set = model.alerts.size
            val met = model.alertsMetCount
            ToolLink(Route.Alerts, "Price alerts", Icons.Outlined.Notifications, when {
                set == 0 -> "Get a notification when a price is met"
                met > 0 -> "$set set · $met at your price"
                else -> "$set set"
            })
            RowDivider()
            ToolLink(Route.Farms, "Farms", Icons.Rounded.Map, count(model.farms.size.takeIf { it > 0 }, "spots to farm"))
            RowDivider()
            // What each profession can make at a profit, once both the recipe list and the prices are in.
            ToolLink(Route.Professions, "Professions", Icons.Rounded.Hardware, when {
                model.recipes == null -> "What each profession can make"
                loaded -> "${craftCount(model.professionSummaries.sumOf { it.inProfit })} in profit"
                else -> null
            })
            RowDivider()
            ToolLink(Route.Flips, "Vendor flips", Icons.Rounded.Paid, count(if (loaded) model.flipRows.size else null, "to flip"))
            RowDivider()
            ToolLink(Route.Resets, "Reset candidates", Icons.Rounded.Autorenew,
                count(if (loaded) model.resetRows(ResetSort.Profit).size else null, "to buy up and relist"))
            RowDivider()
            ToolLink(Route.Rare, "Rare finds", Icons.Rounded.AutoAwesome, count(model.snapshot?.let { Lists.named(it.rare, model.catalog) { row -> row.id }.size }, "listed"))
            RowDivider()
            ToolLink(Route.Writs, "Writs", Icons.Rounded.HistoryEdu, count(model.snapshot?.let { Lists.named(it.writs, model.catalog) { row -> row.id }.size }, "on the market"))
        }
    }
}

@Composable
private fun FarmRankRow(ranked: RankedFarm, onClick: () -> Unit) {
    val farm = ranked.farm
    val perHour = ranked.perHour
    val banner = farmArt(farm.rowArt)
    Box(Modifier.fillMaxWidth().tap(onClick = onClick)) {
        if (banner != null) FarmRowBanner(banner, Modifier.matchParentSize())
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Over a picture the words get a shadow to stay readable.
            val lift = if (banner != null) Shadow(Color.Black.copy(alpha = 0.9f), Offset(0f, 2f), 8f) else null
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                // Many farms share a title like "Raw Gold + Skinning", so the zone leads.
                // A long zone name reaches the faded edge of the picture, so it gets a shadow too.
                Text(farm.displayZone, style = Type.body(FontWeight.SemiBold).copy(shadow = lift), maxLines = 2, overflow = TextOverflow.Ellipsis)
                // With gold on the right, the level moves down here.
                val level = farm.level
                Text(if (perHour != null && level != null) "Level $level+ · ${farm.displayTitle}" else farm.displayTitle,
                    style = Type.footnote(color = Theme.muted).copy(shadow = lift))
            }
            val caption = Type.caption(color = if (banner != null) Theme.cream else Theme.muted).copy(shadow = lift)
            if (perHour != null) {
                Column(horizontalAlignment = Alignment.End) {
                    MoneyText(perHour, short = true, style = Type.title3(FontWeight.Black, Theme.gold).copy(shadow = lift), coinSize = 13.dp)
                    Text("an hour", style = caption)
                }
            } else farm.level?.let { level ->
                Column(horizontalAlignment = Alignment.End) {
                    Text("$level+", style = Type.title3(FontWeight.Black, Theme.gold).copy(shadow = lift))
                    Text("level", style = caption)
                }
            }
        }
    }
}

/**
 * The picture behind a farm's row in a list: what the farm hunts, on the right of the row, fading into
 * the panel towards the farm's name and dimmed under the level number.
 */
@Composable
internal fun FarmRowBanner(picture: ImageBitmap, modifier: Modifier = Modifier,
                           /** How much of the row's width the picture takes, from the right. */ width: Float = 0.64f,
                           /** How far across the picture it starts to show; it is fully there at 0.62. */ fadeFrom: Float = 0.2f) {
    Box(modifier) {
        Image(picture, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(width)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(Brush.horizontalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.5f)))
                    // The left fifth (or more) is never drawn, so whatever the art has there can't tint the row.
                    drawRect(Brush.horizontalGradient(fadeFrom to Color.Transparent, 0.62f to Color.Black), blendMode = BlendMode.DstIn)
                })
    }
}

/** One of the tools: its name, a line about what's in it (or a placeholder while prices load), and a chevron. */
@Composable
private fun ToolLink(route: Route, title: String, icon: ImageVector, detail: String?) {
    val navigator = LocalNavigator.current
    Row(Modifier.fillMaxWidth().tap { navigator.push(route) }.padding(horizontal = 14.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = Theme.gold, modifier = Modifier.width(32.dp).size(24.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = Type.body(FontWeight.SemiBold))
            if (detail != null) Text(detail, style = Type.footnote(color = Theme.muted))
            else SkeletonBar(Modifier.padding(vertical = 3.dp).skeletonShimmer(), width = 84.dp, height = 10.dp)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = Theme.gold, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun FlipsScreen() {
    val model = LocalAppModel.current
    var isShowingInfo by remember { mutableStateOf(false) }
    val rows = model.flipRows
    val sort = model.listPreferences.flipSort
    fun set(sort: FlipSort) { model.listPreferences = model.listPreferences.copy(flipSort = sort) }
    ScreenScaffold("Vendor Flips", showsBack = true, accessory = {
        GlassMenuButton("Flip options", isActive = sort != FlipSort.Profit) { dismiss ->
            MenuAction("About flips", Icons.Outlined.Info) { isShowingInfo = true; dismiss() }
            MenuDivider()
            MenuChoice("Most profit", sort == FlipSort.Profit) { set(FlipSort.Profit); dismiss() }
            MenuChoice("Best per item", sort == FlipSort.Each) { set(FlipSort.Each); dismiss() }
        }
    }) {
        if (sort != FlipSort.Profit) FilterSummary("Sorted by best per item", "Reset") { set(FlipSort.Profit) }
        if (model.isWaitingForPrices) {
            GlassPanel { SkeletonRows(count = 7) }
        } else if (rows.isEmpty()) {
            GlassPanel { PanelNote("No flips right now", "Nothing on the auction house clears your smallest flip profit.") }
        } else {
            PagedPanel(rows, resetKey = sort) { flip ->
                ItemRow(flip.id, details = {
                    PriceLine("Buy ${flip.units} for", flip.cost)
                    PriceLine("Vendor", flip.sell, suffix = "each", short = false)
                }, trailing = { ProfitText(flip.profit) })
            }
        }
    }
    if (isShowingInfo) {
        InfoSheet("About flips", "Buy from the auction house, sell to any vendor. Profit counts every listing under the vendor price.") { isShowingInfo = false }
    }
}

/** Materials cheap enough to buy up and relist higher, resetting the market. */
@Composable
fun ResetsScreen() {
    val model = LocalAppModel.current
    var sort by rememberSaveable { mutableStateOf(ResetSort.Profit) }
    var isShowingInfo by remember { mutableStateOf(false) }
    val sorts = listOf(ResetSort.Profit to "Most profit", ResetSort.Safest to "Least to lose", ResetSort.Cheapest to "Cheapest to start")
    val rows = model.resetRows(sort)
    ScreenScaffold("Resets", showsBack = true, accessory = {
        GlassMenuButton("Reset options", isActive = sort != ResetSort.Profit) { dismiss ->
            MenuAction("About resets", Icons.Outlined.Info) { isShowingInfo = true; dismiss() }
            MenuDivider()
            for ((value, title) in sorts) MenuChoice(title, sort == value) { sort = value; dismiss() }
        }
    }) {
        if (sort != ResetSort.Profit) {
            FilterSummary("Sorted by ${sorts.first { it.first == sort }.second.lowercase()}", "Reset") { sort = ResetSort.Profit }
        }
        if (model.isWaitingForPrices) {
            GlassPanel { SkeletonRows(count = 7) }
        } else if (rows.isEmpty()) {
            GlassPanel {
                PanelNote("No resets right now", "No cloth, herbs, ore or other materials are selling near their vendor price with room to rise.")
            }
        } else {
            PagedPanel(rows, resetKey = sort) { reset ->
                ItemRow(reset.id, details = {
                    PriceLine("Buy ${reset.units.grouped()} for", reset.cost)
                    PriceLine("Relist at", reset.usual, short = false)
                    PriceLine("Vendor floor", reset.floor)
                }, trailing = {
                    ProfitText(reset.profit)
                    // How much of what's listed you'd own: the bigger the share, the more you set the price.
                    Text("${(reset.units.toDouble() / maxOf(reset.qty, 1) * 100).roundToInt()}% of ${reset.qty.grouped()}", style = Type.caption(),
                        maxLines = 1, softWrap = false)
                })
            }
        }
    }
    if (isShowingInfo) {
        InfoSheet("About resets", "Materials like cloth, herbs and ore selling close to their vendor price that usually sell for more. Buy every listing under 80% of the usual price, then relist at the usual price and you set the market. If they don't sell, a vendor still pays back the amount shown.") { isShowingInfo = false }
    }
}

@Composable
fun RareFindsScreen() {
    val model = LocalAppModel.current
    var isShowingInfo by remember { mutableStateOf(false) }
    val filters = listOf(RareFilter.All to "All", RareFilter.Epic to "Epic+", RareFilter.Recipe to "Recipes", RareFilter.New to "New")
    val rows = model.rareRows
    val filter = model.listPreferences.rareFilter
    fun set(filter: RareFilter) { model.listPreferences = model.listPreferences.copy(rareFilter = filter) }
    ScreenScaffold("Rare Finds", showsBack = true, accessory = {
        GlassMenuButton("Rare find options", isActive = filter != RareFilter.All) { dismiss ->
            MenuAction("About rare finds", Icons.Outlined.Info) { isShowingInfo = true; dismiss() }
            MenuDivider()
            for ((value, title) in filters) MenuChoice(if (title == "All") "All rare finds" else title, filter == value) { set(value); dismiss() }
        }
    }) {
        if (filter != RareFilter.All) FilterSummary(filters.first { it.first == filter }.second) { set(RareFilter.All) }
        if (model.isWaitingForPrices) {
            GlassPanel { SkeletonRows(count = 7) }
        } else if (rows.isEmpty()) {
            GlassPanel { PanelNote("Nothing here right now", "Check back after the next snapshot.") }
        } else {
            PagedPanel(rows, resetKey = filter) { find ->
                ItemRow(find.id, details = {
                    Text(find.why, style = Type.caption(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }, trailing = { MoneyText(find.min, short = true, style = Type.subheadline(FontWeight.SemiBold)) })
            }
        }
    }
    if (isShowingInfo) {
        InfoSheet("About rare finds", "Epics and better, scarce rares and recipes, and things that haven't been up in a while.") { isShowingInfo = false }
    }
}

private fun String.titled() = lowercase().split(" ").joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) }

@Composable
fun WritsScreen() {
    val model = LocalAppModel.current
    var isShowingInfo by remember { mutableStateOf(false) }
    val professions = Lists.professions(Lists.named(model.snapshot?.writs ?: emptyList(), model.catalog) { it.id })
    val rows = model.writRows
    val preferences = model.listPreferences
    val all = ListPreferences.allProfessions
    val filtered = preferences.profession != all || preferences.hideBoP
    // Profession and BoP, as a dropdown from the "•••" button opposite Back.
    ScreenScaffold("Writs", showsBack = true, accessory = {
        GlassMenuButton("Writ options", isActive = filtered) { dismiss ->
            MenuAction("About writs", Icons.Outlined.Info) { isShowingInfo = true; dismiss() }
            MenuDivider()
            MenuChoice("All professions", preferences.profession == all) { model.listPreferences = preferences.copy(profession = all); dismiss() }
            for (profession in professions) {
                MenuChoice(profession.titled(), preferences.profession == profession) {
                    model.listPreferences = preferences.copy(profession = profession); dismiss()
                }
            }
            MenuDivider()
            MenuChoice("Show BoP writs", !preferences.hideBoP) { model.listPreferences = preferences.copy(hideBoP = false); dismiss() }
            MenuChoice("Hide BoP writs", preferences.hideBoP) { model.listPreferences = preferences.copy(hideBoP = true); dismiss() }
        }
    }) {
        if (filtered) {
            // What the menu is filtering, with a quick way to clear it.
            val parts = listOfNotNull(if (preferences.profession == all) null else preferences.profession.titled(),
                if (preferences.hideBoP) "BoP hidden" else null)
            FilterSummary(parts.joinToString(" · ")) { model.listPreferences = preferences.copy(profession = all, hideBoP = false) }
        }
        if (model.isWaitingForPrices) {
            GlassPanel { SkeletonRows(count = 7) }
        } else if (rows.isEmpty()) {
            GlassPanel { PanelNote("No writs listed", "None of these writs are on the auction house right now.") }
        } else {
            PagedPanel(rows, resetKey = preferences.profession to preferences.hideBoP) { WritItemRow(it) }
        }
    }
    if (isShowingInfo) {
        InfoSheet("About writs", "Cheapest reputation first: the writ plus the items it asks for. BoP items can't be bought, so you'd craft those yourself.") { isShowingInfo = false }
    }
}

@Composable
private fun WritItemRow(row: WritRow) {
    val writ = row.writ
    val tierColor = when (writ.tier) {
        "J" -> Theme.good
        "E" -> hex(0x5AA8FF)
        "A" -> hex(0xC58BFF)
        else -> Theme.muted
    }
    ItemRow(writ.id, title = if (writ.count > 1) "${writ.count}× ${writ.name}" else writ.name, details = {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(writ.tierName, style = Type.caption(color = tierColor), maxLines = 1)
            Text("· ${writ.professionName}", style = Type.caption(), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PriceLine("Writ", writ.writPrice)
        val itemPrice = writ.itemPrice
        if (writ.bop) Text("BoP · craft it", style = Type.caption())
        else if (itemPrice != null) PriceLine(if (writ.count > 1) "${writ.count}× item" else "Item", itemPrice * writ.count)
        else Text("Item not listed", style = Type.caption())
    }, trailing = {
        val total = writ.total
        if (total != null) {
            MoneyText(total, short = true, style = Type.subheadline(FontWeight.SemiBold))
            PriceLine("", row.costPer100Rep, suffix = "/100 rep")
        } else {
            MoneyText(writ.writPrice, short = true, style = Type.subheadline(FontWeight.SemiBold))
            Text("+ item", style = Type.caption())
        }
    })
}

@Composable
fun SettingsScreen() {
    val model = LocalAppModel.current
    val focus = LocalFocusManager.current
    var discount by remember { mutableStateOf(model.settings.discount.toInt().toString()) }
    var dealProfit by remember { mutableStateOf(CoinAmount.of(model.settings.dealProfit)) }
    var flipProfit by remember { mutableStateOf(CoinAmount.of(model.settings.flipProfit)) }
    var saved by remember { mutableStateOf(false) }
    fun loadFields() {
        val settings = model.settings
        discount = settings.discount.toInt().toString()
        dealProfit = CoinAmount.of(settings.dealProfit)
        flipProfit = CoinAmount.of(settings.flipProfit)
    }
    LaunchedEffect(saved) {
        if (saved) { delay(1_500); saved = false }
    }
    ScreenScaffold("Settings") {
        GlassPanel {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeading("Auction house")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(model.selectedHouse?.let { model.houseList?.displayLabel(it) } ?: model.snapshot?.meta?.displayLabel ?: "Loading…",
                        style = Type.body(FontWeight.SemiBold), modifier = Modifier.weight(1f))
                    if (model.houseList != null) GlassButton("Change") { model.isPickingHouse = true }
                }
                Text("Prices, deals and your watch list follow the market you pick.", style = Type.caption())
            }
        }
        GlassPanel {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SectionHeading("Deals and flips")
                NumberFieldRow("Deal discount", "How far under its usual price a listing must be.", discount, { discount = it.take(5) }) {
                    Text("%", style = Type.body(color = Theme.gold))
                }
                CoinFieldRow("Smallest deal profit", "What reselling must make after the 5% cut.", dealProfit) { dealProfit = it }
                CoinFieldRow("Smallest vendor flip", "What selling to a vendor must make.", flipProfit) { flipProfit = it }
            }
        }
        BurgundyButton(if (saved) "Saved" else "Save") {
            model.settings = DealSettings.parsed(discount, dealProfit.total, flipProfit.total)
            focus.clearFocus()
            loadFields()
            saved = true
        }
        GlassButton("Use Defaults") {
            model.settings = DealSettings()
            loadFields()
        }
        NotificationsPanel()
        model.ai?.let { CloudAnswersPanel(model.cloudPermission, it.hasDeviceModel) }
        if (Ads.IS_ON) MembershipPanel()
        ModelDownloadPanel()
        model.snapshot?.meta?.let { DataPanel(it) }
        GlassPanel {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeading("About")
                Text("Auction House Forever", style = Type.headline())
                Text("Prices come from Blizzard's Game Data API. Not affiliated with Blizzard Entertainment.", style = Type.subheadline(color = Theme.muted))
                LegalLinks()
            }
        }
    }
}

/**
 * Whether price alerts can reach the phone, and the way to change it. The app can ask for permission; after
 * that, and to turn notifications off, the switch is in the phone's Settings, so the button goes there.
 */
@Composable
private fun NotificationsPanel() {
    val model = LocalAppModel.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val permission = model.alertPermission ?: return
    val isOn = permission == AlertPermission.Allowed
    GlassPanel {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeading("Notifications")
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Text("Price alerts", style = Type.body(FontWeight.SemiBold), modifier = Modifier.weight(1f))
                Text(if (isOn) "On" else "Off", style = Type.body(FontWeight.SemiBold, if (isOn) Theme.good else Theme.muted))
            }
            Text(when (permission) {
                AlertPermission.Allowed -> "Your phone tells you when an item reaches the price you set. To turn this off, or change how alerts appear, use the phone's Settings."
                AlertPermission.NotAsked -> "Allow notifications so price alerts can reach you when the app is closed."
                AlertPermission.Denied -> "AH Forever isn't allowed to send notifications, so price alerts only show inside the app. Turn them on in the phone's Settings."
            }, style = Type.footnote(color = Theme.muted))
            GlassButton(when (permission) {
                AlertPermission.NotAsked -> "Turn On Notifications"
                AlertPermission.Allowed -> "Notification Settings"
                AlertPermission.Denied -> "Open Settings"
            }, Modifier.align(Alignment.CenterHorizontally)) {
                if (permission == AlertPermission.NotAsked) scope.launch { model.askToNotify() } else context.openNotificationSettings()
            }
        }
    }
}

@Composable
private fun DataPanel(meta: Snapshot.Meta) {
    val time = remember(meta.updated) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(meta.updatedDate)
    }
    GlassPanel {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeading("Data")
            Text("${meta.label} Auction House, ${meta.region.uppercase()}. Snapshot from $time: ${meta.listings.grouped()} listings, ${meta.itemCount.grouped()} items. ${meta.snapshots ?: 0} hourly snapshots of history.",
                style = Type.subheadline(color = Theme.muted))
        }
    }
}

/** The Terms of Service and Privacy Policy, which live on the website so one copy serves the apps and the site. */
@Composable
fun LegalLinks() {
    val links = LocalUriHandler.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Terms of Service", style = Type.footnote(FontWeight.SemiBold, Theme.gold),
            modifier = Modifier.tap { runCatching { links.openUri("https://forever-ah-scout.web.app/terms.html") } })
        Text("·", style = Type.footnote(color = Theme.muted))
        Text("Privacy Policy", style = Type.footnote(FontWeight.SemiBold, Theme.gold),
            modifier = Modifier.tap { runCatching { links.openUri("https://forever-ah-scout.web.app/privacy.html") } })
    }
}

private fun Context.findActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}

/** The yearly no-ads membership: what it costs, how it renews, and a way to manage or restore it. */
@Composable
private fun MembershipPanel() {
    val membership: Membership = LocalMembership.current ?: return
    val context = LocalContext.current
    val links = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    GlassPanel {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeading("No ads")
            if (membership.isMember) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Verified, null, tint = Theme.good, modifier = Modifier.size(20.dp))
                    Text("You're ad-free", style = Type.body(FontWeight.SemiBold, Theme.good))
                }
                Text(if (membership.willRenew) "Renews each year until you cancel. Thank you for supporting the app."
                else "Ends when the current year is up. Thank you for supporting the app.", style = Type.caption())
                if (membership.isStandIn) {
                    GlassButton("End Stand-In Membership") { membership.endStandInMembership() }
                } else {
                    GlassButton("Manage Membership") { runCatching { links.openUri(Membership.MANAGE_URL) } }
                }
            } else {
                Text("Hide every ad for a year. Prices and tools are the same with or without it.", style = Type.subheadline())
                val price = membership.price
                if (price != null) {
                    BurgundyButton("Go Ad-Free · $price/year") { context.findActivity()?.let { membership.buy(it) } }
                    Text("Renews each year at $price until you cancel. Payment is charged to your Google Play account, and the membership renews unless it's cancelled at least 24 hours before the year ends. Cancel any time in Google Play under Payments and subscriptions.",
                        style = Type.caption2())
                    LegalLinks()
                } else if (membership.hasLoaded) {
                    Text("The membership isn't available right now. Check your connection and try again later.", style = Type.caption())
                } else {
                    SkeletonBar(Modifier.skeletonShimmer(), width = 180.dp, height = 14.dp)
                }
                Text("Restore Purchase", style = Type.footnote(FontWeight.SemiBold, Theme.gold),
                    modifier = Modifier.tap { scope.launch { membership.restore() } })
            }
            membership.problem?.let { Text(it, style = Type.caption(color = Theme.cream)) }
        }
    }
}

/**
 * Offered only when the phone could run the assistant itself after a one-time download and nothing else can
 * answer. The model is several gigabytes, so nothing is fetched until the person asks.
 */
@Composable
private fun ModelDownloadPanel() {
    val model = LocalAppModel.current
    val download = model.modelDownload ?: return
    if (model.ai != null) return
    val scope = rememberCoroutineScope()
    GlassPanel {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeading("Assistant")
            Text("This phone can read plain-language searches and prices by itself, with nothing you type leaving it. It needs a one-time download of Google's on-device model: several gigabytes, kept by Android and shared between apps.",
                style = Type.subheadline())
            if (download.isRunning) {
                val progress = download.progress
                if (progress != null) LinearProgressIndicator({ progress }, Modifier.fillMaxWidth(), color = Theme.gold, trackColor = Color.Black.copy(alpha = 0.35f))
                else LinearProgressIndicator(Modifier.fillMaxWidth(), color = Theme.gold, trackColor = Color.Black.copy(alpha = 0.35f))
                Text("Downloading… You can keep using the app.", style = Type.caption())
            } else {
                GlassButton("Download the Model") {
                    scope.launch { download.run()?.let { model.ai = it } }
                }
            }
            download.problem?.let { Text(it, style = Type.caption(color = Theme.cream)) }
        }
    }
}
