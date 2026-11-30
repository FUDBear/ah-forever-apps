import SwiftUI

/// The best deals in one category, or across the whole market: the assistant ranks the items selling under
/// their usual price and says why. It only ranks and explains; every number shown is the app's own.
struct DealScanScreen: View {
    @Environment(AppModel.self) private var model
    /// The part of the market last scanned, so it's picked next time.
    @AppStorage("ahf.scanScope") private var scope = "Armor"
    @State private var scan: DealScan?
    @State private var isScanning = false
    @State private var failure: String?

    var body: some View {
        ScreenScaffold(title: "Deal Scan", scene: .item, showsBack: true,
                       intro: "The best deals in a category, or across the whole market, weighed for you.") {
            scopePanel
            if isScanning {
                GlassPanel { AIThinking(text: scope == DealScanning.wholeMarket ? "Weighing the deals across the market…" : "Weighing the deals in \(scope)…") }
            } else if let failure {
                GlassPanel { PanelNote(title: "No scan this time", message: failure) }
            } else if let scan {
                readPanel(scan)
                picksPanel(scan)
            }
        }
        .onAppear { if !scopes.contains(scope) { scope = DealScanning.scopes[1] } }
    }

    /// Every scope, or only the categories when the whole-market scan has been switched off remotely.
    private var scopes: [String] { DealScanning.scopes(wholeMarket: model.ai?.offersWholeMarketScan ?? true) }

    private var scopePanel: some View {
        GlassPanel {
            VStack(alignment: .leading, spacing: 10) {
                Text("Where to look").font(.subheadline.weight(.semibold)).foregroundStyle(Theme.text)
                ChipRow(options: scopes.map { ($0, $0) }, selection: $scope)
                Text(scope == DealScanning.wholeMarket ? "The best few deals of every category, weighed together."
                     : "The deals in this category, by the discount and profit set in Settings.")
                    .font(.caption)
                    .foregroundStyle(Theme.muted)
                Button(scan == nil ? "Scan for Deals" : "Scan Again", systemImage: "magnifyingglass") { run() }
                    .buttonStyle(.tapBurgundy)
                    .disabled(isScanning || model.snapshot == nil)
            }
            .padding(14)
        }
    }

    /// The app's own notes on this part of the market, then the assistant's one sentence on what stands out.
    private func readPanel(_ scan: DealScan) -> some View {
        let read = (scan.notes + [scan.take]).filter { !$0.isEmpty }.joined(separator: " ")
        return GlassPanel {
            VStack(alignment: .leading, spacing: 10) {
                SectionHeading(title: scan.scope == DealScanning.wholeMarket ? "The market right now" : "\(scan.scope) right now")
                if !read.isEmpty {
                    Text(read)
                        .font(.subheadline)
                        .foregroundStyle(Theme.text)
                        .fixedSize(horizontal: false, vertical: true)
                }
                HStack {
                    AISourceTag(source: scan.source)
                    Spacer()
                    Text("Prices move. Check before you buy.")
                        .font(.caption)
                        .foregroundStyle(Theme.muted)
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
        }
    }

    private func picksPanel(_ scan: DealScan) -> some View {
        GlassPanel {
            VStack(spacing: 0) {
                ForEach(Array(scan.picks.enumerated()), id: \.element.id) { index, pick in
                    if index > 0 { RowDivider() }
                    ItemRow(itemID: pick.id) {
                        PriceLine(label: "Buy \(pick.candidate.units.formatted()) for", copper: pick.candidate.cost)
                        Text(detail(pick.candidate, in: scan))
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(Theme.gold)
                        if !pick.why.isEmpty {
                            Text(pick.why)
                                .font(.caption)
                                .foregroundStyle(Theme.muted)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    } trailing: {
                        MoneyText(copper: pick.candidate.profit, short: true, font: .subheadline.weight(.semibold), color: Theme.good)
                            .fixedSize()
                    }
                }
            }
        }
    }

    /// "46% under usual · 22 listed", with the category on a whole-market scan.
    private func detail(_ candidate: ScanCandidate, in scan: DealScan) -> String {
        var parts = ["\(candidate.percentOff)% under usual", "\(candidate.listed.formatted()) listed"]
        if scan.scope == DealScanning.wholeMarket { parts.append(candidate.category) }
        return parts.joined(separator: " · ")
    }

    private func run() {
        guard let ai = model.ai, !isScanning else { return }
        if !scopes.contains(scope) { scope = DealScanning.scopes[1] }   // the whole market has been switched off
        let scope = scope
        let deals = model.deals
        let catalog = model.catalog
        let prices = model.snapshot?.items ?? [:]
        let candidates = DealScanning.candidates(scope: scope, deals: deals, catalog: catalog, prices: prices)
        failure = nil
        guard !candidates.isEmpty else {
            scan = nil
            failure = scope == DealScanning.wholeMarket
                ? "Nothing on the auction house is far enough under its usual price right now. Try a smaller discount in Settings, or check back after the next update."
                : "Nothing in \(scope) is far enough under its usual price right now. Try another category, or a smaller discount in Settings."
            return
        }
        let notes = DealScanning.notes(scope: scope, deals: deals, catalog: catalog, prices: prices)
        isScanning = true
        Task {
            defer { isScanning = false }
            do {
                scan = try await DealScanning.run(scope: scope, candidates: candidates, notes: notes,
                                                  name: { catalog[$0]?.name ?? "Item \($0)" }, using: ai)
                Haptics.play(.selection)
            } catch is CancellationError {
            } catch {
                scan = nil
                failure = AIFailure.message(for: error)
            }
        }
    }
}
