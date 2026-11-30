package com.tms.ahforever.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import com.tms.ahforever.app.LocalNavigator
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** How much room pages leave at the bottom for whatever floats over them: the tab bar, and the ad above it. */
val LocalBottomClearance = compositionLocalOf { 0.dp }

/** The full-screen painting behind every page: `bg-home` from the art kit, pinned to the top and filling the width. */
@Composable
fun PaintedBackground(modifier: Modifier = Modifier) {
    val image = artImage(Art.BackgroundHome)
    Canvas(modifier.background(Theme.ink).clearAndSetSemantics {}) {
        if (image == null) return@Canvas
        val scale = maxOf(size.width / image.width, size.height / image.height)
        val width = (image.width * scale).roundToInt()
        val height = (image.height * scale).roundToInt()
        drawImage(image, IntOffset.Zero, IntSize(image.width, image.height),
            IntOffset(((size.width - width) / 2).roundToInt(), 0), IntSize(width, height), filterQuality = FilterQuality.High)
    }
}

/**
 * What every scrolling page shares: its painting, room for the tab bar, a soft shade that keeps rows from running
 * under the status bar once they scroll, and a header that stays put above the page.
 *
 * The header isn't part of the scrolling content. It stays where it is and fades away over the first stretch
 * of scrolling, buttons and banner together, and returns at the top of the page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenPage(
    modifier: Modifier = Modifier,
    paints: Boolean = true,
    scroll: ScrollState = rememberScrollState(),
    onRefresh: (suspend () -> Unit)? = null,
    buttons: (@Composable () -> Unit)? = null,
    banner: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    var headerHeight by remember { mutableIntStateOf(0) }
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val clearance = LocalBottomClearance.current
    val hasHeader = buttons != null || banner != null
    val topRoom = statusBar + if (hasHeader) with(density) { headerHeight.toDp() } + 14.dp else 0.dp
    // With the keyboard up the tab bar is hidden, so only the keyboard needs clearing.
    val bottomRoom = if (keyboard > navigationBar) keyboard + 12.dp else navigationBar + clearance
    val fade = with(density) { 60.dp.toPx() }
    val bannerFade = with(density) { 48.dp.toPx() }

    Box(modifier.fillMaxSize()) {
        if (paints) PaintedBackground(Modifier.fillMaxSize())
        val page: @Composable () -> Unit = {
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll).padding(top = topRoom, bottom = bottomRoom),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = content,
            )
        }
        if (onRefresh != null) {
            val scope = rememberCoroutineScope()
            var refreshing by remember { mutableStateOf(false) }
            val state = rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = { scope.launch { refreshing = true; onRefresh(); refreshing = false } },
                state = state,
                indicator = {
                    PullToRefreshDefaults.Indicator(state = state, isRefreshing = refreshing,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = (topRoom - 30.dp).coerceAtLeast(0.dp)),
                        containerColor = Theme.shade, color = Theme.gold)
                },
            ) { page() }
        } else {
            page()
        }
        // A long, gentle falloff so rows dim as they slide under the status bar rather than being cut off.
        Spacer(
            Modifier.fillMaxWidth().height(statusBar + 36.dp)
                .graphicsLayer { alpha = (scroll.value / fade).coerceIn(0f, 1f) }
                .background(Brush.verticalGradient(0f to Theme.shade.copy(alpha = 0.8f), 0.4f to Theme.shade.copy(alpha = 0.6f),
                    0.75f to Theme.shade.copy(alpha = 0.25f), 1f to Theme.shade.copy(alpha = 0f))),
        )
        // Above the page and below the tab bar, so rows dim as they pass behind the bar.
        Spacer(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(navigationBar + clearance + 50.dp)
                .graphicsLayer { alpha = ((scroll.maxValue - scroll.value) / fade).coerceIn(0f, 1f) }
                .background(Brush.verticalGradient(0f to Theme.shade.copy(alpha = 0f), 0.3f to Theme.shade.copy(alpha = 0.2f),
                    0.65f to Theme.shade.copy(alpha = 0.45f), 1f to Theme.shade.copy(alpha = 0.6f))),
        )
        if (hasHeader) {
            val faded by remember(bannerFade) { derivedStateOf { scroll.value / bannerFade >= 0.5f } }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = statusBar)
                    .padding(horizontal = 16.dp)
                    .onSizeChanged { headerHeight = it.height }
                    .graphicsLayer { alpha = 1f - (scroll.value / bannerFade).coerceIn(0f, 1f) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // A header that has faded mustn't swallow taps meant for the rows now under it.
                if (!faded) {
                    buttons?.invoke()
                    if (banner != null) {
                        Box(Modifier.graphicsLayer {
                            val away = (scroll.value / bannerFade).coerceIn(0f, 1f)
                            scaleX = 1f - 0.06f * away
                            scaleY = scaleX
                            translationY = -14.dp.toPx() * away
                            transformOrigin = TransformOrigin(0.5f, 0f)
                        }) { banner() }
                    }
                } else {
                    // Keeps the header's height while it is out of sight, so the page doesn't jump.
                    Spacer(Modifier.height(with(density) { headerHeight.toDp() }))
                }
            }
        }
    }
}

/** Ribbon title, optional back button and intro line above a page's panels. */
@Composable
fun ScreenScaffold(
    title: String,
    showsBack: Boolean = false,
    intro: String? = null,
    onRefresh: (suspend () -> Unit)? = null,
    /** A control on the right of the top bar, opposite Back (such as a filter menu). */
    accessory: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val navigator = LocalNavigator.current
    ScreenPage(
        onRefresh = onRefresh,
        buttons = if (showsBack) ({
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                BackButton { navigator.pop() }
                accessory?.invoke()
            }
        }) else null,
        banner = { RibbonTitle(title, Modifier.padding(top = if (showsBack) 0.dp else 10.dp)) },
    ) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (intro != null) {
                Text(intro, style = Type.footnote(FontWeight.Medium, Theme.onParchment), textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 6.dp))
            }
            content()
        }
    }
}
