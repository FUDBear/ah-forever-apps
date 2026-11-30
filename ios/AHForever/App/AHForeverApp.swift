import SwiftUI

@main
struct AHForeverApp: App {
    /// The answer to "may the assistant ask the cloud?", shared by the AI engine, the question and Settings.
    private static let cloudPermission = CloudPermission()
    /// One model for the screens and for the background price check.
    private static let model = AppModel(loader: makeLoader(), notifier: isRunningTests ? nil : PhoneAlertNotifier(),
                                        ai: isRunningTests ? nil : makeAI(), cloudPermission: cloudPermission,
                                        farmSource: isRunningTests ? nil : FirestoreFarmSource.make(),
                                        farmCache: isRunningTests ? nil : .standard())
    @State private var model = AHForeverApp.model
    @State private var membership = Membership()
    @Environment(\.scenePhase) private var scenePhase

    /// Debug builds can read another copy of the data, e.g. `-dataBaseURL http://127.0.0.1:8765/data/`,
    /// with a separate cache so it never mixes with the live data.
    private static func makeLoader() -> DataLoader {
        #if DEBUG
        if let text = UserDefaults.standard.string(forKey: "dataBaseURL"), let url = URL(string: text) {
            let cache = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
                .appendingPathComponent("AuctionData-\(url.host() ?? "debug")", isDirectory: true)
            return DataLoader(baseURL: url, cacheDirectory: cache)
        }
        #endif
        return DataLoader()
    }

    /// The models behind Ask, price reads and the market brief. `-fakeAI` swaps in fixed answers for checking screens.
    private static func makeAI() -> (any AIEngine)? {
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-fakeAI") { return ScriptedAIEngine() }
        #endif
        return FirebaseAIEngine.make(permission: cloudPermission)
    }

    /// Unit tests run inside the app, and must not start the live UI or touch the network.
    private static let isRunningTests = ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil

    init() {
        // Item icons load through AsyncImage, which uses the shared cache.
        URLCache.shared = URLCache(memoryCapacity: 20_000_000, diskCapacity: 150_000_000)
    }

    var body: some Scene {
        WindowGroup {
            if Self.isRunningTests {
                Color.clear
            } else {
                RootView()
                    .environment(model)
                    .environment(membership)
                    .task { await membership.start() }
                    .preferredColorScheme(.dark)
                    .tint(Theme.gold)
            }
        }
        // With alerts set, iOS wakes the app now and then to fetch prices and send any notifications due.
        .onChange(of: scenePhase) { _, phase in
            if phase == .background, !model.alerts.isEmpty { PhoneAlertNotifier.scheduleBackgroundCheck() }
        }
        .backgroundTask(.appRefresh(PhoneAlertNotifier.refreshTask)) {
            await Self.model.checkAlertsInBackground()
            if await !Self.model.alerts.isEmpty { await PhoneAlertNotifier.scheduleBackgroundCheck() }
        }
    }
}
