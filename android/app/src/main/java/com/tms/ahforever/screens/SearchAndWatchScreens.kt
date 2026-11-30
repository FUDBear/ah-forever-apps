package com.tms.ahforever.screens

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tms.ahforever.app.openNotificationSettings
import com.tms.ahforever.app.AppModel
import com.tms.ahforever.app.LocalAppModel
import com.tms.ahforever.data.AISource
import com.tms.ahforever.data.AlertPermission
import com.tms.ahforever.data.AlertRow
import com.tms.ahforever.data.AskSearch
import com.tms.ahforever.data.AuctionFilter
import com.tms.ahforever.data.MarketAI
import com.tms.ahforever.data.MarketAIError
import com.tms.ahforever.data.SearchHit
import com.tms.ahforever.data.WatchRow
import com.tms.ahforever.design.AIFailure
import com.tms.ahforever.design.AISourceTag
import com.tms.ahforever.design.BurgundyButton
import com.tms.ahforever.design.BuyBadge
import com.tms.ahforever.design.Feel
import com.tms.ahforever.design.FilterSummary
import com.tms.ahforever.design.GlassButton
import com.tms.ahforever.design.GlassPanel
import com.tms.ahforever.design.ItemRow
import com.tms.ahforever.design.MenuChoice
import com.tms.ahforever.design.MoneyText
import com.tms.ahforever.design.PagedPanel
import com.tms.ahforever.design.PanelNote
import com.tms.ahforever.design.PriceLine
import com.tms.ahforever.design.RowDivider
import com.tms.ahforever.design.ScreenScaffold
import com.tms.ahforever.design.SectionHeading
import com.tms.ahforever.design.SkeletonRows
import com.tms.ahforever.design.Theme
import com.tms.ahforever.design.Type
import com.tms.ahforever.design.grouped
import com.tms.ahforever.design.hex
import com.tms.ahforever.design.rememberHaptics
import com.tms.ahforever.design.tap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A question the assistant turned into a search, shown above the results it produced. */
private data class Asked(val question: String, val filter: AuctionFilter, val source: AISource?) {
    /** Still the search on screen; re-sorting the results doesn't count as changing it. */
    fun matches(current: AuctionFilter) = filter.copy(sort = current.sort, descending = current.descending) == current
}

private val askExamples = listOf("Green cloth chest under level 30", "Blue swords under 5 gold", "Bags, cheapest first")

/** Search like the in-game auction house: a name, a category to browse, and filters. Opens from Auctions. */
@Composable
fun SearchScreen() {
    val model = LocalAppModel.current
    val haptics = rememberHaptics()
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val field = remember { FocusRequester() }
    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var searched by remember { mutableStateOf<AuctionFilter?>(null) }
    var isBrowsing by remember { mutableStateOf(false) }
    var isFiltering by remember { mutableStateOf(false) }
    var isAsking by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf<Asked?>(null) }
    // Why the last request got no search: its heading and what to try.
    var askError by remember { mutableStateOf<Pair<String, String>?>(null) }
    val filter = model.searchFilter
    val ai = model.ai

    /** Keeps the typed name as a recent search once it has found something. */
    fun rememberIfFound() {
        if (searched?.text == model.searchFilter.text && hits.isNotEmpty()) {
            model.recentSearches = model.recentSearches.add(model.searchFilter.text)
        }
    }

    /** Hands a plain-language request to the assistant and shows the search it worked out. */
    fun ask(text: String) {
        val engine = ai ?: return
        if (isAsking) return
        val question = text.trim()
        if (question.length < 3) {
            field.requestFocus()
            return
        }
        focus.clearFocus()
        isAsking = true
        askError = null
        val knows = AskSearch.nameChecker(model.catalog)
        scope.launch {
            try {
                val result = AskSearch.ask(question, knows, engine)
                model.searchFilter = result.filter
                asked = Asked(question, result.filter, result.source)
                haptics(Feel.Selection)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                askError = if (error is MarketAIError) "Not sure what you meant" to "Try wording it another way, or use the category and filters."
                else "Couldn't ask just now" to AIFailure.message(error)
            } finally {
                isAsking = false
            }
        }
    }

    // Opening a result or going back counts as having searched for it.
    val remember by rememberUpdatedState(::rememberIfFound)
    DisposableEffect(Unit) { onDispose { remember() } }
    LaunchedEffect(Unit) {
        // Ready to type as soon as the page opens, unless there's already a search to look at.
        if (!model.searchFilter.canSearch) {
            delay(400)
            runCatching { field.requestFocus() }
        }
    }
    LaunchedEffect(filter, model.catalog.size, model.snapshot?.meta?.updated) {
        delay(150)
        val catalog = model.catalog
        val prices = model.snapshot?.items ?: emptyMap()
        hits = withContext(Dispatchers.Default) { filter.results(catalog, prices) }
        searched = filter
    }

    ScreenScaffold("Search", showsBack = true) {
        SearchField(model, filter.text, isAsking, field, onAsk = { ask(filter.text) }, onClear = {
            rememberIfFound()
            model.searchFilter = model.searchFilter.copy(text = "")
            field.requestFocus()
        })
        // Category and Filters, like the auction house's browse list and its level and rarity boxes.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterCapsule(Icons.Rounded.GridView, categoryTitle(filter), filter.category != null, Modifier.weight(1f)) { isBrowsing = true }
            FilterCapsule(Icons.Rounded.Tune, if (filter.extraCount > 0) "Filters · ${filter.extraCount}" else "Filters", filter.extraCount > 0) {
                isFiltering = true
            }
        }

        // What the assistant understood, or why it couldn't. While it works, the sparkle in the search field
        // spins and the rest of the page stays as it is.
        val current = asked
        if (current != null && !isAsking && current.matches(filter)) {
            GlassPanel {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.AutoAwesome, null, tint = Theme.gold, modifier = Modifier.size(18.dp))
                        Text("“${current.question}”", style = Type.subheadline(FontWeight.SemiBold), maxLines = 2,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("Clear", style = Type.subheadline(FontWeight.SemiBold, Theme.gold), modifier = Modifier.tap {
                            asked = null
                            model.searchFilter = AuctionFilter()
                        })
                    }
                    Text(AskSearch.summary(current.filter), style = Type.footnote(color = Theme.muted))
                    AISourceTag(current.source)
                }
            }
        } else {
            val problem = askError
            if (problem != null && !isAsking) GlassPanel { PanelNote(problem.first, problem.second) }
            filter.maxPrice?.let { limit ->
                FilterSummary("${MarketAI.money(limit)} or less each") { model.searchFilter = model.searchFilter.copy(maxPrice = null) }
            }
        }

        if (!filter.canSearch) {
            Recents(model, ai != null, isAsking, onAsk = ::ask, onPick = {
                focus.clearFocus()
                model.searchFilter = model.searchFilter.copy(text = it)
            })
        } else if (hits.isEmpty()) {
            if (searched != filter || model.catalog.isEmpty()) {
                // Still searching (or item names still loading on a slow connection).
                GlassPanel { SkeletonRows(count = 6) }
            } else {
                GlassPanel {
                    PanelNote("No matches", if (filter.listedOnly) "Nothing up for sale matches. Filters can include items seen before but not listed now."
                    else "No item matches these filters.")
                }
                // A sentence typed into the name box finds nothing by name; offer to read it as a request.
                if (ai != null && asked?.matches(filter) != true && filter.trimmedText.contains(" ")) {
                    BurgundyButton(if (isAsking) "Working It Out…" else "Ask for This Instead", enabled = !isAsking, icon = Icons.Rounded.AutoAwesome) {
                        ask(filter.text)
                    }
                }
            }
        } else {
            ResultsHeader(model, filter, hits.size)
            PagedPanel(hits, resetKey = searched) { hit ->
                val price = model.price(hit.id)
                val level = model.catalog[hit.id]?.requiredLevel ?: 0
                ItemRow(hit.id, details = {
                    Text(listOfNotNull(if (level > 0) "Level $level" else null,
                        price?.let { "${it.quantity.grouped()} up" } ?: "Not listed right now").joinToString(" · "), style = Type.caption())
                }, trailing = {
                    if (price != null) MoneyText(price.min, short = true, style = Type.subheadline(FontWeight.SemiBold))
                })
            }
        }
    }

    if (isBrowsing) CategorySheet(filter, { model.searchFilter = it }) { isBrowsing = false }
    if (isFiltering) FiltersSheet(filter, { model.searchFilter = it }) { isFiltering = false }
}

private fun categoryTitle(filter: AuctionFilter): String {
    val category = filter.categoryValue ?: return "All categories"
    var title = category.sub(filter.sub)?.name ?: category.name
    filter.slot?.let { title += " · ${it.title}" }
    return title
}

@Composable
private fun SearchField(model: AppModel, text: String, isAsking: Boolean, field: FocusRequester, onAsk: () -> Unit, onClear: () -> Unit) {
    val hasAI = model.ai != null
    val focus = LocalFocusManager.current
    Row(
        Modifier.fillMaxWidth().height(46.dp).clip(CircleShape).background(Theme.shade.copy(alpha = 0.82f))
            .border(1.dp, Theme.goldTrim.copy(alpha = 0.45f), CircleShape)
            .padding(start = 14.dp, end = if (hasAI) 6.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.Search, null, tint = Theme.gold, modifier = Modifier.size(20.dp))
        BasicTextField(
            value = text,
            onValueChange = { model.searchFilter = model.searchFilter.copy(text = it) },
            singleLine = true,
            textStyle = Type.body(),
            cursorBrush = SolidColor(Theme.gold),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                model.recentSearches = model.recentSearches.add(text)
                focus.clearFocus()
            }),
            modifier = Modifier.weight(1f).focusRequester(field),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) {
                        Text(if (hasAI) "Search, or ask in plain words" else "Search items", style = Type.body(color = Theme.muted.copy(alpha = 0.6f)),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    inner()
                }
            },
        )
        if (text.isNotEmpty()) {
            Icon(Icons.Rounded.Cancel, null, tint = Theme.muted, modifier = Modifier.size(20.dp).clip(CircleShape).tap(onClick = onClear)
                .semantics { contentDescription = "Clear search" })
        }
        if (hasAI) {
            Box(Modifier.size(34.dp).clip(CircleShape).tap(enabled = !isAsking, onClick = onAsk)
                .semantics { contentDescription = if (isAsking) "Working out what you're after" else "Ask in plain words" },
                contentAlignment = Alignment.Center) {
                if (isAsking) CircularProgressIndicator(Modifier.size(18.dp), color = Theme.gold, strokeWidth = 2.dp)
                else Icon(Icons.Rounded.AutoAwesome, null, tint = Theme.gold, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** A capsule button for the filter bar, gold when a filter is on. */
@Composable
private fun FilterCapsule(icon: ImageVector, title: String, isActive: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val color = if (isActive) Theme.gold else Theme.text
    Row(
        modifier.height(44.dp).clip(CircleShape).background(Theme.shade.copy(alpha = 0.82f))
            .border(1.2.dp, Theme.goldTrim.copy(alpha = if (isActive) 0.9f else 0.4f), CircleShape)
            .tap(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        Text(title, style = Type.subheadline(FontWeight.SemiBold, color), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false))
        Icon(Icons.Rounded.KeyboardArrowDown, null, tint = color, modifier = Modifier.size(14.dp))
    }
}

/** A few requests to try, the last few searches, and the hint shown until there are some. */
@Composable
private fun Recents(model: AppModel, hasAI: Boolean, isAsking: Boolean, onAsk: (String) -> Unit, onPick: (String) -> Unit) {
    if (hasAI) {
        GlassPanel {
            SectionHeading("Ask in plain words", Modifier.padding(horizontal = 14.dp).padding(top = 12.dp))
            askExamples.forEachIndexed { index, example ->
                if (index > 0) RowDivider()
                LinkRow(Icons.Rounded.AutoAwesome, example, "Ask for $example", Modifier.tap(enabled = !isAsking) { onAsk(example) })
            }
            Text("Type what you're after and tap the sparkle. Short requests are read on your phone when it can.",
                style = Type.caption(), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp))
        }
    }
    val terms = model.recentSearches.terms
    if (terms.isEmpty()) {
        GlassPanel {
            PanelNote("Find any item", "Type at least two letters, or pick a category to browse it like the auction house. Filters narrow it by level, rarity and slot.")
        }
    } else {
        GlassPanel {
            SectionHeading("Recent searches", Modifier.padding(horizontal = 14.dp).padding(top = 12.dp))
            terms.forEachIndexed { index, term ->
                if (index > 0) RowDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LinkRow(Icons.Rounded.History, term, "Search for $term", Modifier.weight(1f).tap { onPick(term) })
                    Box(Modifier.size(48.dp).tap { model.recentSearches = model.recentSearches.remove(term) }
                        .semantics { contentDescription = "Remove $term from recent searches" }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Close, null, tint = Theme.muted, modifier = Modifier.size(16.dp))
                    }
                }
            }
            RowDivider()
            Text("Clear recent searches", style = Type.footnote(FontWeight.SemiBold, Theme.gold), textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().tap { model.recentSearches = model.recentSearches.clear() }.padding(vertical = 14.dp))
        }
    }
}

@Composable
private fun LinkRow(icon: ImageVector, text: String, label: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).padding(horizontal = 14.dp).semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = Theme.gold, modifier = Modifier.size(20.dp))
        Text(text, style = Type.body(), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ResultsHeader(model: AppModel, filter: AuctionFilter, count: Int) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${count.grouped()} ${if (count == 1) "item" else "items"}", style = Type.footnote(FontWeight.Medium, Theme.onParchment),
            modifier = Modifier.weight(1f))
        Box {
            Row(Modifier.clip(RoundedCornerShape(8.dp)).tap { open = true }.padding(4.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Rounded.SwapVert, null, tint = Theme.burgundyDark, modifier = Modifier.size(16.dp))
                Text("Sort: ${filter.sort.title}", style = Type.footnote(FontWeight.SemiBold, Theme.burgundyDark))
            }
            DropdownMenu(open, { open = false }, containerColor = hex(0x2B1C10), shape = RoundedCornerShape(14.dp)) {
                for (sort in AuctionFilter.Sort.entries) {
                    MenuChoice(sort.title, sort == filter.sort) {
                        model.searchFilter = model.searchFilter.copy(sort = sort)
                        open = false
                    }
                }
            }
        }
        if (filter.sort != AuctionFilter.Sort.Relevance) {
            Icon(if (filter.descending) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward, null, tint = Theme.burgundyDark,
                modifier = Modifier.size(28.dp).clip(CircleShape)
                    .tap(Feel.Selection) { model.searchFilter = model.searchFilter.copy(descending = !filter.descending) }
                    .padding(5.dp).semantics { contentDescription = if (filter.descending) "Highest first" else "Lowest first" })
        }
    }
}

@Composable
fun WatchScreen() {
    val model = LocalAppModel.current
    val rows = model.watchRows
    ScreenScaffold("Watch List", showsBack = true, intro = "Items you're keeping an eye on. They also sit at the top of Auctions.") {
        if (rows.isEmpty()) {
            GlassPanel { PanelNote("Nothing watched yet", "Search for an item on Auctions, open it, and add it to your watch list.") }
        } else {
            PagedPanel(rows) { WatchItemRow(it) }
        }
    }
}

/** One watched item and what it's listed at now. Used on the Watch List page and at the top of Auctions. */
@Composable
fun WatchItemRow(row: WatchRow) {
    val price = row.price
    ItemRow(row.id, details = {
        Text(price?.let { "${it.quantity.grouped()} up" } ?: "Not listed right now", style = Type.caption())
    }, trailing = {
        if (price != null) MoneyText(price.min, short = true, style = Type.subheadline(FontWeight.SemiBold))
        else Text("—", style = Type.subheadline(color = Theme.muted))
    })
}

/** The prices you've asked to be told about. A phone notification goes out when one is met. */
@Composable
fun AlertsScreen() {
    val model = LocalAppModel.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rows = model.alertRows
    LaunchedEffect(Unit) { model.recheckPermission() }
    ScreenScaffold("Price Alerts", showsBack = true, intro = "Your phone tells you when an item is listed at or under the price you set.") {
        if (rows.isEmpty()) {
            GlassPanel { PanelNote("No price alerts yet", "Open any item and set a price alert. That also adds the item to your watch list.") }
        } else {
            // Without permission the alerts can't reach the phone, so say so and offer the way to fix it.
            if (model.alertPermission != null && model.alertPermission != AlertPermission.Allowed) {
                val denied = model.alertPermission == AlertPermission.Denied
                GlassPanel {
                    PanelNote("Notifications are off",
                        if (denied) "AH Forever isn't allowed to send notifications, so these alerts only show here. Turn them on in the phone's Settings."
                        else "Allow notifications so these alerts can reach you when the app is closed.")
                    GlassButton(if (denied) "Open Settings" else "Turn On Notifications", Modifier.align(Alignment.CenterHorizontally).padding(bottom = 14.dp)) {
                        if (denied) {
                            context.openNotificationSettings()
                        } else {
                            scope.launch { model.askToNotify() }
                        }
                    }
                }
            }
            PagedPanel(rows) { AlertItemRow(it) }
        }
    }
}

/** One price alert: the price asked for, what the item is listed at now, and a Buy badge once it's met. */
@Composable
private fun AlertItemRow(row: AlertRow) {
    val price = row.price
    ItemRow(row.id, details = {
        PriceLine("Alert at", row.alert.price, short = false)
        Text(price?.let { "${it.quantity.grouped()} up" } ?: "Not listed right now", style = Type.caption())
    }, trailing = {
        if (row.isMet) BuyBadge()
        if (price != null) MoneyText(price.min, short = true, style = Type.subheadline(FontWeight.SemiBold, if (row.isMet) Theme.good else Theme.text))
        else Text("—", style = Type.subheadline(color = Theme.muted))
    })
}
