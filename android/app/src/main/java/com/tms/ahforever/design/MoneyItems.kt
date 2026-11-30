package com.tms.ahforever.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.tms.ahforever.app.LocalAppModel
import com.tms.ahforever.app.LocalNavigator
import com.tms.ahforever.app.Route
import com.tms.ahforever.data.CatalogItem
import com.tms.ahforever.data.CoinAmount
import com.tms.ahforever.data.Copper
import com.tms.ahforever.data.ItemID
import com.tms.ahforever.data.MoneyParts

enum class CoinKind(val colors: List<Color>) {
    Gold(listOf(hex(0xFFF3B0), hex(0xE2B33C), hex(0x8A6216))),
    Silver(listOf(Color.White, hex(0xB9C0C8), hex(0x5D646C))),
    Copper(listOf(hex(0xFFD2B0), hex(0xC0703A), hex(0x6A3412))),
}

/** A shaded disc: the gold, silver or copper coin after a number. */
@Composable
fun Coin(kind: CoinKind, size: Dp = 11.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val radius = this.size.minDimension / 2
        drawCircle(
            Brush.radialGradient(0f to kind.colors[0], 0.55f to kind.colors[1], 1f to kind.colors[2],
                center = Offset(this.size.width * 0.35f, this.size.height * 0.35f), radius = this.size.width * 0.75f),
            radius,
        )
        drawCircle(Color.Black.copy(alpha = 0.45f), radius - 0.375.dp.toPx(), style = Stroke(0.75.dp.toPx()))
    }
}

/** A price as numbers followed by coin images. Never "g s c" letters. */
@Composable
fun MoneyText(copper: Copper?, modifier: Modifier = Modifier, short: Boolean = false, style: TextStyle = Type.subheadline(),
              coinSize: Dp = 11.dp) {
    val parts = MoneyParts.of(copper, short)
    val digits = style.copy(fontFeatureSettings = "tnum")
    if (parts == null) {
        Text("—", style = style, modifier = modifier)
        return
    }
    Row(modifier.clearAndSetSemantics { contentDescription = parts.accessibilityText }, verticalAlignment = Alignment.CenterVertically) {
        if (parts.isNegative) Text("−", style = digits)
        val shown = listOfNotNull(
            parts.gold?.let { it.grouped() to CoinKind.Gold },
            parts.silver?.let { it.toString() to CoinKind.Silver },
            parts.copper?.let { it.toString() to CoinKind.Copper },
        )
        shown.forEachIndexed { index, (number, kind) ->
            Text(number, style = digits, maxLines = 1, softWrap = false)
            Coin(kind, coinSize, Modifier.padding(start = 2.5.dp, end = if (index == shown.lastIndex) 0.dp else 5.dp))
        }
    }
}

/**
 * The item's remote icon in a rounded square bordered in its quality colour.
 * Icons load from Blizzard's URL at runtime and are never bundled; initials show if none can be loaded.
 */
@Composable
fun ItemIcon(item: CatalogItem, modifier: Modifier = Modifier, size: Dp = 46.dp, cornerRadius: Dp = 9.dp) {
    val border = Theme.qualityBorder(item.quality)
    val shape = RoundedCornerShape(cornerRadius)
    // 0: the item's own icon, 1: the stand-in icon, 2: neither could be loaded.
    var attempt by remember(item.iconURL) { mutableIntStateOf(0) }
    var loaded by remember(item.iconURL) { mutableStateOf(false) }
    Box(modifier.size(size).clip(shape).background(hex(0x2A2017)).border(2.dp, border, shape).clearAndSetSemantics {},
        contentAlignment = Alignment.Center) {
        if (attempt >= 2) {
            Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(hex(0x4A3B2C), hex(0x16100B)))), contentAlignment = Alignment.Center) {
                Text(item.initials, style = TextStyle(fontSize = (size.value * 0.29f).sp, fontWeight = FontWeight.Black, color = Color.White))
            }
        } else {
            if (!loaded) Box(Modifier.fillMaxSize().skeletonShimmer().background(Theme.cream.copy(alpha = 0.06f)))
            AsyncImage(
                model = if (attempt == 0) item.iconURL else CatalogItem.iconURL(null),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { loaded = true },
                onError = { attempt += 1 },
                modifier = Modifier.fillMaxSize().padding(2.dp).clip(RoundedCornerShape(cornerRadius - 2.dp)),
            )
        }
    }
}

/** Burgundy "−18%" tag. */
@Composable
fun DiscountBadge(percent: Int, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Text(
        "−$percent%",
        style = Type.subheadline(FontWeight.Black, Theme.cream).copy(fontFeatureSettings = "tnum"),
        modifier = modifier.clip(shape).background(Theme.burgundy).border(1.dp, Theme.goldTrim, shape)
            .padding(horizontal = 9.dp, vertical = 4.dp)
            .clearAndSetSemantics { contentDescription = "$percent percent under usual price" },
    )
}

/** Shield with a rank number. */
@Composable
fun RankBadge(rank: Int, modifier: Modifier = Modifier) {
    val metal = listOf(Theme.goldTrim, hex(0xC8CCD2), hex(0xC4824A))[rank.coerceIn(1, 3) - 1]
    Box(modifier.size(34.dp, 40.dp).clearAndSetSemantics { contentDescription = "Rank $rank" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            scale(size.width / 34f, size.height / 40f, pivot = Offset.Zero) {
                val outer = SvgPath.path("M17 2l14 5v12c0 9-6 15-14 19C9 34 3 28 3 19V7z")
                drawPath(outer, metal)
                drawPath(outer, hex(0x2A1A0A), style = Stroke(1.5f))
                drawPath(SvgPath.path("M17 7l9 3v9c0 6-4 10-9 13-5-3-9-7-9-13v-9z"), hex(0x6B1414))
            }
        }
        Text("$rank", style = Theme.cinzel(14, FontWeight.ExtraBold, Theme.cream), modifier = Modifier.padding(bottom = 2.dp))
    }
}

/** Three boxes for typing a price as gold, silver and copper, like the game's auction window. */
@Composable
fun CoinEntry(amount: CoinAmount, onChange: (CoinAmount) -> Unit, modifier: Modifier = Modifier,
              /** What the price is for, read out before each coin's name. */
              label: String = "Price") {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldBox(Modifier.padding(0.dp)) {
            NumberInput(amount.gold, { onChange(amount.copy(gold = CoinAmount.cleaned(it, 6))) }, "$label, gold", 46.dp)
            Coin(CoinKind.Gold, 14.dp)
        }
        FieldBox {
            NumberInput(amount.silver, { onChange(amount.copy(silver = CoinAmount.cleaned(it, 2))) }, "$label, silver", 28.dp)
            Coin(CoinKind.Silver, 14.dp)
        }
        FieldBox {
            NumberInput(amount.copper, { onChange(amount.copy(copper = CoinAmount.cleaned(it, 2))) }, "$label, copper", 28.dp)
            Coin(CoinKind.Copper, 14.dp)
        }
    }
}

/** A settings row whose value is a price in gold, silver and copper. */
@Composable
fun CoinFieldRow(title: String, hint: String?, amount: CoinAmount, onChange: (CoinAmount) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Type.subheadline(FontWeight.SemiBold))
            if (hint != null) Text(hint, style = Type.caption())
        }
        CoinEntry(amount, onChange, Modifier.align(Alignment.End), label = title)
    }
}

/** An item with its icon, details and a value on the right. Opens the Item page. */
@Composable
fun ItemRow(itemID: ItemID, title: String? = null, details: @Composable ColumnScope.() -> Unit = {},
            trailing: @Composable ColumnScope.() -> Unit = {}) {
    val item = LocalAppModel.current.item(itemID)
    val navigator = LocalNavigator.current
    Row(
        Modifier.fillMaxWidth().tap { navigator.push(Route.Item(itemID)) }.padding(horizontal = 14.dp, vertical = 9.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ItemIcon(item, size = 42.dp, cornerRadius = 8.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title ?: item.name, style = Type.subheadline(FontWeight.SemiBold, Theme.qualityName(item.quality)), maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            details()
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp), content = trailing)
    }
}

/** Small muted text followed by a price, for the lines under an item name. */
@Composable
fun PriceLine(label: String, copper: Copper?, suffix: String? = null, short: Boolean = true) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (label.isNotEmpty()) Text(label, style = Type.caption(), maxLines = 1, softWrap = false)
        MoneyText(copper, short = short, style = Type.caption(), coinSize = 9.dp)
        if (suffix != null) Text(suffix, style = Type.caption(), maxLines = 1)
    }
}

/** Green "+12g" for what a trade would make. */
@Composable
fun ProfitText(copper: Copper) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        Text("+", style = Type.subheadline(FontWeight.SemiBold, Theme.good))
        MoneyText(copper, short = true, style = Type.subheadline(FontWeight.SemiBold, Theme.good))
    }
}

/** Green "Buy" tag on an alert that has been met. */
@Composable
fun BuyBadge() {
    Text("Buy", style = Type.caption2(FontWeight.Black, Theme.ink),
        modifier = Modifier.clip(CircleShape).background(Theme.good).padding(horizontal = 7.dp, vertical = 2.dp))
}
