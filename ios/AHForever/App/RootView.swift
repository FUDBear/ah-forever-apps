import SwiftUI

enum Route: Hashable {
    case item(ItemID)
    case farm(String)
    /// One profession's crafts (by skill line id), and one craft (by its spell id).
    case profession(Int)
    case craft(Int)
    case search, watch, alerts, scan, brief, farms, professions, flips, resets, rare, writs
}

/// Keeps one navigation stack per tab alive and puts the tab bar over them.
struct RootView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// The tab picked in the tab bar.
    @State private var tab: AppTab = .auctions
    /// The tab on screen and the one sliding out, changed together in one animation when `tab` changes.
    @State private var shown: AppTab = .auctions
    @State private var leaving: AppTab?
    @State private var width: CGFloat = 400
    @State private var isKeyboardVisible = false

    var body: some View {
        @Bindable var model = model
        @Bindable var cloudPermission = model.cloudPermission
        ZStack {
            // Every tab stays alive so each keeps its place. The new tab slides in from the side it sits on
            // in the tab bar while the old one slides out the other way.
            ForEach(AppTab.allCases) { candidate in
                NavigationStack {
                    slide(candidate) { screen(for: candidate) }
                        .navigationDestination(for: Route.self) { route in
                            slide(candidate) { destination(route) }
                        }
                }
                // An animation started out here doesn't reach inside a NavigationStack, so the stacks only
                // show or hide, and the pages inside them animate their own slide (see `slide`).
                .opacity(shown == candidate || leaving == candidate ? 1 : 0)
                .allowsHitTesting(tab == candidate)
                .accessibilityHidden(tab != candidate)
            }
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        // Hides the tabs waiting off either side without cutting off the backgrounds above and below.
        .clipShape(SidesOnly())
        .onChange(of: tab) { _, tab in
            guard tab != shown else { return }
            leaving = shown
            shown = tab
        }
        .overlay(alignment: .bottom) {
            if !isKeyboardVisible {
                VStack(spacing: Ads.bannerSpacing) {
                    AdSlot(kind: .banner)
                    AppTabBar(selection: $tab)
                }
            }
        }
        .background {
            // Reads the keyboard from the safe area, so the tab bar can't get stuck hidden
            // if a screen closes while the keyboard is on its way down.
            GeometryReader { proxy in
                Color.clear.onChange(of: proxy.safeAreaInsets.bottom, initial: true) { _, inset in
                    isKeyboardVisible = inset > 120
                }
            }
        }
        .background(Theme.ink.ignoresSafeArea())
        .sheet(isPresented: $model.isPickingHouse, onDismiss: {
            // Nothing works without a house; if the sheet goes away some other way, bring it back.
            if model.needsHouseChoice { model.isPickingHouse = true }
        }) {
            HousePickerSheet()
                .environment(model)
                .interactiveDismissDisabled(model.needsHouseChoice)
        }
        // Before the first request that would go to the cloud, the assistant asks. Either button answers it.
        .sheet(isPresented: $cloudPermission.isAsking, onDismiss: {
            if cloudPermission.isAllowed == nil { cloudPermission.closedUnanswered() }
        }) {
            CloudPermissionSheet(permission: cloudPermission)
                .interactiveDismissDisabled()
        }
        .task { await model.start() }
        // The farm list has its own source and doesn't wait for prices.
        .task { await model.refreshFarms() }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active {
                Task {
                    await model.recheckPermission()
                    await model.refresh()
                }
                Task { await model.refreshFarms() }
            }
        }
        // An app left open on screen asks again every few minutes. Without this it kept showing the prices
        // it had when it was opened, however long it stayed open. Asking is cheap: the server answers "not
        // changed" with no body unless there is a newer snapshot.
        .task(id: scenePhase) {
            guard scenePhase == .active else { return }
            while !Task.isCancelled {
                try? await Task.sleep(for: AppModel.refreshEvery)
                guard !Task.isCancelled else { return }
                await model.refresh()
            }
        }
    }

    private func slide(_ candidate: AppTab, @ViewBuilder content: () -> some View) -> some View {
        let isShown = shown == candidate
        let isMoving = isShown || leaving == candidate
        // Tabs left of the one on screen wait off the left edge, the rest off the right.
        let side: CGFloat = Self.order(candidate) < Self.order(shown) ? -1 : 1
        return content()
            // Each page paints its own background; the stack's own black one would hide the tab sliding out.
            .containerBackground(.clear, for: .navigation)
            .offset(x: isShown || reduceMotion ? 0 : side * width)
            // The tab sliding out stays drawn until it's off screen; with Reduce Motion the two crossfade instead.
            .opacity(isShown || (leaving == candidate && !reduceMotion) ? 1 : 0)
            // Only the two tabs trading places animate; any other moves to its side unseen.
            .animation(isMoving ? (reduceMotion ? .easeInOut(duration: 0.2) : .smooth(duration: 0.34)) : nil, value: shown)
    }

    private static func order(_ tab: AppTab) -> Int {
        AppTab.allCases.firstIndex(of: tab) ?? 0
    }

    @ViewBuilder private func screen(for tab: AppTab) -> some View {
        switch tab {
        case .auctions: AuctionsScreen()
        case .tools: ToolsScreen()
        case .settings: SettingsScreen()
        }
    }

    @ViewBuilder private func destination(_ route: Route) -> some View {
        switch route {
        case .item(let id): ItemScreen(itemID: id)
        case .farm(let id): FarmScreen(farmID: id)
        case .search: SearchScreen()
        case .watch: WatchScreen()
        case .alerts: AlertsScreen()
        case .scan: DealScanScreen()
        case .brief: MarketBriefScreen()
        case .farms: FarmsScreen()
        case .professions: ProfessionsScreen()
        case .profession(let id): ProfessionScreen(professionID: id)
        case .craft(let id): CraftScreen(recipeID: id)
        case .flips: FlipsScreen()
        case .resets: ResetsScreen()
        case .rare: RareFindsScreen()
        case .writs: WritsScreen()
        }
    }
}

/// Clips the left and right edges only; content can still draw above and below the frame.
private struct SidesOnly: Shape {
    func path(in rect: CGRect) -> Path {
        Path(rect.insetBy(dx: 0, dy: -10_000))
    }
}

/// The screens draw their own back button, and hiding the system bar also turns off swipe-to-go-back.
/// This turns it back on whenever there is a screen to go back to.
extension UINavigationController: @retroactive UIGestureRecognizerDelegate {
    override open func viewDidLoad() {
        super.viewDidLoad()
        interactivePopGestureRecognizer?.delegate = self
    }

    public func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
        viewControllers.count > 1
    }
}
