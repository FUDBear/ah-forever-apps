package com.tms.ahforever.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tms.ahforever.data.ArmorSlot
import com.tms.ahforever.data.AuctionFilter
import com.tms.ahforever.data.ItemCategory
import com.tms.ahforever.design.BurgundyButton
import com.tms.ahforever.design.ChipRow
import com.tms.ahforever.design.Feel
import com.tms.ahforever.design.FieldBox
import com.tms.ahforever.design.GlassButton
import com.tms.ahforever.design.GlassPanel
import com.tms.ahforever.design.NumberInput
import com.tms.ahforever.design.RowDivider
import com.tms.ahforever.design.SheetScaffold
import com.tms.ahforever.design.Theme
import com.tms.ahforever.design.Type
import com.tms.ahforever.design.tap

/** Browsing by category: the auction house's list of item types, each opening to its subtypes. */
@Composable
fun CategorySheet(filter: AuctionFilter, onChange: (AuctionFilter) -> Unit, onDismiss: () -> Unit) {
    var expanded by remember { mutableStateOf(filter.category) }
    fun choose(category: String?, sub: String? = null) {
        onChange(filter.choose(category, sub))
        onDismiss()
    }
    SheetScaffold("Browse", onDismiss) {
        GlassPanel {
            CategoryRow("All categories", selected = filter.category == null, indent = false) { choose(null) }
        }
        for (category in ItemCategory.all) {
            GlassPanel {
                val open = expanded == category.name
                Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    .tap(Feel.Selection) { expanded = if (open) null else category.name }
                    .padding(horizontal = 16.dp).semantics { heading() },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(category.name, style = Theme.cinzel(16, color = if (filter.category == category.name) Theme.gold else Theme.text))
                    Icon(if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, tint = Theme.gold, modifier = Modifier.size(18.dp))
                }
                if (open) {
                    RowDivider()
                    CategoryRow("All ${category.name}", filter.category == category.name && filter.sub == null) { choose(category.name) }
                    for (sub in category.subs) {
                        RowDivider()
                        CategoryRow(sub.name, filter.category == category.name && filter.sub == sub.id) { choose(category.name, sub.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryRow(title: String, selected: Boolean, indent: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).tap(Feel.Selection, onClick = onClick)
        .padding(start = if (indent) 28.dp else 16.dp, end = 16.dp).semantics { this.selected = selected },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, style = Type.body(if (selected) FontWeight.SemiBold else FontWeight.Normal, if (selected) Theme.gold else Theme.text))
        if (selected) Icon(Icons.Rounded.Check, null, tint = Theme.gold, modifier = Modifier.size(16.dp))
    }
}

/** Level range, rarity, armor slot and whether to include items that aren't up for sale. */
@Composable
fun FiltersSheet(filter: AuctionFilter, onChange: (AuctionFilter) -> Unit, onDismiss: () -> Unit) {
    var minText by remember { mutableStateOf(filter.minLevel?.toString() ?: "") }
    var maxText by remember { mutableStateOf(filter.maxLevel?.toString() ?: "") }
    SheetScaffold("Filters", onDismiss) {
        Section("Level", "The level needed to use it") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FieldBox {
                    NumberInput(minText, { minText = it.filter(Char::isDigit).take(2); onChange(filter.copy(minLevel = level(minText))) },
                        "Min level", 44.dp, align = TextAlign.Center, placeholder = "Min")
                }
                Text("to", style = Type.body(color = Theme.muted))
                FieldBox {
                    NumberInput(maxText, { maxText = it.filter(Char::isDigit).take(2); onChange(filter.copy(maxLevel = level(maxText))) },
                        "Max level", 44.dp, align = TextAlign.Center, placeholder = "Max")
                }
            }
        }
        Section("Rarity", "This rarity or better") {
            ChipRow(listOf<Pair<Int?, String>>(null to "All") + AuctionFilter.qualityNames.mapIndexed { index, name -> index to name },
                filter.minQuality) { onChange(filter.copy(minQuality = it)) }
        }
        if (filter.categoryValue?.hasSlots == true) {
            Section("Slot", "Where it's worn") {
                ChipRow(listOf<Pair<ArmorSlot?, String>>(null to "Any") + ArmorSlot.entries.map { it to it.title }, filter.slot) {
                    onChange(filter.copy(slot = it))
                }
            }
        }
        Section("Show", "Items seen before still have their price history") {
            ChipRow(listOf(true to "Up for sale now", false to "Every item seen"), filter.listedOnly) { onChange(filter.copy(listedOnly = it)) }
        }
        BurgundyButton("Done", onClick = onDismiss)
        GlassButton("Reset Filters") {
            onChange(filter.copy(minLevel = null, maxLevel = null, minQuality = null, slot = null, maxPrice = null, listedOnly = true))
            minText = ""
            maxText = ""
        }
    }
}

/** A typed level, kept to 1–60; blank means no limit. */
private fun level(text: String): Int? = text.trim().toIntOrNull()?.coerceIn(1, AuctionFilter.maxLevel)

@Composable
private fun Section(title: String, note: String, content: @Composable ColumnScope.() -> Unit) {
    GlassPanel {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title.uppercase(), style = Theme.cinzel(14, tracking = 1.sp), modifier = Modifier.semantics { heading() })
                Text(note, style = Type.caption())
            }
            content()
        }
    }
}
