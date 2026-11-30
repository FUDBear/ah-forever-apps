import FirebaseFirestore
import Foundation

/// The farm list in Firestore: one document, `content/farms`, that anyone can read and only
/// `tools/farms-publish` writes. One read per refresh.
struct FirestoreFarmSource: FarmSource {
    /// Nil when the app was built without Firebase's settings file.
    static func make() -> FirestoreFarmSource? {
        guard FirebaseSetup.start() else { return nil }
        // The app keeps its own copy of the list (`FarmFeedCache`), so Firestore doesn't need a second one on disk.
        let settings = FirestoreSettings()
        settings.cacheSettings = MemoryCacheSettings()
        Firestore.firestore().settings = settings
        return FirestoreFarmSource()
    }

    struct Unreadable: Error {}

    func fetch() async throws -> FarmFeed {
        let document = try await Firestore.firestore().collection("content").document("farms").getDocument(source: .server)
        guard let fields = document.data(), let farms = fields["farms"] as? String else { throw Unreadable() }
        return FarmFeed(farms: farms,
                        drops: fields["drops"] as? String,
                        active: fields["active"] as? [String: Bool] ?? [:],
                        artBase: fields["artBase"] as? String,
                        version: (fields["version"] as? NSNumber)?.intValue)
    }
}
