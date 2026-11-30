package com.tms.ahforever.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tms.ahforever.app.LocalMembership
import com.tms.ahforever.app.Membership

/**
 * Where ads go, and the stand-ins that show until an ad network is chosen. Every slot sits beside the content
 * and never covers or blocks it: Blizzard's API terms rule out ads that must be watched before a feature opens.
 * Members of the no-ads membership see none of them.
 */
object Ads {
    /**
     * Turn every ad slot on or off for the whole app. Off also hides the no-ads membership in Settings, since
     * there is nothing for it to remove. Off for now; ads are planned for a later update.
     */
    const val IS_ON = false
    val bannerSpacing = 6.dp

    /** Whether ads show for this person right now. Without a membership store (a sheet, a preview) they don't. */
    fun showing(membership: Membership?): Boolean = IS_ON && membership != null && !membership.isMember

    /** Extra room pages leave at the bottom so their last row clears the banner. */
    fun bannerClearance(membership: Membership?): Dp = if (showing(membership)) AdKind.Banner.height + bannerSpacing else 0.dp
}

/** The standard phone ad sizes. */
enum class AdKind(val label: String, val width: Dp, val height: Dp) {
    /** 320 × 50, above the tab bar. */
    Banner("banner", 320.dp, 50.dp),
    /** 320 × 100, between rows of a long list. */
    ListCard("list card", 320.dp, 100.dp),
    /** 300 × 250, inside a page between panels. */
    Box("box", 300.dp, 250.dp),
}

/** One ad. Shows nothing for members. Clearly not a real ad, so it can't be mistaken for one while the layout is judged. */
@Composable
fun AdSlot(kind: AdKind, modifier: Modifier = Modifier) {
    if (!Ads.showing(LocalMembership.current)) return
    val stacked = kind != AdKind.Banner
    val tag: @Composable () -> Unit = {
        Text("AD", style = Type.caption2(FontWeight.Black, Theme.ink),
            modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Theme.gold).padding(horizontal = 6.dp, vertical = 2.dp))
    }
    val words: @Composable () -> Unit = {
        Column(horizontalAlignment = if (stacked) Alignment.CenterHorizontally else Alignment.Start, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text("An ad would show here", style = Type.footnote(FontWeight.SemiBold))
            Text("Stand-in ${kind.label} · ${kind.width.value.toInt()} × ${kind.height.value.toInt()} · no ad network yet",
                style = Type.caption2(), textAlign = if (stacked) TextAlign.Center else TextAlign.Start, maxLines = 2)
        }
    }
    Box(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Advertisement placeholder" }, contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(8.dp)
        Box(
            Modifier.size(kind.width, kind.height).clip(shape).background(Theme.shade.copy(alpha = 0.92f)).drawBehind {
                drawRoundRect(Theme.goldTrim.copy(alpha = 0.5f), cornerRadius = CornerRadius(8.dp.toPx()),
                    style = Stroke(1.dp.toPx() * 2, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
            }.padding(horizontal = 12.dp),
            contentAlignment = if (stacked) Alignment.Center else Alignment.CenterStart,
        ) {
            if (stacked) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) { tag(); words() }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { tag(); words() }
            }
        }
    }
}
