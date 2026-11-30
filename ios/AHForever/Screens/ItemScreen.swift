import Charts
import SwiftUI

struct ItemScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let itemID: ItemID

    @State private var range: ChartRange = .threeDays
    @State private var history: ItemHistory?
    @State private var isLoadingHistory = true
    @State private var alertAmount = CoinAmount()
    @State private var didSave = false
    /// The app's verdict on the price, shown at once, and the assistant's explanation of it when it arrives.
    @State private var priceRead: PriceRead?
    @State private var insight: AIAnswer?
    @State private var isReading = false
    @FocusState private var alertField: CoinKind?

    private var item: CatalogItem { model.item(itemID) }
    private var price: ItemPrice? { model.price(itemID) }
    private var alert: PriceAlert? { model.alert(for: itemID) }
    private var isWatching: Bool { model.isWatching(itemID) }

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                GlassEffectContainer(spacing: 0) {
                    VStack(spacing: 16) {
                        summaryPanel
                        // With nothing listed there are no prices to read.
                        if model.ai != nil, price != nil { insightPanel }
                        chartPanel
                        AdSlot(kind: .box)
                        if let deal = model.dealCandidate(itemID), !deal.cheap.isEmpty { cheapestPanel(deal) }
                        if let writ = model.writ(itemID) { writPanel(writ) }
                    }
                }
                watchButton
                GlassEffectContainer(spacing: 0) { alertPanel }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 16)
        }
        .scrollDismissesKeyboard(.interactively)
        // Back sits above the page and fades as the page scrolls under it.
        .screenChrome(.item) { topBar } banner: { EmptyView() }
        .toolbar {
            ToolbarItemGroup(placement: .keyboard) {
                Spacer()
                Button("Done") { Haptics.play(.tap); alertField = nil }
            }
        }
        .sensoryFeedback(.success, trigger: didSave)
        .task(id: itemID) {
            isLoadingHistory = true
            history = await model.history(for: itemID)
            isLoadingHistory = false
            alertAmount = CoinAmount(alert?.price)
        }
    }

    // MARK: - Price read

    /// Whether now is a good time to buy or sell. The app works out the verdict from the numbers; the
    /// assistant only puts the reasons into a couple of sentences.
    private var insightPanel: some View {
        GlassPanel {
            VStack(alignment: .leading, spacing: 8) {
                if let priceRead {
                    HStack(spacing: 8) {
                        Image(systemName: "sparkles").foregroundStyle(Theme.gold)
                        Text(priceRead.verdict.title)
                            .font(.subheadline.weight(.bold))
                            .foregroundStyle(Theme.gold)
                            .accessibilityAddTraits(.isHeader)
                    }
                    if isReading {
                        AIThinking(text: "Putting it into words…")
                    } else if let insight {
                        Text(insight.text)
                            .font(.subheadline)
                            .foregroundStyle(Theme.text)
                            .fixedSize(horizontal: false, vertical: true)
                        HStack {
                            AISourceTag(source: insight.source)
                            Spacer()
                            Text("A guess, not a promise")
                                .font(.caption)
                                .foregroundStyle(Theme.muted)
                        }
                    }
                } else {
                    Button {
                        readPrices()
                    } label: {
                        HStack(spacing: 10) {
                            Image(systemName: "sparkles").foregroundStyle(Theme.gold)
                            VStack(alignment: .leading, spacing: 1) {
                                Text("Is now a good time?")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(Theme.text)
                                Text("A quick read of this item's prices")
                                    .font(.caption)
                                    .foregroundStyle(Theme.muted)
                            }
                            Spacer(minLength: 8)
                            Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Theme.gold)
                        }
                        .contentShape(.rect)
                    }
                    .buttonStyle(.tapPlain)
                    // The read leans on the price history, so it waits for it.
                    .disabled(isLoadingHistory)
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
        }
    }

    private func readPrices() {
        guard let ai = model.ai, let price, !isReading else { return }
        let read = ItemInsight.read(price: price, vendor: model.catalog[itemID]?.vendorSell ?? 0, history: history)
        let name = item.name
        priceRead = read
        isReading = true
        Task {
            insight = await ItemInsight.explain(name: name, read: read, using: ai)
            isReading = false
        }
    }

    // MARK: - Top bar

    private var topBar: some View {
        HStack {
            GlassCircleButton(systemImage: "chevron.left", label: "Back") { dismiss() }
            Spacer()
        }
        .padding(.top, 6)
    }

    // MARK: - Summary

    private var summaryPanel: some View {
        GlassPanel {
            HStack(spacing: 14) {
                ItemIcon(item: item, size: 72, cornerRadius: 12, glow: 0.6)
                VStack(alignment: .leading, spacing: 6) {
                    Text(item.name)
                        .font(Theme.cinzel(23, weight: .heavy, relativeTo: .title2))
                        .foregroundStyle(Theme.qualityName(item.quality))
                        .shadow(color: .black, radius: 1, y: 1)
                        .minimumScaleFactor(0.75)
                        .padding(.trailing, 22)
                        .accessibilityAddTraits(.isHeader)
                    if let price {
                        VStack(spacing: 3) {
                            stat("Lowest") { MoneyText(copper: price.min, font: .subheadline.bold(), color: Theme.gold) }
                            stat("Market") { MoneyText(copper: price.market, font: .subheadline.weight(.semibold)) }
                            stat("Usual") {
                                if let usual = price.usual {
                                    MoneyText(copper: usual, font: .subheadline.weight(.semibold))
                                } else {
                                    Text("too few sales").font(.subheadline).foregroundStyle(Theme.muted)
                                }
                            }
                            stat("Listed") {
                                Text(price.quantity.formatted())
                                    .font(.subheadline.weight(.semibold))
                                    .monospacedDigit()
                                    .foregroundStyle(Theme.text)
                            }
                        }
                    } else {
                        Text("Nobody is selling this right now.")
                            .font(.subheadline)
                            .foregroundStyle(Theme.muted)
                    }
                }
            }
            .padding(14)
            .overlay(alignment: .topTrailing) { wowheadLink.padding(8) }
        }
    }

    /// The item on Wowhead, as a small link in the card's corner.
    private var wowheadLink: some View {
        Link(destination: item.wowheadURL) {
            Image(systemName: "link")
                .font(.system(size: 13, weight: .bold))
                .foregroundStyle(Theme.gold)
                .frame(width: 30, height: 30)
                .background(.black.opacity(0.35), in: .circle)
                .overlay(Circle().strokeBorder(Theme.goldTrim.opacity(0.5), lineWidth: 1))
                .contentShape(.circle)
        }
        .buttonStyle(.tapPlain)
        .accessibilityLabel("Open on Wowhead")
    }

    private func stat<Value: View>(_ label: String, @ViewBuilder value: () -> Value) -> some View {
        HStack {
            Text(label).font(.subheadline).foregroundStyle(Theme.muted)
            Spacer(minLength: 8)
            value()
        }
        .accessibilityElement(children: .combine)
    }

    // MARK: - Chart

    private var chartPanel: some View {
        GlassPanel {
            VStack(spacing: 8) {
                SectionHeading(title: "Price history")
                RangePicker(selection: $range)
                chartBody.frame(height: 140)
                HStack(spacing: 16) {
                    legendLine("Lowest", color: Theme.gold, dashed: false)
                    legendLine("Market", color: Theme.marketBlue, dashed: true)
                    Spacer()
                    Text(range.caption)
                }
                .font(.footnote)
                .foregroundStyle(Color(hex: 0xE9DCC0))
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
        }
    }

    @ViewBuilder private var chartBody: some View {
        if let series = PriceSeries(history, range: range) {
            PriceChart(series: series)
        } else {
            let count = PriceSeries.points(history, range: range).count
            VStack {
                if isLoadingHistory {
                    ChartSkeleton()
                } else {
                    Text("\(count == 1 ? "One price point so far." : "No history yet.") History builds up with every hourly snapshot.")
                        .font(.subheadline)
                        .foregroundStyle(Theme.muted)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 12)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }

    private func legendLine(_ title: String, color: Color, dashed: Bool) -> some View {
        HStack(spacing: 5) {
            Path { $0.move(to: CGPoint(x: 0, y: 1)); $0.addLine(to: CGPoint(x: 15, y: 1)) }
                .stroke(color, style: StrokeStyle(lineWidth: 2, dash: dashed ? [3, 2] : []))
                .frame(width: 15, height: 2)
            Text(title)
        }
    }

    // MARK: - Deal and writ details

    private func cheapestPanel(_ deal: Deal) -> some View {
        GlassPanel {
            VStack(spacing: 8) {
                SectionHeading(title: "Cheapest listings")
                ForEach(Array(deal.cheap.prefix(6).enumerated()), id: \.offset) { _, listing in
                    HStack(spacing: 6) {
                        Text("\(listing.quantity) ×").font(.subheadline).foregroundStyle(Theme.muted)
                        MoneyText(copper: listing.unitPrice)
                        Spacer(minLength: 8)
                        MoneyText(copper: listing.unitPrice * Double(listing.quantity), font: .subheadline.weight(.semibold))
                    }
                    .accessibilityElement(children: .combine)
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
        }
    }

    private func writPanel(_ writ: Writ) -> some View {
        let wanted = model.item(writ.item)
        return GlassPanel {
            VStack(alignment: .leading, spacing: 8) {
                SectionHeading(title: "Writ")
                Text(writDescription(writ))
                    .font(.subheadline)
                    .foregroundStyle(Theme.muted)
                NavigationLink(value: Route.item(writ.item)) {
                    HStack(spacing: 10) {
                        ItemIcon(item: wanted, size: 36, cornerRadius: 7)
                        Text(writ.name)
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(Theme.qualityName(wanted.quality))
                            .lineLimit(2)
                        Spacer(minLength: 6)
                        if let price = writ.itemPrice {
                            MoneyText(copper: price)
                        } else {
                            Text("not listed").font(.subheadline).foregroundStyle(Theme.muted)
                        }
                        Image(systemName: "chevron.right").font(.caption.weight(.semibold)).foregroundStyle(Theme.gold)
                    }
                    .contentShape(.rect)
                }
                .buttonStyle(.tapPlain)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
        }
    }

    private func writDescription(_ writ: Writ) -> String {
        var text = "\(writ.tierName) \(writ.professionName) writ for \(writ.rep) rep: \(writ.count)× \(writ.name)"
        if writ.bop { text += " (Binds when picked up, so craft it yourself)" }
        text += "."
        if let npc = writ.npc, !npc.isEmpty {
            text += " Turn in to \(npc)"
            if let zone = writ.zone, !zone.isEmpty { text += " in \(zone)" }
            text += "."
        }
        return text
    }

    // MARK: - Watch list

    /// Following an item needs no price: it just joins the watch list.
    private var watchButton: some View {
        Group {
            if isWatching {
                Button("Remove from Watch List") {
                    model.setWatching(itemID, false)
                    alertAmount = CoinAmount(alert?.price)
                }
                    .buttonStyle(.tapGlass)
                    .foregroundStyle(Theme.gold)
            } else {
                Button("Add to Watch List") {
                    model.setWatching(itemID, true)
                    didSave.toggle()
                }
                .buttonStyle(BurgundyButtonStyle())
            }
        }
    }

    // MARK: - Price alert

    /// A price to be told about by a phone notification. Setting one also watches the item.
    private var alertPanel: some View {
        GlassPanel {
            VStack(alignment: .leading, spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Price alert").font(.body.weight(.semibold)).foregroundStyle(Theme.text)
                    Text("Your phone tells you when it's listed at or under this.")
                        .font(.footnote)
                        .foregroundStyle(Theme.muted)
                }
                CoinEntry(amount: $alertAmount, focus: $alertField, label: "Alert price")
                if let alert, alert.isMet(price) {
                    Label("Listed at or under your alert right now", systemImage: "checkmark.circle.fill")
                        .font(.footnote.weight(.semibold))
                        .foregroundStyle(Theme.good)
                }
                if alert != nil, model.alertPermission == .denied {
                    Text("Notifications are off for AH Forever, so this alert can't reach you. Turn them on in the Settings app.")
                        .font(.footnote)
                        .foregroundStyle(Theme.cream)
                }
                HStack(spacing: 10) {
                    Button(alert == nil ? "Set Alert" : "Update Alert", action: saveAlert)
                        .buttonStyle(.tapGlass)
                        .foregroundStyle(Theme.gold)
                    if alert != nil {
                        Button("Remove Alert") {
                            model.removeAlert(itemID)
                            alertAmount = CoinAmount()
                        }
                        .buttonStyle(.tapGlass)
                        .foregroundStyle(Theme.muted)
                    }
                    Spacer(minLength: 0)
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
        }
    }

    private func saveAlert() {
        guard alertAmount.total > 0 else {
            alertField = .gold
            return
        }
        model.setAlert(itemID, price: alertAmount.total)
        alertField = nil
        didSave.toggle()
    }
}

/// Lowest in gold with a soft fill, market as a dashed blue line.
private struct PriceChart: View {
    let series: PriceSeries

    var body: some View {
        Chart(series.points) { point in
            AreaMark(x: .value("Time", point.date),
                     yStart: .value("Floor", series.yDomain.lowerBound),
                     yEnd: .value("Lowest", point.min),
                     series: .value("Series", "Fill"))
                .foregroundStyle(Theme.gold.opacity(0.13))
            LineMark(x: .value("Time", point.date), y: .value("Lowest", point.min), series: .value("Series", "Lowest"))
                .foregroundStyle(Theme.gold)
                .lineStyle(StrokeStyle(lineWidth: 3, lineJoin: .round))
            LineMark(x: .value("Time", point.date), y: .value("Market", point.market), series: .value("Series", "Market"))
                .foregroundStyle(Theme.marketBlue)
                .lineStyle(StrokeStyle(lineWidth: 2, dash: [5, 4]))
        }
        .chartXScale(domain: series.points.first!.date...series.points.last!.date)
        .chartYScale(domain: series.yDomain)
        .chartXAxis(.hidden)
        .chartYAxis {
            AxisMarks(position: .leading, values: series.gridValues) { value in
                AxisGridLine(stroke: StrokeStyle(lineWidth: 1)).foregroundStyle(Theme.rowDivider)
                AxisValueLabel {
                    if let copper = value.as(Double.self) {
                        Text(Money.axisLabel(copper)).font(.caption2).foregroundStyle(Color(hex: 0xE9DCC0, opacity: 0.67))
                    }
                }
            }
        }
        .accessibilityLabel("Price history chart")
    }
}

/// A placeholder chart while the price history loads: gridlines and a soft rising line, under the shimmer.
private struct ChartSkeleton: View {
    var body: some View {
        GeometryReader { proxy in
            let w = proxy.size.width, h = proxy.size.height
            ZStack(alignment: .topLeading) {
                ForEach(0..<3, id: \.self) { i in
                    SkeletonBar(width: w, height: 2, cornerRadius: 1)
                        .offset(y: h * (0.12 + 0.36 * CGFloat(i)))
                }
                Path { path in
                    let points: [CGFloat] = [0.72, 0.6, 0.66, 0.45, 0.52, 0.34, 0.4, 0.28]
                    for (i, y) in points.enumerated() {
                        let point = CGPoint(x: w * CGFloat(i) / CGFloat(points.count - 1), y: h * y)
                        if i == 0 { path.move(to: point) } else { path.addLine(to: point) }
                    }
                }
                .stroke(Theme.cream.opacity(0.12), style: StrokeStyle(lineWidth: 3, lineCap: .round, lineJoin: .round))
            }
        }
        .skeletonShimmer()
        .padding(.horizontal, 4)
        .accessibilityLabel("Loading price history")
    }
}
