import Foundation
@testable import AHForever

/// Reads the JSON saved from the live site (see `Fixtures/`).
enum Fixture {
    private final class Token {}

    static func data(_ path: String) throws -> Data {
        let root = Bundle(for: Token.self).bundleURL.appendingPathComponent("Fixtures")
        return try Data(contentsOf: root.appendingPathComponent(path))
    }

    /// The repository's farm list and drop table. The app downloads its own; these are packed with the tests.
    static func farms() throws -> [Farm] {
        try JSONDecoder().decode(FarmFile.self, from: repositoryFile("farms")).farms
    }

    static func farmDrops() throws -> FarmDropFile {
        try JSONDecoder().decode(FarmDropFile.self, from: repositoryFile("farm-drops"))
    }

    /// The recipe list as the site publishes it (`public/recipes.json`).
    static func recipes() throws -> RecipeBook {
        try JSONDecoder().decode(RecipeBook.self, from: repositoryFile("recipes"))
    }

    private static func repositoryFile(_ name: String) throws -> Data {
        guard let url = Bundle(for: Token.self).url(forResource: name, withExtension: "json") else { throw CocoaError(.fileNoSuchFile) }
        return try Data(contentsOf: url)
    }

    static func decode<T: Decodable>(_ type: T.Type, _ path: String) throws -> T {
        try JSONDecoder().decode(type, from: data(path))
    }
}
