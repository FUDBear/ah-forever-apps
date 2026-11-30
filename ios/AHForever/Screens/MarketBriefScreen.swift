import SwiftUI

/// A plan for one evening of trading: the assistant picks from this hour's deals, flips and resets to fit a budget.
/// It only chooses and explains; every number shown is the app's own.
struct MarketBriefScreen: View {
    @Environment(AppModel.self) private var model
    /// The budget last used, in copper, so it's there next time.
    @AppStorage("ahf.briefBudget") private var savedBudget = 500_000.0
    @State private var amount = CoinAmount()
    @State private var brief: MarketBrief?
    @State private var briefBudget: Copper = 0
    @State private var isWriting = false
    @State private var failure: String?
    @FocusState private var focus: CoinKind?

    var body: some View {
        ScreenScaffold(title: "Market Brief", scene: .item, showsBack: true,
                       intro: "A plan for tonight, picked from this hour's deals, vendor flips and resets to fit your gold.") {
            budgetPanel
            if isWriting {
                GlassPanel { AIThinking(text: "Weighing tonight's deals, flips and resets…") }
            } else if let failure {
                GlassPanel { PanelNote(title: "No brief this time", message: failure) }
            } else if let brief {
                summaryPanel(brief)
                if !brief.picks.isEmpty { picksPanel(brief) }
            }
        }
        .scrollDismissesKeyboard(.interactively)
        .toolbar {
            ToolbarItemGroup(placement: .keyboard) {
                Spacer()
                Button("Done") { Haptics.play(.tap); focus = nil }
            }
        }
        .onAppear { if amount == CoinAmount() { amount = CoinAmount(savedBudget) } }
    }

    private var budgetPanel: some View {
        GlassPanel {
            VStack(spacing: 14) {
                CoinFieldRow(title: "Gold to spend", hint: "The plan never spends more than this", amount: $amount, focus: $focus)
                Button(brief == nil ? "Write My Brief" : "Write It Again", systemImage: "sparkles") { write() }
                    .buttonStyle(.tapBurgundy)
                    .disabled(isWriting || amount.total <= 0 || model.snapshot == nil)
            }
            .padding(14)
        }
    }

    private func summaryPanel(_ brief: MarketBrief) -> some View {
        GlassPanel {
            VStack(alignment: .leading, spacing: 10) {
                SectionHeading(title: "Tonight's plan")
                Text(brief.summary)
                    .font(.subheadline)
                    .foregroundStyle(Theme.text)
                    .fixedSize(horizontal: false, vertical: true)
                if !brief.picks.isEmpty {
                    VStack(spacing: 3) {
                        total("Spend") { MoneyText(copper: brief.cost, font: .subheadline.weight(.semibold)) }
                        total("Left over") { MoneyText(copper: briefBudget - brief.cost, font: .subheadline.weight(.semibold)) }
                        total("Could make") { MoneyText(copper: brief.profit, font: .subheadline.bold(), color: Theme.good) }
                    }
                }
                HStack {
                    AISourceTag(source: brief.source)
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

    private func total<Value: View>(_ label: String, @ViewBuilder value: () -> Value) -> some View {
        HStack {
            Text(label).font(.subheadline).foregroundStyle(Theme.muted)
            Spacer(minLength: 8)
            value()
        }
        .accessibilityElement(children: .combine)
    }

    private func picksPanel(_ brief: MarketBrief) -> some View {
        GlassPanel {
            VStack(spacing: 0) {
                ForEach(Array(brief.picks.enumerated()), id: \.element.id) { index, pick in
                    if index > 0 { RowDivider() }
                    ItemRow(itemID: pick.id) {
                        Text(pick.opportunity.action.title)
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(Theme.gold)
                        PriceLine(label: "Buy \(pick.opportunity.units.formatted()) for", copper: pick.opportunity.cost)
                        if !pick.why.isEmpty {
                            Text(pick.why)
                                .font(.caption)
                                .foregroundStyle(Theme.muted)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    } trailing: {
                        MoneyText(copper: pick.opportunity.profit, short: true, font: .subheadline.weight(.semibold), color: Theme.good)
                            .fixedSize()
                    }
                }
            }
        }
    }

    private func write() {
        guard let ai = model.ai, !isWriting else { return }
        let budget = amount.total
        let options = MarketBriefing.opportunities(budget: budget, deals: model.deals, flips: model.flipRows,
                                                   resets: model.resetRows(sort: .profit))
        focus = nil
        failure = nil
        savedBudget = budget
        guard !options.isEmpty else {
            brief = nil
            failure = "Nothing on the auction house right now fits that budget. Try a bigger one, or check back after the next update."
            return
        }
        let catalog = model.catalog
        isWriting = true
        Task {
            defer { isWriting = false }
            do {
                let written = try await MarketBriefing.write(budget: budget, opportunities: options,
                                                             name: { catalog[$0]?.name ?? "Item \($0)" }, using: ai)
                briefBudget = budget
                brief = written
                Haptics.play(.selection)
            } catch is CancellationError {
            } catch {
                brief = nil
                failure = AIFailure.message(for: error)
            }
        }
    }
}
