import SwiftUI
import UIKit

/// The farms' pictures: the wide one behind a farm's row and the landscape across the top of its page.
///
/// They are not packed into the app. Each is downloaded the first time it is shown and kept on the phone
/// under its file name, so it is fetched once. A view that asks for a picture is redrawn when it arrives.
/// To change a picture, publish it under a new name: a name that is already on the phone isn't fetched again.
@MainActor @Observable
final class FarmArt {
    static let shared = FarmArt()

    /// The folder the pictures are downloaded from, as the farm list gives it.
    @ObservationIgnored var folder: URL?
    private var images: [String: UIImage] = [:]
    @ObservationIgnored private var asked: Set<String> = []

    /// The picture with this file name (no extension), or nil until it has been downloaded.
    func image(_ name: String?) -> UIImage? {
        guard let name, Self.isSafe(name) else { return nil }
        if let image = images[name] { return image }
        guard asked.insert(name).inserted else { return nil }
        // Already on the phone: read it now, so a list of farms draws with its pictures in place.
        if let image = UIImage(contentsOfFile: Self.file(name).path) {
            // Stored a moment later: a view's body is reading `images` right now and must not change it.
            Task { images[name] = image }
            return image
        }
        guard let folder else { asked.remove(name); return nil }
        Task {
            if let image = await Self.download(name, from: folder) {
                images[name] = image
            } else {
                asked.remove(name)   // asked for again the next time it is shown
            }
        }
        return nil
    }

    /// File names come from the server; only plain ones can name a file on the phone or a page on the site.
    nonisolated static func isSafe(_ name: String) -> Bool {
        !name.isEmpty && name.count <= 80 && name.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-") }
    }

    private nonisolated static var directory: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("FarmArt", isDirectory: true)
    }

    private nonisolated static func file(_ name: String) -> URL { directory.appendingPathComponent(name + ".webp") }

    private nonisolated static func download(_ name: String, from folder: URL) async -> UIImage? {
        let url = folder.appendingPathComponent(name + ".webp")
        guard let (data, response) = try? await URLSession.shared.data(from: url),
              (response as? HTTPURLResponse)?.statusCode == 200,
              let image = UIImage(data: data) else { return nil }
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        try? data.write(to: file(name), options: .atomic)
        return image
    }
}

extension Farm {
    /// This farm's row picture, once it has been downloaded.
    @MainActor var rowPicture: UIImage? { FarmArt.shared.image(rowArt) }
    @MainActor var hasRowArt: Bool { rowPicture != nil }
    @MainActor var zonePicture: UIImage? { FarmArt.shared.image(zoneArt) }
}
