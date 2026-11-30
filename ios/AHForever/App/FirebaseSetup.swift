import FirebaseAppCheck
import FirebaseCore
import Foundation

/// Starts Firebase once, for whichever part of the app asks first (the farm list or the AI).
enum FirebaseSetup {
    /// False when the app was built without `GoogleService-Info.plist`: it then runs with no farm list and
    /// on-device AI only.
    @discardableResult static func start() -> Bool {
        guard Bundle.main.url(forResource: "GoogleService-Info", withExtension: "plist") != nil else { return false }
        if FirebaseApp.app() == nil {
            #if DEBUG
            // Debug builds prove themselves with a debug token, printed once in the console to be
            // registered in the Firebase console.
            AppCheck.setAppCheckProviderFactory(AppCheckDebugProviderFactory())
            #else
            // App Store builds prove themselves with Apple's App Attest (the entitlement is in project.yml).
            AppCheck.setAppCheckProviderFactory(AppAttestFactory())
            #endif
            FirebaseApp.configure()
        }
        return true
    }
}

#if !DEBUG
private final class AppAttestFactory: NSObject, AppCheckProviderFactory {
    func createProvider(with app: FirebaseApp) -> (any AppCheckProvider)? { AppAttestProvider(app: app) }
}
#endif
