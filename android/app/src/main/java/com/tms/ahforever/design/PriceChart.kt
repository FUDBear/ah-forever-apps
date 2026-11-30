package com.tms.ahforever.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp

/** One moment on the price chart. */
class ChartPoint(val time: Long, val lowest: Double, val market: Double)

/** Lowest in gold with a soft fill, market as a dashed blue line. Gridlines carry a price label on the left. */
@Composable
fun PriceChart(points: List<ChartPoint>, floor: Double, ceiling: Double, gridValues: List<Double>, label: (Double) -> String,
               modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val labelStyle = remember { Type.caption2(color = hex(0xE9DCC0, 0.67f)) }
    val labels = remember(gridValues) { gridValues.map { measurer.measure(label(it), labelStyle) } }
    Canvas(modifier.fillMaxSize().clearAndSetSemantics { contentDescription = "Price history chart" }) {
        if (points.size < 2 || ceiling <= floor) return@Canvas
        val gutter = (labels.maxOfOrNull { it.size.width } ?: 0) + 6.dp.toPx()
        val left = gutter
        val width = size.width - left
        val first = points.first().time
        val span = (points.last().time - first).coerceAtLeast(1)
        fun x(point: ChartPoint) = left + width * (point.time - first).toFloat() / span
        fun y(value: Double) = (size.height * (1 - (value - floor) / (ceiling - floor))).toFloat()

        gridValues.forEachIndexed { index, value ->
            val line = y(value)
            drawLine(Theme.rowDivider, Offset(left, line), Offset(size.width, line), 1.dp.toPx())
            val text = labels[index]
            drawText(text, topLeft = Offset(left - 6.dp.toPx() - text.size.width,
                (line - text.size.height / 2).coerceIn(0f, size.height - text.size.height)))
        }

        val lowest = Path()
        val market = Path()
        points.forEachIndexed { index, point ->
            if (index == 0) { lowest.moveTo(x(point), y(point.lowest)); market.moveTo(x(point), y(point.market)) }
            else { lowest.lineTo(x(point), y(point.lowest)); market.lineTo(x(point), y(point.market)) }
        }
        val fill = Path().apply {
            addPath(lowest)
            lineTo(x(points.last()), size.height)
            lineTo(x(points.first()), size.height)
            close()
        }
        drawPath(fill, Theme.gold.copy(alpha = 0.13f))
        drawPath(market, Theme.marketBlue, style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
        drawPath(lowest, Theme.gold, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** A placeholder chart while the price history loads: gridlines and a soft rising line, under the shimmer. */
@Composable
fun ChartSkeleton(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(horizontal = 4.dp).skeletonShimmer().clearAndSetSemantics { contentDescription = "Loading price history" }) {
        Canvas(Modifier.fillMaxSize()) {
            for (i in 0 until 3) {
                val y = size.height * (0.12f + 0.36f * i)
                drawLine(Theme.cream.copy(alpha = 0.09f), Offset(0f, y), Offset(size.width, y), 2.dp.toPx())
            }
            val heights = listOf(0.72f, 0.6f, 0.66f, 0.45f, 0.52f, 0.34f, 0.4f, 0.28f)
            val line = Path()
            heights.forEachIndexed { i, h ->
                val x = size.width * i / (heights.size - 1)
                if (i == 0) line.moveTo(x, size.height * h) else line.lineTo(x, size.height * h)
            }
            drawPath(line, Theme.cream.copy(alpha = 0.12f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
