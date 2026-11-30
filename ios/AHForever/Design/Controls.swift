import SwiftUI

/// Burgundy enamel in a gold frame with rivets. Uses `button.png` / `button-pressed.png` when present.
struct BurgundyButtonStyle: ButtonStyle {
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        let pressed = configuration.isPressed
        configuration.label
            .font(Theme.cinzel(19))
            .tracking(0.5)
            .foregroundStyle(Theme.cream)
            .shadow(color: .black, radius: 0, y: 1)
            .lineLimit(1)
            .minimumScaleFactor(0.7)
            .padding(.horizontal, 30)
            .frame(maxWidth: .infinity, minHeight: 56)
            .background {
                StretchedArtView(art: pressed ? .buttonPressed : .button, height: 56, capFraction: 0.15) {
                    BurgundyFace(pressed: pressed)
                }
            }
            .opacity(isEnabled ? 1 : 0.55)
            .scaleEffect(pressed ? 0.985 : 1)
            .animation(.easeOut(duration: 0.12), value: pressed)
    }
}

private struct BurgundyFace: View {
    let pressed: Bool

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 14)
        shape
            .fill(LinearGradient(stops: [.init(color: Color(hex: pressed ? 0x8C2623 : 0xA8302C), location: 0),
                                         .init(color: Color(hex: pressed ? 0x581010 : 0x6B1414), location: 0.7),
                                         .init(color: Color(hex: pressed ? 0x3F0A0A : 0x4E0D0D), location: 1)],
                                 startPoint: .top, endPoint: .bottom))
            .overlay(alignment: .bottom) {
                Rectangle().fill(Color(hex: 0x2E0606)).frame(height: 3).padding(.horizontal, 3).padding(.bottom, 2)
            }
            .overlay(alignment: .top) {
                Rectangle().fill(Color(hex: 0xFFB0A0, opacity: 0.4)).frame(height: 1).padding(.horizontal, 8).padding(.top, 2)
            }
            .clipShape(shape)
            .overlay(shape.strokeBorder(Theme.goldTrim, lineWidth: 2))
            .overlay {
                HStack {
                    rivet
                    Spacer()
                    rivet
                }
                .padding(.horizontal, 13)
            }
            .shadow(color: .black.opacity(0.6), radius: 10, y: 8)
    }

    private var rivet: some View {
        Circle().fill(Theme.gold).frame(width: 6, height: 6)
    }
}

/// Round toolbar button: system glass with a gold ring.
struct GlassCircleButton: View {
    let systemImage: String
    let label: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: systemImage)
                .font(.system(size: 18, weight: .semibold))
                .foregroundStyle(Theme.gold)
                .frame(width: 30, height: 30)
        }
        .buttonStyle(.tapGlass)
        .buttonBorderShape(.circle)
        .overlay {
            Circle().strokeBorder(Theme.goldTrim.opacity(0.6), lineWidth: 1.5).allowsHitTesting(false)
        }
        .accessibilityLabel(label)
    }
}

/// A round glass "•••" button, like the back button, that opens a dropdown of options.
/// A gold dot shows when any option is changed from its default.
struct GlassMenuButton<Items: View>: View {
    var label = "Options"
    var isActive = false
    @ViewBuilder var items: () -> Items

    var body: some View {
        Menu {
            items()
        } label: {
            Image(systemName: "ellipsis")
                .font(.system(size: 18, weight: .bold))
                .foregroundStyle(Theme.gold)
                .frame(width: 30, height: 30)
        }
        .menuStyle(.button)
        .buttonStyle(.glass)
        .buttonBorderShape(.circle)
        .overlay {
            Circle().strokeBorder(Theme.goldTrim.opacity(0.6), lineWidth: 1.5).allowsHitTesting(false)
        }
        .overlay(alignment: .topTrailing) {
            if isActive {
                Circle()
                    .fill(Theme.gold)
                    .overlay(Circle().strokeBorder(Theme.ink, lineWidth: 1.5))
                    .frame(width: 11, height: 11)
                    .allowsHitTesting(false)
            }
        }
        .accessibilityLabel(label)
        .accessibilityValue(isActive ? "Filtered" : "")
    }
}

/// The burgundy-selected segment control used for chart ranges.
struct RangePicker: View {
    @Binding var selection: ChartRange

    var body: some View {
        HStack(spacing: 0) {
            ForEach(ChartRange.allCases) { range in
                let selected = range == selection
                Button {
                    selection = range
                } label: {
                    Text(range.title)
                        .font(.footnote.weight(selected ? .bold : .regular))
                        .foregroundStyle(selected ? Theme.cream : Color(hex: 0xE9DCC0))
                        .padding(.horizontal, 14)
                        .frame(minHeight: 30)
                        .background {
                            if selected {
                                RoundedRectangle(cornerRadius: 9).fill(Theme.burgundy)
                                    .overlay(RoundedRectangle(cornerRadius: 9).strokeBorder(Theme.goldTrim, lineWidth: 1))
                            }
                        }
                        .contentShape(.rect)
                }
                .buttonStyle(.selectPlain)
                .accessibilityAddTraits(selected ? .isSelected : [])
            }
        }
        .padding(3)
        .background(.black.opacity(0.35), in: .rect(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(Theme.goldTrim.opacity(0.25), lineWidth: 1))
    }
}

// MARK: - Tab bar

enum AppTab: String, CaseIterable, Identifiable {
    case auctions, tools, settings

    var id: Self { self }
    var title: String { rawValue.capitalized }
}

/// The tab icons: a gavel, a set of scales and a gear, drawn on a 28-point grid.
struct TabGlyph: Shape {
    let tab: AppTab

    func path(in rect: CGRect) -> Path {
        let path: Path = switch tab {
        case .auctions: Self.gavel
        case .tools: Self.scales
        case .settings: Self.gear
        }
        let scale = min(rect.width, rect.height) / 28
        return path.applying(CGAffineTransform(scaleX: scale, y: scale)
            .concatenating(CGAffineTransform(translationX: rect.minX + (rect.width - 28 * scale) / 2,
                                             y: rect.minY + (rect.height - 28 * scale) / 2)))
    }

    /// The head tilted up and to the right, the handle running down to the right, and the block it strikes.
    private static let gavel: Path = {
        var head = Path()
        head.addRoundedRect(in: CGRect(x: -6.5, y: -3.2, width: 13, height: 6.4), cornerSize: CGSize(width: 1.6, height: 1.6))
        head.addRoundedRect(in: CGRect(x: -8.6, y: -4.4, width: 3.2, height: 8.8), cornerSize: CGSize(width: 1.2, height: 1.2))
        head.addRoundedRect(in: CGRect(x: 5.4, y: -4.4, width: 3.2, height: 8.8), cornerSize: CGSize(width: 1.2, height: 1.2))
        head.addRoundedRect(in: CGRect(x: -1.5, y: 2.6, width: 3, height: 13.5), cornerSize: CGSize(width: 1.5, height: 1.5))
        var path = head.applying(CGAffineTransform(rotationAngle: -.pi / 4).concatenating(CGAffineTransform(translationX: 12, y: 11)))
        path.addRoundedRect(in: CGRect(x: 2.5, y: 22, width: 13, height: 4), cornerSize: CGSize(width: 1.4, height: 1.4))
        return path
    }()

    /// A merchant's balance: a beam on a post, with a pan hanging from each end.
    private static let scales: Path = {
        var path = Path()
        path.addEllipse(in: CGRect(x: 12.2, y: 2.8, width: 3.6, height: 3.6))
        path.addRoundedRect(in: CGRect(x: 3.5, y: 7, width: 21, height: 2.4), cornerSize: CGSize(width: 1.2, height: 1.2))
        path.addRoundedRect(in: CGRect(x: 12.8, y: 10.2, width: 2.4, height: 10.8), cornerSize: CGSize(width: 1, height: 1))
        path.addRoundedRect(in: CGRect(x: 8, y: 21.8, width: 12, height: 3.8), cornerSize: CGSize(width: 1.4, height: 1.4))
        for x: CGFloat in [6.2, 21.8] {
            // The cords and the bowl as one outline, then the gap between the cords cut out of it.
            path.move(to: CGPoint(x: x, y: 9.8))
            path.addLine(to: CGPoint(x: x + 4.6, y: 17.2))
            path.addQuadCurve(to: CGPoint(x: x - 4.6, y: 17.2), control: CGPoint(x: x, y: 23.2))
            path.closeSubpath()
            path.move(to: CGPoint(x: x, y: 12.2))
            path.addLine(to: CGPoint(x: x - 2.35, y: 16))
            path.addLine(to: CGPoint(x: x + 2.35, y: 16))
            path.closeSubpath()
        }
        return path
    }()

    /// Eight teeth around a ring; filled even-odd so the middle is open.
    private static let gear: Path = {
        var path = Path()
        let center = CGPoint(x: 14, y: 14), teeth = 8
        let outer: CGFloat = 12.2, inner: CGFloat = 9.4
        let steps = teeth * 4
        let step = 2 * Double.pi / Double(steps)
        for i in 0..<steps {
            // Each tooth: rise, top, fall, root, each a quarter of the tooth's angle.
            let angle: Double = Double(i) * step - Double.pi / 2 - step / 2
            let radius: CGFloat = (i % 4 == 1 || i % 4 == 2) ? outer : inner
            let point = CGPoint(x: center.x + radius * CGFloat(cos(angle)), y: center.y + radius * CGFloat(sin(angle)))
            if i == 0 { path.move(to: point) } else { path.addLine(to: point) }
        }
        path.closeSubpath()
        path.addEllipse(in: CGRect(x: center.x - 4.2, y: center.y - 4.2, width: 8.4, height: 8.4))
        return path
    }()
}

/// A tab icon in the app's gold: bright and glowing when selected, dim old bronze when not.
struct TabIcon: View {
    let tab: AppTab
    var selected: Bool
    var size: CGFloat = 28

    var body: some View {
        let glyph = TabGlyph(tab: tab)
        let fill = selected
            ? LinearGradient(colors: [Theme.cream, Theme.gold, Theme.goldDeep], startPoint: .top, endPoint: .bottom)
            : LinearGradient(colors: [Color(hex: 0xE2D2AE), Color(hex: 0xA8946E)], startPoint: .top, endPoint: .bottom)
        glyph
            .fill(fill, style: FillStyle(eoFill: true))
            .overlay(glyph.stroke(Color(hex: 0x2A1C0E).opacity(0.9), style: StrokeStyle(lineWidth: 0.9, lineJoin: .round)))
            .frame(width: size, height: size)
            .opacity(selected ? 1 : 0.85)
            .shadow(color: selected ? Theme.gold.opacity(0.45) : .clear, radius: 6)
            .shadow(color: .black.opacity(0.6), radius: 2, y: 1)
    }
}

/// The three tabs on a glass bar, with a warm glow behind the selected one.
struct AppTabBar: View {
    /// Extra room scroll views leave at the bottom so their last item clears the bar.
    static let scrollClearance: CGFloat = 62

    @Binding var selection: AppTab
    @Namespace private var glowSpace
    /// The tab last picked by a tap, and when: its selection animation plays once from then.
    @State private var tapped: (tab: AppTab, at: Date)?

    var body: some View {
        // Clear glass with no ornaments, so the page shows through as it scrolls underneath.
        HStack(spacing: 0) {
            ForEach(AppTab.allCases) { tab in
                tabButton(tab)
            }
        }
        .padding(4)
        .frame(height: 70)
        // The glow follows the picked tab while the screens slide (see RootView).
        .animation(.spring(response: 0.32, dampingFraction: 0.8), value: selection)
        .glassEffect(.clear.tint(Theme.shade.opacity(0.3)), in: .rect(cornerRadius: 24))
        .padding(.horizontal, 12)
        // Sits 26pt above the screen edge, as in the mockups, rather than on top of the safe area.
        .padding(.bottom, -8)
    }

    private func tabButton(_ tab: AppTab) -> some View {
        let selected = tab == selection
        return Button {
            if tab != selection { tapped = (tab, .now) }
            selection = tab
        } label: {
            VStack(spacing: 4) {
                TabIcon(tab: tab, selected: selected)
                    .background {
                        if selected {
                            LootSparkles(tappedAt: tapped?.tab == tab ? tapped?.at : nil).allowsHitTesting(false)
                        }
                    }
                Text(tab.title)
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(selected ? Theme.gold : Color(hex: 0xE9DCC0, opacity: 0.8))
                    .shadow(color: .black.opacity(0.9), radius: 2)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background {
                if selected {
                    SelectedTabGlow().matchedGeometryEffect(id: "glow", in: glowSpace)
                }
            }
            .contentShape(.rect)
        }
        .buttonStyle(.selectPlain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// The pill behind the selected tab: a warm wash inside a soft gold outline. It slides between tabs.
private struct SelectedTabGlow: View {
    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 16)
        shape.fill(RadialGradient(colors: [Theme.gold.opacity(0.22), Theme.gold.opacity(0)],
                                  center: .center, startRadius: 0, endRadius: 40))
            .overlay(shape.strokeBorder(Theme.goldTrim.opacity(0.4), lineWidth: 1))
    }
}

/// The selected tab's icon twinkles like treasure: little four-pointed stars fading in and out around it.
/// When the tab is tapped it plays its selection once: a flash of glow, a ring of light sweeping round,
/// and a ring and spray of stars bursting out.
private struct LootSparkles: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// When the tab was tapped; nil when it became selected some other way (such as opening the app).
    let tappedAt: Date?

    /// Where each twinkling star sits (angle in degrees, distance from the middle), how long it lasts, and when it starts.
    private static let stars: [(angle: Double, distance: CGFloat, period: Double, phase: Double)] = [
        (-60, 21, 1.9, 0.0), (20, 23, 2.3, 0.7), (105, 20, 1.7, 1.3), (165, 24, 2.1, 0.4), (240, 22, 2.5, 1.8),
    ]
    private static let selectLength = 0.9
    private static let burstLength = 0.7

    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 30, paused: reduceMotion)) { context in
            // With Reduce Motion: a few still stars, and no selection animation.
            let time = reduceMotion ? 0.6 : context.date.timeIntervalSinceReferenceDate
            let sinceTap = reduceMotion ? nil : tappedAt.map { context.date.timeIntervalSince($0) }
            Canvas { canvas, size in
                let center = CGPoint(x: size.width / 2, y: size.height / 2)
                if let sinceTap, sinceTap < Self.selectLength {
                    let progress = sinceTap / Self.selectLength
                    Self.drawGlow(canvas, center: center, strength: 1 - progress)
                    Self.drawRing(canvas, center: center, turn: progress * 2.4, strength: 1 - progress)
                    if sinceTap < Self.burstLength {
                        Self.drawBurst(canvas, center: center, progress: sinceTap / Self.burstLength)
                    }
                }
                for star in Self.stars { Self.drawTwinkle(canvas, center: center, time: time, star: star) }
            }
        }
        .frame(width: 84, height: 72)
        .blendMode(.plusLighter)
    }

    private static func drawGlow(_ canvas: GraphicsContext, center: CGPoint, strength: Double) {
        let radius: CGFloat = 24
        let rect = CGRect(x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2)
        canvas.fill(Path(ellipseIn: rect), with: .radialGradient(
            Gradient(colors: [Theme.gold.opacity(0.55 * strength), Theme.gold.opacity(0.2 * strength), Theme.gold.opacity(0)]),
            center: center, startRadius: 0, endRadius: radius))
    }

    private static func drawRing(_ canvas: GraphicsContext, center: CGPoint, turn: Double, strength: Double) {
        let radius: CGFloat = 19
        let ring = Path(ellipseIn: CGRect(x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2))
        canvas.stroke(ring, with: .conicGradient(
            Gradient(colors: [.clear, Theme.cream.opacity(0.9 * strength), .clear, .clear,
                              Theme.gold.opacity(0.7 * strength), .clear, .clear]),
            center: center, angle: .radians(turn * .pi)), lineWidth: 1.4)
    }

    private static func drawTwinkle(_ canvas: GraphicsContext, center: CGPoint, time: Double,
                                    star: (angle: Double, distance: CGFloat, period: Double, phase: Double)) {
        let life = ((time + star.phase) / star.period).truncatingRemainder(dividingBy: 1)
        let strength = pow(sin(.pi * life), 2)
        guard strength > 0.02 else { return }
        let angle = star.angle * .pi / 180
        let point = CGPoint(x: center.x + star.distance * cos(angle), y: center.y + star.distance * sin(angle))
        drawStar(canvas, at: point, size: 1.5 + 3.5 * strength, turn: life * .pi / 2, opacity: strength)
    }

    private static func drawBurst(_ canvas: GraphicsContext, center: CGPoint, progress: Double) {
        let eased = 1 - pow(1 - progress, 3)
        let fade = 1 - progress
        let radius = 10 + 21 * eased
        let ring = Path(ellipseIn: CGRect(x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2))
        canvas.stroke(ring, with: .color(Theme.gold.opacity(fade)), lineWidth: 0.6 + 2.2 * fade)
        for k in 0..<8 {
            let angle = Double(k) * .pi / 4 + .pi / 8
            let distance = 8 + 26 * eased
            let point = CGPoint(x: center.x + distance * cos(angle), y: center.y + distance * sin(angle))
            drawStar(canvas, at: point, size: 1 + 4 * fade, turn: eased * .pi, opacity: fade)
        }
    }

    /// A four-pointed glint with a bright middle.
    private static func drawStar(_ canvas: GraphicsContext, at point: CGPoint, size: CGFloat, turn: Double, opacity: Double) {
        var path = Path()
        for i in 0..<8 {
            let angle = turn + Double(i) * .pi / 4
            let radius = i.isMultiple(of: 2) ? size : size * 0.28
            let corner = CGPoint(x: point.x + radius * CGFloat(cos(angle)), y: point.y + radius * CGFloat(sin(angle)))
            if i == 0 { path.move(to: corner) } else { path.addLine(to: corner) }
        }
        path.closeSubpath()
        canvas.fill(path, with: .color(Theme.cream.opacity(opacity)))
        let dot = size * 0.3
        canvas.fill(Path(ellipseIn: CGRect(x: point.x - dot, y: point.y - dot, width: dot * 2, height: dot * 2)),
                    with: .color(.white.opacity(opacity)))
    }
}
