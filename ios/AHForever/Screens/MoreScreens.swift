import StoreKit
import SwiftUI

/// The tools for making gold beyond buying under price: where to farm, and what to flip, hunt or turn in.
struct ToolsScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        ScreenScaffold(title: "Tools", scene: .home) {
            if !model.bestFarms.isEmpty { farmsPanel }
            GlassPanel {
                VStack(spacing: 0) {
                    if model.ai != nil {
                        link(.scan, "Deal scan", "magnifyingglass", detail: "The best deals in a category, weighed for you")
                        RowDivider()
                        link(.brief, "Market brief", "sparkles", detail: "A plan for tonight, fitted to your gold")
                        RowDivider()
                    }
                    link(.watch, "Watch list", "eye", detail: watchDetail)
                    RowDivider()
                    link(.alerts, "Price alerts", "bell", detail: alertDetail)
                    RowDivider()
                    link(.farms, "Farms", "map", detail: count(model.farms.isEmpty ? nil : model.farms.count, "spots to farm"))
                    RowDivider()
                    link(.professions, "Professions", "hammer", detail: professionsDetail)
                    RowDivider()
                    link(.flips, "Vendor flips", "dollarsign.circle", detail: count(model.snapshot == nil ? nil : model.flipRows.count, "to flip"))
                    RowDivider()
                    link(.resets, "Reset candidates", "arrow.triangle.2.circlepath",
                         detail: count(model.snapshot == nil ? nil : model.resetRows(sort: .profit).count, "to buy up and relist"))
                    RowDivider()
                    link(.rare, "Rare finds", "sparkles", detail: count(model.snapshot.map { Lists.named($0.rare, in: model.catalog).count }, "listed"))
                    RowDivider()
                    link(.writs, "Writs", "scroll", detail: count(model.snapshot.map { Lists.named($0.writs, in: model.catalog).count }, "on the market"))
                }
            }
        }
    }

    /// The three farms that pay the most an hour at today's prices.
    private var farmsPanel: some View {
        let best = model.bestFarms
        return GlassPanel {
            VStack(spacing: 0) {
                SectionHeading(title: "Best farms")
                    .padding(.horizontal, 14)
                    .padding(.top, 12)
                ForEach(Array(best.enumerated()), id: \.element.id) { index, ranked in
                    if index > 0 { RowDivider() }
                    NavigationLink(value: Route.farm(ranked.farm.id)) {
                        farmRow(ranked)
                            .background { FarmRowBanner(farm: ranked.farm, isLast: index == best.count - 1) }
                    }
                    .buttonStyle(.tapPlain)
                }
            }
        }
    }

    private func farmRow(_ ranked: RankedFarm) -> some View {
        let farm = ranked.farm
        return HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 1) {
                // Many farms share a title like "Raw Gold + Skinning", so the zone leads.
                Text(farm.displayZone)
                    .font(.body.weight(.semibold))
                    .foregroundStyle(Theme.text)
                    .lineLimit(2)
                // With gold on the right, the level moves down here.
                Text(ranked.perHour != nil && farm.level != nil ? "Level \(farm.level ?? 0)+ · \(farm.displayTitle)" : farm.displayTitle)
                    .font(.footnote)
                    .foregroundStyle(Theme.muted)
            }
            // A long zone name reaches the faded edge of the picture.
            .shadow(color: .black.opacity(farm.hasRowArt ? 0.8 : 0), radius: 2, y: 1)
            Spacer(minLength: 8)
            if let perHour = ranked.perHour {
                VStack(alignment: .trailing, spacing: 0) {
                    MoneyText(copper: perHour, short: true, font: .title3.weight(.heavy), color: Theme.gold, coinSize: 13)
                    Text("an hour")
                        .font(.caption)
                        .foregroundStyle(farm.hasRowArt ? Theme.cream : Theme.muted)
                }
                .shadow(color: .black.opacity(farm.hasRowArt ? 0.9 : 0), radius: 3, y: 1)
            } else if let level = farm.level {
                VStack(alignment: .trailing, spacing: 0) {
                    Text("\(level)+")
                        .font(.title3.weight(.heavy))
                        .monospacedDigit()
                        .foregroundStyle(Theme.gold)
                    Text("level")
                        .font(.caption)
                        .foregroundStyle(farm.hasRowArt ? Theme.cream : Theme.muted)
                }
                // Keeps the number readable over a picture; with no picture there is nothing to lift it from.
                .shadow(color: .black.opacity(farm.hasRowArt ? 0.9 : 0), radius: 3, y: 1)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }

    /// "12 listed", or nil while the prices load.
    private func count(_ value: Int?, _ noun: String) -> String? {
        value.map { "\($0.formatted()) \(noun)" }
    }

    /// "37 crafts in profit" once the prices are in; what the tool is for when there is no recipe list.
    private var professionsDetail: String? {
        guard model.recipes != nil else { return "What each profession can make" }
        guard model.snapshot != nil else { return nil }
        return count(model.craftSummaries.reduce(0) { $0 + $1.inProfit }, "crafts in profit")
    }

    /// "3 watched", or a nudge to start a list.
    private var watchDetail: String {
        let watched = model.watchList.count
        return watched > 0 ? "\(watched) watched" : "Keep an eye on the items you trade"
    }

    /// "2 set · 1 at your price", or what alerts are for.
    private var alertDetail: String {
        let set = model.alerts.count
        guard set > 0 else { return "Get a notification when a price is met" }
        let met = model.alertsMetCount
        return met > 0 ? "\(set) set · \(met) at your price" : "\(set) set"
    }

    private func link(_ route: Route, _ title: String, _ symbol: String, detail: String?) -> some View {
        NavigationLink(value: route) {
            HStack(spacing: 12) {
                Image(systemName: symbol)
                    .font(.system(size: 20, weight: .semibold))
                    .foregroundStyle(Theme.gold)
                    .frame(width: 32)
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).font(.body.weight(.semibold)).foregroundStyle(Theme.text)
                    if let detail {
                        Text(detail).font(.footnote).foregroundStyle(Theme.muted)
                    } else {
                        SkeletonBar(width: 84, height: 10)
                            .skeletonShimmer()
                            .padding(.vertical, 3)
                            .accessibilityLabel("Loading")
                    }
                }
                Spacer()
                Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Theme.gold)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .contentShape(.rect)
            .accessibilityElement(children: .combine)
        }
        .buttonStyle(.tapPlain)
    }
}

struct FlipsScreen: View {
    @Environment(AppModel.self) private var model
    @State private var isShowingInfo = false

    var body: some View {
        @Bindable var model = model
        let rows = model.flipRows
        let sort = model.listPreferences.flipSort
        ScreenScaffold(title: "Vendor Flips", scene: .item, showsBack: true,
                       accessory: AnyView(menu)) {
            if sort != .profit {
                FilterSummary(text: "Sorted by best per item", actionTitle: "Reset") {
                    model.listPreferences.flipSort = .profit
                }
            }
            if model.isWaitingForPrices {
                GlassPanel { SkeletonRows(count: 7) }
            } else if rows.isEmpty {
                GlassPanel { PanelNote(title: "No flips right now", message: "Nothing on the auction house clears your smallest flip profit.") }
            } else {
                PagedPanel(items: rows, resetKey: sort.rawValue) { flip in
                    ItemRow(itemID: flip.id) {
                        PriceLine(label: "Buy \(flip.units) for", copper: flip.cost)
                        PriceLine(label: "Vendor", copper: flip.sell, suffix: "each", short: false)
                    } trailing: {
                        ProfitText(copper: flip.profit)
                    }
                    .id(flip.id)
                }
            }
        }
        .sheet(isPresented: $isShowingInfo) {
            InfoSheet(title: "About flips",
                      message: "Buy from the auction house, sell to any vendor. Profit counts every listing under the vendor price.")
        }
    }

    private var menu: some View {
        @Bindable var model = model
        return GlassMenuButton(label: "Flip options", isActive: model.listPreferences.flipSort != .profit) {
            Button("About flips", systemImage: "info.circle") { isShowingInfo = true }
            Divider()
            Picker("Sort", selection: $model.listPreferences.flipSort) {
                Text("Most profit").tag(FlipSort.profit)
                Text("Best per item").tag(FlipSort.each)
            }
            .pickerStyle(.inline)
        }
        .sensoryFeedback(.selection, trigger: model.listPreferences.flipSort)
    }
}

/// Materials cheap enough to buy up and relist higher, resetting the market.
struct ResetsScreen: View {
    @Environment(AppModel.self) private var model
    @State private var sort = ResetSort.profit
    @State private var isShowingInfo = false

    private static let sorts: [(ResetSort, String)] = [(.profit, "Most profit"), (.safest, "Least to lose"), (.cheapest, "Cheapest to start")]

    var body: some View {
        let rows = model.resetRows(sort: sort)
        ScreenScaffold(title: "Resets", scene: .item, showsBack: true, accessory: AnyView(menu)) {
            if sort != .profit, let name = Self.sorts.first(where: { $0.0 == sort })?.1 {
                FilterSummary(text: "Sorted by \(name.lowercased())", actionTitle: "Reset") { sort = .profit }
            }
            if model.isWaitingForPrices {
                GlassPanel { SkeletonRows(count: 7) }
            } else if rows.isEmpty {
                GlassPanel {
                    PanelNote(title: "No resets right now",
                              message: "No cloth, herbs, ore or other materials are selling near their vendor price with room to rise.")
                }
            } else {
                PagedPanel(items: rows, resetKey: sort.rawValue) { reset in
                    ItemRow(itemID: reset.id) {
                        PriceLine(label: "Buy \(reset.units.formatted()) for", copper: reset.cost)
                        PriceLine(label: "Relist at", copper: reset.usual, short: false)
                        PriceLine(label: "Vendor floor", copper: reset.floor)
                    } trailing: {
                        ProfitText(copper: reset.profit)
                            .fixedSize()
                        // How much of what's listed you'd own: the bigger the share, the more you set the price.
                        Text("\(Int((Double(reset.units) / Double(max(reset.qty, 1)) * 100).rounded()))% of \(reset.qty.formatted())")
                            .font(.caption)
                            .foregroundStyle(Theme.muted)
                            .fixedSize()
                    }
                    .id(reset.id)
                }
            }
        }
        .sheet(isPresented: $isShowingInfo) {
            InfoSheet(title: "About resets",
                      message: "Materials like cloth, herbs and ore selling close to their vendor price that usually sell for more. Buy every listing under 80% of the usual price, then relist at the usual price and you set the market. If they don't sell, a vendor still pays back the amount shown.",
                      height: 420)
        }
    }

    private var menu: some View {
        GlassMenuButton(label: "Reset options", isActive: sort != .profit) {
            Button("About resets", systemImage: "info.circle") { isShowingInfo = true }
            Divider()
            Picker("Sort", selection: $sort) {
                ForEach(Self.sorts, id: \.0) { Text($0.1).tag($0.0) }
            }
            .pickerStyle(.inline)
        }
        .sensoryFeedback(.selection, trigger: sort)
    }
}

struct RareFindsScreen: View {
    @Environment(AppModel.self) private var model
    @State private var isShowingInfo = false

    private static let filters: [(RareFilter, String)] = [(.all, "All"), (.epic, "Epic+"), (.recipe, "Recipes"), (.new, "New")]

    var body: some View {
        @Bindable var model = model
        let rows = model.rareRows
        let filter = model.listPreferences.rareFilter
        ScreenScaffold(title: "Rare Finds", scene: .item, showsBack: true,
                       accessory: AnyView(menu)) {
            if filter != .all, let name = Self.filters.first(where: { $0.0 == filter })?.1 {
                FilterSummary(text: name) { model.listPreferences.rareFilter = .all }
            }
            if model.isWaitingForPrices {
                GlassPanel { SkeletonRows(count: 7) }
            } else if rows.isEmpty {
                GlassPanel { PanelNote(title: "Nothing here right now", message: "Check back after the next snapshot.") }
            } else {
                PagedPanel(items: rows, resetKey: filter.rawValue) { find in
                    ItemRow(itemID: find.id) {
                        Text(find.why).font(.caption).foregroundStyle(Theme.muted).lineLimit(2)
                    } trailing: {
                        MoneyText(copper: find.min, short: true, font: .subheadline.weight(.semibold))
                    }
                    .id(find.id)
                }
            }
        }
        .sheet(isPresented: $isShowingInfo) {
            InfoSheet(title: "About rare finds",
                      message: "Epics and better, scarce rares and recipes, and things that haven't been up in a while.")
        }
    }

    private var menu: some View {
        @Bindable var model = model
        return GlassMenuButton(label: "Rare find options", isActive: model.listPreferences.rareFilter != .all) {
            Button("About rare finds", systemImage: "info.circle") { isShowingInfo = true }
            Divider()
            Picker("Show", selection: $model.listPreferences.rareFilter) {
                ForEach(Self.filters, id: \.0) { Text($0.1 == "All" ? "All rare finds" : $0.1).tag($0.0) }
            }
            .pickerStyle(.inline)
        }
        .sensoryFeedback(.selection, trigger: model.listPreferences.rareFilter)
    }
}

struct WritsScreen: View {
    @Environment(AppModel.self) private var model
    @State private var isShowingInfo = false

    private static let about = "Cheapest reputation first: the writ plus the items it asks for. BoP items can't be bought, so you'd craft those yourself."

    var body: some View {
        @Bindable var model = model
        let professions = Lists.professions(in: Lists.named(model.snapshot?.writs ?? [], in: model.catalog))
        let rows = model.writRows
        let preferences = model.listPreferences
        let filtered = preferences.profession != ListPreferences.allProfessions || preferences.hideBoP
        ScreenScaffold(title: "Writs", scene: .item, showsBack: true,
                       accessory: AnyView(filterMenu(professions: professions, isActive: filtered))) {
            if filtered {
                filterSummary(preferences)
            }
            if model.isWaitingForPrices {
                GlassPanel { SkeletonRows(count: 7) }
            } else if rows.isEmpty {
                GlassPanel { PanelNote(title: "No writs listed", message: "None of these writs are on the auction house right now.") }
            } else {
                PagedPanel(items: rows, resetKey: "\(preferences.profession)|\(preferences.hideBoP)") { row in
                    writRow(row)
                }
            }
        }
        .sheet(isPresented: $isShowingInfo) {
            InfoSheet(title: "About writs", message: Self.about)
        }
    }

    /// Profession and BoP, as a dropdown from the "•••" button opposite Back.
    private func filterMenu(professions: [String], isActive: Bool) -> some View {
        @Bindable var model = model
        return GlassMenuButton(label: "Writ options", isActive: isActive) {
            Button("About writs", systemImage: "info.circle") { isShowingInfo = true }
            Divider()
            Picker("Profession", selection: $model.listPreferences.profession) {
                Text("All professions").tag(ListPreferences.allProfessions)
                ForEach(professions, id: \.self) { Text($0.lowercased().capitalized).tag($0) }
            }
            .pickerStyle(.inline)
            Picker("Bind on pickup", selection: $model.listPreferences.hideBoP) {
                Text("Show BoP writs").tag(false)
                Text("Hide BoP writs").tag(true)
            }
            .pickerStyle(.inline)
        }
        .sensoryFeedback(.selection, trigger: model.listPreferences.profession)
        .sensoryFeedback(.selection, trigger: model.listPreferences.hideBoP)
    }

    /// What the menu is filtering, with a quick way to clear it.
    private func filterSummary(_ preferences: ListPreferences) -> some View {
        let parts = [preferences.profession == ListPreferences.allProfessions ? nil : preferences.profession.lowercased().capitalized,
                     preferences.hideBoP ? "BoP hidden" : nil].compactMap { $0 }
        return FilterSummary(text: parts.joined(separator: " · ")) {
            model.listPreferences.profession = ListPreferences.allProfessions
            model.listPreferences.hideBoP = false
        }
    }

    private func writRow(_ row: WritRow) -> some View {
        let writ = row.writ
        return ItemRow(itemID: writ.id, title: writ.count > 1 ? "\(writ.count)× \(writ.name)" : writ.name) {
            HStack(spacing: 4) {
                Text(writ.tierName).foregroundStyle(tierColor(writ.tier))
                Text("· \(writ.professionName)").foregroundStyle(Theme.muted)
            }
            .font(.caption)
            .lineLimit(1)
            PriceLine(label: "Writ", copper: writ.writPrice)
            if writ.bop {
                Text("BoP · craft it").font(.caption).foregroundStyle(Theme.muted)
            } else if let price = writ.itemPrice {
                PriceLine(label: writ.count > 1 ? "\(writ.count)× item" : "Item", copper: price * Double(writ.count))
            } else {
                Text("Item not listed").font(.caption).foregroundStyle(Theme.muted)
            }
        } trailing: {
            if let total = writ.total {
                MoneyText(copper: total, short: true, font: .subheadline.weight(.semibold))
                PriceLine(label: "", copper: row.costPer100Rep, suffix: "/100 rep")
            } else {
                MoneyText(copper: writ.writPrice, short: true, font: .subheadline.weight(.semibold))
                Text("+ item").font(.caption).foregroundStyle(Theme.muted)
            }
        }
        .id(writ.id)
    }

    private func tierColor(_ tier: String) -> Color {
        switch tier {
        case "J": Theme.good
        case "E": Color(hex: 0x5AA8FF)
        case "A": Color(hex: 0xC58BFF)
        default: Theme.muted
        }
    }
}

private struct ProfitText: View {
    let copper: Copper

    var body: some View {
        HStack(spacing: 1) {
            Text("+").font(.subheadline.weight(.semibold)).foregroundStyle(Theme.good)
            MoneyText(copper: copper, short: true, font: .subheadline.weight(.semibold), color: Theme.good)
        }
    }
}

struct SettingsScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL

    @State private var discount = ""
    @State private var dealProfit = CoinAmount()
    @State private var flipProfit = CoinAmount()
    @FocusState private var discountFocused: Bool
    @FocusState private var dealField: CoinKind?
    @FocusState private var flipField: CoinKind?
    @State private var savedAt: Date?

    var body: some View {
        ScreenScaffold(title: "Settings", scene: .home) {
            GlassPanel {
                VStack(alignment: .leading, spacing: 10) {
                    SectionHeading(title: "Auction house")
                    HStack {
                        Text(model.selectedHouse.flatMap { model.houseList?.displayLabel(of: $0) } ?? model.snapshot?.meta.displayLabel ?? "Loading…")
                            .font(.body.weight(.semibold))
                            .foregroundStyle(Theme.text)
                        Spacer()
                        if model.houseList != nil {
                            Button("Change") { model.isPickingHouse = true }
                                .buttonStyle(.tapGlass)
                                .foregroundStyle(Theme.gold)
                        }
                    }
                    Text("Prices, deals and your watch list follow the market you pick.")
                        .font(.caption)
                        .foregroundStyle(Theme.muted)
                }
                .padding(14)
            }
            GlassPanel {
                VStack(spacing: 14) {
                    SectionHeading(title: "Deals and flips")
                    NumberFieldRow(title: "Deal discount", hint: "How far under its usual price a listing must be.",
                                   text: $discount, focus: $discountFocused) {
                        Text("%").foregroundStyle(Theme.gold)
                    }
                    CoinFieldRow(title: "Smallest deal profit", hint: "What reselling must make after the 5% cut.",
                                 amount: $dealProfit, focus: $dealField)
                    CoinFieldRow(title: "Smallest vendor flip", hint: "What selling to a vendor must make.",
                                 amount: $flipProfit, focus: $flipField)
                }
                .padding(14)
            }
            Button(savedAt == nil ? "Save" : "Saved", action: save)
                .buttonStyle(.tapBurgundy)
                .contentTransition(.opacity)
                .task(id: savedAt) {
                    guard savedAt != nil else { return }
                    try? await Task.sleep(for: .seconds(1.5))
                    withAnimation { savedAt = nil }
                }
            Button("Use Defaults") {
                model.settings = DealSettings()
                loadFields()
            }
            .buttonStyle(.tapGlass)
            .foregroundStyle(Theme.gold)
            notificationsPanel
            if let ai = model.ai { CloudAnswersPanel(permission: model.cloudPermission, hasDeviceModel: ai.hasDeviceModel) }
            if Ads.isOn { MembershipPanel() }
            if let meta = model.snapshot?.meta { dataPanel(meta) }
            aboutPanel
        }
        .scrollDismissesKeyboard(.interactively)
        .toolbar {
            ToolbarItemGroup(placement: .keyboard) {
                Spacer()
                Button("Done") { Haptics.play(.tap); dismissKeyboard() }
            }
        }
        .onAppear(perform: loadFields)
    }

    private func loadFields() {
        let s = model.settings
        discount = String(Int(s.discount))
        dealProfit = CoinAmount(s.dealProfit)
        flipProfit = CoinAmount(s.flipProfit)
    }

    private func save() {
        model.settings = .parsed(discount: discount, dealProfit: dealProfit.total, flipProfit: flipProfit.total)
        dismissKeyboard()
        loadFields()
        withAnimation { savedAt = .now }
    }

    private func dismissKeyboard() {
        discountFocused = false
        dealField = nil
        flipField = nil
    }

    /// Whether price alerts can reach the phone, and the way to change it. iOS lets an app ask once; after
    /// that, and to turn notifications off, the switch is in the Settings app, so the button goes there.
    @ViewBuilder private var notificationsPanel: some View {
        if let permission = model.alertPermission {
            let isOn = permission == .allowed
            GlassPanel {
                VStack(alignment: .leading, spacing: 10) {
                    SectionHeading(title: "Notifications")
                    HStack(alignment: .firstTextBaseline) {
                        Text("Price alerts").font(.body.weight(.semibold)).foregroundStyle(Theme.text)
                        Spacer(minLength: 8)
                        Text(isOn ? "On" : "Off")
                            .font(.body.weight(.semibold))
                            .foregroundStyle(isOn ? Theme.good : Theme.muted)
                    }
                    .accessibilityElement(children: .combine)
                    Text(notificationsMessage(permission))
                        .font(.footnote)
                        .foregroundStyle(Theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                    Button(permission == .notAsked ? "Turn On Notifications" : isOn ? "Notification Settings" : "Open Settings") {
                        if permission == .notAsked {
                            Task { await model.askToNotify() }
                        } else if let url = PhoneAlertNotifier.settingsURL {
                            openURL(url)
                        }
                    }
                    .buttonStyle(.tapGlass)
                    .foregroundStyle(Theme.gold)
                    .frame(maxWidth: .infinity)
                }
                .padding(14)
            }
        }
    }

    private func notificationsMessage(_ permission: AlertPermission) -> String {
        switch permission {
        case .allowed: "Your phone tells you when an item reaches the price you set. To turn this off, or change how alerts appear, use the Settings app."
        case .notAsked: "Allow notifications so price alerts can reach you when the app is closed."
        case .denied: "AH Forever isn't allowed to send notifications, so price alerts only show inside the app. Turn them on in the Settings app."
        }
    }

    private func dataPanel(_ meta: Snapshot.Meta) -> some View {
        GlassPanel {
            VStack(alignment: .leading, spacing: 8) {
                SectionHeading(title: "Data")
                Text("\(meta.label) Auction House, \(meta.region.uppercased()). Snapshot from \(meta.updatedDate.formatted(date: .abbreviated, time: .shortened)): \(meta.listings.formatted()) listings, \(meta.itemCount.formatted()) items. \(meta.snapshots ?? 0) hourly snapshots of history.")
                    .font(.subheadline)
                    .foregroundStyle(Theme.muted)
            }
            .padding(14)
        }
    }

    private var aboutPanel: some View {
        GlassPanel {
            VStack(alignment: .leading, spacing: 8) {
                SectionHeading(title: "About")
                Text("Auction House Forever").font(.headline).foregroundStyle(Theme.text)
                Text("Prices come from Blizzard's Game Data API. Not affiliated with Blizzard Entertainment.")
                    .font(.subheadline)
                    .foregroundStyle(Theme.muted)
                LegalLinks()
            }
            .padding(14)
        }
    }
}

/// The Terms of Service and Privacy Policy, which live on the website so one copy serves the app and the site.
struct LegalLinks: View {
    static let terms = URL(string: "https://forever-ah-scout.web.app/terms.html")!
    static let privacy = URL(string: "https://forever-ah-scout.web.app/privacy.html")!

    var body: some View {
        HStack(spacing: 6) {
            Link("Terms of Service", destination: Self.terms)
            Text("·").foregroundStyle(Theme.muted).accessibilityHidden(true)
            Link("Privacy Policy", destination: Self.privacy)
        }
        .font(.footnote.weight(.semibold))
        .tint(Theme.gold)
    }
}

/// The yearly no-ads membership: what it costs, how it renews, and a way to manage or restore it.
private struct MembershipPanel: View {
    @Environment(Membership.self) private var membership
    @Environment(\.purchase) private var purchase
    @State private var isBuying = false
    @State private var isManaging = false

    var body: some View {
        GlassPanel {
            VStack(alignment: .leading, spacing: 10) {
                SectionHeading(title: "No ads")
                if membership.isMember { memberView } else { offerView }
                if let problem = membership.problem {
                    Text(problem).font(.caption).foregroundStyle(Theme.cream)
                }
            }
            .padding(14)
        }
        .manageSubscriptionsSheet(isPresented: $isManaging)
    }

    private var memberView: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label("You're ad-free", systemImage: "checkmark.seal.fill")
                .font(.body.weight(.semibold))
                .foregroundStyle(Theme.good)
            if let renews = membership.renews {
                Text("\(membership.willRenew ? "Renews" : "Ends") \(renews.formatted(date: .abbreviated, time: .omitted)). Thank you for supporting the app.")
                    .font(.caption)
                    .foregroundStyle(Theme.muted)
            }
            Button("Manage Membership") { isManaging = true }
                .buttonStyle(.tapGlass)
                .foregroundStyle(Theme.gold)
        }
    }

    @ViewBuilder private var offerView: some View {
        let price = membership.product?.displayPrice
        Text("Hide every ad for a year. Prices and tools are the same with or without it.")
            .font(.subheadline)
            .foregroundStyle(Theme.text)
        if let product = membership.product {
            Button(isBuying ? "Opening the App Store…" : "Go Ad-Free · \(price ?? "")/year") {
                Task { await buy(product) }
            }
            .buttonStyle(BurgundyButtonStyle())
            .disabled(isBuying)
            Text("Renews each year at \(price ?? "the same price") until you cancel. Payment is charged to your Apple Account, and the membership renews unless it's cancelled at least 24 hours before the year ends. Cancel any time in your Apple Account settings.")
                .font(.caption2)
                .foregroundStyle(Theme.muted)
            LegalLinks()
        } else if membership.hasLoaded {
            Text("The membership isn't available right now. Check your connection and try again later.")
                .font(.caption)
                .foregroundStyle(Theme.muted)
        } else {
            SkeletonBar(width: 180, height: 14).skeletonShimmer().accessibilityLabel("Loading")
        }
        Button("Restore Purchase") { Task { await membership.restore() } }
            .buttonStyle(.tapPlain)
            .font(.footnote.weight(.semibold))
            .foregroundStyle(Theme.gold)
    }

    private func buy(_ product: Product) async {
        isBuying = true
        defer { isBuying = false }
        do {
            await membership.handle(try await purchase(product))
        } catch {
            membership.purchaseFailed(error)
        }
    }
}
