import SwiftUI

enum CoinKind: Hashable {
    case gold, silver, copper

    fileprivate var art: Art {
        switch self {
        case .gold: .coinGold
        case .silver: .coinSilver
        case .copper: .coinCopper
        }
    }

    fileprivate var colors: [Color] {
        switch self {
        case .gold: [Color(hex: 0xFFF3B0), Color(hex: 0xE2B33C), Color(hex: 0x8A6216)]
        case .silver: [.white, Color(hex: 0xB9C0C8), Color(hex: 0x5D646C)]
        case .copper: [Color(hex: 0xFFD2B0), Color(hex: 0xC0703A), Color(hex: 0x6A3412)]
        }
    }
}

/// `coin-gold/silver/copper.png`, or a shaded disc.
struct Coin: View {
    let kind: CoinKind
    var size: CGFloat = 11

    var body: some View {
        ArtView(art: kind.art) {
            Circle()
                .fill(RadialGradient(stops: [.init(color: kind.colors[0], location: 0),
                                             .init(color: kind.colors[1], location: 0.55),
                                             .init(color: kind.colors[2], location: 1)],
                                     center: UnitPoint(x: 0.35, y: 0.35), startRadius: 0, endRadius: size * 0.75))
                .overlay(Circle().strokeBorder(.black.opacity(0.45), lineWidth: 0.75))
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

/// A price as numbers followed by coin images. Never "g s c" letters.
struct MoneyText: View {
    let copper: Copper?
    var short = false
    var font: Font = .subheadline
    var color: Color = Theme.text
    var coinSize: CGFloat = 11

    var body: some View {
        if let parts = MoneyParts(copper, short: short) {
            HStack(spacing: 0) {
                if parts.isNegative { Text("−") }
                if let gold = parts.gold { denomination(gold.formatted(), .gold, last: parts.silver == nil && parts.copper == nil) }
                if let silver = parts.silver { denomination("\(silver)", .silver, last: parts.copper == nil) }
                if let copper = parts.copper { denomination("\(copper)", .copper, last: true) }
            }
            .font(font)
            .monospacedDigit()
            .foregroundStyle(color)
            .lineLimit(1)
            .fixedSize()
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(parts.accessibilityText)
        } else {
            Text("—").font(font).foregroundStyle(color)
        }
    }

    private func denomination(_ number: String, _ kind: CoinKind, last: Bool) -> some View {
        HStack(spacing: 2.5) {
            Text(number)
            Coin(kind: kind, size: coinSize)
        }
        .padding(.trailing, last ? 0 : 5)
    }
}

/// The item's remote icon in a rounded square bordered in its quality colour.
/// Icons load from Blizzard's URL at runtime and are never bundled; initials show until one arrives.
struct ItemIcon: View {
    let item: CatalogItem
    var size: CGFloat = 46
    var cornerRadius: CGFloat = 9
    var glow: Double = 0.4

    @State private var useFallbackIcon = false
    /// Neither the icon nor the fallback could be loaded, so the initials stay.
    @State private var failed = false
    /// The icon once loaded, kept with the address it came from.
    @State private var loaded: (url: URL, image: UIImage)?

    private var url: URL { useFallbackIcon ? CatalogItem.iconURL(nil) : item.iconURL }

    var body: some View {
        let border = Theme.qualityBorder(item.quality)
        let shape = RoundedRectangle(cornerRadius: cornerRadius)
        // An icon seen before shows straight away, so rows scrolling back into view don't flash their initials.
        let image = loaded?.url == url ? loaded?.image : IconStore.shared.cached(url)

        Group {
            if let image {
                Image(uiImage: image).resizable().interpolation(.high).scaledToFill()
            } else if failed {
                initials
            } else {
                Rectangle().fill(Color(hex: 0x2A2017)).skeletonShimmer()
            }
        }
        .frame(width: size, height: size)
        .clipShape(shape)
        .overlay(shape.strokeBorder(border, lineWidth: 2))
        .shadow(color: border.opacity(glow), radius: 5)
        .accessibilityHidden(true)
        .task(id: url) {
            guard IconStore.shared.cached(url) == nil else { return }
            if let image = await IconStore.shared.load(url) {
                loaded = (url, image)
            } else if !useFallbackIcon {
                useFallbackIcon = true
            } else {
                failed = true
            }
        }
    }

    private var initials: some View {
        ZStack {
            RadialGradient(colors: [Color(hex: 0x4A3B2C), Color(hex: 0x16100B)],
                           center: UnitPoint(x: 0.4, y: 0.35), startRadius: 0, endRadius: size * 0.75)
            Text(item.initials)
                .font(.system(size: size * 0.29, weight: .heavy))
                .foregroundStyle(.white)
        }
    }
}

/// Item icons kept in memory once loaded (the disk copy is left to URLCache), with one download per icon
/// however many rows ask for it at once.
@MainActor
final class IconStore {
    static let shared = IconStore()

    private let cache = NSCache<NSURL, UIImage>()
    private var inFlight: [URL: Task<UIImage?, Never>] = [:]

    private init() { cache.countLimit = 600 }

    func cached(_ url: URL) -> UIImage? { cache.object(forKey: url as NSURL) }

    func load(_ url: URL) async -> UIImage? {
        if let image = cached(url) { return image }
        if let running = inFlight[url] { return await running.value }
        let task = Task<UIImage?, Never> {
            #if DEBUG
            if ProcessInfo.processInfo.arguments.contains("-slowData") { try? await Task.sleep(for: .seconds(3)) }
            #endif
            guard let (data, response) = try? await URLSession.shared.data(from: url),
                  (response as? HTTPURLResponse)?.statusCode ?? 200 < 400 else { return nil }
            return UIImage(data: data)
        }
        inFlight[url] = task
        let image = await task.value
        inFlight[url] = nil
        if let image { cache.setObject(image, forKey: url as NSURL) }
        return image
    }
}

/// Burgundy "−18%" tag.
struct DiscountBadge: View {
    let percent: Int

    var body: some View {
        Text("−\(percent)%")
            .font(.subheadline.weight(.heavy))
            .monospacedDigit()
            .foregroundStyle(Theme.cream)
            .padding(.horizontal, 9)
            .padding(.vertical, 4)
            .background(Theme.burgundy, in: .rect(cornerRadius: 8))
            .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(Theme.goldTrim, lineWidth: 1))
            .accessibilityLabel("\(percent) percent under usual price")
    }
}

/// Shield with a rank number. Uses `badge-gold/silver/bronze.png` when present.
struct RankBadge: View {
    let rank: Int

    private var art: Art { [.badgeGold, .badgeSilver, .badgeBronze][min(max(rank, 1), 3) - 1] }
    private var metal: Color { [Theme.goldTrim, Color(hex: 0xC8CCD2), Color(hex: 0xC4824A)][min(max(rank, 1), 3) - 1] }

    var body: some View {
        ZStack {
            ArtView(art: art) {
                Canvas { context, size in
                    context.scaleBy(x: size.width / 34, y: size.height / 40)
                    let outer = SVGPath.path("M17 2l14 5v12c0 9-6 15-14 19C9 34 3 28 3 19V7z")
                    context.fill(outer, with: .color(metal))
                    context.stroke(outer, with: .color(Color(hex: 0x2A1A0A)), lineWidth: 1.5)
                    context.fill(SVGPath.path("M17 7l9 3v9c0 6-4 10-9 13-5-3-9-7-9-13v-9z"), with: .color(Color(hex: 0x6B1414)))
                }
            }
            Text("\(rank)")
                .font(Theme.cinzel(14, weight: .heavy))
                .foregroundStyle(Theme.cream)
                .offset(y: -1)
        }
        .frame(width: 34, height: 40)
        .accessibilityLabel("Rank \(rank)")
    }
}

/// Three boxes for typing a price as gold, silver and copper, like the game's auction window.
struct CoinEntry: View {
    @Binding var amount: CoinAmount
    /// Which box has the keyboard; set it to nil to put the keyboard away.
    var focus: FocusState<CoinKind?>.Binding
    /// What the price is for, read out before each coin's name.
    var label = "Price"

    var body: some View {
        HStack(spacing: 6) {
            box($amount.gold, .gold, digits: 6, width: 46, name: "gold")
            box($amount.silver, .silver, digits: 2, width: 24, name: "silver")
            box($amount.copper, .copper, digits: 2, width: 24, name: "copper")
        }
    }

    private func box(_ text: Binding<String>, _ kind: CoinKind, digits: Int, width: CGFloat, name: String) -> some View {
        HStack(spacing: 4) {
            TextField("0", text: text)
                .keyboardType(.numberPad)
                .multilineTextAlignment(.trailing)
                .font(.body.weight(.semibold))
                .monospacedDigit()
                .foregroundStyle(Theme.text)
                .focused(focus, equals: kind)
                .frame(width: width)
                .onChange(of: text.wrappedValue) { _, typed in
                    let cleaned = CoinAmount.cleaned(typed, digits: digits)
                    if cleaned != typed { text.wrappedValue = cleaned }
                }
                .accessibilityLabel("\(label), \(name)")
            Coin(kind: kind, size: 14)
        }
        .padding(.horizontal, 8)
        .frame(height: 40)
        .background(.black.opacity(0.35), in: .rect(cornerRadius: 10))
        .overlay(RoundedRectangle(cornerRadius: 10).strokeBorder(Theme.goldTrim.opacity(0.35), lineWidth: 1))
        .contentShape(.rect)
        .onTapGesture { focus.wrappedValue = kind }
    }
}
