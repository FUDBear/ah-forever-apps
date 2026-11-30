import Foundation
import StoreKitTest
import Testing
@testable import AHForever

@Suite("No-ads membership", .serialized)
@MainActor
struct MembershipTests {
    private final class Token {}

    /// Xcode's local App Store, loaded from the same file the app uses when run from Xcode.
    private func store() throws -> SKTestSession {
        let url = try #require(Bundle(for: Token.self).url(forResource: "AHForever", withExtension: "storekit"))
        let session = try SKTestSession(contentsOf: url)
        session.resetToDefaultState()
        session.disableDialogs = true
        session.clearTransactions()
        return session
    }

    /// The local App Store tells the app about changes a moment later, as the real one does.
    private func settle(_ membership: Membership, until done: () -> Bool) async {
        for _ in 0..<40 {
            await membership.refreshEntitlement()
            if done() { return }
            try? await Task.sleep(for: .milliseconds(100))
        }
    }

    @Test func theYearlyProductIsOnSale() async throws {
        let session = try store()
        defer { session.clearTransactions() }
        let membership = Membership(defaults: UserDefaults(suiteName: UUID().uuidString)!)
        await membership.start()
        let product = try #require(membership.product)
        #expect(product.displayPrice.contains("19.99"))
        #expect(product.subscription?.subscriptionPeriod.unit == .year)
        #expect(!membership.isMember)
        // Someone who isn't a member sees ads whenever the app has them switched on.
        #expect(Ads.showing(membership) == Ads.isOn)
    }

    @Test func buyingHidesAdsAndExpiringBringsThemBack() async throws {
        let session = try store()
        defer { session.clearTransactions() }
        let defaults = UserDefaults(suiteName: UUID().uuidString)!
        let membership = Membership(defaults: defaults)
        await membership.start()

        // The same path as the Go Ad-Free button: buy the product and hand the result to the membership.
        let product = try #require(membership.product)
        await membership.handle(try await product.purchase())
        #expect(membership.problem == nil)
        #expect(membership.isMember)
        #expect(!Ads.showing(membership))
        #expect(Ads.bannerClearance(membership) == 0, "pages don't leave room for a banner that isn't there")
        #expect(membership.renews != nil)
        #expect(Membership(defaults: defaults).isMember, "remembered at the next launch, so ads don't flash")

        // Cancelled: still ad-free until the year is up, but it won't renew.
        let bought = try #require(session.allTransactions().first { $0.productIdentifier == Membership.productID })
        try session.disableAutoRenewForTransaction(identifier: bought.identifier)
        await settle(membership) { !membership.willRenew }
        #expect(membership.isMember)
        #expect(!membership.willRenew)

        // The year runs out.
        try session.expireSubscription(productIdentifier: Membership.productID)
        await settle(membership) { !membership.isMember }
        #expect(!membership.isMember)
        #expect(Ads.showing(membership) == Ads.isOn)
    }

    @Test func noMembershipStoreMeansNoAds() {
        #expect(!Ads.showing(nil), "sheets and previews without the store show no ads")
    }
}
