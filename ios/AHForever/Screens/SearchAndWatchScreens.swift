import SwiftUI

/// Search like the in-game auction house: a name, a category to browse, and filters. Opens from Auctions.
struct SearchScreen: View {
    @Environment(AppModel.self) private var model
    @State private var hits: [SearchHit] = []
    @State private var searched: AuctionFilter?
    @State private var isBrowsing = false
    @State private var isFiltering = false
    @State private var isAsking = false
    @State private var asked: Asked?
    /// Why the last request got no search: its heading and what to try.
    @State private var askError: (title: String, message: String)?
    @FocusState private var isFieldFocused: Bool

    /// A question the assistant turned into a search, shown above the results it produced.
    private struct Asked: Equatable {
        var question: String
        var filter: AuctionFilter
        var source: AISource?

        /// Still the search on screen; re-sorting the results doesn't count as changing it.
        func matches(_ current: AuctionFilter) -> Bool {
            var mine = filter
            mine.sort = current.sort
            mine.descending = current.descending
            return mine == current
        }
    }

    private static let askExamples = ["Green cloth chest under level 30", "Blue swords under 5 gold", "Bags, cheapest first"]

    private struct SearchKey: Equatable {
        var filter: AuctionFilter
        var catalogCount: Int
        var updated: Double
    }

    var body: some View {
        @Bindable var model = model
        let filter = model.searchFilter
        ScreenScaffold(title: "Search", scene: .item, showsBack: true) {
            searchField(text: $model.searchFilter.text)
            filterBar(filter)
            askStatus(filter)
            results(filter)
        }
        .scrollDismissesKeyboard(.interactively)
        // Opening a result or going back counts as having searched for it.
        .onDisappear { rememberIfFound() }
        .task {
            // Ready to type as soon as the page opens, unless there's already a search to look at.
            guard !model.searchFilter.canSearch else { return }
            try? await Task.sleep(for: .milliseconds(400))
            isFieldFocused = true
        }
        .task(id: SearchKey(filter: filter, catalogCount: model.catalog.count, updated: model.snapshot?.meta.updated ?? 0)) {
            try? await Task.sleep(for: .milliseconds(150))
            guard !Task.isCancelled else { return }
            let (catalog, prices) = (model.catalog, model.snapshot?.items ?? [:])
            let found = await Task.detached(priority: .userInitiated) {
                filter.results(catalog: catalog, prices: prices)
            }.value
            guard !Task.isCancelled else { return }
            hits = found
            searched = filter
        }
        .sheet(isPresented: $isBrowsing) {
            CategorySheet(filter: $model.searchFilter).environment(model)
        }
        .sheet(isPresented: $isFiltering) {
            FiltersSheet(filter: $model.searchFilter).environment(model)
        }
    }

    /// Keeps the typed name as a recent search once it has found something.
    private func rememberIfFound() {
        guard searched?.text == model.searchFilter.text, !hits.isEmpty else { return }
        model.recentSearches.add(model.searchFilter.text)
    }

    // MARK: - Asking in plain words

    /// Hands a plain-language request to the assistant and shows the search it worked out.
    private func ask(_ text: String) {
        guard let ai = model.ai, !isAsking else { return }
        let question = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard question.count >= 3 else {
            isFieldFocused = true
            return
        }
        isFieldFocused = false
        isAsking = true
        askError = nil
        let knows = AskSearch.nameChecker(model.catalog)
        Task {
            defer { isAsking = false }
            do {
                let result = try await AskSearch.ask(question, knows: knows, using: ai)
                model.searchFilter = result.filter
                asked = Asked(question: question, filter: result.filter, source: result.source)
                Haptics.play(.selection)
            } catch is CancellationError {
            } catch {
                askError = error is MarketAIError
                    ? ("Not sure what you meant", "Try wording it another way, or use the category and filters.")
                    : ("Couldn't ask just now", AIFailure.message(for: error))
            }
        }
    }

    /// What the assistant understood, or why it couldn't. While it works, the sparkle in the search field
    /// spins and the rest of the page stays as it is.
    @ViewBuilder private func askStatus(_ filter: AuctionFilter) -> some View {
        if let asked, !isAsking, asked.matches(filter) {
            GlassPanel {
                VStack(alignment: .leading, spacing: 6) {
                    HStack(alignment: .firstTextBaseline, spacing: 8) {
                        Image(systemName: "sparkles").foregroundStyle(Theme.gold)
                        Text("\u{201C}\(asked.question)\u{201D}")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(Theme.text)
                            .lineLimit(2)
                        Spacer(minLength: 8)
                        Button("Clear") {
                            self.asked = nil
                            model.searchFilter = AuctionFilter()
                        }
                        .buttonStyle(.tapPlain)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Theme.gold)
                    }
                    Text(AskSearch.summary(of: asked.filter))
                        .font(.footnote)
                        .foregroundStyle(Theme.muted)
                    AISourceTag(source: asked.source)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 12)
            }
        } else {
            if let askError, !isAsking {
                GlassPanel { PanelNote(title: askError.title, message: askError.message) }
            }
            if let limit = filter.maxPrice {
                FilterSummary(text: "\(MarketAI.money(limit)) or less each") { model.searchFilter.maxPrice = nil }
            }
        }
    }

    /// A few requests to try, each asked with a tap.
    private var askExamplesPanel: some View {
        GlassPanel {
            VStack(spacing: 0) {
                SectionHeading(title: "Ask in plain words")
                    .padding(.horizontal, 14)
                    .padding(.top, 12)
                ForEach(Array(Self.askExamples.enumerated()), id: \.element) { index, example in
                    if index > 0 { RowDivider() }
                    Button {
                        ask(example)
                    } label: {
                        HStack(spacing: 12) {
                            Image(systemName: "sparkles").foregroundStyle(Theme.gold)
                            Text(example).font(.body).foregroundStyle(Theme.text).lineLimit(2)
                            Spacer(minLength: 8)
                        }
                        .padding(.horizontal, 14)
                        .frame(minHeight: 48)
                        .contentShape(.rect)
                    }
                    .buttonStyle(.tapPlain)
                    .disabled(isAsking)
                    .accessibilityLabel("Ask for \(example)")
                }
                Text("Type what you're after and tap the sparkle. Short requests are read on your iPhone when it can.")
                    .font(.caption)
                    .foregroundStyle(Theme.muted)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
            }
        }
    }

    /// The last few searches, each a tap away, with the hint shown until there are some.
    @ViewBuilder private var recents: some View {
        let terms = model.recentSearches.terms
        if model.ai != nil { askExamplesPanel }
        if terms.isEmpty {
            GlassPanel {
                PanelNote(title: "Find any item",
                          message: "Type at least two letters, or pick a category to browse it like the auction house. Filters narrow it by level, rarity and slot.")
            }
        } else {
            GlassPanel {
                VStack(spacing: 0) {
                    SectionHeading(title: "Recent searches")
                        .padding(.horizontal, 14)
                        .padding(.top, 12)
                    ForEach(Array(terms.enumerated()), id: \.element) { index, term in
                        if index > 0 { RowDivider() }
                        recentRow(term)
                    }
                    RowDivider()
                    Button("Clear recent searches") {
                        withAnimation(.easeOut(duration: 0.2)) { model.recentSearches.clear() }
                    }
                    .buttonStyle(.tapPlain)
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(Theme.gold)
                    .frame(maxWidth: .infinity, minHeight: 44)
                }
            }
        }
    }

    private func recentRow(_ term: String) -> some View {
        HStack(spacing: 0) {
            Button {
                isFieldFocused = false
                model.searchFilter.text = term
            } label: {
                HStack(spacing: 12) {
                    Image(systemName: "clock.arrow.circlepath").foregroundStyle(Theme.gold)
                    Text(term)
                        .font(.body)
                        .foregroundStyle(Theme.text)
                        .lineLimit(1)
                    Spacer(minLength: 8)
                }
                .padding(.leading, 14)
                .frame(minHeight: 48)
                .contentShape(.rect)
            }
            .buttonStyle(.tapPlain)
            .accessibilityLabel("Search for \(term)")
            Button {
                withAnimation(.easeOut(duration: 0.2)) { model.recentSearches.remove(term) }
            } label: {
                Image(systemName: "xmark")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(Theme.muted)
                    .frame(width: 48, height: 48)
                    .contentShape(.rect)
            }
            .buttonStyle(.tapPlain)
            .accessibilityLabel("Remove \(term) from recent searches")
        }
    }

    private func searchField(text: Binding<String>) -> some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass").foregroundStyle(Theme.gold)
            TextField(model.ai == nil ? "Search items" : "Search, or ask in plain words", text: text)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.search)
                .focused($isFieldFocused)
                .foregroundStyle(Theme.text)
                .onSubmit { model.recentSearches.add(text.wrappedValue) }
            if !text.wrappedValue.isEmpty {
                Button {
                    rememberIfFound()
                    text.wrappedValue = ""
                    isFieldFocused = true
                } label: {
                    Image(systemName: "xmark.circle.fill").foregroundStyle(Theme.muted)
                }
                .buttonStyle(.tapPlain)
                .accessibilityLabel("Clear search")
            }
            if model.ai != nil {
                Button {
                    ask(text.wrappedValue)
                } label: {
                    ZStack {
                        if isAsking {
                            ProgressView().tint(Theme.gold)
                        } else {
                            Image(systemName: "sparkles")
                                .font(.body.weight(.semibold))
                                .foregroundStyle(Theme.gold)
                        }
                    }
                    .frame(width: 34, height: 34)
                    .contentShape(.rect)
                }
                .buttonStyle(.tapPlain)
                .disabled(isAsking)
                .accessibilityLabel(isAsking ? "Working out what you're after" : "Ask in plain words")
                .accessibilityHint("Turns what you typed into a search")
            }
        }
        .padding(.leading, 14)
        .padding(.trailing, model.ai == nil ? 14 : 6)
        .frame(height: 46)
        .glassEffect(.regular.tint(Theme.glassTint).interactive(), in: .capsule)
        .overlay(Capsule().strokeBorder(Theme.goldTrim.opacity(0.45), lineWidth: 1).allowsHitTesting(false))
    }

    /// Category and Filters, like the auction house's browse list and its level and rarity boxes.
    private func filterBar(_ filter: AuctionFilter) -> some View {
        HStack(spacing: 8) {
            FilterCapsule(systemImage: "square.grid.2x2", title: categoryTitle(filter),
                          isActive: filter.category != nil) { isBrowsing = true }
                .accessibilityHint("Browse by category")
            FilterCapsule(systemImage: "slider.horizontal.3",
                          title: filter.extraCount > 0 ? "Filters · \(filter.extraCount)" : "Filters",
                          isActive: filter.extraCount > 0) { isFiltering = true }
                .fixedSize()
        }
    }

    private func categoryTitle(_ filter: AuctionFilter) -> String {
        guard let category = filter.categoryValue else { return "All categories" }
        var title = category.sub(filter.sub)?.name ?? category.name
        if let slot = filter.slot { title += " · \(slot.title)" }
        return title
    }

    @ViewBuilder private func results(_ filter: AuctionFilter) -> some View {
        if !filter.canSearch {
            recents
        } else if hits.isEmpty {
            if searched != filter || model.catalog.isEmpty {
                // Still searching (or item names still loading on a slow connection).
                GlassPanel { SkeletonRows(count: 6) }
            } else {
                GlassPanel {
                    PanelNote(title: "No matches", message: filter.listedOnly
                              ? "Nothing up for sale matches. Filters can include items seen before but not listed now."
                              : "No item matches these filters.")
                }
                // A sentence typed into the name box finds nothing by name; offer to read it as a request.
                if model.ai != nil, asked?.matches(filter) != true, filter.trimmedText.contains(" ") {
                    Button(isAsking ? "Working It Out…" : "Ask for This Instead", systemImage: "sparkles") { ask(filter.text) }
                        .buttonStyle(.tapBurgundy)
                        .disabled(isAsking)
                }
            }
        } else {
            resultsHeader(filter)
            PagedPanel(items: hits, resetKey: "\(searched.map { "\($0)" } ?? "")") { hit in
                let price = model.price(hit.id)
                let level = model.catalog[hit.id]?.requiredLevel ?? 0
                ItemRow(itemID: hit.id) {
                    Text([level > 0 ? "Level \(level)" : nil,
                          price.map { "\($0.quantity.formatted()) up" } ?? "Not listed right now"]
                        .compactMap { $0 }.joined(separator: " · "))
                        .font(.caption)
                        .foregroundStyle(Theme.muted)
                } trailing: {
                    if let price { MoneyText(copper: price.min, short: true, font: .subheadline.weight(.semibold)) }
                }
                .id(hit.id)
            }
        }
    }

    private func resultsHeader(_ filter: AuctionFilter) -> some View {
        @Bindable var model = model
        return HStack(spacing: 8) {
            Text("\(hits.count.formatted()) \(hits.count == 1 ? "item" : "items")")
                .font(.footnote.weight(.medium))
                .foregroundStyle(Theme.onParchment)
            Spacer()
            Menu {
                Picker("Sort by", selection: $model.searchFilter.sort) {
                    ForEach(AuctionFilter.Sort.allCases) { Text($0.title).tag($0) }
                }
            } label: {
                Label("Sort: \(filter.sort.title)", systemImage: "arrow.up.arrow.down")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(Theme.burgundyDark)
            }
            .sensoryFeedback(.selection, trigger: filter.sort)
            if filter.sort != .relevance {
                Button {
                    model.searchFilter.descending.toggle()
                } label: {
                    Image(systemName: filter.descending ? "arrow.down" : "arrow.up")
                        .font(.footnote.weight(.bold))
                        .foregroundStyle(Theme.burgundyDark)
                        .frame(width: 28, height: 28)
                        .contentShape(.rect)
                }
                .buttonStyle(.selectPlain)
                .accessibilityLabel(filter.descending ? "Highest first" : "Lowest first")
            }
        }
        .padding(.horizontal, 4)
    }
}

/// A glass capsule button for the filter bar, gold when a filter is on.
private struct FilterCapsule: View {
    let systemImage: String
    let title: String
    let isActive: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: systemImage)
                Text(title).lineLimit(1)
                Image(systemName: "chevron.down").font(.caption2.weight(.bold))
            }
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(isActive ? Theme.gold : Theme.text)
            .frame(maxWidth: .infinity)
            .frame(height: 30)
        }
        .buttonStyle(.tapGlass)
        .buttonBorderShape(.capsule)
        .overlay {
            Capsule().strokeBorder(Theme.goldTrim.opacity(isActive ? 0.9 : 0.4), lineWidth: 1.2).allowsHitTesting(false)
        }
    }
}

struct WatchScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let rows = model.watchRows
        ScreenScaffold(title: "Watch List", scene: .item, showsBack: true,
                       intro: "Items you're keeping an eye on. They also sit at the top of Auctions.") {
            if rows.isEmpty {
                GlassPanel { PanelNote(title: "Nothing watched yet", message: "Search for an item on Auctions, open it, and add it to your watch list.") }
            } else {
                PagedPanel(items: rows) { row in
                    WatchItemRow(row: row).id(row.id)
                }
            }
        }
    }
}

/// One watched item and what it's listed at now. Used on the Watch List page and at the top of Auctions.
struct WatchItemRow: View {
    let row: WatchRow

    var body: some View {
        ItemRow(itemID: row.id) {
            Text(row.price.map { "\($0.quantity.formatted()) up" } ?? "Not listed right now")
                .font(.caption)
                .foregroundStyle(Theme.muted)
        } trailing: {
            if let price = row.price {
                MoneyText(copper: price.min, short: true, font: .subheadline.weight(.semibold))
            } else {
                Text("—").foregroundStyle(Theme.muted)
            }
        }
    }
}

/// The prices you've asked to be told about. A phone notification goes out when one is met.
struct AlertsScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL

    var body: some View {
        let rows = model.alertRows
        ScreenScaffold(title: "Price Alerts", scene: .item, showsBack: true,
                       intro: "Your phone tells you when an item is listed at or under the price you set.") {
            if rows.isEmpty {
                GlassPanel { PanelNote(title: "No price alerts yet", message: "Open any item and set a price alert. That also adds the item to your watch list.") }
            } else {
                if model.alertPermission != .allowed { permissionPanel }
                PagedPanel(items: rows) { row in
                    AlertItemRow(row: row).id(row.id)
                }
            }
        }
    }

    /// Without permission the alerts can't reach the phone, so say so and offer the way to fix it.
    private var permissionPanel: some View {
        let denied = model.alertPermission == .denied
        return GlassPanel {
            VStack(spacing: 10) {
                PanelNote(title: "Notifications are off",
                          message: denied ? "AH Forever isn't allowed to send notifications, so these alerts only show here. Turn them on in the Settings app."
                                          : "Allow notifications so these alerts can reach you when the app is closed.")
                Button(denied ? "Open Settings" : "Turn On Notifications") {
                    if denied, let url = PhoneAlertNotifier.settingsURL {
                        openURL(url)
                    } else {
                        Task { await model.askToNotify() }
                    }
                }
                .buttonStyle(.tapGlass)
                .foregroundStyle(Theme.gold)
                .padding(.bottom, 14)
            }
        }
    }
}

/// One price alert: the price asked for, what the item is listed at now, and a Buy badge once it's met.
struct AlertItemRow: View {
    let row: AlertRow

    var body: some View {
        ItemRow(itemID: row.id) {
            PriceLine(label: "Alert at", copper: row.alert.price, short: false)
            Text(row.price.map { "\($0.quantity.formatted()) up" } ?? "Not listed right now")
                .font(.caption)
                .foregroundStyle(Theme.muted)
        } trailing: {
            if row.isMet { BuyBadge() }
            if let price = row.price {
                MoneyText(copper: price.min, short: true, font: .subheadline.weight(.semibold),
                          color: row.isMet ? Theme.good : Theme.text)
            } else {
                Text("—").foregroundStyle(Theme.muted)
            }
        }
    }
}

private struct BuyBadge: View {
    var body: some View {
        Text("Buy")
            .font(.caption2.weight(.heavy))
            .foregroundStyle(Theme.ink)
            .padding(.horizontal, 7)
            .padding(.vertical, 2)
            .background(Theme.good, in: .capsule)
    }
}
