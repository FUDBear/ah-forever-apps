import BackgroundTasks
import UIKit
import UserNotifications

/// Shows price alerts as notifications on the phone. Notifications are made on the phone itself from the
/// prices the app fetches, so there's no account and nothing about your alerts leaves the device.
@MainActor
final class PhoneAlertNotifier: NSObject, AlertNotifying, UNUserNotificationCenterDelegate {
    /// The background refresh that checks prices while the app is closed. Listed in Info.plist.
    static let refreshTask = "com.tms.ahforever.alerts"

    /// This app's page of notification switches in the Settings app. iOS lets an app ask for permission
    /// once; changing the answer afterwards, either way, happens there.
    static var settingsURL: URL? { URL(string: UIApplication.openNotificationSettingsURLString) }

    private let center = UNUserNotificationCenter.current()

    override init() {
        super.init()
        center.delegate = self
    }

    func permission() async -> AlertPermission {
        switch await center.notificationSettings().authorizationStatus {
        case .notDetermined: .notAsked
        case .denied: .denied
        default: .allowed
        }
    }

    func requestPermission() async -> AlertPermission {
        let current = await permission()
        guard current == .notAsked else { return current }
        let granted = (try? await center.requestAuthorization(options: [.alert, .sound, .badge])) ?? false
        return granted ? .allowed : .denied
    }

    func post(_ notes: [AlertNote]) {
        for note in notes {
            let content = UNMutableNotificationContent()
            content.title = note.title
            content.body = note.body
            content.sound = .default
            // The same id replaces an older notification for the same item instead of stacking up.
            center.add(UNNotificationRequest(identifier: note.id, content: content, trigger: nil))
        }
    }

    /// Asks iOS to wake the app later to check prices. iOS picks the moment, usually within a few hours.
    static func scheduleBackgroundCheck() {
        let request = BGAppRefreshTaskRequest(identifier: refreshTask)
        request.earliestBeginDate = Date(timeIntervalSinceNow: 30 * 60)
        try? BGTaskScheduler.shared.submit(request)
    }

    /// An alert that arrives while the app is open still shows as a banner.
    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter,
                                            willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        [.banner, .list, .sound]
    }
}
