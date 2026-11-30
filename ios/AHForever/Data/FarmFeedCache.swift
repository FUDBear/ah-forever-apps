import Foundation

/// The farm list as it was last downloaded, kept on the phone so the Farms page opens at once and still
/// works with no connection. It is only ever replaced by a newer download that could be read.
struct FarmFeedCache: Sendable {
    var file: URL

    /// In Application Support, next to the price data, where iOS doesn't clear it to free space.
    static func standard() -> FarmFeedCache {
        let folder = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        return FarmFeedCache(file: folder.appendingPathComponent("FarmFeed.json"))
    }

    func load() -> FarmFeed? {
        guard let data = try? Data(contentsOf: file) else { return nil }
        return try? JSONDecoder().decode(FarmFeed.self, from: data)
    }

    func save(_ feed: FarmFeed) {
        guard let data = try? JSONEncoder().encode(feed) else { return }
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: file, options: .atomic)
    }
}
