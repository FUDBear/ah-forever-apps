import Foundation
import Observation

/// Screens read everything from here: the latest snapshot, item names, settings, the watch list and price alerts.
@MainActor
@Observable
final class AppModel {
    enum Phase: Equatable {
        case loading
        case ready
        case failed(String)
    }

    /// Before watching and alerts were separate, each watched item was saved here with its alert price.
    private static let legacyWatchKey = "ahf.watch"
    private static let watchKey = "ahf.watching"
    private static let alertsKey = "ahf.alerts"
    private static let alertLedgerKey = "ahf.alertsTold"
    private static let houseKey = "ahf.house"
    /// Set once the user has picked a house knowing there are regions. People who chose before regions
    /// existed only ever saw US houses, so they're asked again.
    private static let regionChosenKey = "ahf.regionChosen"
    /// The house older servers serve as `current.json`, and whose watch list keeps the old storage key.
    private static let legacyHouse = "pvp-alliance"
    private static let settingsKey = "ahf.settings"
    private static let listPreferencesKey = "ahf.ui"
    private static let recentSearchesKey = "ahf.recentSearches"

    private(set) var snapshot: Snapshot? {
        didSet { cachedCraftSummaries = nil }
    }
    private(set) var catalog: ItemCatalog = [:] {
        didSet { cachedLootIndex = nil }
    }
    private(set) var phase: Phase = .loading
    /// No prices to show yet (first launch, or a different house was just picked), and none have failed.
    var isWaitingForPrices: Bool { snapshot == nil && phase == .loading }
    /// Why the last refresh failed while older data stayed on screen.
    private(set) var refreshError: String?
    /// The last refresh couldn't reach the server, so the screens show the saved snapshot.
    private(set) var isOffline = false
    /// Items being followed, in the order they were added. No price needed.
    private(set) var watchList: [ItemID] = []
    /// Prices to be told about by a phone notification: optional, and only on watched items.
    private(set) var alerts: [PriceAlert] = []
    /// Whether the phone will show notifications; nil until it's been checked.
    private(set) var alertPermission: AlertPermission?
    @ObservationIgnored private var alertLedger = AlertLedger()
    @ObservationIgnored private let notifier: (any AlertNotifying)?
    /// Answers plain-language questions; nil when the phone has no model and the cloud isn't set up,
    /// and the screens then leave the AI features out.
    @ObservationIgnored let ai: (any AIEngine)?
    /// Whether the assistant may ask the cloud. The engine asks it before a request leaves the phone.
    @ObservationIgnored let cloudPermission: CloudPermission
    private(set) var isShowingSampleDeals = false
    /// The houses the server builds; nil until it lists them (older servers serve one house).
    private(set) var houseList: HouseList?
    private(set) var selectedHouseKey: String?
    private(set) var hasChosenRegion: Bool
    var isPickingHouse = false
    /// The Search screen's name, category and filters, kept while switching tabs.
    var searchFilter = AuctionFilter()
    var settings: DealSettings {
        didSet { save(settings, forKey: Self.settingsKey) }
    }
    var listPreferences: ListPreferences {
        didSet { save(listPreferences, forKey: Self.listPreferencesKey) }
    }
    /// What was typed into Search lately, offered again on the Search page.
    var recentSearches: RecentSearches {
        didSet { save(recentSearches, forKey: Self.recentSearchesKey) }
    }
    /// The farms that are switched on. They come from the server, not the app: the copy kept from the last
    /// launch shows first, and `refreshFarms` replaces it.
    private(set) var farms: [Farm] = []
    /// What a kill at each farm is worth, for the gold-per-hour estimate.
    private(set) var farmDrops: FarmDropFile?
    @ObservationIgnored private let farmSource: (any FarmSource)?
    @ObservationIgnored private let farmCache: FarmFeedCache?
    @ObservationIgnored private var farmsFetched: Date?
    /// The recipe list behind the Professions tool. It comes from the site: the copy kept on the phone shows
    /// first, and a newer one replaces it when the site has one.
    private(set) var recipes: RecipeBook? {
        didSet { cachedCraftSummaries = nil }
    }
    @ObservationIgnored private var cachedCraftSummaries: [Crafts.Summary]?

    @ObservationIgnored private let loader: DataLoader
    @ObservationIgnored private let defaults: UserDefaults
    @ObservationIgnored private var cachedLootIndex: LootIndex?
    /// The server answered that it has no house list, so it only serves the single-house files.
    private var serverHasNoHouseList = false

    init(loader: DataLoader = DataLoader(), defaults: UserDefaults = .standard, notifier: (any AlertNotifying)? = nil,
         ai: (any AIEngine)? = nil, cloudPermission: CloudPermission? = nil,
         farmSource: (any FarmSource)? = nil, farmCache: FarmFeedCache? = nil) {
        self.farmSource = farmSource
        self.farmCache = farmCache
        self.loader = loader
        self.defaults = defaults
        self.notifier = notifier
        self.ai = ai
        self.cloudPermission = cloudPermission ?? CloudPermission(defaults: defaults)
        func saved<T: Decodable>(_ type: T.Type, _ key: String) -> T? {
            defaults.data(forKey: key).flatMap { try? JSONDecoder().decode(type, from: $0) }
        }
        let house = defaults.string(forKey: Self.houseKey)
        selectedHouseKey = house
        hasChosenRegion = defaults.bool(forKey: Self.regionChosenKey)
        settings = saved(DealSettings.self, Self.settingsKey) ?? DealSettings()
        listPreferences = saved(ListPreferences.self, Self.listPreferencesKey) ?? ListPreferences()
        recentSearches = saved(RecentSearches.self, Self.recentSearchesKey) ?? RecentSearches()
        loadWatchAndAlerts(for: house)
        if let kept = farmCache?.load() { use(kept) }
    }

    // MARK: - Farms

    /// Downloads the current farm list, at most once every ten minutes. A list that can't be fetched or
    /// read leaves the kept one in place, and is asked for again the next time.
    func refreshFarms() async {
        guard let farmSource else { return }
        if let farmsFetched, Date().timeIntervalSince(farmsFetched) < 600 { return }
        farmsFetched = Date()
        guard let feed = try? await farmSource.fetch(), use(feed) else {
            farmsFetched = nil
            return
        }
        farmCache?.save(feed)
    }

    /// Shows a farm list. False, and nothing changes, if it can't be read.
    @discardableResult private func use(_ feed: FarmFeed) -> Bool {
        guard let list = try? feed.resolved() else { return false }
        farms = list.farms
        farmDrops = list.drops
        FarmArt.shared.folder = list.artFolder
        return true
    }

    // MARK: - Loading

    // MARK: - Houses

    var selectedHouse: House? { houseList?.house(selectedHouseKey) }

    /// Which house's files to read: the chosen one, or the single-house files when there is no choice yet.
    private var dataHouse: String? {
        if serverHasNoHouseList { return nil }
        return houseList == nil ? selectedHouseKey : selectedHouse?.key
    }

    /// Prices only make sense for one region and house, so the app can't be used until both are picked.
    /// With a single region on the server, a chosen house is enough.
    var needsHouseChoice: Bool {
        guard let list = houseList, !list.houses.isEmpty else { return false }
        return selectedHouse == nil || (!hasChosenRegion && list.availableRegions.count > 1)
    }

    /// Each house keeps its own lists. The first house the app ever read keeps the plain keys.
    private static func storageKey(_ base: String, for house: String?) -> String {
        guard let house, house != legacyHouse else { return base }
        return "\(base).\(house)"
    }

    /// Reads a house's watch list and price alerts. A list saved before the two were separate becomes both:
    /// every item stays watched, and its price becomes its alert.
    private func loadWatchAndAlerts(for house: String?) {
        func saved<T: Decodable>(_ type: T.Type, _ base: String) -> T? {
            defaults.data(forKey: Self.storageKey(base, for: house)).flatMap { try? JSONDecoder().decode(type, from: $0) }
        }
        alertLedger = saved(AlertLedger.self, Self.alertLedgerKey) ?? AlertLedger()
        if let watching = saved([ItemID].self, Self.watchKey) {
            watchList = watching
            // An alert only lives on a watched item, so the Price Alerts list never shows something
            // that has left the watch list.
            let stored = saved([PriceAlert].self, Self.alertsKey) ?? []
            alerts = stored.filter { watching.contains($0.id) }
            if alerts != stored { save(alerts, forKey: Self.storageKey(Self.alertsKey, for: house)) }
        } else {
            let old = saved([PriceAlert].self, Self.legacyWatchKey) ?? []
            watchList = old.map(\.id)
            alerts = old
            if !old.isEmpty {
                save(watchList, forKey: Self.storageKey(Self.watchKey, for: house))
                save(alerts, forKey: Self.storageKey(Self.alertsKey, for: house))
            }
        }
    }

    func selectHouse(_ key: String) {
        isPickingHouse = false
        if !hasChosenRegion {
            hasChosenRegion = true
            defaults.set(true, forKey: Self.regionChosenKey)
        }
        guard key != selectedHouseKey || snapshot?.meta.key != key else { return }
        selectedHouseKey = key
        defaults.set(key, forKey: Self.houseKey)
        loadWatchAndAlerts(for: key)
        snapshot = nil
        cachedLootIndex = nil
        isShowingSampleDeals = false
        phase = .loading
        Task {
            if let saved = await loader.cachedSnapshot(house: dataHouse) {
                apply(saved.value)
                phase = .ready
            }
            await refresh()
        }
    }

    // MARK: - Loading

    func start() async {
        #if DEBUG
        // `-slowData`: no saved copies and a few seconds' wait on every load, to see the loading skeletons
        // as a slow phone would.
        if Self.isSlowData {
            await refresh()
            return
        }
        #endif
        if houseList == nil, let saved = await loader.cachedHouses() { houseList = saved.value }
        if snapshot == nil, let saved = await loader.cachedSnapshot(house: dataHouse) { apply(saved.value) }
        if catalog.isEmpty, let saved = await loader.cachedCatalog() { catalog = saved.value }
        if recipes == nil, let saved = await loader.cachedRecipes() { recipes = saved.value }
        if snapshot != nil { phase = .ready }
        if let notifier { alertPermission = await notifier.permission() }
        await refresh()
    }

    #if DEBUG
    private static let isSlowData = ProcessInfo.processInfo.arguments.contains("-slowData")
    #endif

    /// How often an app left open asks for newer prices: just over the five minutes a saved copy counts as
    /// current, so every tick really asks.
    static let refreshEvery: Duration = .seconds(5 * 60 + 5)

    func refresh(force: Bool = false) async {
        #if DEBUG
        if Self.isSlowData { try? await Task.sleep(for: .seconds(4)) }
        #endif
        // Servers from before multi-house support have no houses.json; then the app reads the single house.
        do {
            let loaded = try await loader.houses(forceRefresh: force)
            houseList = loaded.value
            serverHasNoHouseList = false
            isOffline = loaded.isOffline
        } catch DataLoaderError.http(404, _) {
            houseList = nil
            serverHasNoHouseList = true
        } catch {
            // Offline with no saved list: keep whatever we had.
            isOffline = error.isConnectivityFailure
        }
        if needsHouseChoice { isPickingHouse = true }
        // Prices and names load on their own, so a missing copy of one never hides the other.
        let loader = loader, house = dataHouse
        async let latest = Self.capture { try await loader.snapshot(house: house, forceRefresh: force) }
        async let names = Self.capture { try await loader.catalog() }
        // The loader keeps a copy for six hours before asking the site again; a failed fetch leaves the kept one.
        async let book = Self.capture { try await loader.recipes() }
        let (loadedSnapshot, loadedCatalog, loadedRecipes) = await (latest, names, book)
        if case .success(let loaded) = loadedCatalog { catalog = loaded.value }
        if case .success(let loaded) = loadedRecipes, recipes != loaded.value { recipes = loaded.value }
        switch loadedSnapshot {
        case .success(let loaded):
            apply(loaded.value)
            refreshError = loaded.refreshError ?? (try? loadedCatalog.get())?.refreshError
            isOffline = loaded.isOffline
            phase = .ready
            // Only fresh prices set off alerts, never the saved copy shown while offline.
            if refreshError == nil, !loaded.isOffline { sendDueAlerts() }
            if refreshError == nil { prefetchWatchedHistory() }
        case .failure(let error):
            isOffline = error.isConnectivityFailure
            if snapshot == nil {
                phase = .failed(error.localizedDescription)
            } else {
                refreshError = error.localizedDescription
            }
        }
    }

    private nonisolated static func capture<T: Sendable>(_ body: @Sendable () async throws -> T) async -> Result<T, any Error> {
        do { return .success(try await body()) } catch { return .failure(error) }
    }

    /// Saves the price charts of watched items while online, so they still show offline.
    private func prefetchWatchedHistory() {
        let ids = Array(Set(watchList).union(alerts.map(\.id))), house = dataHouse, shards = snapshot?.meta.shardCount ?? 64
        guard !ids.isEmpty else { return }
        Task(priority: .utility) { [loader] in await loader.prefetchHistory(for: ids, house: house, shardCount: shards) }
    }

    func history(for id: ItemID) async -> ItemHistory? {
        await loader.history(for: id, house: dataHouse, shardCount: snapshot?.meta.shardCount ?? 64)
    }

    private func apply(_ value: Snapshot) {
        snapshot = value
        cachedLootIndex = nil
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-sampleDeals"), value.deals.isEmpty {
            snapshot = SampleDeals.adding(to: value, catalog: catalog)
            isShowingSampleDeals = snapshot?.deals.isEmpty == false
        }
        #endif
    }

    // MARK: - Lookups

    /// The live item list only knows items seen on sale; a recipe's vendor materials get their name from the recipe list.
    func item(_ id: ItemID) -> CatalogItem {
        var item = CatalogItem(id: id, info: catalog[id])
        if catalog[id] == nil, let name = recipes?.names[id] { item.name = name }
        return item
    }
    func price(_ id: ItemID) -> ItemPrice? { snapshot?.items[id] }
    func dealCandidate(_ id: ItemID) -> Deal? { snapshot?.deals.first { $0.id == id } }
    func writ(_ id: ItemID) -> Writ? { snapshot?.writs.first { $0.id == id } }
    func isWatching(_ id: ItemID) -> Bool { watchList.contains(id) }
    func alert(for id: ItemID) -> PriceAlert? { alerts.first { $0.id == id } }

    var deals: [ScoredDeal] {
        let catalog = catalog
        return DealFilter.apply(Lists.named(snapshot?.deals ?? [], in: catalog), settings: settings, quality: { catalog[$0]?.quality })
    }
    /// Ranked by gold per hour at this house's prices; by level until the prices are in.
    var bestFarms: [RankedFarm] {
        // No choice yet means the single-house files, which are PvP · Alliance.
        let items = snapshot?.items
        return FarmCatalog.bestFarms(farms, drops: farmDrops, faction: selectedHouse.map(\.farmFaction) ?? "Alliance",
                                     price: items.map { items in { FarmEarnings.sellPrice(items[$0]) } })
    }
    /// Every profession with how many of its crafts make money at this house's prices. Empty without a recipe list.
    var craftSummaries: [Crafts.Summary] {
        if let cachedCraftSummaries { return cachedCraftSummaries }
        guard let recipes else { return [] }
        let items = snapshot?.items ?? [:]
        let summaries = Crafts.summaries(recipes) { items[$0] }
        cachedCraftSummaries = summaries
        return summaries
    }
    /// One profession's crafts, sorted and filtered as the Professions pages are set.
    func crafts(for profession: Int) -> Crafts.ProfessionCrafts {
        guard let recipes else { return Crafts.ProfessionCrafts(crafts: [], cooldowns: [], unpriced: 0) }
        let items = snapshot?.items ?? [:]
        return Crafts.professionCrafts(recipes, profession: profession, maxSkill: listPreferences.craftMaxSkill,
                                       sort: listPreferences.craftSort ?? .profit) { items[$0] }
    }
    func craft(_ recipeID: Int) -> Craft? {
        guard let recipes, let recipe = recipes.recipes.first(where: { $0.id == recipeID }) else { return nil }
        let items = snapshot?.items ?? [:]
        return Crafts.craft(recipe, book: recipes) { items[$0] }
    }
    var watchRows: [WatchRow] { Lists.watch(watchList, prices: snapshot?.items ?? [:]) }
    var alertRows: [AlertRow] { Lists.alerts(alerts, prices: snapshot?.items ?? [:]) }
    var alertsMetCount: Int { alertRows.filter(\.isMet).count }
    var flipRows: [Flip] { Lists.flips(Lists.named(snapshot?.flips ?? [], in: catalog), settings: settings, sort: listPreferences.flipSort) }
    var rareRows: [RareFind] { Lists.rare(Lists.named(snapshot?.rare ?? [], in: catalog), filter: listPreferences.rareFilter) }
    func resetRows(sort: ResetSort) -> [ResetCandidate] {
        Lists.resets(Lists.named(snapshot?.resets ?? [], in: catalog), settings: settings, sort: sort)
    }
    var writRows: [WritRow] {
        Lists.writs(Lists.named(snapshot?.writs ?? [], in: catalog), profession: listPreferences.profession, hideBoP: listPreferences.hideBoP)
    }

    var lootIndex: LootIndex {
        if let cachedLootIndex { return cachedLootIndex }
        let index = LootIndex(catalog: catalog, prices: snapshot?.items ?? [:])
        cachedLootIndex = index
        return index
    }

    // MARK: - Watch list

    /// Adds or removes a watched item. Taking an item off the watch list also drops its price alert:
    /// someone who has stopped following an item doesn't want to be told about it.
    func setWatching(_ id: ItemID, _ watching: Bool) {
        watchList.removeAll { $0 == id }
        if watching { watchList.append(id) }
        save(watchList, forKey: Self.storageKey(Self.watchKey, for: listsHouse))
        if !watching, alert(for: id) != nil { removeAlert(id) }
    }

    // MARK: - Price alerts

    /// Sets or changes an item's alert, and asks to send notifications the first time.
    /// An alert puts the item on the watch list if it isn't there already.
    func setAlert(_ id: ItemID, price: Copper) {
        if !watchList.contains(id) { setWatching(id, true) }
        let alert = PriceAlert(id: id, price: price)
        alerts.removeAll { $0.id == id }
        alerts.append(alert)
        alertLedger.arm(alert, currentPrice: self.price(id))
        saveAlerts()
        Task { await askToNotify() }
    }

    func removeAlert(_ id: ItemID) {
        alerts.removeAll { $0.id == id }
        alertLedger.forget(id)
        saveAlerts()
    }

    /// Asks the person to allow notifications if they haven't been asked, and records the answer.
    func askToNotify() async {
        guard let notifier else { return }
        alertPermission = await notifier.requestPermission()
    }

    /// Checks again whether notifications are allowed, after the person has been to the Settings app.
    func recheckPermission() async {
        if let notifier { alertPermission = await notifier.permission() }
    }

    /// Posts a notification for each alert the new prices have just met.
    private func sendDueAlerts() {
        guard let snapshot, !alerts.isEmpty else { return }
        let before = alertLedger
        let due = alertLedger.due(alerts, prices: snapshot.items)
        if alertLedger != before { save(alertLedger, forKey: Self.storageKey(Self.alertLedgerKey, for: listsHouse)) }
        guard let notifier, !due.isEmpty else { return }
        let market = snapshot.meta.displayLabel
        notifier.post(due.compactMap { alert in
            snapshot.items[alert.id].map { AlertText.note(for: alert, name: item(alert.id).name, price: $0, market: market) }
        })
    }

    /// Fetches the newest prices so alerts can fire while the app is in the background.
    func checkAlertsInBackground() async {
        guard !alerts.isEmpty else { return }
        if catalog.isEmpty, let saved = await loader.cachedCatalog() { catalog = saved.value }
        await refresh()
    }

    private func saveAlerts() {
        save(alerts, forKey: Self.storageKey(Self.alertsKey, for: listsHouse))
        save(alertLedger, forKey: Self.storageKey(Self.alertLedgerKey, for: listsHouse))
    }

    /// The house whose lists are loaded.
    private var listsHouse: String? { dataHouse ?? selectedHouseKey }

    private func save<T: Encodable>(_ value: T, forKey key: String) {
        if let data = try? JSONEncoder().encode(value) { defaults.set(data, forKey: key) }
    }
}

#if DEBUG
/// Only for checking the deal rows while the live list is empty. Prices are real, "usual" is invented,
/// and Home labels the rows as samples. Turn on with the `-sampleDeals` launch argument.
private enum SampleDeals {
    static func adding(to snapshot: Snapshot, catalog: ItemCatalog) -> Snapshot {
        var copy = snapshot
        let rare = snapshot.rare.first { $0.q >= 3 && catalog[$0.id] != nil && snapshot.items[$0.id] != nil }?.id
        copy.deals = [(12360, 0.65), (rare ?? 12360, 0.58)].enumerated().compactMap { index, sample in
            guard index == 0 || sample.0 != 12360, let price = snapshot.items[sample.0] else { return nil }
            let cheap = [CheapListing(unitPrice: price.min, quantity: min(price.quantity, 5))]
            return Deal(id: sample.0, min: price.min, usual: (price.min / sample.1).rounded(),
                        qty: price.quantity, cheap: cheap)
        }
        return copy
    }
}
#endif
