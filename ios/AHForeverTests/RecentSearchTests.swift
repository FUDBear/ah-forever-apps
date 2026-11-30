import Foundation
import Testing
@testable import AHForever

@Suite("Recent searches")
struct RecentSearchTests {
    @Test func newestFirstWithoutRepeats() {
        var recent = RecentSearches()
        recent.add("linen cloth")
        recent.add("  Fishing Rack ")
        recent.add("LINEN CLOTH")
        #expect(recent.terms == ["LINEN CLOTH", "Fishing Rack"], "searching again moves it to the top, trimmed")
        recent.add("a")
        recent.add("   ")
        #expect(recent.terms.count == 2, "too short to search, so not kept")
    }

    @Test func keepsOnlyTheLastFew() {
        var recent = RecentSearches()
        for n in 1...12 { recent.add("item \(n)") }
        #expect(recent.terms.count == RecentSearches.limit)
        #expect(recent.terms.first == "item 12")
        #expect(recent.terms.last == "item 5")
        recent.remove("item 12")
        #expect(recent.terms.first == "item 11")
        recent.clear()
        #expect(recent.isEmpty)
    }

    @Test @MainActor func savedBetweenLaunches() {
        let defaults = UserDefaults(suiteName: UUID().uuidString)!
        let loader = DataLoader(baseURL: URL(string: "https://example.test/data/")!, transport: StubTransport { _, _ in (404, Data(), [:]) },
                                cacheDirectory: FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString))
        AppModel(loader: loader, defaults: defaults).recentSearches.add("fishing rack")
        #expect(AppModel(loader: loader, defaults: defaults).recentSearches.terms == ["fishing rack"])
    }
}
