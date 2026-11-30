import SwiftUI

/// Choosing which market to follow: a region, a ruleset, then Alliance, Horde or the neutral Blackwater house.
struct HousePickerSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var region: String?

    var body: some View {
        // The first time, nothing is chosen for the user: they pick their region, then their house.
        let setup = model.needsHouseChoice
        let list = model.houseList
        let manyRegions = (list?.availableRegions.count ?? 0) > 1
        let shown = region ?? ((setup && manyRegions) ? nil : list?.startingRegion(selected: model.selectedHouse))
        ScrollView {
            VStack(spacing: 14) {
                RibbonTitle(title: "Your Market")
                    .padding(.top, 28)
                Text(intro(setup: setup, manyRegions: manyRegions, regionChosen: shown != nil))
                    .font(.footnote.weight(.medium))
                    .foregroundStyle(Theme.onParchment)
                    .multilineTextAlignment(.center)
                    .contentTransition(.opacity)
                if let list, !list.houses.isEmpty {
                    GlassEffectContainer(spacing: 0) {
                        VStack(spacing: 14) {
                            if manyRegions { regionPanel(list, shown: shown) }
                            if let shown {
                                ForEach(list.rulesets) { ruleset in
                                    let houses = list.houses(in: ruleset, region: shown)
                                    if !houses.isEmpty { panel(ruleset, houses) }
                                }
                            }
                        }
                    }
                    if shown != nil, list.hasUnconfirmedRulesets {
                        Text("Blizzard's data doesn't say which market belongs to which ruleset, so the names marked \u{201C}best guess\u{201D} may change once they're checked against prices in game.")
                            .font(.caption)
                            .foregroundStyle(Theme.onParchment)
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, 8)
                    }
                    if setup {
                        Text("You can change this later in Settings.")
                            .font(.caption)
                            .foregroundStyle(Theme.onParchment)
                    }
                } else {
                    GlassPanel {
                        PanelNote(title: "One market for now", message: "The server lists a single auction house. Others appear here once it builds them.")
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 24)
        }
        .scrollIndicators(.hidden)
        .background { PaintedBackground(scene: .home) }
        .presentationBackground(Theme.ink)
    }

    private func intro(setup: Bool, manyRegions: Bool, regionChosen: Bool) -> String {
        if setup, manyRegions, !regionChosen {
            return "First, where do you play? Each region has its own auction houses and prices."
        }
        if setup {
            return "Now pick the auction house you trade on: each ruleset has one for each faction, plus the neutral Blackwater house."
        }
        return "Every region and ruleset has its own auction houses: one for each faction, plus the neutral Blackwater house. Pick the one you trade on."
    }

    private func regionPanel(_ list: HouseList, shown: String?) -> some View {
        GlassPanel {
            VStack(alignment: .leading, spacing: 10) {
                Text("REGION")
                    .font(Theme.cinzel(15))
                    .tracking(1)
                    .foregroundStyle(Theme.gold)
                    .accessibilityAddTraits(.isHeader)
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
                    ForEach(list.availableRegions) { r in regionButton(r, selected: r.key == shown) }
                }
            }
            .padding(14)
        }
    }

    private func regionButton(_ r: HouseList.Region, selected: Bool) -> some View {
        Button {
            withAnimation(.easeOut(duration: 0.2)) { region = r.key }
        } label: {
            VStack(spacing: 2) {
                Text(r.short)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(selected ? Theme.cream : Theme.text)
                Text(r.name)
                    .font(.caption2)
                    .foregroundStyle(selected ? Theme.cream.opacity(0.85) : Theme.muted)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
            }
            .frame(maxWidth: .infinity, minHeight: 54)
            .background(selected ? Theme.burgundy : Color.black.opacity(0.35), in: .rect(cornerRadius: 12))
            .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(Theme.goldTrim.opacity(selected ? 1 : 0.3), lineWidth: 1))
            .contentShape(.rect)
        }
        .buttonStyle(.selectPlain)
        .accessibilityLabel(r.name)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    private func panel(_ ruleset: HouseList.Ruleset, _ houses: [House]) -> some View {
        GlassPanel {
            VStack(alignment: .leading, spacing: 10) {
                HStack(alignment: .firstTextBaseline) {
                    Text(ruleset.name.uppercased())
                        .font(Theme.cinzel(15))
                        .tracking(1)
                        .foregroundStyle(Theme.gold)
                        .accessibilityAddTraits(.isHeader)
                    Spacer()
                    if !ruleset.confirmed {
                        Text("best guess").font(.caption).foregroundStyle(Theme.muted)
                    }
                }
                HStack(spacing: 8) {
                    ForEach(houses) { house in houseButton(house) }
                }
            }
            .padding(14)
        }
    }

    private func houseButton(_ house: House) -> some View {
        let selected = house.key == model.selectedHouse?.key
        return Button {
            model.selectHouse(house.key)
            dismiss()
        } label: {
            VStack(spacing: 2) {
                Text(house.faction)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(selected ? Theme.cream : Theme.text)
                Text(house.faction == "Blackwater" ? "neutral" : house.listings.map { "\($0.formatted()) listed" } ?? " ")
                    .font(.caption2)
                    .foregroundStyle(selected ? Theme.cream.opacity(0.85) : Theme.muted)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
            }
            .frame(maxWidth: .infinity, minHeight: 54)
            .background(selected ? Theme.burgundy : Color.black.opacity(0.35), in: .rect(cornerRadius: 12))
            .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(Theme.goldTrim.opacity(selected ? 1 : 0.3), lineWidth: 1))
            .contentShape(.rect)
        }
        .buttonStyle(.selectPlain)
        .accessibilityLabel(model.houseList?.displayLabel(of: house) ?? house.label)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}
