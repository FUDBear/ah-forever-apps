import Foundation

/// The last few things typed into Search, newest first, so they can be run again with a tap.
struct RecentSearches: Codable, Equatable, Sendable {
    static let limit = 8

    private(set) var terms: [String] = []

    var isEmpty: Bool { terms.isEmpty }

    /// Puts `text` at the top. Searching the same thing again (in any letter case) moves it up
    /// instead of listing it twice; anything too short to search is ignored.
    mutating func add(_ text: String) {
        let term = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard term.count >= Lists.minimumSearchLength else { return }
        terms.removeAll { $0.caseInsensitiveCompare(term) == .orderedSame }
        terms.insert(term, at: 0)
        if terms.count > Self.limit { terms.removeLast(terms.count - Self.limit) }
    }

    mutating func remove(_ term: String) {
        terms.removeAll { $0 == term }
    }

    mutating func clear() {
        terms = []
    }
}
