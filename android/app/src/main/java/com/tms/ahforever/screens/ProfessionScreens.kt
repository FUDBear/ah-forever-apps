package com.tms.ahforever.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tms.ahforever.app.LocalAppModel
import com.tms.ahforever.app.LocalNavigator
import com.tms.ahforever.app.Route
import com.tms.ahforever.data.Copper
import com.tms.ahforever.data.Craft
import com.tms.ahforever.data.CraftSort
import com.tms.ahforever.data.CraftState
import com.tms.ahforever.data.Crafts
import com.tms.ahforever.data.MaterialCost
import com.tms.ahforever.data.MaterialSource
import com.tms.ahforever.data.ProfessionSummary
import com.tms.ahforever.design.GlassButton
import com.tms.ahforever.design.FilterSummary
import com.tms.ahforever.design.GlassMenuButton
import com.tms.ahforever.design.GlassPanel
import com.tms.ahforever.design.GoldDivider
import com.tms.ahforever.design.InfoSheet
import com.tms.ahforever.design.ItemIcon
import com.tms.ahforever.design.ItemRow
import com.tms.ahforever.design.MenuAction
import com.tms.ahforever.design.MenuChoice
import com.tms.ahforever.design.MenuDivider
import com.tms.ahforever.design.MoneyText
import com.tms.ahforever.design.PanelNote
import com.tms.ahforever.design.PriceLine
import com.tms.ahforever.design.RowDivider
import com.tms.ahforever.design.ScreenScaffold
import com.tms.ahforever.design.SectionHeading
import com.tms.ahforever.design.SkeletonRows
import com.tms.ahforever.design.Theme
import com.tms.ahforever.design.Type
import com.tms.ahforever.design.grouped
import com.tms.ahforever.design.tap

private const val ABOUT = "What each profession can make, and what is left after buying the materials at this auction house's " +
    "prices and paying the 5% cut. Materials are counted at the cheapest listing, or a vendor's price when a vendor sells them. " +
    "The finished item is only counted at a price it really sells for."

/** "1 craft", "12 crafts". */
internal fun craftCount(count: Int): String = "${count.grouped()} ${if (count == 1) "craft" else "crafts"}"

/** Every profession, with how many of its crafts make money at this house's prices and the best of them. */
@Composable
fun ProfessionsScreen() {
    val model = LocalAppModel.current
    val navigator = LocalNavigator.current
    var isShowingInfo by remember { mutableStateOf(false) }
    ScreenScaffold("Professions", showsBack = true, accessory = {
        GlassMenuButton("Profession options") { dismiss ->
            MenuAction("About professions", Icons.Outlined.Info) { isShowingInfo = true; dismiss() }
        }
    }) {
        if (model.recipes == null) {
            GlassPanel { PanelNote("No recipes yet", "The recipe list didn't load. Check your connection and try again.") }
        } else if (model.isWaitingForPrices) {
            GlassPanel { SkeletonRows(count = 7) }
        } else {
            GlassPanel {
                model.professionSummaries.forEachIndexed { index, summary ->
                    if (index > 0) RowDivider()
                    ProfessionRow(summary) { navigator.push(Route.Profession(summary.id)) }
                }
            }
        }
    }
    if (isShowingInfo) InfoSheet("About professions", ABOUT) { isShowingInfo = false }
}

@Composable
private fun ProfessionRow(summary: ProfessionSummary, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().tap(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(summary.name, style = Type.body(FontWeight.SemiBold))
            Text("${summary.inProfit.grouped()} of ${craftCount(summary.recipes)} in profit", style = Type.footnote(color = Theme.muted))
        }
        val best = summary.best?.profit
        if (best != null) {
            Column(horizontalAlignment = Alignment.End) {
                Signed(best, Type.subheadline(FontWeight.SemiBold))
                Text("best", style = Type.caption())
            }
        } else {
            Text("—", style = Type.subheadline(color = Theme.muted))
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = Theme.gold, modifier = Modifier.size(18.dp))
    }
}

/** "+2g 35s" in green for a gain, "−55s" in red for a loss. */
@Composable
private fun Signed(copper: Copper, style: androidx.compose.ui.text.TextStyle) {
    val color = if (copper < 0) Theme.bad else Theme.good
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        // A loss carries its own minus sign.
        if (copper >= 0) Text("+", style = style.copy(color = color))
        MoneyText(copper, short = true, style = style.copy(color = color))
    }
}

private val SKILLS = listOf(0 to "Any skill level", 225 to "Skill 225 or less", 150 to "Skill 150 or less", 75 to "Skill 75 or less")

/** One profession's crafts at this house's prices: what the materials cost, what the item sells for, and what is left. */
@Composable
fun ProfessionScreen(professionID: Int) {
    val model = LocalAppModel.current
    val book = model.recipes
    val profession = book?.profession(professionID)
    val sort = model.craftSort
    val skill = SKILLS.firstOrNull { it.first == model.craftSkill }?.first ?: 0
    val changed = sort != CraftSort.Profit || skill != 0
    ScreenScaffold(profession?.name ?: "Profession", showsBack = true, accessory = {
        GlassMenuButton("Craft options", isActive = changed) { dismiss ->
            MenuChoice("Most profit", sort == CraftSort.Profit) { model.craftSort = CraftSort.Profit; dismiss() }
            MenuChoice("Best margin", sort == CraftSort.Margin) { model.craftSort = CraftSort.Margin; dismiss() }
            MenuDivider()
            for ((value, title) in SKILLS) {
                MenuChoice(title, skill == value) { model.craftSkill = value; dismiss() }
            }
        }
    }) {
        if (changed) {
            val parts = listOfNotNull(if (sort == CraftSort.Margin) "Sorted by best margin" else null,
                SKILLS.firstOrNull { it.first == skill && skill != 0 }?.second)
            FilterSummary(parts.joinToString(" · "), "Reset") {
                model.craftSort = CraftSort.Profit
                model.craftSkill = 0
            }
        }
        if (book == null || profession == null) {
            GlassPanel { PanelNote("No recipes yet", "The recipe list didn't load. Check your connection and try again.") }
            return@ScreenScaffold
        }
        if (model.isWaitingForPrices) {
            GlassPanel { SkeletonRows(count = 7) }
            return@ScreenScaffold
        }
        val snapshot = model.snapshot
        val priced = remember(book, snapshot, professionID, sort, skill) {
            Crafts.professionCrafts(book, professionID, { snapshot?.items?.get(it) }, maxSkill = if (skill == 0) Int.MAX_VALUE else skill, sort = sort)
        }
        val unpriced = "${priced.unpriced.grouped()} more ${if (priced.unpriced == 1) "isn't" else "aren't"} shown: the finished item has no sale price to trust, or a material isn't for sale."
        if (priced.crafts.isEmpty() && priced.cooldowns.isEmpty()) {
            GlassPanel {
                PanelNote("Nothing to price right now", if (priced.unpriced > 0) unpriced else "No recipes at this skill level.")
            }
            return@ScreenScaffold
        }
        if (priced.crafts.isNotEmpty()) CraftsPanel("Crafts · ${priced.crafts.size.grouped()}", priced.crafts, resetKey = sort to skill)
        if (priced.cooldowns.isNotEmpty()) CraftsPanel("On a cooldown", priced.cooldowns, resetKey = sort to skill)
        // In a panel of its own: the bottom of the page sits over the busiest part of the painted map.
        if (priced.unpriced > 0) GlassPanel { FootNote(unpriced) }
    }
}

/** A titled panel of crafts that shows 80 rows at a time, like the other long lists. */
@Composable
private fun CraftsPanel(title: String, crafts: List<Craft>, resetKey: Any?) {
    val pageSize = 80
    var shown by remember(resetKey) { mutableIntStateOf(pageSize) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassPanel {
            SectionHeading(title, Modifier.padding(horizontal = 14.dp).padding(top = 12.dp))
            crafts.take(shown).forEachIndexed { index, craft ->
                if (index > 0) RowDivider()
                CraftRow(craft)
            }
        }
        if (crafts.size > shown) GlassButton("Show more (${(crafts.size - shown).grouped()} left)") { shown += pageSize }
    }
}

/** "3", or "2.5" for a recipe that makes 2 to 3. */
private fun madeText(made: Double): String = if (made == Math.floor(made)) "${made.toInt()}" else "$made"

/** One craft: the item, the skill it takes, what goes in and comes out, and what is left. Opens the craft's page. */
@Composable
private fun CraftRow(craft: Craft) {
    val model = LocalAppModel.current
    val navigator = LocalNavigator.current
    val recipe = craft.recipe
    val item = model.item(recipe.item)
    Row(
        Modifier.fillMaxWidth().tap { navigator.push(Route.Craft(recipe.id)) }.padding(horizontal = 14.dp, vertical = 9.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ItemIcon(item, size = 42.dp, cornerRadius = 8.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.name, style = Type.subheadline(FontWeight.SemiBold, Theme.qualityName(item.quality)), maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            PriceLine("Skill ${recipe.skill} · materials", craft.cost)
            PriceLine("Sells for", craft.sellEach, suffix = if (craft.made != 1.0) "× ${madeText(craft.made)}" else null)
            recipe.cooldown?.let { Text("Once every ${Crafts.cooldownText(it)}", style = Type.caption(color = Theme.cream)) }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            craft.profit?.let { Signed(it, Type.subheadline(FontWeight.SemiBold)) }
            craft.margin?.let { Text(Crafts.marginText(it), style = Type.caption(), maxLines = 1, softWrap = false) }
        }
    }
}

/** One recipe: what it makes, what each material costs and where to buy it, what is left, and how it is learned. */
@Composable
fun CraftScreen(recipeID: Int) {
    val model = LocalAppModel.current
    val navigator = LocalNavigator.current
    val book = model.recipes
    val recipe = book?.recipe(recipeID)
    if (book == null || recipe == null) {
        ScreenScaffold("Recipe", showsBack = true) {
            GlassPanel { PanelNote("Recipe not found", "This recipe is no longer in the list.") }
        }
        return
    }
    val snapshot = model.snapshot
    val craft = remember(book, snapshot, recipeID) { Crafts.craft(recipe, book) { snapshot?.items?.get(it) } }
    val item = model.item(recipe.item)
    ScreenScaffold("Recipe", showsBack = true) {
        GlassPanel {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // The finished item; its own page has the price history.
                Row(Modifier.fillMaxWidth().tap { navigator.push(Route.Item(recipe.item)) }.semantics(mergeDescendants = true) {},
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ItemIcon(item, size = 56.dp, cornerRadius = 10.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(item.name, style = Type.title3(FontWeight.SemiBold, Theme.qualityName(item.quality)))
                        val makes = if (recipe.makesLeast == 1 && recipe.makesMost == 1) "" else " · makes ${Crafts.makesText(recipe)}"
                        Text("${book.profession(recipe.prof)?.name ?: "Profession"} · skill ${recipe.skill}$makes", style = Type.footnote(color = Theme.muted))
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = Theme.gold, modifier = Modifier.size(18.dp))
                }
                GoldDivider()
                if (model.isWaitingForPrices) {
                    Text("Loading prices…", style = Type.subheadline(color = Theme.muted))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Stat("Materials") { MoneyText(craft.cost, style = Type.subheadline(FontWeight.SemiBold)) }
                        Stat("Sells for") {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                MoneyText(craft.sellEach, style = Type.subheadline(FontWeight.SemiBold))
                                if (craft.sellEach != null && craft.made != 1.0) Text("× ${madeText(craft.made)}", style = Type.subheadline(color = Theme.muted))
                            }
                        }
                        Stat("After the 5% cut") { MoneyText(craft.income, style = Type.subheadline(FontWeight.SemiBold)) }
                        val profit = craft.profit
                        if (profit != null) {
                            val color = if (profit < 0) Theme.bad else Theme.good
                            Stat(if (profit < 0) "Loss" else "Profit") {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                                    if (profit >= 0) Text("+", style = Type.body(FontWeight.Bold, color))
                                    // "Loss" says which way it went, so the amount is shown without a minus.
                                    MoneyText(kotlin.math.abs(profit), style = Type.body(FontWeight.Bold, color), coinSize = 12.dp)
                                }
                            }
                            craft.margin?.let { margin ->
                                Stat("Margin") { Text(Crafts.marginText(margin), style = Type.subheadline(FontWeight.SemiBold, color)) }
                            }
                        }
                    }
                    when (craft.state) {
                        CraftState.NoSale -> Text("No sale price to trust right now.", style = Type.footnote(color = Theme.cream))
                        CraftState.Missing -> Text("A material isn't for sale right now.", style = Type.footnote(color = Theme.cream))
                        CraftState.Priced -> {}
                    }
                }
                recipe.cooldown?.let { Text("Can be made once every ${Crafts.cooldownText(it)}.", style = Type.footnote(color = Theme.cream)) }
            }
        }
        GlassPanel {
            SectionHeading("Materials", Modifier.padding(horizontal = 14.dp).padding(top = 12.dp))
            craft.mats.forEachIndexed { index, material ->
                if (index > 0) RowDivider()
                MaterialRow(material)
            }
        }
        GlassPanel {
            SectionHeading("How you learn it", Modifier.padding(horizontal = 14.dp).padding(top = 12.dp))
            val teaches = recipe.recipe
            if (teaches == null) {
                Text("Taught by a profession trainer.", style = Type.subheadline(), modifier = Modifier.padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 14.dp))
            } else {
                val listed = model.price(teaches)
                ItemRow(teaches, details = {
                    if (listed != null) Text("${listed.quantity.grouped()} up", style = Type.caption())
                    else Text("Not listed right now", style = Type.caption())
                }, trailing = {
                    if (listed != null) MoneyText(listed.min, short = true, style = Type.subheadline(FontWeight.SemiBold))
                })
                Text("The recipe's price isn't counted in the profit.", style = Type.caption(),
                    modifier = Modifier.padding(horizontal = 16.dp).padding(top = 2.dp, bottom = 12.dp))
            }
        }
        GlassPanel { FootNote("Prices move. Materials are counted at the cheapest listing; buying a lot will cost more.") }
    }
}

/** A small centred note that closes a page. */
@Composable
private fun FootNote(text: String) {
    Text(text, style = Type.footnote(color = Theme.muted), textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp))
}

/** One material: how many, what one costs and where it is bought, and the total. Opens the item's page. */
@Composable
private fun MaterialRow(material: MaterialCost) {
    ItemRow(material.id, details = {
        if (material.each != null) {
            PriceLine("${material.count.grouped()} ×", material.each, short = false,
                suffix = if (material.from == MaterialSource.Vendor) "from a vendor" else "on the auction house")
        } else {
            Text("${material.count.grouped()} × · Not for sale right now", style = Type.caption())
        }
    }, trailing = {
        material.total?.let { MoneyText(it, short = true, style = Type.subheadline(FontWeight.SemiBold)) }
    })
}

@Composable
private fun Stat(label: String, value: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Type.subheadline(color = Theme.muted))
        Spacer(Modifier.weight(1f).widthIn(min = 8.dp))
        value()
    }
}
