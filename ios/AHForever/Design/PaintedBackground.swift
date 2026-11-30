import SwiftUI

/// The full-screen painting behind each area. Uses `bg-home`, `bg-farm` or `bg-item` when present;
/// until then it paints a simplified version of the scene from the Row E mockups.
struct PaintedBackground: View {
    enum Scene { case home, farm, item }

    let scene: Scene

    /// The scene's own painting, or the home one when it has none, so one image can serve every screen.
    private var art: Art {
        let own: Art = switch scene {
        case .home: .backgroundHome
        case .farm: .backgroundFarm
        case .item: .backgroundItem
        }
        return own.image == nil ? .backgroundHome : own
    }

    var body: some View {
        Theme.ink
            .overlay(alignment: .top) {
                ArtView(art: art, contentMode: .fill) { standIn }
            }
            .clipped()
            .ignoresSafeArea()
            .accessibilityHidden(true)
    }

    @ViewBuilder private var standIn: some View {
        switch scene {
        case .home:
            ZStack {
                Canvas(rendersAsynchronously: false, renderer: SceneArt.keepAtDusk)
                TextureLayer(art: .leather).blendMode(.softLight).opacity(0.4)
                SceneArt.vignette(center: UnitPoint(x: 0.5, y: 0.4))
            }
        case .farm:
            ZStack {
                Canvas(rendersAsynchronously: false, renderer: SceneArt.jungleCoast)
                TextureLayer(art: .parchment).blendMode(.softLight).opacity(0.3)
                SceneArt.vignette(center: UnitPoint(x: 0.5, y: 0.35))
            }
        case .item:
            ZStack {
                LinearGradient(stops: [.init(color: Color(hex: 0x4A3626), location: 0),
                                       .init(color: Color(hex: 0x2C1F15), location: 0.45),
                                       .init(color: Color(hex: 0x110C08), location: 1)],
                               startPoint: .top, endPoint: .bottom)
                TextureLayer(art: .stone, density: 2.6).blendMode(.overlay).opacity(0.55)
                Canvas(rendersAsynchronously: false, renderer: SceneArt.auctionHall)
                SceneArt.vignette(center: UnitPoint(x: 0.5, y: 0.3))
            }
        }
    }
}

/// What every scrolling screen shares: its painting, room for the tab bar, a soft fade that keeps content from
/// running under the status bar once it scrolls, and a header that stays put above the page.
///
/// The header isn't part of the scrolling content. It stays where it is and fades away over the first stretch
/// of scrolling, buttons and banner together, and returns at the top of the page.
private struct ScreenChrome<Buttons: View, Banner: View>: ViewModifier {
    let scene: PaintedBackground.Scene?
    @ViewBuilder var buttons: () -> Buttons
    @ViewBuilder var banner: () -> Banner

    @Environment(Membership.self) private var membership: Membership?
    /// How far the page has scrolled from its top; negative while it's pulled down past the top.
    @State private var offset: CGFloat = 0
    /// The same for the shade behind the tab bar: 1 while there's more page below, fading to 0 at the end.
    @State private var bottomShade: Double = 0
    @State private var headerHeight: CGFloat = 0

    /// How far the page scrolls before the top shade is at full strength.
    private static var fadeDistance: CGFloat { 60 }
    /// How far it scrolls before the banner has gone.
    private static var bannerFadeDistance: CGFloat { 48 }

    private var hasHeader: Bool { Buttons.self != EmptyView.self || Banner.self != EmptyView.self }

    func body(content: Content) -> some View {
        let shade = Double(min(max(offset / Self.fadeDistance, 0), 1))
        content
            // Room for the header, so the first panel starts below it.
            .contentMargins(.top, hasHeader ? headerHeight + 14 : 0, for: .scrollContent)
            .contentMargins(.bottom, AppTabBar.scrollClearance + Ads.bannerClearance(membership), for: .scrollContent)
            .scrollIndicators(.hidden)
            .onScrollGeometryChange(for: CGFloat.self) { geometry in
                geometry.contentOffset.y + geometry.contentInsets.top
            } action: { _, scrolled in
                offset = scrolled
            }
            .onScrollGeometryChange(for: Double.self) { geometry in
                let below = geometry.contentSize.height + geometry.contentInsets.bottom
                    - (geometry.contentOffset.y + geometry.containerSize.height)
                return Double(min(max(below / Self.fadeDistance, 0), 1))
            } action: { _, progress in
                bottomShade = progress
            }
            .background {
                if let scene { PaintedBackground(scene: scene) }
            }
            .overlay(alignment: .top) {
                GeometryReader { proxy in
                    // A long, gentle falloff so rows dim as they slide under the status bar rather than being cut off.
                    LinearGradient(stops: [.init(color: Theme.shade.opacity(0.8), location: 0),
                                           .init(color: Theme.shade.opacity(0.6), location: 0.4),
                                           .init(color: Theme.shade.opacity(0.25), location: 0.75),
                                           .init(color: Theme.shade.opacity(0), location: 1)],
                                   startPoint: .top, endPoint: .bottom)
                        .frame(height: proxy.safeAreaInsets.top + 36)
                        .frame(maxHeight: .infinity, alignment: .top)
                        .ignoresSafeArea(edges: .top)
                }
                .opacity(shade)
                .allowsHitTesting(false)
            }
            // Above the page and below the tab bar (which RootView draws over every screen), so rows dim
            // as they pass behind the bar.
            .overlay(alignment: .bottom) {
                GeometryReader { proxy in
                    LinearGradient(stops: [.init(color: Theme.shade.opacity(0), location: 0),
                                           .init(color: Theme.shade.opacity(0.2), location: 0.3),
                                           .init(color: Theme.shade.opacity(0.45), location: 0.65),
                                           .init(color: Theme.shade.opacity(0.6), location: 1)],
                                   startPoint: .top, endPoint: .bottom)
                        .frame(height: proxy.safeAreaInsets.bottom + 120 + Ads.bannerClearance(membership))
                        .frame(maxHeight: .infinity, alignment: .bottom)
                        .ignoresSafeArea(edges: .bottom)
                }
                .opacity(bottomShade)
                .allowsHitTesting(false)
            }
            .overlay(alignment: .top) {
                if hasHeader { header }
            }
            .toolbar(.hidden, for: .navigationBar)
    }

    private var header: some View {
        let gone = Double(min(max(offset / Self.bannerFadeDistance, 0), 1))
        return VStack(spacing: 14) {
            buttons()
            banner()
                .scaleEffect(1 - 0.06 * gone, anchor: .top)
                .offset(y: -14 * gone)
        }
        .opacity(1 - gone)
        // A header that has faded mustn't swallow taps meant for the rows now under it.
        .allowsHitTesting(gone < 0.5)
        .accessibilityHidden(gone > 0.5)
        .padding(.horizontal, 16)
        .frame(maxWidth: .infinity)
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { headerHeight = $0 }
        // Pulled down past the top, the header goes with the page instead of being left behind.
        .offset(y: max(-offset, 0))
    }
}

extension View {
    /// Pass nil when the screen draws its own backdrop.
    func screenChrome(_ scene: PaintedBackground.Scene?) -> some View {
        modifier(ScreenChrome(scene: scene, buttons: { EmptyView() }, banner: { EmptyView() }))
    }

    /// The same, with a header above the page: a row of `buttons` over a `banner`. Both fade as the page scrolls.
    func screenChrome(_ scene: PaintedBackground.Scene?, @ViewBuilder buttons: @escaping () -> some View,
                      @ViewBuilder banner: @escaping () -> some View) -> some View {
        modifier(ScreenChrome(scene: scene, buttons: buttons, banner: banner))
    }
}

private enum SceneArt {
    static let designWidth: CGFloat = 390

    static func vignette(center: UnitPoint) -> some View {
        GeometryReader { proxy in
            RadialGradient(stops: [.init(color: .clear, location: 0.6), .init(color: .black.opacity(0.6), location: 1)],
                           center: center, startRadius: 0, endRadius: proxy.size.height * 0.75)
        }
    }

    private static func fill(_ c: GraphicsContext, _ d: String, _ color: Color, opacity: Double = 1) {
        c.fill(SVGPath.path(d), with: .color(color.opacity(opacity)))
    }

    private static func stroke(_ c: GraphicsContext, _ d: String, _ color: Color, width: CGFloat, opacity: Double = 1) {
        c.stroke(SVGPath.path(d), with: .color(color.opacity(opacity)),
                 style: StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round))
    }

    private static func glow(_ c: GraphicsContext, at p: CGPoint, radius: CGFloat, color: Color, opacity: Double, blur: CGFloat) {
        var layer = c
        layer.addFilter(.blur(radius: blur))
        let rect = CGRect(x: p.x - radius, y: p.y - radius, width: radius * 2, height: radius * 2)
        layer.fill(Path(ellipseIn: rect), with: .color(color.opacity(opacity)))
    }

    /// Dark wash that keeps the middle and bottom of every scene calm behind the panels.
    private static func fall(_ c: GraphicsContext, from y: CGFloat, height: CGFloat, color: Color = Color(hex: 0x140F0B)) {
        let rect = CGRect(x: 0, y: y, width: designWidth, height: height - y)
        c.fill(Path(rect), with: .linearGradient(
            Gradient(stops: [.init(color: color.opacity(0), location: 0),
                             .init(color: color.opacity(0.85), location: 0.35),
                             .init(color: Color(hex: 0x0D0A07), location: 1)]),
            startPoint: CGPoint(x: 0, y: y), endPoint: CGPoint(x: 0, y: height)))
    }

    /// Same simple pine outline as the mockup's tree line.
    private static func pine(x: CGFloat, y: CGFloat, width a: CGFloat, height h: CGFloat) -> Path {
        var p = Path()
        let steps: [(CGFloat, CGFloat)] = [
            (a, -h * 0.43), (-a * 0.54, 0), (a * 0.45, -h * 0.33), (-a * 0.35, 0), (a * 0.45, -h * 0.24),
            (a * 0.45, h * 0.24), (-a * 0.35, 0), (a * 0.45, h * 0.33), (-a * 0.54, 0), (a, h * 0.43),
        ]
        var point = CGPoint(x: x, y: y)
        p.move(to: point)
        for (dx, dy) in steps {
            point.x += dx
            point.y += dy
            p.addLine(to: point)
        }
        p.closeSubpath()
        return p
    }

    static func keepAtDusk(_ context: inout GraphicsContext, _ size: CGSize) {
        let scale = size.width / designWidth
        let height = size.height / scale
        context.scaleBy(x: scale, y: scale)
        let c = context

        c.fill(Path(CGRect(x: 0, y: 0, width: designWidth, height: height)), with: .linearGradient(
            Gradient(stops: [.init(color: Color(hex: 0x241B36), location: 0),
                             .init(color: Color(hex: 0x5B3446), location: 0.16),
                             .init(color: Color(hex: 0xB56A3A), location: 0.3),
                             .init(color: Color(hex: 0xE2A35C), location: 0.4)]),
            startPoint: .zero, endPoint: CGPoint(x: 0, y: 844)))
        glow(c, at: CGPoint(x: 105, y: 320), radius: 120, color: Color(hex: 0xFFD27A), opacity: 0.35, blur: 24)

        fill(c, "M0 330L40 282 70 300 120 246 165 292 205 262 245 300 300 268 350 298 390 276V380H0z", Color(hex: 0x7A5662), opacity: 0.85)
        stroke(c, "M0 330L40 282 70 300 120 246 165 292 205 262 245 300 300 268 350 298 390 276", Color(hex: 0x2A1A1C), width: 1.3, opacity: 0.7)
        stroke(c, "M110 256l8 18M124 252l-4 14M200 268l9 16M300 274l-6 14", Color(hex: 0x2A1A1C), width: 0.9, opacity: 0.6)
        fill(c, "M0 360c60-22 120-18 180-30s110-6 210-24V1400H0z", Color(hex: 0x3E3A2C))
        fill(c, "M196 410l14-74 26-34 10-52 54-22 90-8V1400H196z", Color(hex: 0x3B2B23))
        stroke(c, "M196 410l14-74 26-34 10-52 54-22 90-8", Color(hex: 0x140C08), width: 1.6)

        // The keep.
        let ink = Color(hex: 0x120C0A)
        for (d, color) in [("M232 238V172h8v-6h5v6h5v-6h5v6h6v66z", 0x2D2433), ("M266 238V128h46v110z", 0x30273A),
                           ("M260 130l28-44 30 44z", 0x4A2A30), ("M288 76l16-5-16-5z", 0x8C1D1D),
                           ("M312 238V160h30v78z", 0x2B2333), ("M307 162l20-34 20 34z", 0x45282E)] as [(String, UInt32)] {
            fill(c, d, Color(hex: color))
            stroke(c, d, ink, width: 1.4)
        }
        stroke(c, "M288 86V66M226 240h124", ink, width: 1.4)
        for (x, y) in [(286, 153), (296, 185), (280, 209), (326, 189), (246, 199)] as [(CGFloat, CGFloat)] {
            glow(c, at: CGPoint(x: x, y: y), radius: 9, color: Color(hex: 0xFFC35A), opacity: 0.45, blur: 5)
            c.fill(Path(roundedRect: CGRect(x: x - 2, y: y - 3, width: 4, height: 7), cornerRadius: 2), with: .color(Color(hex: 0xFFD77A)))
        }
        stroke(c, "M60 108q5-5 10 0q5-5 10 0M96 132q4-4 8 0q4-4 8 0M150 96q3-3 6 0q3-3 6 0", Color(hex: 0x1A1010), width: 1.3)

        // Tree line, with a fixed sequence so the painting never changes between launches.
        var seed: UInt32 = 7
        func next() -> CGFloat {
            seed = seed &* 1_664_525 &+ 1_013_904_223
            return CGFloat(seed >> 16 & 0xFF) / 255
        }
        var x: CGFloat = -10
        var trees = Path()
        while x < designWidth + 10 {
            let a = 7.5 + next() * 4.5
            let h = 36 + next() * 22
            trees.addPath(pine(x: x, y: 362 + next() * 24 - max(0, x - 220) * 0.06, width: a, height: h))
            x += 10 + next() * 5
        }
        c.fill(trees, with: .color(Color(hex: 0x1B2A22)))
        c.stroke(trees, with: .color(Color(hex: 0x0C120E)), lineWidth: 0.8)

        stroke(c, "M30 844C90 700 40 600 120 520s140-70 190-150", Color(hex: 0xC9A26A), width: 12, opacity: 0.18)
        fall(c, from: 340, height: height)
    }

    static func jungleCoast(_ context: inout GraphicsContext, _ size: CGSize) {
        let scale = size.width / designWidth
        let height = size.height / scale
        context.scaleBy(x: scale, y: scale)
        let c = context

        c.fill(Path(CGRect(x: 0, y: 0, width: designWidth, height: height)), with: .linearGradient(
            Gradient(stops: [.init(color: Color(hex: 0x1F3A44), location: 0),
                             .init(color: Color(hex: 0x4F7D73), location: 0.2),
                             .init(color: Color(hex: 0xD0A765), location: 0.36)]),
            startPoint: .zero, endPoint: CGPoint(x: 0, y: 844)))
        fill(c, "M0 300c70-20 130-10 190-4s130-8 200-24V380H0z", Color(hex: 0x3C7C86))
        fill(c, "M0 350c40-46 90-60 130-48s60 34 110 26 90-40 150-34V430H0z", Color(hex: 0x1F4A38))
        stroke(c, "M0 350c40-46 90-60 130-48s60 34 110 26 90-40 150-34", Color(hex: 0x0E1F18), width: 1.4)
        fill(c, "M24 320l18-6 4 12 22-4 6 12H20z", Color(hex: 0x5C5238))
        fall(c, from: 320, height: height, color: Color(hex: 0x10130E))
    }

    static func auctionHall(_ context: inout GraphicsContext, _ size: CGSize) {
        let scale = size.width / designWidth
        let height = size.height / scale
        context.scaleBy(x: scale, y: scale)
        let c = context

        func arch(left: CGFloat, right: CGFloat, spring: CGFloat, bottom: CGFloat) -> Path {
            var p = Path()
            let radius = (right - left) / 2
            p.move(to: CGPoint(x: left, y: bottom))
            p.addLine(to: CGPoint(x: left, y: spring))
            p.addArc(center: CGPoint(x: left + radius, y: spring), radius: radius,
                     startAngle: .degrees(180), endAngle: .degrees(0), clockwise: false)
            p.addLine(to: CGPoint(x: right, y: bottom))
            p.closeSubpath()
            return p
        }

        var soft = c
        soft.addFilter(.blur(radius: 8))
        for (l, r, spring, color, opacity) in [(22, 118, 168, 0xC9823F, 0.3), (135, 255, 140, 0xE0A050, 0.42),
                                               (272, 368, 168, 0xC9823F, 0.3)] as [(CGFloat, CGFloat, CGFloat, UInt32, Double)] {
            soft.fill(arch(left: l, right: r, spring: spring, bottom: 470), with: .color(Color(hex: color).opacity(opacity)))
        }
        for (l, r, spring) in [(22, 118, 168), (135, 255, 140), (272, 368, 168)] as [(CGFloat, CGFloat, CGFloat)] {
            c.stroke(arch(left: l, right: r, spring: spring, bottom: 470), with: .color(Color(hex: 0x1A110B).opacity(0.8)), lineWidth: 2)
        }

        // Hanging lantern.
        glow(c, at: CGPoint(x: 195, y: 58), radius: 58, color: Color(hex: 0xFFC35A), opacity: 0.42, blur: 22)
        stroke(c, "M195 0V34", Color(hex: 0x17100A), width: 2)
        fill(c, "M186 36h18l-3 32h-12z", Color(hex: 0xFFD77A))
        stroke(c, "M186 36h18l-3 32h-12zM195 36v32M183 36h24M186 68h18", Color(hex: 0x17100A), width: 1.8)

        fall(c, from: 300, height: height, color: Color(hex: 0x110C08))
    }
}
