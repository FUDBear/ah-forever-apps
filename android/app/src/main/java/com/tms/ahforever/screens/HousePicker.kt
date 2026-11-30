package com.tms.ahforever.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tms.ahforever.app.LocalAppModel
import com.tms.ahforever.design.Feel
import com.tms.ahforever.design.GlassPanel
import com.tms.ahforever.design.PanelNote
import com.tms.ahforever.design.SheetScaffold
import com.tms.ahforever.design.Theme
import com.tms.ahforever.design.Type
import com.tms.ahforever.design.grouped
import com.tms.ahforever.design.tap
import java.util.Locale

/** Choosing which market to follow: a region, a ruleset, then Alliance, Horde or the neutral Blackwater house. */
@Composable
fun HousePickerSheet() {
    val model = LocalAppModel.current
    var region by remember { mutableStateOf<String?>(null) }
    // The first time, nothing is chosen for the user: they pick their region, then their house.
    val setup = model.needsHouseChoice
    val list = model.houseList
    val manyRegions = (list?.availableRegions?.size ?: 0) > 1
    val shown = region ?: if (setup && manyRegions) null else list?.startingRegion(model.selectedHouse, Locale.getDefault())
    // Nothing works without a house, so the sheet can't be put away until one is picked.
    SheetScaffold("Your Market", onDismiss = { model.isPickingHouse = false }, canDismiss = !setup) {
        Text(
            when {
                setup && manyRegions && shown == null -> "First, where do you play? Each region has its own auction houses and prices."
                setup -> "Now pick the auction house you trade on: each ruleset has one for each faction, plus the neutral Blackwater house."
                else -> "Every region and ruleset has its own auction houses: one for each faction, plus the neutral Blackwater house. Pick the one you trade on."
            },
            style = Type.footnote(FontWeight.Medium, Theme.onParchment), textAlign = TextAlign.Center,
        )
        if (list != null && list.houses.isNotEmpty()) {
            if (manyRegions) {
                GlassPanel {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("REGION", style = Theme.cinzel(15, tracking = 1.sp), modifier = Modifier.semantics { heading() })
                        for (pair in list.availableRegions.chunked(2)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (r in pair) Choice(r.short, r.name, r.key == shown, r.name) { region = r.key }
                                if (pair.size == 1) Column(Modifier.weight(1f)) {}
                            }
                        }
                    }
                }
            }
            if (shown != null) {
                for (ruleset in list.rulesets) {
                    val houses = list.houses(ruleset, shown)
                    if (houses.isEmpty()) continue
                    GlassPanel {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                                Text(ruleset.name.uppercase(), style = Theme.cinzel(15, tracking = 1.sp), modifier = Modifier.semantics { heading() })
                                if (!ruleset.confirmed) Text("best guess", style = Type.caption())
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (house in houses) {
                                    val detail = if (house.faction == "Blackwater") "neutral" else house.listings?.let { "${it.grouped()} listed" } ?: " "
                                    Choice(house.faction, detail, house.key == model.selectedHouse?.key, list.displayLabel(house)) {
                                        model.selectHouse(house.key)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (shown != null && list.hasUnconfirmedRulesets) {
                Text("Blizzard's data doesn't say which market belongs to which ruleset, so the names marked “best guess” may change once they're checked against prices in game.",
                    style = Type.caption(color = Theme.onParchment), textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp))
            }
            if (setup) Text("You can change this later in Settings.", style = Type.caption(color = Theme.onParchment))
        } else {
            GlassPanel {
                PanelNote("One market for now", "The server lists a single auction house. Others appear here once it builds them.")
            }
        }
    }
}

/** One region or house to pick, burgundy when it's the chosen one. */
@Composable
private fun RowScope.Choice(title: String, detail: String, selected: Boolean, label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.weight(1f).defaultMinSize(minHeight = 54.dp).clip(shape)
            .background(if (selected) Theme.burgundy else Color.Black.copy(alpha = 0.35f))
            .border(1.dp, Theme.goldTrim.copy(alpha = if (selected) 1f else 0.3f), shape)
            .tap(Feel.Selection, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label; this.selected = selected }
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Text(title, style = Type.subheadline(FontWeight.SemiBold, if (selected) Theme.cream else Theme.text), maxLines = 1)
        Text(detail, style = Type.caption2(color = if (selected) Theme.cream.copy(alpha = 0.85f) else Theme.muted), maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}
