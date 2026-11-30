package com.tms.ahforever.design

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Taps you can feel. Android skips them on its own when touch feedback is off in Settings. */
enum class Feel {
    /** A light tap, for buttons and links. */
    Tap,
    /** A tick, for picking one of several options: tabs, chips, chart ranges. */
    Selection,
    None,
}

@Composable
fun rememberHaptics(): (Feel) -> Unit {
    val view = LocalView.current
    return remember(view) {
        { feel ->
            when (feel) {
                Feel.Tap -> view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                Feel.Selection -> view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                Feel.None -> Unit
            }
        }
    }
}

/** A tap target that plays a haptic when it fires, not on touch-down, so scrolling past rows stays quiet. */
fun Modifier.tap(feel: Feel = Feel.Tap, enabled: Boolean = true, role: Role? = Role.Button, onClick: () -> Unit): Modifier = composed {
    val haptics = rememberHaptics()
    clickable(enabled = enabled, role = role) {
        haptics(feel)
        onClick()
    }
}

/** Burgundy enamel in a gold frame with rivets. */
@Composable
fun BurgundyButton(title: String, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null,
                   onClick: () -> Unit) {
    val haptics = rememberHaptics()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.985f else 1f, tween(120), label = "press")
    Row(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .scale(scale)
            .alpha(if (enabled) 1f else 0.55f)
            .drawBehind { drawBurgundyFace(pressed) }
            .clip(RoundedCornerShape(14.dp))
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button) {
                haptics(Feel.Tap)
                onClick()
            }
            .padding(horizontal = 30.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = Theme.cream, modifier = Modifier.padding(end = 8.dp).size(20.dp))
        }
        Text(
            title, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = Theme.cinzel(19, color = Theme.cream, tracking = 0.5.sp).copy(shadow = Shadow(Color.Black, Offset(0f, 2f), 0f)),
        )
    }
}

private fun DrawScope.drawBurgundyFace(pressed: Boolean) {
    val radius = CornerRadius(14.dp.toPx())
    val face = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), radius)) }
    drawPath(face, Brush.verticalGradient(
        0f to hex(if (pressed) 0x8C2623 else 0xA8302C),
        0.7f to hex(if (pressed) 0x581010 else 0x6B1414),
        1f to hex(if (pressed) 0x3F0A0A else 0x4E0D0D),
    ))
    val inset = 3.dp.toPx()
    drawRect(hex(0x2E0606), Offset(inset, size.height - 5.dp.toPx()), Size(size.width - inset * 2, 3.dp.toPx()))
    drawRect(hex(0xFFB0A0, 0.4f), Offset(8.dp.toPx(), 2.dp.toPx()), Size(size.width - 16.dp.toPx(), 1.dp.toPx()))
    drawPath(face, Theme.goldTrim, style = Stroke(2.dp.toPx()))
    val rivet = 3.dp.toPx()
    drawCircle(Theme.gold, rivet, Offset(13.dp.toPx() + rivet, size.height / 2))
    drawCircle(Theme.gold, rivet, Offset(size.width - 13.dp.toPx() - rivet, size.height / 2))
}

/** A dark see-through capsule button, for the quieter choices beside a burgundy one. It reads on panels and on the bare map. */
@Composable
fun GlassButton(title: String, modifier: Modifier = Modifier, color: Color = Theme.gold, enabled: Boolean = true,
                onClick: () -> Unit) {
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.5f)
            .clip(CircleShape)
            .background(hex(0x2A1A0C, 0.72f))
            .border(1.dp, Theme.goldTrim.copy(alpha = 0.4f), CircleShape)
            .tap(enabled = enabled, onClick = onClick)
            .defaultMinSize(minHeight = 40.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(title, style = Type.body(FontWeight.Medium, color), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Round toolbar button: dark glass with a gold ring. */
@Composable
fun GlassCircleButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, iconSize: Dp = 22.dp, onClick: () -> Unit) {
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(hex(0x2A1A0C, 0.6f))
            .border(1.5.dp, Theme.goldTrim.copy(alpha = 0.6f), CircleShape)
            .tap(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = Theme.gold, modifier = Modifier.size(iconSize))
    }
}

@Composable
fun BackButton(onClick: () -> Unit) {
    GlassCircleButton(Icons.Rounded.ChevronLeft, "Back", iconSize = 28.dp, onClick = onClick)
}

/**
 * A round "•••" button, like the back button, that opens a dropdown of options.
 * A gold dot shows when any option is changed from its default.
 */
@Composable
fun GlassMenuButton(label: String = "Options", isActive: Boolean = false, items: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        GlassCircleButton(Icons.Rounded.MoreHoriz, label, Modifier.semantics { if (isActive) stateDescription = "Filtered" }) { open = true }
        if (isActive) {
            Box(
                Modifier.align(Alignment.TopEnd).size(11.dp).clip(CircleShape).background(Theme.gold)
                    .border(1.5.dp, Theme.ink, CircleShape),
            )
        }
        DropdownMenu(open, { open = false }, containerColor = hex(0x2B1C10), shape = RoundedCornerShape(14.dp)) {
            items { open = false }
        }
    }
}

/** A plain menu entry. */
@Composable
fun MenuAction(title: String, icon: ImageVector? = null, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    DropdownMenuItem(
        text = { Text(title, style = Type.body()) },
        leadingIcon = icon?.let { { Icon(it, null, tint = Theme.gold) } },
        onClick = { haptics(Feel.Tap); onClick() },
    )
}

/** One of several choices in a menu; the picked one carries a tick. */
@Composable
fun MenuChoice(title: String, selected: Boolean, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    DropdownMenuItem(
        text = { Text(title, style = Type.body(if (selected) FontWeight.SemiBold else FontWeight.Normal, if (selected) Theme.gold else Theme.text)) },
        trailingIcon = if (selected) ({ Icon(Icons.Rounded.Check, null, tint = Theme.gold) }) else null,
        onClick = { haptics(Feel.Selection); onClick() },
        modifier = Modifier.semantics { this.selected = selected },
    )
}

@Composable
fun MenuDivider() = HorizontalDivider(color = Theme.rowDivider)

/** The burgundy-selected segment control used for chart ranges. */
@Composable
fun <T> SegmentPicker(options: List<Pair<T, String>>, selection: T, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.35f))
            .border(1.dp, Theme.goldTrim.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .padding(3.dp),
    ) {
        for ((value, title) in options) {
            val selected = value == selection
            val shape = RoundedCornerShape(9.dp)
            Box(
                Modifier
                    .clip(shape)
                    .then(if (selected) Modifier.background(Theme.burgundy).border(1.dp, Theme.goldTrim, shape) else Modifier)
                    .tap(Feel.Selection, role = Role.Tab) { onSelect(value) }
                    .semantics { this.selected = selected }
                    .defaultMinSize(minHeight = 30.dp)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(title, style = Type.footnote(if (selected) FontWeight.Bold else FontWeight.Normal,
                    if (selected) Theme.cream else hex(0xE9DCC0)))
            }
        }
    }
}

// Tab bar

enum class AppTab(val title: String) { Auctions("Auctions"), Tools("Tools"), Settings("Settings") }

/** The tab icons: a gavel, a set of scales and a gear, drawn on a 28-unit grid. */
private object TabGlyph {
    private fun rounded(x: Float, y: Float, w: Float, h: Float, r: Float) =
        RoundRect(Rect(x, y, x + w, y + h), CornerRadius(r))

    /** The head tilted up and to the right, the handle running down to the right, and the block it strikes. */
    val gavel: Path = Path().apply {
        addRoundRect(rounded(-6.5f, -3.2f, 13f, 6.4f, 1.6f))
        addRoundRect(rounded(-8.6f, -4.4f, 3.2f, 8.8f, 1.2f))
        addRoundRect(rounded(5.4f, -4.4f, 3.2f, 8.8f, 1.2f))
        addRoundRect(rounded(-1.5f, 2.6f, 3f, 13.5f, 1.5f))
        transform(Matrix().apply { translate(12f, 11f); rotateZ(-45f) })
        addRoundRect(rounded(2.5f, 22f, 13f, 4f, 1.4f))
    }

    /** A merchant's balance: a beam on a post, with a pan hanging from each end. */
    val scales: Path = Path().apply {
        addOval(Rect(12.2f, 2.8f, 15.8f, 6.4f))
        addRoundRect(rounded(3.5f, 7f, 21f, 2.4f, 1.2f))
        addRoundRect(rounded(12.8f, 10.2f, 2.4f, 10.8f, 1f))
        addRoundRect(rounded(8f, 21.8f, 12f, 3.8f, 1.4f))
        for (x in listOf(6.2f, 21.8f)) {
            // The cords and the bowl as one outline, then the gap between the cords cut out of it.
            moveTo(x, 9.8f); lineTo(x + 4.6f, 17.2f); quadraticTo(x, 23.2f, x - 4.6f, 17.2f); close()
            moveTo(x, 12.2f); lineTo(x - 2.35f, 16f); lineTo(x + 2.35f, 16f); close()
        }
        fillType = PathFillType.EvenOdd
    }

    /** Eight teeth around a ring; filled even-odd so the middle is open. */
    val gear: Path = Path().apply {
        val teeth = 8
        val steps = teeth * 4
        val step = 2 * PI / steps
        for (i in 0 until steps) {
            // Each tooth: rise, top, fall, root, each a quarter of the tooth's angle.
            val angle = i * step - PI / 2 - step / 2
            val radius = if (i % 4 == 1 || i % 4 == 2) 12.2 else 9.4
            val x = (14 + radius * cos(angle)).toFloat()
            val y = (14 + radius * sin(angle)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
        addOval(Rect(14f - 4.2f, 14f - 4.2f, 14f + 4.2f, 14f + 4.2f))
        fillType = PathFillType.EvenOdd
    }

    fun path(tab: AppTab) = when (tab) {
        AppTab.Auctions -> gavel
        AppTab.Tools -> scales
        AppTab.Settings -> gear
    }
}

/** A tab icon in the app's gold: bright when selected, dim old bronze when not. */
@Composable
private fun TabIcon(tab: AppTab, selected: Boolean, size: Dp = 28.dp) {
    Canvas(Modifier.size(size).alpha(if (selected) 1f else 0.85f)) {
        val path = TabGlyph.path(tab)
        val s = this.size.minDimension / 28f
        scale(s, s, pivot = Offset.Zero) {
            val fill = if (selected) Brush.verticalGradient(listOf(Theme.cream, Theme.gold, Theme.goldDeep), 0f, 28f)
            else Brush.verticalGradient(listOf(hex(0xE2D2AE), hex(0xA8946E)), 0f, 28f)
            translate(0f, 1f) { drawPath(path, Color.Black.copy(alpha = 0.45f)) }
            drawPath(path, fill)
            drawPath(path, hex(0x2A1C0E, 0.9f), style = Stroke(0.9f, join = StrokeJoin.Round))
        }
    }
}

/** The three tabs on a dark bar, with a warm glow behind the selected one. */
@Composable
fun AppTabBar(selection: AppTab, modifier: Modifier = Modifier, onSelect: (AppTab) -> Unit) {
    // The tab last picked by a tap, and when: its selection animation plays once from then.
    var tapped by remember { mutableStateOf<Pair<AppTab, Long>?>(null) }
    val shape = RoundedCornerShape(24.dp)
    BoxWithConstraints(
        modifier
            .padding(horizontal = 12.dp)
            .fillMaxWidth()
            .height(70.dp)
            .clip(shape)
            .background(Theme.shade.copy(alpha = 0.86f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), shape)
            .padding(4.dp),
    ) {
        val tabs = AppTab.entries
        val tabWidth = maxWidth / tabs.size
        // The glow follows the picked tab while the screens slide.
        val glowX by animateDpAsState(tabWidth * selection.ordinal, spring(dampingRatio = 0.8f, stiffness = 380f), label = "glow")
        Box(
            Modifier.offset(x = glowX).width(tabWidth).fillMaxHeight().drawBehind {
                val radius = CornerRadius(16.dp.toPx())
                drawRoundRect(
                    Brush.radialGradient(listOf(Theme.gold.copy(alpha = 0.22f), Theme.gold.copy(alpha = 0f)), center, 40.dp.toPx()),
                    cornerRadius = radius,
                )
                drawRoundRect(Theme.goldTrim.copy(alpha = 0.4f), cornerRadius = radius, style = Stroke(1.dp.toPx()))
            },
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            for (tab in tabs) {
                val selected = tab == selection
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(16.dp))
                        .tap(Feel.Selection, role = Role.Tab) {
                            if (tab != selection) tapped = tab to System.nanoTime()
                            onSelect(tab)
                        }
                        .semantics { this.selected = selected },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                ) {
                    // The sparkles spill past the icon without taking up room, so the label stays where it is.
                    Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                        if (selected) LootSparkles(tappedAt = tapped?.takeIf { it.first == tab }?.second)
                        TabIcon(tab, selected)
                    }
                    Text(
                        tab.title, maxLines = 1,
                        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                            color = if (selected) Theme.gold else hex(0xE9DCC0, 0.8f),
                            shadow = Shadow(Color.Black.copy(alpha = 0.9f), Offset.Zero, 4f)),
                    )
                }
            }
        }
    }
}

/** Extra room pages leave at the bottom so their last item clears the tab bar. */
val tabBarClearance = 70.dp + 14.dp

/**
 * The selected tab's icon twinkles like treasure: little four-pointed stars fading in and out around it.
 * When the tab is tapped it plays its selection once: a flash of glow, and a ring and spray of stars bursting out.
 */
@Composable
private fun LootSparkles(tappedAt: Long?) {
    var now by remember { mutableLongStateOf(System.nanoTime()) }
    LaunchedEffect(Unit) {
        while (true) withFrameNanos { now = System.nanoTime() }
    }
    Canvas(Modifier.requiredSize(84.dp, 72.dp)) {
        val unit = 1.dp.toPx()
        val time = now / 1e9
        val sinceTap = tappedAt?.let { (now - it) / 1e9 }
        if (sinceTap != null && sinceTap < Sparkles.SELECT_LENGTH) {
            val strength = (1 - sinceTap / Sparkles.SELECT_LENGTH).toFloat()
            drawCircle(
                Brush.radialGradient(listOf(Theme.gold.copy(alpha = 0.55f * strength), Theme.gold.copy(alpha = 0.2f * strength),
                    Theme.gold.copy(alpha = 0f)), center, 24 * unit),
                24 * unit, center, blendMode = BlendMode.Plus,
            )
            if (sinceTap < Sparkles.BURST_LENGTH) {
                val progress = sinceTap / Sparkles.BURST_LENGTH
                val eased = 1 - (1 - progress).pow(3)
                val fade = (1 - progress).toFloat()
                drawCircle(Theme.gold.copy(alpha = fade), ((10 + 21 * eased) * unit).toFloat(), center,
                    style = Stroke((0.6f + 2.2f * fade) * unit), blendMode = BlendMode.Plus)
                for (k in 0 until 8) {
                    val angle = k * PI / 4 + PI / 8
                    val distance = (8 + 26 * eased) * unit
                    val point = Offset(center.x + (distance * cos(angle)).toFloat(), center.y + (distance * sin(angle)).toFloat())
                    drawStar(point, (1 + 4 * fade) * unit, eased * PI, fade)
                }
            }
        }
        for (star in Sparkles.stars) {
            val life = ((time + star.phase) / star.period) % 1.0
            val strength = sin(PI * life).pow(2).toFloat()
            if (strength <= 0.02f) continue
            val angle = star.angle * PI / 180
            val point = Offset(center.x + (star.distance * unit * cos(angle)).toFloat(), center.y + (star.distance * unit * sin(angle)).toFloat())
            drawStar(point, (1.5f + 3.5f * strength) * unit, life * PI / 2, strength)
        }
    }
}

private object Sparkles {
    class Star(val angle: Double, val distance: Float, val period: Double, val phase: Double)

    /** Where each twinkling star sits (angle in degrees, distance from the middle), how long it lasts, and when it starts. */
    val stars = listOf(Star(-60.0, 21f, 1.9, 0.0), Star(20.0, 23f, 2.3, 0.7), Star(105.0, 20f, 1.7, 1.3),
        Star(165.0, 24f, 2.1, 0.4), Star(240.0, 22f, 2.5, 1.8))
    const val SELECT_LENGTH = 0.9
    const val BURST_LENGTH = 0.7
}

/** A four-pointed glint with a bright middle. */
private fun DrawScope.drawStar(at: Offset, size: Float, turn: Double, opacity: Float) {
    val path = Path()
    for (i in 0 until 8) {
        val angle = turn + i * PI / 4
        val radius = if (i % 2 == 0) size else size * 0.28f
        val x = at.x + (radius * cos(angle)).toFloat()
        val y = at.y + (radius * sin(angle)).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, Theme.cream.copy(alpha = min(opacity, 1f)), blendMode = BlendMode.Plus)
    drawCircle(Color.White.copy(alpha = min(opacity, 1f)), size * 0.3f, at, blendMode = BlendMode.Plus)
}
