import Foundation
import Observation
import StoreKit

/// The yearly no-ads membership. It renews each year until cancelled, and hides every ad while it's active.
/// Nothing else changes for members: the prices and tools are the same for everyone.
///
/// The purchase belongs to the person's Apple Account, so there's no login. While developing, the product
/// comes from `AHForever.storekit` (Xcode's local testing); for release it has to be created in App Store Connect.
@MainActor
@Observable
final class Membership {
    static let productID = "com.tms.ahforever.noads.yearly"
    /// Remembers the last known state, so ads don't flash on screen at launch for a member.
    private static let cacheKey = "ahf.member"

    /// The product as the App Store prices it; nil until it loads, or when it can't be found.
    private(set) var product: Product?
    private(set) var isMember: Bool
    /// When the current year ends; it renews then unless cancelled.
    private(set) var renews: Date?
    private(set) var willRenew = true
    /// Set once the store has been asked for the product, found or not.
    private(set) var hasLoaded = false
    /// Why the last purchase or restore didn't go through, to show under the buttons.
    private(set) var problem: String?

    @ObservationIgnored private let defaults: UserDefaults
    @ObservationIgnored private var updates: Task<Void, Never>?

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        isMember = defaults.bool(forKey: Self.cacheKey)
    }

    /// Loads the product, checks for an active membership, and listens for renewals, refunds and purchases
    /// made on another device.
    func start() async {
        if updates == nil {
            updates = Task { [weak self] in
                for await update in Transaction.updates {
                    if case .verified(let transaction) = update { await transaction.finish() }
                    await self?.refreshEntitlement()
                }
            }
        }
        product = try? await Product.products(for: [Self.productID]).first
        hasLoaded = true
        await refreshEntitlement()
    }

    func refreshEntitlement() async {
        var active: Transaction?
        for await entitlement in Transaction.currentEntitlements {
            guard case .verified(let transaction) = entitlement, transaction.productID == Self.productID,
                  transaction.revocationDate == nil else { continue }
            if let expiry = transaction.expirationDate, expiry < .now { continue }
            active = transaction
        }
        isMember = active != nil
        renews = active?.expirationDate
        if let status = try? await product?.subscription?.status.first(where: { $0.state == .subscribed }),
           case .verified(let info) = status.renewalInfo {
            willRenew = info.willAutoRenew
        }
        defaults.set(isMember, forKey: Self.cacheKey)
    }

    /// Handles what the purchase sheet returned.
    func handle(_ result: Product.PurchaseResult) async {
        problem = nil
        switch result {
        case .success(.verified(let transaction)):
            await transaction.finish()
            await refreshEntitlement()
        case .success(.unverified):
            problem = "The App Store couldn't confirm that purchase. Try Restore Purchase."
        case .pending:
            problem = "The purchase is waiting for approval. Ads will go away once it's approved."
        case .userCancelled:
            break
        @unknown default:
            break
        }
    }

    func purchaseFailed(_ error: any Error) {
        problem = "The purchase didn't go through. (\(error.localizedDescription))"
    }

    /// Picks up a membership bought on another device or before reinstalling.
    func restore() async {
        problem = nil
        do {
            try await AppStore.sync()
        } catch {
            problem = "Couldn't reach the App Store to restore. (\(error.localizedDescription))"
        }
        await refreshEntitlement()
        if problem == nil, !isMember { problem = "No active membership was found on this Apple Account." }
    }
}
