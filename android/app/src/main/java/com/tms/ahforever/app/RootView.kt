package com.tms.ahforever.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.tms.ahforever.design.AdKind
import com.tms.ahforever.design.AdSlot
import com.tms.ahforever.design.Ads
import com.tms.ahforever.design.AppTab
import com.tms.ahforever.design.AppTabBar
import com.tms.ahforever.design.CloudPermissionSheet
import com.tms.ahforever.design.LocalBottomClearance
import com.tms.ahforever.design.Theme
import com.tms.ahforever.design.tabBarClearance
import com.tms.ahforever.screens.AlertsScreen
import com.tms.ahforever.screens.AuctionsScreen
import com.tms.ahforever.screens.CraftScreen
import com.tms.ahforever.screens.FarmScreen
import com.tms.ahforever.screens.FarmsScreen
import com.tms.ahforever.screens.FlipsScreen
import com.tms.ahforever.screens.HousePickerSheet
import com.tms.ahforever.screens.ItemScreen
import com.tms.ahforever.screens.DealScanScreen
import com.tms.ahforever.screens.MarketBriefScreen
import com.tms.ahforever.screens.ProfessionScreen
import com.tms.ahforever.screens.ProfessionsScreen
import com.tms.ahforever.screens.RareFindsScreen
import com.tms.ahforever.screens.ResetsScreen
import com.tms.ahforever.screens.SearchScreen
import com.tms.ahforever.screens.SettingsScreen
import com.tms.ahforever.screens.ToolsScreen
import com.tms.ahforever.screens.WatchScreen
import com.tms.ahforever.screens.WritsScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

/** The page on screen: which tab, and what's open on top of it. */
private data class Page(val key: String, val tab: AppTab, val route: Route?)

/** Keeps one stack of pages per tab and puts the ad banner and tab bar over them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RootView() {
    val model = LocalAppModel.current
    val navigator = LocalNavigator.current
    val membership = LocalMembership.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = rememberSaveableStateHolder()

    LaunchedEffect(Unit) { model.start() }
    LaunchedEffect(Unit) { membership?.start() }
    // The hourly background check only runs while there are alerts to check.
    LaunchedEffect(model.alerts.isEmpty()) { PriceCheckWorker.schedule(context, hasAlerts = model.alerts.isNotEmpty()) }
    // Coming back to the app fetches the newest prices.
    LifecycleResumeEffect(Unit) {
        if (model.phase != AppModel.Phase.Loading) scope.launch { model.refresh() }
        // The farm list has its own source and doesn't wait for prices.
        scope.launch { model.refreshFarms() }
        scope.launch { model.refreshRecipes() }
        scope.launch { model.recheckPermission() }
        scope.launch { membership?.refreshEntitlement() }
        // An app left open on screen asks again every few minutes. Without this it kept showing the prices
        // it had when it was opened, however long it stayed open. Asking is cheap: the server answers "not
        // changed" with no body unless there is a newer snapshot.
        val ticking = scope.launch {
            while (true) {
                delay(REFRESH_EVERY_MS)
                model.refresh()
            }
        }
        onPauseOrDispose { ticking.cancel() }
    }
    BackHandler(navigator.canGoBack) { navigator.pop() }

    Box(Modifier.fillMaxSize().background(Theme.ink)) {
        CompositionLocalProvider(LocalBottomClearance provides tabBarClearance + Ads.bannerClearance(membership)) {
            // A page opened on a tab slides in from the right and back out again; switching tabs slides
            // towards the side the new tab sits on in the tab bar.
            AnimatedContent(
                targetState = Page(navigator.pageKey, navigator.tab, navigator.current),
                transitionSpec = {
                    val forward = navigator.wentForward
                    slideInHorizontally(tween(340)) { width -> if (forward) width else -width } togetherWith
                        slideOutHorizontally(tween(340)) { width -> if (forward) -width else width }
                },
                contentKey = { it.key },
                label = "page",
            ) { page ->
                // Each page keeps its scroll position while another is on top of it.
                saved.SaveableStateProvider(page.key) {
                    when (val route = page.route) {
                        null -> when (page.tab) {
                            AppTab.Auctions -> AuctionsScreen()
                            AppTab.Tools -> ToolsScreen()
                            AppTab.Settings -> SettingsScreen()
                        }
                        is Route.Item -> ItemScreen(route.id)
                        is Route.Farm -> FarmScreen(route.id)
                        Route.Search -> SearchScreen()
                        Route.Watch -> WatchScreen()
                        Route.Alerts -> AlertsScreen()
                        Route.Scan -> DealScanScreen()
                        Route.Brief -> MarketBriefScreen()
                        Route.Farms -> FarmsScreen()
                        Route.Professions -> ProfessionsScreen()
                        is Route.Profession -> ProfessionScreen(route.id)
                        is Route.Craft -> CraftScreen(route.id)
                        Route.Flips -> FlipsScreen()
                        Route.Resets -> ResetsScreen()
                        Route.Rare -> RareFindsScreen()
                        Route.Writs -> WritsScreen()
                    }
                }
            }
        }
        // The keyboard takes the bottom of the screen, so the banner and tab bar step aside for it.
        if (!WindowInsets.isImeVisible) {
            Column(
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 8.dp)
                    .widthIn(max = 640.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Ads.bannerSpacing),
            ) {
                AdSlot(AdKind.Banner)
                AppTabBar(navigator.tab) { navigator.select(it) }
            }
        }
        if (model.isPickingHouse) HousePickerSheet()
        // Before the first request that would go to the cloud, the assistant asks. Either button answers it.
        if (model.cloudPermission.isAsking) CloudPermissionSheet(model.cloudPermission)
    }
}
