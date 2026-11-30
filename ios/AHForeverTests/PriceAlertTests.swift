import Foundation
import Testing
@testable import AHForever

@MainActor
private final class FakeNotifier: AlertNotifying {
    var state = AlertPermission.notAsked
    var asked = 0
    var posted: [AlertNote] = []

    func permission() async -> AlertPermission { state }
    func requestPermission() async -> AlertPermission {
        asked += 1
        if state == .notAsked { state = .allowed }
        return state
    }
    func post(_ notes: [AlertNote]) { posted += notes }
}

@Suite("Watch list and price alerts")
@MainActor
struct PriceAlertTests {
    private func price(_ min: Double) -> ItemPrice {
        ItemPrice(min: min, market: min, quantity: 1, listingCount: 1, usual: nil)
    }

    /// A single-house server: the fixture prices, with item 25's lowest price set by `lowest`.
    private func server(lowest: @escaping @Sendable () -> Double) throws -> StubTransport {
        let names = try Fixture.data("items.json")
        let original = try Fixture.data("current.json")
        return StubTransport { url, _ in
            switch url.lastPathComponent {
            case "items.json": return (200, names, [:])
            case "current.json":
                var json = try JSONSerialization.jsonObject(with: original) as! [String: Any]
                var items = json["items"] as! [String: Any]
                var row = items["25"] as! [Any]
                row[0] = lowest()
                items["25"] = row
                json["items"] = items
                return (200, try JSONSerialization.data(withJSONObject: json), [:])
            default: return (404, Data(), [:])
            }
        }
    }

    private func model(_ transport: StubTransport, defaults: UserDefaults, notifier: FakeNotifier? = nil) -> AppModel {
        let loader = DataLoader(baseURL: URL(string: "https://example.test/data/")!, transport: transport,
                                cacheDirectory: FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString))
        return AppModel(loader: loader, defaults: defaults, notifier: notifier)
    }

    @Test func watchingNeedsNoPriceAndAnAlertWatchesItsItem() throws {
        let defaults = UserDefaults(suiteName: UUID().uuidString)!
        let m = model(try server { 869 }, defaults: defaults)
        m.setWatching(25, true)
        m.setWatching(35, true)
        m.setAlert(36, price: 500)
        #expect(m.watchList == [25, 35, 36], "setting an alert watches the item")
        #expect(m.alerts == [PriceAlert(id: 36, price: 500)])
        #expect(m.isWatching(25) && m.alert(for: 25) == nil, "watched with no price")
        m.setWatching(25, false)
        m.removeAlert(36)
        #expect(m.watchList == [35, 36], "removing only the alert keeps the item watched")
        #expect(m.alerts.isEmpty)
        let again = model(try server { 869 }, defaults: defaults)
        #expect(again.watchList == [35, 36], "saved between launches")
    }

    @Test func leavingTheWatchListDropsTheItemsAlert() throws {
        let defaults = UserDefaults(suiteName: UUID().uuidString)!
        let m = model(try server { 869 }, defaults: defaults)
        m.setAlert(25, price: 500)
        m.setAlert(36, price: 500)
        m.setWatching(25, false)
        #expect(m.alerts == [PriceAlert(id: 36, price: 500)], "25's alert went with it")
        #expect(m.alertRows.map(\.id) == [36], "so it leaves the Price Alerts list straight away")

        // An alert left behind by an older build, for an item that's no longer watched, is cleared on launch.
        defaults.set(Data(#"[{"id": 36, "price": 500}, {"id": 25, "price": 500}]"#.utf8), forKey: "ahf.alerts")
        let again = model(try server { 869 }, defaults: defaults)
        #expect(again.alerts == [PriceAlert(id: 36, price: 500)])
    }

    @Test func anOlderListBecomesBothAWatchListAndAlerts() throws {
        let defaults = UserDefaults(suiteName: UUID().uuidString)!
        defaults.set(Data(#"[{"id": 25, "price": 900}, {"id": 35, "price": 100}]"#.utf8), forKey: "ahf.watch")
        let m = model(try server { 869 }, defaults: defaults)
        #expect(m.watchList == [25, 35])
        #expect(m.alerts == [PriceAlert(id: 25, price: 900), PriceAlert(id: 35, price: 100)])
        m.setWatching(25, false)
        let again = model(try server { 869 }, defaults: defaults)
        #expect(again.watchList == [35], "the old list isn't read a second time")
        #expect(again.alerts == [PriceAlert(id: 35, price: 100)], "25 left the watch list, so its alert went too")
    }

    @Test func aMetAlertTellsYouOnceUntilThePriceRisesAgain() {
        var ledger = AlertLedger()
        let alerts = [PriceAlert(id: 1, price: 100), PriceAlert(id: 2, price: 100)]
        #expect(ledger.due(alerts, prices: [1: price(90), 2: price(150)]).map(\.id) == [1])
        #expect(ledger.due(alerts, prices: [1: price(80), 2: price(150)]).isEmpty, "still low: no second notification")
        #expect(ledger.due(alerts, prices: [1: price(120), 2: price(100)]).map(\.id) == [2])
        #expect(ledger.due(alerts, prices: [1: price(95), 2: price(100)]).map(\.id) == [1], "it rose, so it can tell you again")
        #expect(ledger.due(alerts, prices: [2: price(100)]).isEmpty, "sold out is not a price")
    }

    @Test func anAlertAlreadyMetWhenItIsSetStaysQuiet() {
        var ledger = AlertLedger()
        let alert = PriceAlert(id: 1, price: 100)
        ledger.arm(alert, currentPrice: price(90))
        #expect(ledger.due([alert], prices: [1: price(90)]).isEmpty)
        ledger.arm(PriceAlert(id: 1, price: 50), currentPrice: price(90))
        #expect(ledger.due([PriceAlert(id: 1, price: 50)], prices: [1: price(40)]).map(\.id) == [1])
    }

    @Test func freshPricesSendANotificationForEachAlertJustMet() async throws {
        let defaults = UserDefaults(suiteName: UUID().uuidString)!
        let notifier = FakeNotifier()
        let lowest = LockedValue(869.0)
        let m = model(try server { lowest.value }, defaults: defaults, notifier: notifier)
        await m.refresh()
        m.setAlert(25, price: 500)
        m.setAlert(36, price: 2_000)
        await m.askToNotify()
        #expect(notifier.asked >= 1, "setting an alert asks to send notifications")
        #expect(m.alertPermission == .allowed)
        await m.refresh(force: true)
        #expect(notifier.posted.isEmpty, "25 is above its alert, and 36 was already under its alert when set")

        lowest.value = 450
        await m.refresh(force: true)
        #expect(notifier.posted.count == 1)
        #expect(notifier.posted.first?.id == "alert-25")
        #expect(notifier.posted.first?.title.hasSuffix("is at 4s 50c") == true)
        #expect(notifier.posted.first?.body.hasPrefix("Your alert is 5s or less") == true)
        await m.refresh(force: true)
        #expect(notifier.posted.count == 1, "the same low price doesn't notify twice")

        lowest.value = 869
        await m.refresh(force: true)
        lowest.value = 499
        await m.refresh(force: true)
        #expect(notifier.posted.count == 2, "it rose and fell again")
        #expect(m.alertsMetCount == 2)
    }
}

/// A value a test can change while the stub server reads it.
private final class LockedValue<T: Sendable>: @unchecked Sendable {
    private let lock = NSLock()
    private var stored: T
    init(_ value: T) { stored = value }
    var value: T {
        get { lock.withLock { stored } }
        set { lock.withLock { stored = newValue } }
    }
}
