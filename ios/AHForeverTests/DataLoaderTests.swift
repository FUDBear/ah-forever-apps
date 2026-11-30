import Foundation
import Testing
@testable import AHForever

/// Scripted server: answers from `respond` and records each request.
final class StubTransport: HTTPTransport, @unchecked Sendable {
    struct Call { var url: URL; var headers: [String: String] }

    private let lock = NSLock()
    private var recorded: [Call] = []
    private var handler: @Sendable (URL, [String: String]) throws -> (Int, Data, [String: String])

    init(_ handler: @escaping @Sendable (URL, [String: String]) throws -> (Int, Data, [String: String])) {
        self.handler = handler
    }

    var calls: [Call] { lock.withLock { recorded } }

    func setHandler(_ handler: @escaping @Sendable (URL, [String: String]) throws -> (Int, Data, [String: String])) {
        lock.withLock { self.handler = handler }
    }

    func get(_ url: URL, headers: [String: String]) async throws -> (Data, HTTPURLResponse) {
        let current = lock.withLock {
            recorded.append(Call(url: url, headers: headers))
            return handler
        }
        let (status, data, responseHeaders) = try current(url, headers)
        return (data, HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: responseHeaders)!)
    }
}

private final class Clock: @unchecked Sendable {
    private let lock = NSLock()
    private var value = Date(timeIntervalSince1970: 1_000_000)
    var now: Date { lock.withLock { value } }
    func advance(_ seconds: TimeInterval) { lock.withLock { value += seconds } }
}

@Suite("Loader and cache")
struct DataLoaderTests {
    private let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    private let clock = Clock()

    private func loader(_ transport: StubTransport) -> DataLoader {
        let clock = clock
        return DataLoader(baseURL: URL(string: "https://example.test/data/")!, transport: transport,
                          cacheDirectory: directory, now: { clock.now })
    }

    private func serving(_ path: String, etag: String = "\"v1\"") throws -> StubTransport {
        let body = try Fixture.data(path)
        return StubTransport { _, _ in (200, body, ["ETag": etag]) }
    }

    @Test func requestsTheDocumentedPaths() async throws {
        let transport = try serving("current.json")
        let result = try await loader(transport).snapshot()
        #expect(result.source == .network)
        #expect(result.value.meta.house == 110)
        #expect(transport.calls.first?.url.absoluteString == "https://example.test/data/current.json")

        let hist = try serving("hist/8.json")
        let history = await loader(hist).history(for: 12360)
        #expect(history?.hourly.count == 2)
        #expect(hist.calls.first?.url.absoluteString == "https://example.test/data/hist/8.json")
    }

    @Test func freshCopyAvoidsTheNetwork() async throws {
        let transport = try serving("current.json")
        let loader = loader(transport)
        _ = try await loader.snapshot()
        clock.advance(60)
        let second = try await loader.snapshot()
        #expect(second.source == .cache)
        #expect(transport.calls.count == 1)
    }

    @Test func cacheSurvivesANewLoader() async throws {
        let first = try serving("current.json")
        _ = try await loader(first).snapshot()
        let second = try serving("current.json")
        let result = try await loader(second).snapshot()
        #expect(result.source == .cache)
        #expect(second.calls.isEmpty)
        #expect(await loader(second).cachedSnapshot()?.value.meta.house == 110)
    }

    @Test func staleCopyIsRevalidatedWithItsETag() async throws {
        let transport = try serving("current.json")
        let loader = loader(transport)
        _ = try await loader.snapshot()
        clock.advance(DataResource.current(house: nil).maxAge + 1)
        transport.setHandler { _, _ in (304, Data(), [:]) }

        let result = try await loader.snapshot()
        #expect(result.source == .revalidated)
        #expect(result.value.meta.house == 110)
        #expect(transport.calls.last?.headers["If-None-Match"] == "\"v1\"")

        // The 304 counts as fresh, so the next read stays off the network.
        _ = try await loader.snapshot()
        #expect(transport.calls.count == 2)
    }

    @Test func forceRefreshSkipsTheAgeCheck() async throws {
        let transport = try serving("current.json")
        let loader = loader(transport)
        _ = try await loader.snapshot()
        _ = try await loader.snapshot(forceRefresh: true)
        #expect(transport.calls.count == 2)
    }

    @Test func networkFailureServesTheSavedCopy() async throws {
        let transport = try serving("current.json")
        let loader = loader(transport)
        _ = try await loader.snapshot()
        clock.advance(3_600)
        transport.setHandler { _, _ in throw URLError(.notConnectedToInternet) }

        let result = try await loader.snapshot()
        #expect(result.source == .staleCache)
        #expect(result.value.meta.house == 110)
        #expect(result.refreshError != nil)
        #expect(result.isOffline)
    }

    @Test func serverTroubleIsNotOffline() async throws {
        let transport = try serving("current.json")
        let loader = loader(transport)
        _ = try await loader.snapshot()
        clock.advance(3_600)
        transport.setHandler { _, _ in (503, Data(), [:]) }
        let result = try await loader.snapshot()
        #expect(result.source == .staleCache)
        #expect(!result.isOffline)
    }

    @Test func savedCopyOutlivesALongTimeOffline() async throws {
        let transport = try serving("current.json")
        _ = try await loader(transport).snapshot()
        clock.advance(30 * 86_400)
        transport.setHandler { _, _ in throw URLError(.notConnectedToInternet) }
        let result = try await loader(transport).snapshot()
        #expect(result.value.meta.house == 110)
        #expect(result.isOffline)
    }

    @Test func prefetchSavesEachShardOnce() async throws {
        let transport = try serving("hist/8.json")
        let loader = loader(transport)
        await loader.prefetchHistory(for: [8, 72, 12360, 9], shardCount: 64)
        let paths = transport.calls.map(\.url.lastPathComponent).sorted()
        #expect(paths == ["8.json", "9.json"], "8, 72 and 12360 share shard 8")
        transport.setHandler { _, _ in throw URLError(.notConnectedToInternet) }
        #expect(await loader.history(for: 12360)?.hourly.count == 2)
    }

    @Test func serverErrorWithoutACopyThrows() async {
        let transport = StubTransport { _, _ in (503, Data(), [:]) }
        await #expect(throws: DataLoaderError.http(503, "current.json")) {
            _ = try await loader(transport).snapshot()
        }
    }

    @Test func badResponseDoesNotReplaceGoodData() async throws {
        let transport = try serving("current.json")
        let loader = loader(transport)
        _ = try await loader.snapshot()
        clock.advance(3_600)
        transport.setHandler { _, _ in (200, Data("not json".utf8), [:]) }

        let result = try await loader.snapshot()
        #expect(result.source == .staleCache)
        let fresh = self.loader(transport)
        #expect(await fresh.cachedSnapshot()?.value.meta.house == 110)
    }

    @Test func corruptCacheIsRefetchedWithoutValidators() async throws {
        let transport = try serving("current.json")
        _ = try await loader(transport).snapshot()
        try Data("broken".utf8).write(to: directory.appendingPathComponent("current.json"))

        let result = try await loader(transport).snapshot()
        #expect(result.source == .network)
        #expect(transport.calls.last?.headers.isEmpty == true)
    }

    @Test func missingHistoryIsNil() async throws {
        let notFound = StubTransport { _, _ in (404, Data(), [:]) }
        #expect(await loader(notFound).history(for: 12360) == nil)
        let transport = try serving("hist/8.json")
        #expect(await loader(transport).history(for: 8) == nil)
    }
}

@Suite("Houses")
struct HouseTests {
    @Test func housePathsKeepTheOldFilesForNoHouse() {
        #expect(DataResource.current(house: nil).path == "current.json")
        #expect(DataResource.current(house: "normal-horde").path == "normal-horde/current.json")
        #expect(DataResource.historyShard(house: "rp1-alliance", 7).path == "rp1-alliance/hist/7.json")
        #expect(DataResource.historyShard(house: nil, 7).path == "hist/7.json")
        #expect(DataResource.current(house: "normal-horde").cacheName == "normal-horde-current.json")
        #expect(DataResource.houses.path == "houses.json")
    }

    @Test func metaAcceptsANumberOrANameForTheRuleset() throws {
        let old = try Fixture.decode(Snapshot.self, "current.json").meta
        #expect(old.ruleset == "1")
        #expect(old.key == nil)
        let json = #"{"updated":1,"built":2,"label":"Normal · Horde","region":"us","ruleset":"Normal","house":114,"listings":1,"units":1,"itemCount":1,"key":"normal-horde","faction":"Horde"}"#
        let new = try JSONDecoder().decode(Snapshot.Meta.self, from: Data(json.utf8))
        #expect(new.ruleset == "Normal")
        #expect(new.key == "normal-horde")
        #expect(new.faction == "Horde")
    }

    @Test func houseListGroupsByRuleset() throws {
        let json = #"{"region":"us","legacy":"pvp-alliance","rulesets":[{"key":"pvp","name":"PvP","confirmed":false},{"key":"normal","name":"Normal","confirmed":true}],"houses":[{"key":"pvp-alliance","ruleset":"pvp","rulesetName":"PvP","faction":"Alliance","house":110,"label":"PvP · Alliance","confirmed":false,"updated":1,"listings":5},{"key":"normal-blackwater","ruleset":"normal","rulesetName":"Normal","faction":"Blackwater","house":117,"label":"Normal · Blackwater","confirmed":true}]}"#
        let list = try JSONDecoder().decode(HouseList.self, from: Data(json.utf8))
        #expect(list.houses(in: list.rulesets[0]).map(\.key) == ["pvp-alliance"])
        #expect(list.house("normal-blackwater")?.farmFaction == nil)
        #expect(list.house("pvp-alliance")?.farmFaction == "Alliance")
        #expect(list.hasUnconfirmedRulesets)
        #expect(list.house(nil) == nil)
    }

    @Test func loaderReadsAHousesFilesFromItsFolder() async throws {
        let body = try Fixture.data("current.json")
        let transport = StubTransport { _, _ in (200, body, [:]) }
        let loader = DataLoader(baseURL: URL(string: "https://example.test/data/")!, transport: transport,
                                cacheDirectory: FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString))
        _ = try await loader.snapshot(house: "normal-horde")
        _ = await loader.history(for: 12360, house: "normal-horde")
        let urls = transport.calls.map(\.url.absoluteString)
        #expect(urls == ["https://example.test/data/normal-horde/current.json", "https://example.test/data/normal-horde/hist/8.json"])
        #expect(await loader.cachedSnapshot(house: nil) == nil)
        #expect(await loader.cachedSnapshot(house: "normal-horde") != nil)
    }
}
