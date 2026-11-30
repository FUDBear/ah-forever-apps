import Foundation

/// "Tell me when this is listed at or under this price." Optional: watching an item needs no price.
/// An alert always belongs to a watched item, and goes when the item leaves the watch list.
struct PriceAlert: Codable, Sendable, Equatable, Identifiable {
    var id: ItemID
    var price: Copper

    func isMet(_ price: ItemPrice?) -> Bool {
        guard let price else { return false }
        return price.min <= self.price
    }
}

/// One alert with the item's current price, for the Price Alerts list.
struct AlertRow: Sendable, Equatable, Identifiable {
    var alert: PriceAlert
    var price: ItemPrice?
    var id: ItemID { alert.id }
    var isMet: Bool { alert.isMet(price) }
}

/// One watched item with its current price.
struct WatchRow: Sendable, Equatable, Identifiable {
    var id: ItemID
    var price: ItemPrice?
}

/// Remembers which alerts have already sent a notification, so a price that stays low tells you once.
/// An alert is ready to tell you again after the price has gone back above it.
struct AlertLedger: Codable, Sendable, Equatable {
    private(set) var told: Set<ItemID> = []

    /// The alerts that have just been met and haven't sent a notification yet. Calling this marks them as sent,
    /// re-arms alerts whose price has risen again, and forgets alerts that no longer exist.
    mutating func due(_ alerts: [PriceAlert], prices: [ItemID: ItemPrice]) -> [PriceAlert] {
        var due: [PriceAlert] = []
        var stillTold: Set<ItemID> = []
        for alert in alerts where alert.isMet(prices[alert.id]) {
            if !told.contains(alert.id) { due.append(alert) }
            stillTold.insert(alert.id)
        }
        told = stillTold
        return due
    }

    /// A new or changed alert starts fresh. One that's already met when it's set stays quiet, since the
    /// person setting it can see the price in front of them.
    mutating func arm(_ alert: PriceAlert, currentPrice: ItemPrice?) {
        if alert.isMet(currentPrice) { told.insert(alert.id) } else { told.remove(alert.id) }
    }

    mutating func forget(_ id: ItemID) {
        told.remove(id)
    }
}

/// A notification to show on the phone.
struct AlertNote: Sendable, Equatable {
    var id: String
    var title: String
    var body: String
}

/// Whether the phone will show this app's notifications.
enum AlertPermission: Sendable, Equatable {
    case notAsked, allowed, denied
}

/// Sends price-alert notifications. The app uses the phone's notification centre; tests use a stand-in.
@MainActor
protocol AlertNotifying: AnyObject {
    func permission() async -> AlertPermission
    /// Asks the person to allow notifications, if they haven't been asked yet.
    func requestPermission() async -> AlertPermission
    func post(_ notes: [AlertNote])
}

enum AlertText {
    /// "Linen Cloth is at 31c" / "Your alert is 40c or less · PvP · Alliance".
    static func note(for alert: PriceAlert, name: String, price: ItemPrice, market: String?) -> AlertNote {
        let now = MoneyParts(price.min)?.text() ?? ""
        let wanted = MoneyParts(alert.price)?.text() ?? ""
        let place = market.map { " · \($0)" } ?? ""
        return AlertNote(id: "alert-\(alert.id)", title: "\(name) is at \(now)",
                         body: "Your alert is \(wanted) or less\(place)")
    }
}
