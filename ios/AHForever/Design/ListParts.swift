import SwiftUI

/// Ribbon title, optional back button and intro line above a screen's panels.
struct ScreenScaffold<Content: View>: View {
    let title: String
    let scene: PaintedBackground.Scene
    var showsBack = false
    var intro: String?
    /// A control on the right of the top bar, opposite Back (such as a filter menu).
    var accessory: AnyView?
    @ViewBuilder var content: () -> Content

    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                if let intro {
                    Text(intro)
                        .font(.footnote.weight(.medium))
                        .foregroundStyle(Theme.onParchment)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 6)
                }
                GlassEffectContainer(spacing: 0) {
                    VStack(spacing: 14, content: content)
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 16)
        }
        // The header sits above the page and fades as the page scrolls under it.
        .screenChrome(scene) {
            if showsBack {
                HStack {
                    GlassCircleButton(systemImage: "chevron.left", label: "Back") { dismiss() }
                    Spacer()
                    if let accessory { accessory }
                }
                .padding(.top, 6)
            }
        } banner: {
            RibbonTitle(title: title)
                .padding(.top, showsBack ? 0 : 10)
        }
    }
}

/// A row of choices with the burgundy selected style from the mockups.
struct ChipRow<Value: Hashable>: View {
    let options: [(value: Value, title: String)]
    @Binding var selection: Value

    var body: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                ForEach(options, id: \.value) { option in
                    let selected = option.value == selection
                    Button {
                        selection = option.value
                    } label: {
                        Text(option.title)
                            .font(.footnote.weight(selected ? .bold : .medium))
                            .foregroundStyle(selected ? Theme.cream : Color(hex: 0xE9DCC0))
                            .padding(.horizontal, 13)
                            .frame(minHeight: 34)
                            .background(selected ? Theme.burgundy : Color.black.opacity(0.42), in: .capsule)
                            .overlay(Capsule().strokeBorder(Theme.goldTrim.opacity(selected ? 1 : 0.3), lineWidth: 1))
                    }
                    .buttonStyle(.selectPlain)
                    .accessibilityAddTraits(selected ? .isSelected : [])
                }
            }
            .padding(.horizontal, 1)
        }
        .scrollIndicators(.hidden)
    }
}

/// An item with its icon, details and a value on the right. Opens the Item screen.
struct ItemRow<Details: View, Trailing: View>: View {
    @Environment(AppModel.self) private var model
    let itemID: ItemID
    var title: String?
    @ViewBuilder var details: () -> Details
    @ViewBuilder var trailing: () -> Trailing

    var body: some View {
        let item = model.item(itemID)
        NavigationLink(value: Route.item(itemID)) {
            HStack(spacing: 12) {
                ItemIcon(item: item, size: 42, cornerRadius: 8)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title ?? item.name)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Theme.qualityName(item.quality))
                        .lineLimit(2)
                    details()
                }
                Spacer(minLength: 6)
                VStack(alignment: .trailing, spacing: 2) { trailing() }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 9)
            .contentShape(.rect)
            .accessibilityElement(children: .combine)
        }
        .buttonStyle(.tapPlain)
    }
}

/// Small muted text followed by a price, for the lines under an item name.
struct PriceLine: View {
    let label: String
    let copper: Copper?
    var suffix: String?
    var short = true

    var body: some View {
        HStack(spacing: 4) {
            if !label.isEmpty { Text(label).fixedSize() }
            MoneyText(copper: copper, short: short, font: .caption, color: Theme.muted, coinSize: 9)
            if let suffix { Text(suffix) }
        }
        .font(.caption)
        .foregroundStyle(Theme.muted)
        .lineLimit(1)
        .minimumScaleFactor(0.8)
    }
}

/// A glass list that shows 80 rows at a time, like the web app.
struct PagedPanel<Item, Row: View>: View {
    static var pageSize: Int { 80 }

    let items: [Item]
    /// Changing this returns the list to its first page.
    var resetKey: String = ""
    /// A title across the top of the panel.
    var heading: String?
    @ViewBuilder var row: (Item) -> Row

    @State private var shown = 80

    var body: some View {
        VStack(spacing: 12) {
            GlassPanel {
                // Not lazy: a page is at most `pageSize` rows, and building them all keeps the panel's height
                // steady while scrolling, instead of jumping as rows of different heights come into view.
                VStack(spacing: 0) {
                    if let heading {
                        SectionHeading(title: heading)
                            .padding(.horizontal, 14)
                            .padding(.top, 12)
                    }
                    ForEach(Array(items.prefix(shown).enumerated()), id: \.offset) { offset, item in
                        if offset > 0 { RowDivider() }
                        row(item)
                    }
                }
            }
            if items.count > shown {
                Button("Show more (\((items.count - shown).formatted()) left)") { shown += Self.pageSize }
                    .buttonStyle(.tapGlass)
                    .foregroundStyle(Theme.gold)
            }
        }
        .onChange(of: resetKey) { shown = Self.pageSize }
    }
}

/// A labelled number field for gold or percent values.
struct NumberFieldRow<Unit: View>: View {
    let title: String
    let hint: String?
    @Binding var text: String
    var focus: FocusState<Bool>.Binding
    @ViewBuilder var unit: () -> Unit

    var body: some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.text)
                if let hint {
                    Text(hint).font(.caption).foregroundStyle(Theme.muted)
                }
            }
            Spacer(minLength: 4)
            HStack(spacing: 5) {
                TextField("0", text: $text)
                    .keyboardType(.decimalPad)
                    .multilineTextAlignment(.trailing)
                    .font(.body.weight(.semibold))
                    .monospacedDigit()
                    .foregroundStyle(Theme.text)
                    .focused(focus)
                    .frame(width: 62)
                    .accessibilityLabel(title)
                unit()
            }
            .padding(.horizontal, 10)
            .frame(height: 40)
            .background(.black.opacity(0.35), in: .rect(cornerRadius: 10))
            .overlay(RoundedRectangle(cornerRadius: 10).strokeBorder(Theme.goldTrim.opacity(0.35), lineWidth: 1))
        }
    }
}

/// A settings row whose value is a price in gold, silver and copper.
struct CoinFieldRow: View {
    let title: String
    let hint: String?
    @Binding var amount: CoinAmount
    var focus: FocusState<CoinKind?>.Binding

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.text)
                if let hint {
                    Text(hint).font(.caption).foregroundStyle(Theme.muted)
                }
            }
            CoinEntry(amount: $amount, focus: focus, label: title)
                .frame(maxWidth: .infinity, alignment: .trailing)
        }
    }
}

// MARK: - Skeletons

/// A soft band of light sweeping across placeholder shapes while their data loads. Every skeleton on screen
/// sweeps in step. With Reduce Motion the shapes stay still.
struct SkeletonShimmer: ViewModifier {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    private static let period = 1.4

    func body(content: Content) -> some View {
        content.overlay {
            if !reduceMotion {
                TimelineView(.animation(minimumInterval: 1 / 30)) { context in
                    let t = context.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: Self.period) / Self.period
                    GeometryReader { proxy in
                        let band = max(proxy.size.width * 0.45, 50)
                        LinearGradient(colors: [.clear, Theme.cream.opacity(0.13), .clear], startPoint: .leading, endPoint: .trailing)
                            .frame(width: band)
                            .offset(x: -band + t * (proxy.size.width + band))
                    }
                }
                .mask(content)
                .allowsHitTesting(false)
            }
        }
    }
}

extension View {
    func skeletonShimmer() -> some View { modifier(SkeletonShimmer()) }
}

/// One placeholder shape.
struct SkeletonBar: View {
    var width: CGFloat?
    var height: CGFloat = 12
    var cornerRadius: CGFloat = 5

    var body: some View {
        RoundedRectangle(cornerRadius: cornerRadius)
            .fill(Theme.cream.opacity(0.09))
            .frame(width: width, height: height)
    }
}

/// Placeholder rows shaped like `ItemRow` (icon, name, a detail line, a value on the right), shown while a list loads.
struct SkeletonRows: View {
    var count = 6
    /// Draw the right-hand value as a badge, like the deal discounts.
    var badge = false

    /// Varied name lengths, so the rows don't look stamped out.
    private static let nameWidths: [CGFloat] = [0.62, 0.48, 0.7, 0.55, 0.4, 0.66, 0.52, 0.6]

    var body: some View {
        VStack(spacing: 0) {
            ForEach(0..<count, id: \.self) { index in
                if index > 0 { RowDivider() }
                row(index)
            }
        }
        .skeletonShimmer()
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Loading")
    }

    private func row(_ index: Int) -> some View {
        HStack(spacing: 12) {
            SkeletonBar(width: 42, height: 42, cornerRadius: 8)
            GeometryReader { proxy in
                VStack(alignment: .leading, spacing: 7) {
                    SkeletonBar(width: proxy.size.width * Self.nameWidths[index % Self.nameWidths.count], height: 13)
                    SkeletonBar(width: proxy.size.width * 0.32, height: 10)
                }
                .frame(maxHeight: .infinity, alignment: .center)
            }
            .frame(height: 42)
            if badge {
                SkeletonBar(width: 58, height: 24, cornerRadius: 8)
            } else {
                SkeletonBar(width: 50, height: 13)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 9)
    }
}

/// One line above a list saying how the "•••" menu has narrowed or ordered it, with a button to undo that.
struct FilterSummary: View {
    let text: String
    var actionTitle = "Clear"
    let action: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "line.3.horizontal.decrease")
                .foregroundStyle(Theme.burgundyDark)
            Text(text)
                .foregroundStyle(Theme.onParchment)
            Spacer()
            Button(actionTitle, action: action)
                .buttonStyle(.tapPlain)
                .foregroundStyle(Theme.burgundyDark)
        }
        .font(.subheadline.weight(.semibold))
        .padding(.horizontal, 4)
    }
}
