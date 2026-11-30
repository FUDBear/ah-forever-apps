import Foundation

protocol HTTPTransport: Sendable {
    func get(_ url: URL, headers: [String: String]) async throws -> (Data, HTTPURLResponse)
}

struct URLSessionTransport: HTTPTransport {
    var session: URLSession = .shared

    func get(_ url: URL, headers: [String: String]) async throws -> (Data, HTTPURLResponse) {
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 30)
        headers.forEach { request.setValue($1, forHTTPHeaderField: $0) }
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else { throw URLError(.badServerResponse) }
        return (data, http)
    }
}

#if DEBUG
/// Fails every request the way iOS does with no connection.
struct OfflineTransport: HTTPTransport {
    func get(_ url: URL, headers: [String: String]) async throws -> (Data, HTTPURLResponse) {
        throw URLError(.notConnectedToInternet)
    }
}
#endif

enum DataResource: Sendable, Hashable {
    case houses
    case items
    /// A house's prices; nil is the single-house file older servers write.
    case current(house: String?)
    case historyShard(house: String?, Int)
    /// The recipe list behind the Professions tool. One of the site's own files, beside the data folder.
    case recipes

    var path: String {
        switch self {
        case .houses: "houses.json"
        case .items: "items.json"
        case .recipes: "recipes.json"
        case .current(let house): house.map { "\($0)/current.json" } ?? "current.json"
        case .historyShard(let house, let n): (house.map { "\($0)/" } ?? "") + "hist/\(n).json"
        }
    }

    var cacheName: String { path.replacingOccurrences(of: "/", with: "-") }

    /// How long a saved copy is used without asking the server.
    var maxAge: TimeInterval {
        switch self {
        case .houses: 30 * 60
        case .current: 5 * 60
        case .items: 24 * 3_600
        case .historyShard: 15 * 60
        // Recipes only change when the game does.
        case .recipes: 6 * 3_600
        }
    }
}

struct Loaded<Value: Sendable>: Sendable {
    enum Source: Sendable, Equatable { case network, revalidated, cache, staleCache }

    var value: Value
    var source: Source
    var fetchedAt: Date
    /// Set when the network failed and a saved copy was used instead.
    var refreshError: String?
    /// The refresh failed because the device couldn't reach the server, not because the server failed.
    var isOffline = false
}

extension Error {
    /// No connection, or the server couldn't be reached at all.
    var isConnectivityFailure: Bool {
        guard let error = self as? URLError else { return false }
        return [.notConnectedToInternet, .networkConnectionLost, .cannotFindHost, .cannotConnectToHost,
                .dnsLookupFailed, .timedOut, .dataNotAllowed, .internationalRoamingOff,
                .callIsActive].contains(error.code)
    }
}

enum DataLoaderError: LocalizedError, Equatable {
    case http(Int, String)

    var errorDescription: String? {
        switch self {
        case .http(let status, let path): "\(path): HTTP \(status)"
        }
    }
}

/// Reads the public JSON, keeping the last good copy on disk.
///
/// A copy younger than the resource's `maxAge` is used as is. Older copies are revalidated with
/// `If-None-Match` / `If-Modified-Since`, and are still served if the network fails, so the last snapshot
/// stays usable offline. A response is only saved once it has decoded, so a bad download can't replace
/// good data. Copies live in Application Support (which iOS doesn't clear to free space, unlike Caches),
/// left out of iCloud backups since they can always be downloaded again.
actor DataLoader {
    static let liveBaseURL = URL(string: "https://forever-ah-scout.web.app/data/")!
    /// The recipe list is one of the site's own files, so it sits beside the data folder, not in it.
    static let liveRecipesURL = URL(string: "https://forever-ah-scout.web.app/recipes.json")!

    private struct CacheInfo: Codable {
        var etag: String?
        var lastModified: String?
        var fetchedAt: Date
    }

    private let baseURL: URL
    private let recipesURL: URL
    private let transport: any HTTPTransport
    private let directory: URL
    private let now: @Sendable () -> Date
    private let decoder = JSONDecoder()
    private var memory: [DataResource: (value: any Sendable, info: Date)] = [:]

    init(baseURL: URL = DataLoader.liveBaseURL,
         transport: any HTTPTransport = URLSessionTransport(),
         cacheDirectory: URL? = nil,
         now: @escaping @Sendable () -> Date = { .now }) {
        self.baseURL = baseURL
        // Another copy of the data (tests, a local server) keeps its recipe list in the same place: one folder up.
        recipesURL = baseURL == Self.liveBaseURL ? Self.liveRecipesURL
            : baseURL.deletingLastPathComponent().appendingPathComponent(DataResource.recipes.path)
        #if DEBUG
        // For checking the offline screens: launch with -simulateOffline.
        self.transport = ProcessInfo.processInfo.arguments.contains("-simulateOffline") ? OfflineTransport() : transport
        #else
        self.transport = transport
        #endif
        self.now = now
        directory = cacheDirectory ?? Self.defaultDirectory()
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }

    /// Application Support/AuctionData, moving over the copies older builds kept in Caches.
    private static func defaultDirectory() -> URL {
        let files = FileManager.default
        var url = files.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("AuctionData", isDirectory: true)
        let old = files.urls(for: .cachesDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("AuctionData", isDirectory: true)
        if !files.fileExists(atPath: url.path), files.fileExists(atPath: old.path) {
            try? files.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? files.moveItem(at: old, to: url)
        }
        try? files.createDirectory(at: url, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? url.setResourceValues(values)
        return url
    }

    func snapshot(house: String? = nil, forceRefresh: Bool = false) async throws -> Loaded<Snapshot> {
        try await load(.current(house: house), as: Snapshot.self, forceRefresh: forceRefresh)
    }

    func houses(forceRefresh: Bool = false) async throws -> Loaded<HouseList> {
        try await load(.houses, as: HouseList.self, forceRefresh: forceRefresh)
    }

    func catalog(forceRefresh: Bool = false) async throws -> Loaded<ItemCatalog> {
        try await load(.items, as: ItemCatalog.self, forceRefresh: forceRefresh)
    }

    func recipes(forceRefresh: Bool = false) async throws -> Loaded<RecipeBook> {
        try await load(.recipes, as: RecipeBook.self, forceRefresh: forceRefresh)
    }

    /// The saved snapshot, whatever its age, for showing something at once on launch.
    func cachedSnapshot(house: String? = nil) -> Loaded<Snapshot>? { cached(.current(house: house), as: Snapshot.self, source: .staleCache) }
    func cachedHouses() -> Loaded<HouseList>? { cached(.houses, as: HouseList.self, source: .staleCache) }
    func cachedCatalog() -> Loaded<ItemCatalog>? { cached(.items, as: ItemCatalog.self, source: .staleCache) }
    func cachedRecipes() -> Loaded<RecipeBook>? { cached(.recipes, as: RecipeBook.self, source: .staleCache) }

    /// One item's history. Missing shards and items return nil, as in the web app.
    func history(for id: ItemID, house: String? = nil, shardCount: Int = 64) async -> ItemHistory? {
        let resource = DataResource.historyShard(house: house, Self.shard(for: id, shardCount: shardCount))
        return (try? await load(resource, as: HistoryShard.self))?.value[id]
    }

    /// Downloads the history shards for these items, so their charts work offline later.
    /// Shards saved recently are left alone.
    func prefetchHistory(for ids: [ItemID], house: String? = nil, shardCount: Int = 64) async {
        let shards = Set(ids.map { Self.shard(for: $0, shardCount: shardCount) })
        for n in shards.sorted() {
            _ = try? await load(.historyShard(house: house, n), as: HistoryShard.self)
        }
    }

    nonisolated static func shard(for id: ItemID, shardCount: Int) -> Int {
        let count = max(shardCount, 1)
        return ((id % count) + count) % count
    }

    // MARK: - Loading

    private func load<Value: Decodable & Sendable>(_ resource: DataResource, as type: Value.Type,
                                                   forceRefresh: Bool = false) async throws -> Loaded<Value> {
        let saved = cached(resource, as: type, source: .cache)
        if let saved, !forceRefresh, now().timeIntervalSince(saved.fetchedAt) < resource.maxAge {
            return saved
        }

        var headers: [String: String] = [:]
        // Only revalidate when the saved copy is usable; otherwise a 304 would leave us with nothing.
        if saved != nil, let info = readInfo(resource) {
            headers["If-None-Match"] = info.etag
            headers["If-Modified-Since"] = info.lastModified
        }

        do {
            let url = resource == .recipes ? recipesURL : baseURL.appendingPathComponent(resource.path)
            let (data, response) = try await transport.get(url, headers: headers)
            switch response.statusCode {
            case 304:
                guard let saved else { throw DataLoaderError.http(304, resource.path) }
                let date = now()
                var info = readInfo(resource) ?? CacheInfo(fetchedAt: date)
                info.fetchedAt = date
                writeInfo(info, resource)
                memory[resource] = (saved.value, date)
                return Loaded(value: saved.value, source: .revalidated, fetchedAt: date)
            case 200..<300:
                let value = try decoder.decode(Value.self, from: data)
                let date = now()
                try? data.write(to: dataURL(resource), options: .atomic)
                writeInfo(CacheInfo(etag: response.value(forHTTPHeaderField: "ETag"),
                                    lastModified: response.value(forHTTPHeaderField: "Last-Modified"),
                                    fetchedAt: date), resource)
                memory[resource] = (value, date)
                return Loaded(value: value, source: .network, fetchedAt: date)
            default:
                throw DataLoaderError.http(response.statusCode, resource.path)
            }
        } catch {
            guard var saved else { throw error }
            saved.source = .staleCache
            saved.refreshError = error.localizedDescription
            saved.isOffline = error.isConnectivityFailure
            return saved
        }
    }

    private func cached<Value: Decodable & Sendable>(_ resource: DataResource, as type: Value.Type,
                                                     source: Loaded<Value>.Source) -> Loaded<Value>? {
        if let hit = memory[resource], let value = hit.value as? Value {
            return Loaded(value: value, source: source, fetchedAt: hit.info)
        }
        guard let info = readInfo(resource),
              let data = try? Data(contentsOf: dataURL(resource)),
              let value = try? decoder.decode(Value.self, from: data) else { return nil }
        memory[resource] = (value, info.fetchedAt)
        return Loaded(value: value, source: source, fetchedAt: info.fetchedAt)
    }

    // MARK: - Disk

    private func dataURL(_ resource: DataResource) -> URL { directory.appendingPathComponent(resource.cacheName) }
    private func infoURL(_ resource: DataResource) -> URL { directory.appendingPathComponent(resource.cacheName + ".info") }

    private func readInfo(_ resource: DataResource) -> CacheInfo? {
        guard let data = try? Data(contentsOf: infoURL(resource)) else { return nil }
        return try? JSONDecoder().decode(CacheInfo.self, from: data)
    }

    private func writeInfo(_ info: CacheInfo, _ resource: DataResource) {
        guard let data = try? JSONEncoder().encode(info) else { return }
        try? data.write(to: infoURL(resource), options: .atomic)
    }
}
