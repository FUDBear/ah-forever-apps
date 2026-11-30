package com.tms.ahforever.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import com.tms.ahforever.app.AppModel
import com.tms.ahforever.app.LocalAppModel
import com.tms.ahforever.app.LocalNavigator
import com.tms.ahforever.app.Route
import com.tms.ahforever.data.Farm
import com.tms.ahforever.data.FarmCatalog
import com.tms.ahforever.data.FarmEarnings
import com.tms.ahforever.data.MoneyParts
import com.tms.ahforever.data.FarmGrouping
import com.tms.ahforever.data.FarmLoot
import com.tms.ahforever.data.FarmLootRow
import com.tms.ahforever.data.FarmPurpose
import com.tms.ahforever.design.artImage
import com.tms.ahforever.design.FarmArt
import androidx.compose.ui.platform.LocalContext
import com.tms.ahforever.design.Art
import com.tms.ahforever.design.FilterSummary
import com.tms.ahforever.design.GlassMenuButton
import com.tms.ahforever.design.GlassPanel
import com.tms.ahforever.design.GoldDivider
import com.tms.ahforever.design.ItemRow
import com.tms.ahforever.design.MenuChoice
import com.tms.ahforever.design.MoneyText
import com.tms.ahforever.design.PanelNote
import com.tms.ahforever.design.PriceLine
import com.tms.ahforever.design.RowDivider
import com.tms.ahforever.design.ScreenScaffold
import com.tms.ahforever.design.SectionHeading
import com.tms.ahforever.design.Theme
import com.tms.ahforever.design.Type
import com.tms.ahforever.design.tap

@Composable
fun FarmsScreen() {
    val model = LocalAppModel.current
    val navigator = LocalNavigator.current
    var grouping by rememberSaveable { mutableStateOf(FarmGrouping.Zone) }
    val sections = FarmCatalog.sections(model.farms, grouping)
    // Zone, level or profession, from the "•••" button opposite Back.
    ScreenScaffold("Farms", showsBack = true, accessory = {
        GlassMenuButton("Farm options", isActive = grouping != FarmGrouping.Zone) { dismiss ->
            for (choice in FarmGrouping.entries) {
                MenuChoice("By ${choice.title.lowercase()}", grouping == choice) { grouping = choice; dismiss() }
            }
        }
    }) {
        if (grouping != FarmGrouping.Zone) {
            FilterSummary("Grouped by ${grouping.title.lowercase()}", "Reset") { grouping = FarmGrouping.Zone }
        }
        for (section in sections) {
            GlassPanel {
                SectionHeading(section.title, Modifier.padding(horizontal = 14.dp).padding(top = 12.dp))
                section.farms.forEachIndexed { index, farm ->
                    if (index > 0) RowDivider()
                    FarmListRow(farm, grouping) { navigator.push(Route.Farm(farm.id)) }
                }
            }
        }
    }
}

@Composable
private fun FarmListRow(farm: Farm, grouping: FarmGrouping, onClick: () -> Unit) {
    val byZone = grouping == FarmGrouping.Zone
    val primary = if (byZone) farm.displayTitle else farm.displayZone
    // The first detail that doesn't just repeat the row's name.
    val candidates = if (byZone) listOf(farm.displayCategory, farm.mapLabel) else listOf(farm.displayTitle, farm.displayCategory, farm.mapLabel)
    val parts = listOfNotNull(candidates.firstOrNull { !it.equals(primary, ignoreCase = true) }, farm.faction?.substringBefore(" ("))
    val banner = farmArt(farm.rowArt)
    // Over a picture the words get a shadow to stay readable.
    val lift = if (banner != null) Shadow(Color.Black.copy(alpha = 0.9f), Offset(0f, 2f), 8f) else null
    Box(Modifier.fillMaxWidth().tap(onClick = onClick)) {
        // Wider than under "Best farms", so the face sits clear of the level number and the chevron.
        if (banner != null) FarmRowBanner(banner, Modifier.matchParentSize(), width = 0.72f, fadeFrom = 0.3f)
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(primary, style = Type.subheadline(FontWeight.SemiBold).copy(shadow = lift), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (parts.isNotEmpty()) Text(parts.joinToString(" · "), style = Type.caption().copy(shadow = lift), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            farm.levelValue?.let { level ->
                Text("$level+", style = Type.subheadline(FontWeight.Black, Theme.gold).copy(shadow = lift),
                    modifier = Modifier.semantics { contentDescription = "Level $level and up" })
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = Theme.gold, modifier = Modifier.size(16.dp))
        }
    }
}

/** One farm: where it is, in words and rough coordinates, what to kill there and what it drops. */
@Composable
fun FarmScreen(farmID: String) {
    val model = LocalAppModel.current
    val farm = model.farms.firstOrNull { it.id == farmID }
    if (farm == null) {
        ScreenScaffold("Farm", showsBack = true) {
            GlassPanel { PanelNote("Farm not found", "This farm is no longer in the list.") }
        }
        return
    }
    ScreenScaffold(farm.displayZone, showsBack = true) { Details(model, farm) }
}

@Composable
private fun Details(model: AppModel, farm: Farm) {
    val loot = FarmLoot.rows(farm, model.lootIndex)
    val zoneArt = farmArt(farm.zoneArt)
    // Over a picture the title gets a shadow to stay readable.
    val lift = if (zoneArt != null) Shadow(Color.Black.copy(alpha = 0.9f), Offset(0f, 2f), 8f) else null
    GlassPanel {
        // With a picture of the zone, the title starts lower, over the part where the picture fades out.
        Column(Modifier.zoneHeader(zoneArt).padding(horizontal = 16.dp).padding(top = if (zoneArt != null) ZONE_TITLE_OFFSET else 14.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // The farm's title, with a picture of what it hunts beside it when the art kit has one.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(farm.displayTitle, style = Theme.cinzel(22, FontWeight.ExtraBold, Theme.cream).copy(shadow = lift), modifier = Modifier.semantics { heading() })
                    Text(summary(farm), style = Type.footnote(color = if (zoneArt != null) Theme.cream else Theme.muted).copy(shadow = lift))
                }
                val picture = Art.entries.firstOrNull { it.file == farm.mobArtName }?.let { artImage(it) }
                if (picture != null) Image(picture, contentDescription = null, modifier = Modifier.size(120.dp), contentScale = ContentScale.Fit)
            }
            GoldDivider()
            // What the farm is and what it pays out, in a few plain sentences, ending with its best seller today.
            val listed = loot.mapNotNull { row -> row.itemID?.let { model.price(it) }?.let { row.name to it.min } }
            val purpose = FarmPurpose.sentences(farm) + listOfNotNull(FarmPurpose.bestSeller(listed))
            if (purpose.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Subheading("What it's for")
                    Text(purpose.joinToString(" "), style = Type.footnote())
                }
            }
            // The gold-per-hour estimate, what it assumes, and the farm's rare recipe if it has one.
            val dropFile = model.farmDrops
            val drops = dropFile?.farms?.get(farm.id)
            val priceOf: (Int) -> Double? = { FarmEarnings.sellPrice(model.price(it)) }
            val estimate = dropFile?.let { FarmEarnings.perHour(farm, it, priceOf) }
            if (dropFile != null && drops != null && estimate != null && model.snapshot != null) {
                val skins = "Skinning" in farm.professionNames
                val perHour = FarmEarnings.rounded(estimate)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Subheading("Gold per hour")
                    Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("About", style = Type.subheadline())
                        MoneyText(perHour, short = true, style = Type.title3(FontWeight.Black))
                    }
                    Text("An estimate: ${dropFile.killsPerHour.toInt()} kills an hour at today's prices${if (skins) ", skinning included" else ""}. Your pace and luck will differ.",
                        style = Type.caption())
                    // A recipe is quoted at its listing: there may only ever be one for sale.
                    val rare = FarmEarnings.rareFind(drops) { model.price(it)?.min }
                    val rareName = rare?.let { model.catalog[it.item]?.name }
                    val rareMoney = rare?.let { MoneyParts.of(it.price, short = true) }
                    if (rare != null && rareName != null && rareMoney != null) {
                        Text("Not counted: $rareName, about 1 in ${rare.oneIn} kills, ${rareMoney.text()} on the auction house.",
                            style = Type.caption(color = Theme.text))
                    }
                }
            }
            if (farm.professionNames.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (name in farm.professionNames) {
                        Text(name, style = Type.caption(FontWeight.SemiBold, Theme.cream),
                            modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.3f))
                                .border(1.dp, Theme.goldTrim.copy(alpha = 0.35f), CircleShape).padding(horizontal = 9.dp, vertical = 4.dp))
                    }
                }
            }
            Where(farm)
            if (farm.mobs.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Subheading("Mobs")
                    Text(farm.mobs.joinToString(" · ") { it.name }, style = Type.footnote())
                }
            }
            if (loot.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Subheading("Loot")
                    val shape = RoundedCornerShape(14.dp)
                    Column(Modifier.clip(shape).background(Color.Black.copy(alpha = 0.22f)).border(1.dp, Theme.goldTrim.copy(alpha = 0.22f), shape)) {
                        loot.forEachIndexed { index, row ->
                            if (index > 0) RowDivider()
                            LootRow(model, row)
                        }
                    }
                }
            }
            if (drops == null) {
                Text("No gold-per-hour estimate for this farm: a steady pace of kills doesn't describe it.", style = Type.caption(),
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

private val ZONE_HEADER_HEIGHT = 196.dp
/** Where the card's contents start when the zone picture is there. */
private val ZONE_TITLE_OFFSET = 108.dp

/**
 * The land a farm is in, across the top of its card: solid at the top and fading into the card towards the
 * title. The picture itself is a plain, opaque landscape; the fade is drawn here, so it always matches the card.
 */
private fun Modifier.zoneHeader(picture: ImageBitmap?): Modifier = if (picture == null) this else drawBehind {
    // A whole number of pixels, so the picture and the fade over it end on the same row.
    val height = ZONE_HEADER_HEIGHT.toPx().roundToInt().toFloat()
    // Fill the strip, cropping whatever doesn't fit equally from both sides.
    val scale = max(size.width / picture.width, height / picture.height)
    val sourceWidth = min((size.width / scale).roundToInt(), picture.width)
    val sourceHeight = min((height / scale).roundToInt(), picture.height)
    val strip = Size(size.width, height)
    drawIntoCanvas { canvas ->
        canvas.saveLayer(Rect(Offset.Zero, strip), Paint())
        drawImage(picture, IntOffset((picture.width - sourceWidth) / 2, (picture.height - sourceHeight) / 2), IntSize(sourceWidth, sourceHeight),
            IntOffset.Zero, IntSize(size.width.roundToInt(), height.roundToInt()), filterQuality = FilterQuality.High)
        // Darker towards the title, so the words stay readable over a bright picture.
        drawRect(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.45f), endY = height), size = strip)
        drawRect(Brush.verticalGradient(0.45f to Color.Black, 1f to Color.Transparent, endY = height), size = strip, blendMode = BlendMode.DstIn)
        canvas.restore()
    }
}

/** Each spot's rough coordinates and the guide's words for it, then any gathering route as coordinates. */
@Composable
private fun Where(farm: Farm) {
    val places = farm.places
    val routes = farm.routeLines
    if (places.isEmpty() && routes.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Subheading("Where")
        places.forEachIndexed { index, place ->
            Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (places.size > 1) Text("${index + 1}.", style = Type.footnote(FontWeight.SemiBold, Theme.gold))
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    place.coordinatesLabel?.let { Text(it, style = Type.subheadline(FontWeight.SemiBold, Theme.gold)) }
                    if (place.desc.isNotEmpty()) Text(place.desc, style = Type.footnote())
                }
            }
        }
        for (route in routes) {
            Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(route.title, style = Type.subheadline(FontWeight.SemiBold, Theme.gold))
                Text(route.path, style = Type.footnote())
            }
        }
        if (places.any { it.coordinates != null } || routes.isNotEmpty()) {
            Text("Coordinates are approximate. They are the zone's own map coordinates, as shown in game.", style = Type.caption())
        }
    }
}

private fun summary(farm: Farm): String {
    val parts = mutableListOf(farm.displayZone)
    farm.levelValue?.let { parts.add("Lvl $it+") }
    farm.faction?.substringBefore(" (")?.let { parts.add(it) }
    return parts.joinToString(" · ")
}

@Composable
private fun LootRow(model: AppModel, row: FarmLootRow) {
    val id = row.itemID
    val vendor = row.vendor
    if (id != null) {
        val price = model.price(id)
        ItemRow(id, details = {
            if (vendor != null) PriceLine("Vendor", vendor, short = false)
        }, trailing = {
            if (price != null) MoneyText(price.min, short = true, style = Type.subheadline(FontWeight.SemiBold))
            else Text("Not listed", style = Type.caption())
        })
    } else {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(row.name, style = Type.subheadline(), modifier = Modifier.weight(1f))
            if (vendor != null) PriceLine("Vendor", vendor, short = false)
        }
    }
}

@Composable
private fun Subheading(title: String) {
    Text(title.uppercase(), style = Theme.cinzel(13, tracking = 1.sp), modifier = Modifier.semantics { heading() })
}

/** A farm picture by its file name, once it has been downloaded. The page is redrawn when it arrives. */
@Composable
internal fun farmArt(name: String?): ImageBitmap? {
    val context = LocalContext.current.applicationContext
    return FarmArt.image(context, name, LocalAppModel.current.farmArtFolder)
}
