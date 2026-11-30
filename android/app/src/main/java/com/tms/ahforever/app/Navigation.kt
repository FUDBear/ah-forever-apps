package com.tms.ahforever.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.tms.ahforever.design.AppTab

/** A page opened on top of a tab. */
sealed interface Route {
    data class Item(val id: Int) : Route
    data class Farm(val id: String) : Route
    data object Search : Route
    data object Watch : Route
    data object Alerts : Route
    data object Scan : Route
    data object Brief : Route
    data object Farms : Route
    data object Professions : Route
    data class Profession(val id: Int) : Route
    data class Craft(val id: Int) : Route
    data object Flips : Route
    data object Resets : Route
    data object Rare : Route
    data object Writs : Route
}

/** One stack of pages per tab, so each tab keeps its place while another is showing. */
class Navigator {
    var tab by mutableStateOf(AppTab.Auctions)
        private set
    private val stacks = AppTab.entries.associateWith { mutableStateListOf<Route>() }
    /** Counts every page ever opened, so two visits to the same page keep separate scroll positions. */
    private var opened = 0
    private val ids = AppTab.entries.associateWith { mutableStateListOf<Int>() }
    /** Whether the last move went deeper (a page opened) rather than back; decides which way pages slide. */
    var wentForward by mutableStateOf(true)
        private set

    val stack: List<Route> get() = stacks.getValue(tab)
    val current: Route? get() = stack.lastOrNull()
    /** Names the page on screen: its tab, and which opening of which page. */
    val pageKey: String get() = "${tab.name}/${ids.getValue(tab).lastOrNull() ?: "root"}"
    val canGoBack: Boolean get() = stack.isNotEmpty()

    fun push(route: Route) {
        wentForward = true
        stacks.getValue(tab).add(route)
        ids.getValue(tab).add(opened++)
    }

    fun pop() {
        if (stack.isEmpty()) return
        wentForward = false
        stacks.getValue(tab).removeAt(stack.lastIndex)
        ids.getValue(tab).removeAt(ids.getValue(tab).lastIndex)
    }

    fun select(newTab: AppTab) {
        if (newTab == tab) {
            // Tapping the tab you're on goes back to its first page.
            wentForward = false
            stacks.getValue(tab).clear()
            ids.getValue(tab).clear()
            return
        }
        wentForward = newTab.ordinal > tab.ordinal
        tab = newTab
    }
}

val LocalNavigator = staticCompositionLocalOf<Navigator> { error("No navigator") }
