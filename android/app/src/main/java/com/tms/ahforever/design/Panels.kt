package com.tms.ahforever.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A warm dark panel with a gold hairline and an ornament on each corner. */
@Composable
fun GlassPanel(modifier: Modifier = Modifier, cornerRadius: Dp = 18.dp, tint: Brush = panelBrush,
               content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(cornerRadius)
    Column(
        modifier
            .fillMaxWidth()
            .drawWithContent {
                drawContent()
                drawGoldCorners(outset = 5.dp.toPx())
            }
            .clip(shape)
            .background(tint)
            .border(1.dp, Theme.hairline, shape),
        content = content,
    )
}

val panelBrush: Brush = Brush.verticalGradient(listOf(Theme.panelTop, Theme.panelBottom))

/** One ornament mirrored into all four corners, drawn `outset` outside the panel. */
fun DrawScope.drawGoldCorners(outset: Float, size: Dp = 30.dp) {
    val s = size.toPx()
    val width = this.size.width + outset * 2
    val height = this.size.height + outset * 2
    translate(-outset, -outset) {
        drawCorner(s)
        scale(-1f, 1f, pivot = Offset(width / 2, 0f)) { drawCorner(s) }
        scale(1f, -1f, pivot = Offset(0f, height / 2)) { drawCorner(s) }
        scale(-1f, -1f, pivot = Offset(width / 2, height / 2)) { drawCorner(s) }
    }
}

/** The mockup's corner filigree, on a 30-unit grid. */
private fun DrawScope.drawCorner(size: Float) {
    scale(size / 30f, size / 30f, pivot = Offset.Zero) {
        fun stroke(d: String, color: Color, width: Float) =
            drawPath(SvgPath.path(d), color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        stroke("M3 28V10Q3 3 10 3H28", Theme.gold, 2.4f)
        stroke("M8 25c0-10 7-17 17-17", Theme.goldDeep, 1.1f)
        stroke("M13 7.5c3 0 4 2 2.6 3.8M7.5 13c0 3 2 4 3.8 2.6", Theme.gold, 1.1f)
        val gem = SvgPath.path("M6.5 1.2l5.3 5.3-5.3 5.3-5.3-5.3z")
        drawPath(gem, Theme.burgundy)
        drawPath(gem, Theme.gold, style = Stroke(1.2f))
    }
}

/** A fading gold rule with a burgundy diamond in the centre. */
@Composable
fun GoldDivider(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(12.dp)) {
        val y = size.height / 2
        drawLine(
            Brush.horizontalGradient(listOf(Theme.goldTrim.copy(alpha = 0f), Theme.goldTrim, Theme.goldTrim.copy(alpha = 0f))),
            Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx(),
        )
        val side = 7.dp.toPx()
        rotate(45f) {
            val corner = Offset(center.x - side / 2, center.y - side / 2)
            drawRect(Theme.burgundy, corner, Size(side, side))
            drawRect(Theme.gold, corner, Size(side, side), style = Stroke(1.dp.toPx()))
        }
    }
}

/** Cinzel section title with the gold divider underneath. */
@Composable
fun SectionHeading(title: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            title.uppercase(),
            style = Theme.cinzel(15, tracking = 1.sp).copy(shadow = Shadow(Color.Black, Offset(0f, 2f), 2f)),
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        GoldDivider()
    }
}

/** Burgundy banner behind a screen title. Uses `ribbon.png`, stretching only its plain middle. */
@Composable
fun RibbonTitle(title: String, modifier: Modifier = Modifier, height: Dp = 56.dp) {
    val ribbon = artImage(Art.Ribbon)
    Box(
        modifier
            .height(height)
            .defaultMinSize(minWidth = height * 4.9f)
            .drawWithContent {
                if (ribbon != null) drawStretched(ribbon) else drawRibbonStandIn()
                drawContent()
            }
            .padding(horizontal = height * 1.1f)
            .semantics { heading() },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            title,
            style = Theme.cinzel(25, FontWeight.ExtraBold, Theme.cream).copy(shadow = Shadow(hex(0x3A0808), Offset(0f, 5f), 3f)),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 15.sp, maxFontSize = 25.sp, stepSize = 1.sp),
        )
    }
}

/** The ribbon drawn in code, for when `ribbon.png` is missing. */
fun DrawScope.drawRibbonStandIn() {
    scale(size.width / 300f, size.height / 58f, pivot = Offset.Zero) {
        for (d in listOf("M34 14H4l14 15L4 44h30z", "M266 14h30l-14 15 14 15h-30z")) {
            drawPath(SvgPath.path(d), Theme.burgundyDark)
            drawPath(SvgPath.path(d), Theme.goldTrim, style = Stroke(1.5f))
        }
        val band = SvgPath.path("M26 8h248v42H26z")
        drawPath(band, Theme.burgundy)
        drawPath(band, Theme.goldTrim, style = Stroke(2f))
        drawPath(SvgPath.path("M26 50l8 6V44zM274 50l-8 6V44z"), hex(0x3A0A0A))
    }
}

/** A thin gold line between rows in a panel. */
@Composable
fun RowDivider(modifier: Modifier = Modifier) {
    Spacer(modifier.fillMaxWidth().height(1.dp).background(Theme.rowDivider))
}

/** A short explanation shown in place of a list. */
@Composable
fun PanelNote(title: String, message: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp).semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = Type.headline(), textAlign = TextAlign.Center)
        Text(message, style = Type.subheadline(color = Theme.muted), textAlign = TextAlign.Center)
    }
}

/** A sheet with the ribbon title over the painted background, like the market picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetScaffold(title: String, onDismiss: () -> Unit, canDismiss: Boolean = true, fullHeight: Boolean = true,
                  content: @Composable ColumnScope.() -> Unit) {
    // A sheet that can't be dismissed may still open; it just can't be swiped away.
    val dismissable by rememberUpdatedState(canDismiss)
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = fullHeight, confirmValueChange = { it != SheetValue.Hidden || dismissable })
    ModalBottomSheet(
        onDismissRequest = { if (canDismiss) onDismiss() },
        sheetState = state,
        // Stops short of the status bar, so a little of the page behind shows above the sheet.
        modifier = Modifier.statusBarsPadding().padding(top = 10.dp),
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        containerColor = Theme.ink,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        dragHandle = null,
    ) {
        Box(Modifier.fillMaxWidth().widthIn(max = 640.dp)) {
            PaintedBackground(Modifier.matchParentSize())
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 12.dp, bottom = 24.dp)
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(Modifier.clip(RoundedCornerShape(50)).background(Theme.onParchment.copy(alpha = 0.35f)).height(5.dp).widthIn(min = 38.dp))
                RibbonTitle(title, Modifier.padding(top = 6.dp))
                content()
            }
        }
    }
}

/** A short explanation in a small sheet, opened from an info button. */
@Composable
fun InfoSheet(title: String, message: String, onDismiss: () -> Unit) {
    SheetScaffold(title, onDismiss, fullHeight = false) {
        GlassPanel {
            Text(message, style = Type.body(), modifier = Modifier.padding(16.dp))
        }
        BurgundyButton("Got It", onClick = onDismiss)
    }
}
