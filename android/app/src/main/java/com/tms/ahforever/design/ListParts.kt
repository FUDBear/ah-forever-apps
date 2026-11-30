package com.tms.ahforever.design

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale

/** A whole number with thousands separators, as the iPhone app shows them. */
fun Int.grouped(): String = NumberFormat.getIntegerInstance(Locale.US).format(this)

/** A row of choices with the burgundy selected style from the mockups. */
@Composable
fun <T> ChipRow(options: List<Pair<T, String>>, selection: T, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 1.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, title) in options) {
            val selected = value == selection
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(if (selected) Theme.burgundy else Color.Black.copy(alpha = 0.42f))
                    .border(1.dp, Theme.goldTrim.copy(alpha = if (selected) 1f else 0.3f), CircleShape)
                    .tap(Feel.Selection) { onSelect(value) }
                    .semantics { this.selected = selected }
                    .defaultMinSize(minHeight = 34.dp)
                    .padding(horizontal = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(title, style = Type.footnote(if (selected) FontWeight.Bold else FontWeight.Medium,
                    if (selected) Theme.cream else hex(0xE9DCC0)))
            }
        }
    }
}

/** A panel list that shows 80 rows at a time, like the web app. */
@Composable
fun <T> PagedPanel(items: List<T>, resetKey: Any? = null, row: @Composable (T) -> Unit) {
    val pageSize = 80
    // Changing the key returns the list to its first page.
    var shown by remember(resetKey) { mutableIntStateOf(pageSize) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassPanel {
            items.take(shown).forEachIndexed { index, item ->
                if (index > 0) RowDivider()
                key(index) { row(item) }
            }
        }
        if (items.size > shown) {
            GlassButton("Show more (${(items.size - shown).grouped()} left)") { shown += pageSize }
        }
    }
}

/** The dark inset box a typed value sits in. */
@Composable
fun FieldBox(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier.height(40.dp).clip(shape).background(Color.Black.copy(alpha = 0.35f))
            .border(1.dp, Theme.goldTrim.copy(alpha = 0.35f), shape).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp), content = content,
    )
}

/** A number typed into a `FieldBox`. Digits only unless `decimal`. */
@Composable
fun NumberInput(text: String, onChange: (String) -> Unit, label: String, width: Dp, modifier: Modifier = Modifier,
                decimal: Boolean = false, align: TextAlign = TextAlign.End, placeholder: String = "0") {
    val focus = LocalFocusManager.current
    BasicTextField(
        value = text,
        onValueChange = onChange,
        singleLine = true,
        textStyle = TextStyle(fontSize = Type.body().fontSize, fontWeight = FontWeight.SemiBold, color = Theme.text,
            textAlign = align, fontFeatureSettings = "tnum"),
        cursorBrush = SolidColor(Theme.gold),
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        modifier = modifier.width(width).semantics { contentDescription = label },
        decorationBox = { field ->
            Box(contentAlignment = if (align == TextAlign.Center) Alignment.Center else Alignment.CenterEnd) {
                if (text.isEmpty()) {
                    Text(placeholder, style = Type.body(FontWeight.SemiBold, Theme.muted.copy(alpha = 0.45f)), textAlign = align,
                        modifier = Modifier.fillMaxWidth())
                }
                field()
            }
        },
    )
}

/** A labelled number field for percent values. */
@Composable
fun NumberFieldRow(title: String, hint: String?, text: String, onChange: (String) -> Unit, unit: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Type.subheadline(FontWeight.SemiBold))
            if (hint != null) Text(hint, style = Type.caption())
        }
        FieldBox {
            NumberInput(text, onChange, title, 62.dp, decimal = true)
            unit()
        }
    }
}

// Skeletons

/**
 * A soft band of light sweeping across placeholder shapes while their data loads. Every skeleton on screen
 * sweeps in step.
 */
fun Modifier.skeletonShimmer(): Modifier = composed {
    val sweep = rememberInfiniteTransition(label = "shimmer")
    val t by sweep.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "t")
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val band = maxOf(size.width * 0.45f, 50.dp.toPx())
        val x = -band + t * (size.width + band)
        // Drawn only where the shapes are.
        drawRect(
            Brush.horizontalGradient(listOf(Color.Transparent, Theme.cream.copy(alpha = 0.13f), Color.Transparent), x, x + band),
            Offset(x, 0f), Size(band, size.height), blendMode = BlendMode.SrcAtop,
        )
    }
}

/** One placeholder shape. */
@Composable
fun SkeletonBar(modifier: Modifier = Modifier, width: Dp? = null, height: Dp = 12.dp, cornerRadius: Dp = 5.dp) {
    Spacer(
        modifier.then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()).height(height)
            .clip(RoundedCornerShape(cornerRadius)).background(Theme.cream.copy(alpha = 0.09f)),
    )
}

/** Placeholder rows shaped like an item row (icon, name, a detail line, a value on the right), shown while a list loads. */
@Composable
fun SkeletonRows(count: Int = 6, badge: Boolean = false) {
    // Varied name lengths, so the rows don't look stamped out.
    val nameWidths = listOf(0.62f, 0.48f, 0.7f, 0.55f, 0.4f, 0.66f, 0.52f, 0.6f)
    Column(Modifier.skeletonShimmer().clearAndSetSemantics { contentDescription = "Loading" }) {
        repeat(count) { index ->
            if (index > 0) RowDivider()
            Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SkeletonBar(width = 42.dp, height = 42.dp, cornerRadius = 8.dp)
                BoxWithConstraints(Modifier.weight(1f)) {
                    val room = maxWidth
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        SkeletonBar(width = room * nameWidths[index % nameWidths.size], height = 13.dp)
                        SkeletonBar(width = room * 0.32f, height = 10.dp)
                    }
                }
                if (badge) SkeletonBar(width = 58.dp, height = 24.dp, cornerRadius = 8.dp) else SkeletonBar(width = 50.dp, height = 13.dp)
            }
        }
    }
}

/** One line above a list saying how the "•••" menu has narrowed or ordered it, with a button to undo that. */
@Composable
fun FilterSummary(text: String, actionTitle: String = "Clear", action: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.FilterList, null, tint = Theme.burgundyDark, modifier = Modifier.size(18.dp))
        Text(text, style = Type.subheadline(FontWeight.SemiBold, Theme.onParchment), modifier = Modifier.weight(1f))
        Text(actionTitle, style = Type.subheadline(FontWeight.SemiBold, Theme.burgundyDark),
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).tap(onClick = action).padding(horizontal = 6.dp, vertical = 4.dp))
    }
}
