package com.tms.ahforever.app

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.tms.ahforever.data.AIEngine
import com.tms.ahforever.data.AlertLedger
import com.tms.ahforever.data.AlertNotifying
import com.tms.ahforever.data.AlertPermission
import com.tms.ahforever.data.AlertRow
import com.tms.ahforever.data.AlertText
import com.tms.ahforever.data.AuctionFilter
import com.tms.ahforever.data.CatalogItem
import com.tms.ahforever.data.CheapListing
import com.tms.ahforever.data.CraftSort
import com.tms.ahforever.data.Crafts
import com.tms.ahforever.data.Copper
import com.tms.ahforever.data.DataLoader
import com.tms.ahforever.data.DataLoaderError
import com.tms.ahforever.data.Deal
import com.tms.ahforever.data.DealFilter
import com.tms.ahforever.data.DealSettings
import com.tms.ahforever.data.Farm
import com.tms.ahforever.data.FarmDropFile
import com.tms.ahforever.data.FarmFeed
import com.tms.ahforever.data.FarmFeedCache
import com.tms.ahforever.data.FarmSource
import com.tms.ahforever.data.FarmEarnings
import com.tms.ahforever.data.FarmCatalog
import com.tms.ahforever.data.Flip
import com.tms.ahforever.data.House
import com.tms.ahforever.data.HouseList
import com.tms.ahforever.data.ItemCatalog
import com.tms.ahforever.data.ItemHistory
import com.tms.ahforever.data.ItemID
import com.tms.ahforever.data.ItemPrice
import com.tms.ahforever.data.KeyValueStore
import com.tms.ahforever.data.ListPreferences
import com.tms.ahforever.data.Lists
import com.tms.ahforever.data.LootIndex
import com.tms.ahforever.data.PriceAlert
import com.tms.ahforever.data.ProfessionSummary
import com.tms.ahforever.data.RecipeBook
import com.tms.ahforever.data.RecipeCache
import com.tms.ahforever.data.RecipeSource
import com.tms.ahforever.data.RankedFarm
import com.tms.ahforever.data.RareFind
import com.tms.ahforever.data.RecentSearches
import com.tms.ahforever.data.ResetCandidate
import com.tms.ahforever.data.ResetSort
import com.tms.ahforever.data.ScoredDeal
import com.tms.ahforever.data.Snapshot
import com.tms.ahforever.data.WatchRow
import com.tms.ahforever.data.Writ
import com.tms.ahforever.data.dataJson
import com.tms.ahforever.data.WritRow
import com.tms.ahforever.data.isConnectivityFailure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.KSerializer
import kotlin.math.roundToLong

/** Screens read everything from here: the latest snapshot, item names, settings, the watch list and price alerts. */
class AppModel(
    private val loader: DataLoader,
    private val store: KeyValueStore,
    private val notifier: AlertNotifying? = null,
    ai: AIEngine? = null,
    /** Where the farm list is downloaded from, and where the last download is kept. */
    private val farmSource: FarmSource? = null,
    private val farmCache: FarmFeedCache? = null,
    /** Where the Professions tool's recipe list is downloaded from, and where the last download is kept. */
    private val recipeSource: RecipeSource? = null,
    private val recipeCache: RecipeCache? = null,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Main.immediate),
    private val flags: DebugFlags = DebugFlags(),
) {
    sealed interface Phase {
        data object Loading : Phase
        data object Ready : Phase
        data class Failed(val message: String) : Phase
    }

    private companion object {
        /** Before watching and alerts were separate, each watched item was saved here with its alert price. */
        const val LEGACY_WATCH_KEY = "ahf.watch"
        const val WATCH_KEY = "ahf.watching"
        const val ALERTS_KEY = "ahf.alerts"
        const val ALERT_LEDGER_KEY = "ahf.alertsTold"
        const val HOUSE_KEY = "ahf.house"
        /** Set once the user has picked a house knowing there are regions. */
        const val REGION_CHOSEN_KEY = "ahf.regionChosen"
        /** The house older servers serve as `current.json`, and whose watch list keeps the plain storage key. */
        const val LEGACY_HOUSE = "pvp-alliance"
        const val SETTINGS_KEY = "ahf.settings"
        const val LIST_PREFERENCES_KEY = "ahf.ui"
        const val RECENT_SEARCHES_KEY = "ahf.recentSearches"
        const val BRIEF_BUDGET_KEY = "ahf.briefBudget"
        const val SCAN_SCOPE_KEY = "ahf.scanScope"
        const val CRAFT_SORT_KEY = "ahf.craftSort"
        const val CRAFT_SKILL_KEY = "ahf.craftSkill"


        val idList: KSerializer<List<ItemID>> = ListSerializer(Int.serializer())
        val alertList: KSerializer<List<PriceAlert>> = ListSerializer(PriceAlert.serializer())

        /** Each house keeps its own lists. The first house the app ever read keeps the plain keys. */
        fun storageKey(base: String, house: String?): String =
            if (house == null || house == LEGACY_HOUSE) base else "$base.$house"
    }

    /**
     * Answers plain-language questions; null when the phone has no model and the cloud isn't set up,
     * and the screens then leave the AI features out.
     */
    var ai: AIEngine? by mutableStateOf(ai)
    /** Whether the assistant may ask the cloud. The engine asks it before a request leaves the phone. */
    val cloudPermission = CloudPermission(store)
    /** Set when the phone could run its own model after a one-time download, which Settings then offers. */
    var modelDownload: ModelDownload? by mutableStateOf(null)

    var snapshot: Snapshot? by mutableStateOf(null)
        private set
    var catalog: ItemCatalog by mutableStateOf(emptyMap())
        private set
    var phase: Phase by mutableStateOf(Phase.Loading)
        private set
    /** No prices to show yet (first launch, or a different house was just picked), and none have failed. */
    val isWaitingForPrices: Boolean get() = snapshot == null && phase == Phase.Loading
    /** Why the last refresh failed while older data stayed on screen. */
    var refreshError: String? by mutableStateOf(null)
        private set
    /** The last refresh couldn't reach the server, so the screens show the saved snapshot. */
    var isOffline: Boolean by mutableStateOf(false)
        private set
    /** Items being followed, in the order they were added. No price needed. */
    var watchList: List<ItemID> by mutableStateOf(emptyList())
        private set
    /** Prices to be told about by a phone notification: optional, and only on watched items. */
    var alerts: List<PriceAlert> by mutableStateOf(emptyList())
        private set
    /** Whether the phone will show notifications; null until it's been checked. */
    var alertPermission: AlertPermission? by mutableStateOf(null)
        private set
    private var alertLedger = AlertLedger()
    var isShowingSampleDeals: Boolean by mutableStateOf(false)
        private set
    /** The houses the server builds; null until it lists them (older servers serve one house). */
    var houseList: HouseList? by mutableStateOf(null)
        private set
    var selectedHouseKey: String? by mutableStateOf(store.getString(HOUSE_KEY))
        private set
    var hasChosenRegion: Boolean by mutableStateOf(store.getString(REGION_CHOSEN_KEY) == "true")
        private set
    var isPickingHouse: Boolean by mutableStateOf(false)
    /** The Search screen's name, category and filters, kept while switching tabs. */
    var searchFilter: AuctionFilter by mutableStateOf(AuctionFilter())

    private var settingsState by mutableStateOf(saved(DealSettings.serializer(), SETTINGS_KEY) ?: DealSettings())
    var settings: DealSettings
        get() = settingsState
        set(value) { settingsState = value; save(DealSettings.serializer(), value, SETTINGS_KEY) }

    private var listPreferencesState by mutableStateOf(saved(ListPreferences.serializer(), LIST_PREFERENCES_KEY) ?: ListPreferences())
    var listPreferences: ListPreferences
        get() = listPreferencesState
        set(value) { listPreferencesState = value; save(ListPreferences.serializer(), value, LIST_PREFERENCES_KEY) }

    private var recentSearchesState by mutableStateOf(saved(RecentSearches.serializer(), RECENT_SEARCHES_KEY) ?: RecentSearches())
    /** What was typed into Search lately, offered again on the Search page. */
    var recentSearches: RecentSearches
        get() = recentSearchesState
        set(value) { recentSearchesState = value; save(RecentSearches.serializer(), value, RECENT_SEARCHES_KEY) }

    /** The budget last used for a Market brief, in copper, so it's there next time. */
    var briefBudget: Copper
        get() = store.getString(BRIEF_BUDGET_KEY)?.toDoubleOrNull() ?: 500_000.0
        set(value) = store.putString(BRIEF_BUDGET_KEY, value.toString())

    /** The part of the market last picked for a Deal scan, so it's picked next time. */
    var scanScope: String
        get() = store.getString(SCAN_SCOPE_KEY) ?: "Armor"
        set(value) = store.putString(SCAN_SCOPE_KEY, value)

    private var craftSortState by mutableStateOf(CraftSort.entries.firstOrNull { it.rawValue == store.getString(CRAFT_SORT_KEY) } ?: CraftSort.Profit)
    /** How a profession's crafts are ordered on its page, remembered like the other lists' choices. */
    var craftSort: CraftSort
        get() = craftSortState
        set(value) { craftSortState = value; store.putString(CRAFT_SORT_KEY, value.rawValue) }

    private var craftSkillState by mutableStateOf(store.getString(CRAFT_SKILL_KEY)?.toIntOrNull() ?: 0)
    /** The highest skill a profession's page shows crafts for; 0 is any. */
    var craftSkill: Int
        get() = craftSkillState
        set(value) { craftSkillState = value; store.putString(CRAFT_SKILL_KEY, value.toString()) }

    /**
     * The farms that are switched on. They come from the server, not the app: the copy kept from the last
     * launch shows first, and [refreshFarms] replaces it.
     */
    var farms: List<Farm> by mutableStateOf(emptyList())
        private set

    /** What a kill at each farm is worth, for the gold-per-hour estimate. */
    var farmDrops: FarmDropFile? by mutableStateOf(null)
        private set

    /** The folder the farms' pictures are downloaded from, as the farm list gives it. */
    var farmArtFolder: String? by mutableStateOf(null)
        private set

    private var farmsFetched = 0L

    init {
        farmCache?.load()?.let { use(it) }
    }

    /**
     * Downloads the current farm list, at most once every ten minutes. A list that can't be fetched or read
     * leaves the kept one in place, and is asked for again the next time.
     */
    suspend fun refreshFarms() {
        val source = farmSource ?: return
        val now = System.currentTimeMillis()
        if (farmsFetched != 0L && now - farmsFetched < 600_000) return
        farmsFetched = now
        val feed = runCatching { source.fetch() }.getOrNull()
        if (feed == null || !use(feed)) {
            farmsFetched = 0L
            return
        }
        farmCache?.save(feed)
    }

    /** Shows a farm list. False, and nothing changes, if it can't be read. */
    private fun use(feed: FarmFeed): Boolean {
        val list = runCatching { feed.resolved() }.getOrNull() ?: return false
        farms = list.farms
        farmDrops = list.drops
        farmArtFolder = list.artFolder
        return true
    }

    /**
     * The recipe list behind the Professions tool; null until one has been downloaded or kept. It comes from
     * the website, not the app: the copy kept from the last launch shows first, and [refreshRecipes] replaces it.
     */
    var recipes: RecipeBook? by mutableStateOf(null)
        private set

    private var recipesFetched = 0L

    init {
        recipeCache?.load()?.let { text -> runCatching { RecipeBook.decode(text) }.getOrNull()?.let { recipes = it } }
    }

    /**
     * Downloads the current recipe list, at launch and then at most once every six hours: recipes change with
     * the game, not with the prices. A list that can't be fetched or read leaves the kept one in place, and is
     * asked for again the next time.
     */
    suspend fun refreshRecipes() {
        val source = recipeSource ?: return
        val now = System.currentTimeMillis()
        if (recipesFetched != 0L && now - recipesFetched < 6 * 3_600_000L) return
        recipesFetched = now
        val text = runCatching { source.fetch() }.getOrNull()
        val book = text?.let { withContext(Dispatchers.Default) { runCatching { RecipeBook.decode(it) }.getOrNull() } }
        if (text == null || book == null || book.recipes.isEmpty()) {
            recipesFetched = 0L
            return
        }
        recipes = book
        withContext(Dispatchers.IO) { recipeCache?.save(text) }
    }

    /** The server answered that it has no house list, so it only serves the single-house files. */
    private var serverHasNoHouseList by mutableStateOf(false)

    init {
        loadWatchAndAlerts(selectedHouseKey)
    }

    // Houses

    val selectedHouse: House? get() = houseList?.house(selectedHouseKey)

    /** Which house's files to read: the chosen one, or the single-house files when there is no choice yet. */
    private val dataHouse: String?
        get() = when {
            serverHasNoHouseList -> null
            houseList == null -> selectedHouseKey
            else -> selectedHouse?.key
        }

    /**
     * Prices only make sense for one region and house, so the app can't be used until both are picked.
     * With a single region on the server, a chosen house is enough.
     */
    val needsHouseChoice: Boolean
        get() {
            val list = houseList ?: return false
            if (list.houses.isEmpty()) return false
            return selectedHouse == null || (!hasChosenRegion && list.availableRegions.size > 1)
        }

    /**
     * Reads a house's watch list and price alerts. A list saved before the two were separate becomes both:
     * every item stays watched, and its price becomes its alert.
     */
    private fun loadWatchAndAlerts(house: String?) {
        alertLedger = saved(AlertLedger.serializer(), storageKey(ALERT_LEDGER_KEY, house)) ?: AlertLedger()
        val watching = saved(idList, storageKey(WATCH_KEY, house))
        if (watching != null) {
            watchList = watching
            // An alert only lives on a watched item, so the Price Alerts list never shows something
            // that has left the watch list.
            val stored = saved(alertList, storageKey(ALERTS_KEY, house)) ?: emptyList()
            alerts = stored.filter { it.id in watching }
            if (alerts != stored) save(alertList, alerts, storageKey(ALERTS_KEY, house))
        } else {
            val old = saved(alertList, storageKey(LEGACY_WATCH_KEY, house)) ?: emptyList()
            watchList = old.map { it.id }
            alerts = old
            if (old.isNotEmpty()) {
                save(idList, watchList, storageKey(WATCH_KEY, house))
                save(alertList, alerts, storageKey(ALERTS_KEY, house))
            }
        }
    }

    fun selectHouse(key: String) {
        isPickingHouse = false
        if (!hasChosenRegion) {
            hasChosenRegion = true
            store.putString(REGION_CHOSEN_KEY, "true")
        }
        if (key == selectedHouseKey && snapshot?.meta?.key == key) return
        selectedHouseKey = key
        store.putString(HOUSE_KEY, key)
        loadWatchAndAlerts(key)
        snapshot = null
        isShowingSampleDeals = false
        phase = Phase.Loading
        scope.launch {
            loader.cachedSnapshot(dataHouse)?.let {
                apply(it.value)
                phase = Phase.Ready
            }
            refresh()
        }
    }

    // Loading

    suspend fun start() {
        // `slowData`: no saved copies and a few seconds' wait on every load, to see the loading skeletons
        // as a slow phone would.
        if (flags.slowData) {
            refresh()
            return
        }
        if (houseList == null) loader.cachedHouses()?.let { houseList = it.value }
        if (snapshot == null) loader.cachedSnapshot(dataHouse)?.let { apply(it.value) }
        if (catalog.isEmpty()) loader.cachedCatalog()?.let { catalog = it.value }
        if (snapshot != null) phase = Phase.Ready
        notifier?.let { alertPermission = it.permission() }
        refresh()
    }

    suspend fun refresh(force: Boolean = false) {
        if (flags.slowData) delay(4_000)
        // Servers from before multi-house support have no houses.json; then the app reads the single house.
        try {
            val loaded = loader.houses(forceRefresh = force)
            houseList = loaded.value
            serverHasNoHouseList = false
            isOffline = loaded.isOffline
        } catch (error: DataLoaderError.Http) {
            if (error.code == 404) {
                houseList = null
                serverHasNoHouseList = true
            }
        } catch (error: Exception) {
            // Offline with no saved list: keep whatever we had.
            isOffline = error.isConnectivityFailure
        }
        if (needsHouseChoice) isPickingHouse = true
        // Prices and names load on their own, so a missing copy of one never hides the other.
        val house = dataHouse
        val (loadedSnapshot, loadedCatalog) = coroutineScope {
            val latest = async { runCatching { loader.snapshot(house, forceRefresh = force) } }
            val names = async { runCatching { loader.catalog() } }
            latest.await() to names.await()
        }
        loadedCatalog.getOrNull()?.let { catalog = it.value }
        loadedSnapshot.fold(
            onSuccess = { loaded ->
                apply(loaded.value)
                refreshError = loaded.refreshError ?: loadedCatalog.getOrNull()?.refreshError
                isOffline = loaded.isOffline
                phase = Phase.Ready
                // Only fresh prices set off alerts, never the saved copy shown while offline.
                if (refreshError == null && !loaded.isOffline) sendDueAlerts()
                if (refreshError == null) prefetchWatchedHistory()
            },
            onFailure = { error ->
                isOffline = error.isConnectivityFailure
                val message = error.message ?: "The prices couldn't be read."
                if (snapshot == null) phase = Phase.Failed(message) else refreshError = message
            },
        )
    }

    /** Saves the price charts of watched items while online, so they still show offline. */
    private fun prefetchWatchedHistory() {
        val ids = (watchList + alerts.map { it.id }).distinct()
        if (ids.isEmpty()) return
        val house = dataHouse
        val shards = snapshot?.meta?.shardCount ?: 64
        scope.launch { loader.prefetchHistory(ids, house, shards) }
    }

    suspend fun history(id: ItemID): ItemHistory? = loader.history(id, dataHouse, snapshot?.meta?.shardCount ?: 64)

    private fun apply(value: Snapshot) {
        snapshot = value
        if (flags.sampleDeals && value.deals.isEmpty()) {
            snapshot = sampleDeals(value)
            isShowingSampleDeals = snapshot?.deals?.isNotEmpty() == true
        }
    }

    /**
     * Only for checking the deal rows while the live list is empty. Prices are real, "usual" is invented,
     * and Auctions labels the rows as samples. Turned on with the `sampleDeals` debug flag.
     */
    private fun sampleDeals(snapshot: Snapshot): Snapshot {
        val rare = snapshot.rare.firstOrNull { it.q >= 3 && catalog[it.id] != null && snapshot.items[it.id] != null }?.id
        val deals = listOf(12360 to 0.65, (rare ?: 12360) to 0.58).mapIndexedNotNull { index, (id, share) ->
            val price = snapshot.items[id]
            if ((index > 0 && id == 12360) || price == null) null
            else Deal(id, price.min, (price.min / share).roundToLong().toDouble(), price.quantity,
                listOf(CheapListing(price.min, minOf(price.quantity, 5))))
        }
        return snapshot.copy(deals = deals)
    }

    // Lookups

    /** An item the live list doesn't know (it only knows items seen on sale) still gets its name from the recipe list. */
    fun item(id: ItemID): CatalogItem = catalog[id]?.let { CatalogItem.of(id, it) }
        ?: recipes?.names?.get(id)?.let { CatalogItem(id = id, name = it, quality = 1, iconFileID = null) }
        ?: CatalogItem.of(id, null)
    fun price(id: ItemID): ItemPrice? = snapshot?.items?.get(id)
    fun dealCandidate(id: ItemID): Deal? = snapshot?.deals?.firstOrNull { it.id == id }
    fun writ(id: ItemID): Writ? = snapshot?.writs?.firstOrNull { it.id == id }
    fun isWatching(id: ItemID): Boolean = id in watchList
    fun alert(id: ItemID): PriceAlert? = alerts.firstOrNull { it.id == id }

    private val prices: Map<ItemID, ItemPrice> get() = snapshot?.items ?: emptyMap()

    val deals: List<ScoredDeal> by derivedStateOf {
        val names = catalog
        DealFilter.apply(Lists.named(snapshot?.deals ?: emptyList(), names) { it.id }, settings) { names[it]?.quality }
    }
    /**
     * Ranked by gold per hour at this house's prices; by level until the prices are in.
     * No choice yet means the single-house files, which are PvP · Alliance.
     */
    val bestFarms: List<RankedFarm> by derivedStateOf {
        val items = snapshot?.items
        FarmCatalog.bestFarms(farms, farmDrops, if (selectedHouse != null) selectedHouse?.farmFaction else "Alliance",
            price = items?.let { listed -> { id: ItemID -> FarmEarnings.sellPrice(listed[id]) } })
    }
    /** Each profession with how many of its crafts make money at this house's prices. Empty without a recipe list. */
    val professionSummaries: List<ProfessionSummary> by derivedStateOf {
        val book = recipes ?: return@derivedStateOf emptyList()
        val listed = prices
        Crafts.summaries(book) { listed[it] }
    }
    val watchRows: List<WatchRow> by derivedStateOf { Lists.watch(watchList, prices) }
    val alertRows: List<AlertRow> by derivedStateOf { Lists.alerts(alerts, prices) }
    val alertsMetCount: Int by derivedStateOf { alertRows.count { it.isMet } }
    val flipRows: List<Flip> by derivedStateOf {
        Lists.flips(Lists.named(snapshot?.flips ?: emptyList(), catalog) { it.id }, settings, listPreferences.flipSort)
    }
    val rareRows: List<RareFind> by derivedStateOf {
        Lists.rare(Lists.named(snapshot?.rare ?: emptyList(), catalog) { it.id }, listPreferences.rareFilter)
    }
    fun resetRows(sort: ResetSort): List<ResetCandidate> =
        Lists.resets(Lists.named(snapshot?.resets ?: emptyList(), catalog) { it.id }, settings, sort)
    val writRows: List<WritRow> by derivedStateOf {
        Lists.writs(Lists.named(snapshot?.writs ?: emptyList(), catalog) { it.id }, listPreferences.profession, listPreferences.hideBoP)
    }
    val lootIndex: LootIndex by derivedStateOf { LootIndex(catalog, prices) }

    // Watch list

    /**
     * Adds or removes a watched item. Taking an item off the watch list also drops its price alert:
     * someone who has stopped following an item doesn't want to be told about it.
     */
    fun setWatching(id: ItemID, watching: Boolean) {
        watchList = watchList.filter { it != id } + if (watching) listOf(id) else emptyList()
        save(idList, watchList, storageKey(WATCH_KEY, listsHouse))
        if (!watching && alert(id) != null) removeAlert(id)
    }

    // Price alerts

    /**
     * Sets or changes an item's alert, and asks to send notifications the first time.
     * An alert puts the item on the watch list if it isn't there already.
     */
    fun setAlert(id: ItemID, price: Copper) {
        if (id !in watchList) setWatching(id, true)
        val alert = PriceAlert(id, price)
        alerts = alerts.filter { it.id != id } + alert
        alertLedger = alertLedger.arm(alert, price(id))
        saveAlerts()
        scope.launch { askToNotify() }
    }

    fun removeAlert(id: ItemID) {
        alerts = alerts.filter { it.id != id }
        alertLedger = alertLedger.forget(id)
        saveAlerts()
    }

    /** Asks the person to allow notifications if they haven't been asked, and records the answer. */
    suspend fun askToNotify() {
        val notifier = notifier ?: return
        alertPermission = notifier.requestPermission()
    }

    /** Checks again whether notifications are allowed, after the person has been to the phone's settings. */
    suspend fun recheckPermission() {
        notifier?.let { alertPermission = it.permission() }
    }

    /** Posts a notification for each alert the new prices have just met. */
    private fun sendDueAlerts() {
        val snapshot = snapshot ?: return
        if (alerts.isEmpty()) return
        val (ledger, due) = alertLedger.due(alerts, snapshot.items)
        if (ledger != alertLedger) {
            alertLedger = ledger
            save(AlertLedger.serializer(), ledger, storageKey(ALERT_LEDGER_KEY, listsHouse))
        }
        val notifier = notifier ?: return
        if (due.isEmpty()) return
        val market = snapshot.meta.displayLabel
        notifier.post(due.mapNotNull { alert ->
            snapshot.items[alert.id]?.let { AlertText.note(alert, item(alert.id).name, it, market) }
        })
    }

    /** Fetches the newest prices so alerts can fire while the app is in the background. */
    suspend fun checkAlertsInBackground() {
        if (alerts.isEmpty()) return
        if (catalog.isEmpty()) loader.cachedCatalog()?.let { catalog = it.value }
        refresh()
    }

    private fun saveAlerts() {
        save(alertList, alerts, storageKey(ALERTS_KEY, listsHouse))
        save(AlertLedger.serializer(), alertLedger, storageKey(ALERT_LEDGER_KEY, listsHouse))
    }

    /** The house whose lists are loaded. */
    private val listsHouse: String? get() = dataHouse ?: selectedHouseKey

    /** Saved values are written in the same JSON shapes the iPhone app uses. */
    private fun <T> saved(serializer: KSerializer<T>, key: String): T? =
        store.getString(key)?.let { runCatching { dataJson.decodeFromString(serializer, it) }.getOrNull() }

    private fun <T> save(serializer: KSerializer<T>, value: T, key: String) {
        runCatching { store.putString(key, dataJson.encodeToString(serializer, value)) }
    }
}

/** Switches for checking the app, set from the launch intent in debug builds. All are off in a release build. */
data class DebugFlags(
    /** No saved copies and a few seconds' wait on every load. */
    val slowData: Boolean = false,
    /** Labelled sample rows while the live deals list is empty. */
    val sampleDeals: Boolean = false,
    /** Fixed answers in place of the AI models. */
    val fakeAI: Boolean = false,
    /** A stand-in store for the membership that charges nothing. */
    val fakeStore: Boolean = false,
    /** Another copy of the data, e.g. `http://10.0.2.2:8765/data/`. */
    val dataBaseURL: String? = null,
)

val LocalAppModel = staticCompositionLocalOf<AppModel> { error("No app model") }

/** How often an open app looks for new prices: just past the five minutes the server's copies are cached for. */
const val REFRESH_EVERY_MS = (5 * 60 + 5) * 1000L
