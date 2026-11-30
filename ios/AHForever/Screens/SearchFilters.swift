import SwiftUI

/// Browsing by category: the auction house's list of item types, each opening to its subtypes.
struct CategorySheet: View {
    @Binding var filter: AuctionFilter
    @Environment(\.dismiss) private var dismiss
    @State private var expanded: String?

    var body: some View {
        SheetScaffold(title: "Browse") {
            GlassPanel {
                row("All categories", selected: filter.category == nil, indent: false) { choose(nil) }
            }
            ForEach(ItemCategory.all) { category in
                GlassPanel {
                    VStack(spacing: 0) {
                        Button {
                            withAnimation(.easeOut(duration: 0.2)) {
                                expanded = expanded == category.name ? nil : category.name
                            }
                        } label: {
                            HStack {
                                Text(category.name)
                                    .font(Theme.cinzel(16))
                                    .foregroundStyle(filter.category == category.name ? Theme.gold : Theme.text)
                                Spacer()
                                Image(systemName: expanded == category.name ? "chevron.up" : "chevron.down")
                                    .font(.caption.weight(.bold))
                                    .foregroundStyle(Theme.gold)
                            }
                            .padding(.horizontal, 16)
                            .frame(minHeight: 48)
                            .contentShape(.rect)
                        }
                        .buttonStyle(.selectPlain)
                        .accessibilityAddTraits(.isHeader)
                        if expanded == category.name {
                            RowDivider()
                            row("All \(category.name)", selected: filter.category == category.name && filter.sub == nil) {
                                choose(category.name)
                            }
                            ForEach(category.subs) { sub in
                                RowDivider()
                                row(sub.name, selected: filter.category == category.name && filter.sub == sub.id) {
                                    choose(category.name, sub: sub.id)
                                }
                            }
                        }
                    }
                }
            }
        }
        .onAppear { expanded = filter.category }
    }

    private func choose(_ category: String?, sub: String? = nil) {
        filter.choose(category: category, sub: sub)
        dismiss()
    }

    private func row(_ title: String, selected: Bool, indent: Bool = true, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack {
                Text(title)
                    .font(.body.weight(selected ? .semibold : .regular))
                    .foregroundStyle(selected ? Theme.gold : Theme.text)
                Spacer()
                if selected { Image(systemName: "checkmark").font(.footnote.weight(.bold)).foregroundStyle(Theme.gold) }
            }
            .padding(.leading, indent ? 28 : 16)
            .padding(.trailing, 16)
            .frame(minHeight: 44)
            .contentShape(.rect)
        }
        .buttonStyle(.selectPlain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// Level range, rarity, armor slot and whether to include items that aren't up for sale.
struct FiltersSheet: View {
    @Binding var filter: AuctionFilter
    @Environment(\.dismiss) private var dismiss
    @State private var minText = ""
    @State private var maxText = ""
    @FocusState private var levelFocused: Bool

    var body: some View {
        SheetScaffold(title: "Filters") {
            GlassPanel {
                VStack(alignment: .leading, spacing: 10) {
                    heading("Level", note: "The level needed to use it")
                    HStack(spacing: 10) {
                        levelField("Min", text: $minText)
                        Text("to").foregroundStyle(Theme.muted)
                        levelField("Max", text: $maxText)
                        Spacer()
                    }
                }
                .padding(16)
            }
            GlassPanel {
                VStack(alignment: .leading, spacing: 10) {
                    heading("Rarity", note: "This rarity or better")
                    ChipRow(options: [(Int?.none, "All")] + AuctionFilter.qualityNames.enumerated().map { (Int?.some($0.offset), $0.element) },
                            selection: $filter.minQuality)
                }
                .padding(16)
            }
            if filter.categoryValue?.hasSlots == true {
                GlassPanel {
                    VStack(alignment: .leading, spacing: 10) {
                        heading("Slot", note: "Where it's worn")
                        ChipRow(options: [(ArmorSlot?.none, "Any")] + ArmorSlot.allCases.map { (ArmorSlot?.some($0), $0.title) },
                                selection: $filter.slot)
                    }
                    .padding(16)
                }
            }
            GlassPanel {
                VStack(alignment: .leading, spacing: 10) {
                    heading("Show", note: "Items seen before still have their price history")
                    ChipRow(options: [(true, "Up for sale now"), (false, "Every item seen")], selection: $filter.listedOnly)
                }
                .padding(16)
            }
            Button("Done") { dismiss() }
                .buttonStyle(.tapBurgundy)
            Button("Reset Filters") {
                filter.minLevel = nil
                filter.maxLevel = nil
                filter.minQuality = nil
                filter.slot = nil
                filter.maxPrice = nil
                filter.listedOnly = true
                minText = ""
                maxText = ""
            }
            .buttonStyle(.tapGlass)
            .foregroundStyle(Theme.gold)
        }
        .onAppear {
            minText = filter.minLevel.map(String.init) ?? ""
            maxText = filter.maxLevel.map(String.init) ?? ""
        }
        .onChange(of: minText) { filter.minLevel = Self.level(minText) }
        .onChange(of: maxText) { filter.maxLevel = Self.level(maxText) }
        .toolbar {
            ToolbarItemGroup(placement: .keyboard) {
                Spacer()
                Button("Done") { Haptics.play(.tap); levelFocused = false }
            }
        }
    }

    /// A typed level, kept to 1–60; blank means no limit.
    static func level(_ text: String) -> Int? {
        guard let value = Int(text.trimmingCharacters(in: .whitespaces)) else { return nil }
        return min(AuctionFilter.maxLevel, max(1, value))
    }

    private func heading(_ title: String, note: String) -> some View {
        VStack(alignment: .leading, spacing: 1) {
            Text(title.uppercased())
                .font(Theme.cinzel(14))
                .tracking(1)
                .foregroundStyle(Theme.gold)
                .accessibilityAddTraits(.isHeader)
            Text(note).font(.caption).foregroundStyle(Theme.muted)
        }
    }

    private func levelField(_ placeholder: String, text: Binding<String>) -> some View {
        TextField(placeholder, text: text)
            .keyboardType(.numberPad)
            .multilineTextAlignment(.center)
            .font(.body.weight(.semibold))
            .monospacedDigit()
            .foregroundStyle(Theme.text)
            .focused($levelFocused)
            .frame(width: 64, height: 40)
            .background(.black.opacity(0.35), in: .rect(cornerRadius: 10))
            .overlay(RoundedRectangle(cornerRadius: 10).strokeBorder(Theme.goldTrim.opacity(0.35), lineWidth: 1))
            .accessibilityLabel("\(placeholder) level")
    }
}

/// A sheet with the ribbon title over the painted background, like the market picker.
private struct SheetScaffold<Content: View>: View {
    let title: String
    @ViewBuilder var content: () -> Content

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                RibbonTitle(title: title)
                    .padding(.top, 28)
                GlassEffectContainer(spacing: 0) {
                    VStack(spacing: 14, content: content)
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 24)
        }
        .scrollIndicators(.hidden)
        .scrollDismissesKeyboard(.interactively)
        .background { PaintedBackground(scene: .item) }
        .presentationBackground(Theme.ink)
        .presentationDragIndicator(.visible)
    }
}
