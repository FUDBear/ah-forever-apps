import SwiftUI

/// The first tab: your market and what's listed under its usual price. Search opens from the magnifying glass.
struct AuctionsScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        ScrollView {
            GlassEffectContainer(spacing: 0) {
                VStack(spacing: 14) {
                    if !model.watchList.isEmpty { watchPanel }
                    dealsPanel
                }
            }
            .padding(.top, 2)
            .padding(.horizontal, 16)
            .padding(.bottom, 16)
        }
        .refreshable { await model.refresh(force: true) }
        // The market banner stays above the page and fades as the lists scroll under it.
        .screenChrome(.home) { EmptyView() } banner: { header }
    }

    // MARK: - Header

    /// The market on a ribbon banner, like the other screens' titles, with the watch list and search
    /// as gold-rimmed seals on its ends.
    private var header: some View {
        ZStack {
            marketButton
                .padding(.horizontal, 74)
            HStack {
                watchButton
                Spacer()
                sealButton(.search, systemImage: "magnifyingglass", label: "Search")
            }
            .padding(.horizontal, 22)
        }
        .frame(height: Self.ribbonHeight)
        .frame(maxWidth: .infinity)
        .background {
            StretchedArtView(image: faction.dye.image, height: Self.ribbonHeight, capFraction: 0.19) { RibbonStandIn() }
                .animation(.easeInOut(duration: 0.35), value: faction)
        }
        .padding(.top, 6)
    }

    /// Whose auction house is picked: the banner takes that faction's color.
    private var faction: BannerFaction {
        let name = model.selectedHouse?.faction ?? model.snapshot?.meta.label ?? ""
        if name.localizedCaseInsensitiveContains("Horde") { return .horde }
        if name.localizedCaseInsensitiveContains("Blackwater") { return .neutral }
        return .alliance
    }

    private static let ribbonHeight: CGFloat = 76

    /// A round burgundy seal with a gold rim, sitting on the ribbon, that opens another page.
    private func sealButton(_ route: Route, systemImage: String, label: String) -> some View {
        NavigationLink(value: route) {
            ZStack {
                Circle()
                    .fill(LinearGradient(colors: faction.seal, startPoint: .top, endPoint: .bottom))
                Circle().strokeBorder(Theme.goldTrim, lineWidth: 2)
                Circle().strokeBorder(Theme.goldDeep.opacity(0.7), lineWidth: 1).padding(4)
                Image(systemName: systemImage)
                    .font(.system(size: 15, weight: .bold))
                    .foregroundStyle(Theme.cream)
                    .shadow(color: faction.shadow, radius: 0, y: 1.5)
            }
            .frame(width: 40, height: 40)
            .shadow(color: .black.opacity(0.6), radius: 4, y: 2)
            .frame(width: 44, height: 44)
            .contentShape(.circle)
        }
        .buttonStyle(.tapPlain)
        .accessibilityLabel(label)
    }

    /// Opens the price alerts, with a green dot when an item is at or under its alert price.
    private var watchButton: some View {
        let hits = model.alertsMetCount
        return sealButton(.alerts, systemImage: "bell", label: hits > 0 ? "Price alerts, \(hits) met" : "Price alerts")
            .overlay(alignment: .topTrailing) {
                if hits > 0 {
                    Circle()
                        .fill(Theme.good)
                        .overlay(Circle().strokeBorder(Theme.ink, lineWidth: 1.5))
                        .frame(width: 12, height: 12)
                        .offset(x: -2, y: 2)
                        .allowsHitTesting(false)
                }
            }
            .accessibilityValue(hits > 0 ? "\(hits) ready to buy" : "")
    }

    /// Which market the prices are from and how fresh they are, lettered like the ribbon titles.
    /// Tapping it opens the market picker.
    private var marketButton: some View {
        TimelineView(.periodic(from: .now, by: 30)) { context in
            Button {
                model.isPickingHouse = true
            } label: {
                VStack(spacing: 0) {
                    HStack(spacing: 5) {
                        Text(model.snapshot?.meta.displayLabel ?? "Your market")
                            .font(Theme.cinzel(17, weight: .heavy, relativeTo: .headline))
                        if model.houseList != nil {
                            Image(systemName: "chevron.down").font(.system(size: 10, weight: .heavy))
                        }
                    }
                    .foregroundStyle(Theme.cream)
                    .shadow(color: faction.shadow, radius: 0, y: 2)
                    .shadow(color: .black.opacity(0.7), radius: 4)
                    Text(freshness(now: context.date))
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(Theme.cream.opacity(0.85))
                        .shadow(color: faction.shadow, radius: 0, y: 1)
                        .shadow(color: faction.shadow.opacity(0.8), radius: 3)
                }
                .lineLimit(1)
                .minimumScaleFactor(0.55)
                .frame(maxWidth: .infinity)
                .contentShape(.rect)
            }
            .buttonStyle(.tapPlain)
            .disabled(model.houseList == nil)
            .accessibilityElement(children: .combine)
            .accessibilityHint(model.houseList == nil ? "" : "Choose your auction house")
        }
    }

    private func freshness(now: Date) -> String {
        guard let meta = model.snapshot?.meta else {
            if case .failed = model.phase { return "Couldn't load prices" }
            return "Loading prices…"
        }
        let age = RelativeAge.text(since: meta.updatedDate, now: now)
        if model.isOffline { return "Offline · prices from \(age)" }
        if now.timeIntervalSince(meta.updatedDate) > 3 * 3_600 {
            return "These prices are \(age.replacingOccurrences(of: " ago", with: "")) old"
        }
        return "Updated \(age)"
    }

    // MARK: - Watch list

    /// How many watched items show on Auctions before the rest move behind "See all".
    private static let watchPreview = 5

    /// What you're watching, above the deals, in the order you added them.
    private var watchPanel: some View {
        let rows = model.watchRows
        return GlassPanel {
            VStack(spacing: 0) {
                SectionHeading(title: "Watch list")
                    .padding(.horizontal, 14)
                    .padding(.top, 12)
                ForEach(Array(rows.prefix(Self.watchPreview).enumerated()), id: \.element.id) { index, row in
                    if index > 0 { RowDivider() }
                    WatchItemRow(row: row)
                }
                if rows.count > Self.watchPreview {
                    RowDivider()
                    NavigationLink(value: Route.watch) {
                        HStack(spacing: 6) {
                            Text("See all \(rows.count) watched")
                            Image(systemName: "chevron.right").font(.caption.weight(.semibold))
                        }
                        .font(.footnote.weight(.semibold))
                        .foregroundStyle(Theme.gold)
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .contentShape(.rect)
                    }
                    .buttonStyle(.tapPlain)
                }
            }
        }
    }

    // MARK: - Under usual price

    private var dealsPanel: some View {
        GlassPanel {
            VStack(spacing: 0) {
                SectionHeading(title: "Under usual price")
                    .padding(.horizontal, 14)
                    .padding(.top, 12)
                dealsContent
            }
        }
    }

    @ViewBuilder private var dealsContent: some View {
        let deals = Array(model.deals.prefix(20))
        if let snapshot = model.snapshot {
            if deals.isEmpty {
                if snapshot.meta.isLearningPrices {
                    PanelNote(title: "Still learning prices",
                              message: "Deals need a few hours of price history to know what's normal. \(snapshot.meta.snapshots ?? 0) of 3 hourly snapshots so far.")
                } else {
                    PanelNote(title: "No deals right now",
                              message: "Nothing is far enough under what it usually sells for.")
                }
            } else {
                if model.isShowingSampleDeals {
                    Text("Sample rows for layout, not real deals")
                        .font(.caption)
                        .foregroundStyle(Theme.muted)
                        .padding(.top, 2)
                }
                ForEach(Array(deals.enumerated()), id: \.element.id) { index, deal in
                    if index > 0 { RowDivider() }
                    // One ad card partway down the list, never at the top.
                    if index == 10 {
                        AdSlot(kind: .listCard).padding(.vertical, 10)
                        RowDivider()
                    }
                    NavigationLink(value: Route.item(deal.id)) { dealRow(deal) }
                        .buttonStyle(.tapPlain)
                }
            }
        } else if case .failed(let message) = model.phase {
            VStack(spacing: 10) {
                PanelNote(title: "Couldn't load the AH data", message: "Check your connection and try again. (\(message))")
                Button("Try Again") { Task { await model.refresh(force: true) } }
                    .buttonStyle(.tapGlass)
                    .padding(.bottom, 14)
            }
        } else {
            SkeletonRows(count: 5, badge: true)
        }
    }

    private func dealRow(_ deal: ScoredDeal) -> some View {
        let item = model.item(deal.id)
        return HStack(spacing: 12) {
            ItemIcon(item: item)
            VStack(alignment: .leading, spacing: 2) {
                Text(item.name)
                    .font(.body.weight(.semibold))
                    .foregroundStyle(Theme.qualityName(item.quality))
                    .lineLimit(2)
                MoneyText(copper: deal.deal.min, short: true)
            }
            Spacer(minLength: 8)
            DiscountBadge(percent: deal.percentOff)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}

/// The banner's colors for each side, as in the game: Alliance blue, Horde red and Blackwater yellow.
private enum BannerFaction {
    case alliance, horde, neutral

    var dye: RibbonDye {
        switch self {
        case .alliance: .alliance
        case .horde: .horde
        case .neutral: .neutral
        }
    }

    /// The seal buttons, top to bottom.
    var seal: [Color] {
        switch self {
        case .alliance: [Color(hex: 0x2F5DB0), Color(hex: 0x10265A)]
        case .horde: [Color(hex: 0xA42A26), Theme.burgundyDark]
        case .neutral: [Color(hex: 0xC2902A), Color(hex: 0x6A4710)]
        }
    }

    /// The dark edge under the lettering, like the red ribbon's.
    var shadow: Color {
        switch self {
        case .alliance: Color(hex: 0x081634)
        case .horde: Color(hex: 0x3A0808)
        case .neutral: Color(hex: 0x3A2604)
        }
    }
}
