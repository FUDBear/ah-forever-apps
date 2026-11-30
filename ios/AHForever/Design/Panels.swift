import SwiftUI

/// Real Liquid Glass with a warm tint, a gold hairline and an ornament on each corner.
struct GlassPanel<Content: View>: View {
    var cornerRadius: CGFloat = 18
    var tint: Color = Theme.glassTint
    /// What a long panel is filled with in place of glass: the colour this panel's glass shows over the map.
    var solid: Color = Theme.panelSolid
    @ViewBuilder var content: () -> Content

    /// Liquid Glass stops drawing behind a panel much taller than the screen once the page scrolls, which left
    /// long lists with no background at all. A panel that tall gets a plain fill in the same colour instead.
    @State private var isTall = false
    private static var tallestGlass: CGFloat { 1000 }

    var body: some View {
        content()
            .frame(maxWidth: .infinity, alignment: .leading)
            .background {
                if isTall { Rectangle().fill(solid).clipShape(.rect(cornerRadius: cornerRadius)) }
            }
            // The glass is switched off rather than removed, so the panel's contents keep their state.
            .glassEffect(isTall ? .identity : .regular.tint(tint), in: .rect(cornerRadius: cornerRadius))
            .onGeometryChange(for: Bool.self) { $0.size.height > Self.tallestGlass } action: { isTall = $0 }
            .overlay {
                RoundedRectangle(cornerRadius: cornerRadius)
                    .strokeBorder(Theme.hairline, lineWidth: 1)
                    .allowsHitTesting(false)
            }
            .overlay {
                GoldCorners().padding(-5).allowsHitTesting(false)
            }
    }
}

/// One ornament mirrored into all four corners.
struct GoldCorners: View {
    var size: CGFloat = 30

    var body: some View {
        ZStack {
            CornerOrnament(size: size).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            CornerOrnament(size: size).scaleEffect(x: -1).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
            CornerOrnament(size: size).scaleEffect(y: -1).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
            CornerOrnament(size: size).scaleEffect(x: -1, y: -1).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
        }
        .accessibilityHidden(true)
    }
}

/// `corner.png`, or the mockup's filigree drawn in code.
struct CornerOrnament: View {
    var size: CGFloat = 30

    var body: some View {
        ArtView(art: .corner) {
            Canvas { context, canvasSize in
                let s = canvasSize.width / 30
                context.scaleBy(x: s, y: s)
                func stroke(_ d: String, _ color: Color, _ width: CGFloat) {
                    context.stroke(SVGPath.path(d), with: .color(color),
                                   style: StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round))
                }
                stroke("M3 28V10Q3 3 10 3H28", Theme.gold, 2.4)
                stroke("M8 25c0-10 7-17 17-17", Theme.goldDeep, 1.1)
                stroke("M13 7.5c3 0 4 2 2.6 3.8M7.5 13c0 3 2 4 3.8 2.6", Theme.gold, 1.1)
                let gem = SVGPath.path("M6.5 1.2l5.3 5.3-5.3 5.3-5.3-5.3z")
                context.fill(gem, with: .color(Theme.burgundy))
                context.stroke(gem, with: .color(Theme.gold), lineWidth: 1.2)
            }
        }
        .frame(width: size, height: size)
    }
}

/// `divider.png`, or a fading gold rule with a burgundy diamond in the centre.
struct GoldDivider: View {
    var body: some View {
        ArtView(art: .divider, contentMode: .fit) {
            ZStack {
                LinearGradient(colors: [Theme.goldTrim.opacity(0), Theme.goldTrim, Theme.goldTrim.opacity(0)],
                               startPoint: .leading, endPoint: .trailing)
                    .frame(height: 1)
                Rectangle()
                    .fill(Theme.burgundy)
                    .overlay(Rectangle().strokeBorder(Theme.gold, lineWidth: 1))
                    .frame(width: 7, height: 7)
                    .rotationEffect(.degrees(45))
            }
        }
        .frame(height: 12)
        .frame(maxWidth: .infinity)
        .accessibilityHidden(true)
    }
}

/// Cinzel section title with the gold divider underneath.
struct SectionHeading: View {
    let title: String

    var body: some View {
        VStack(spacing: 2) {
            Text(title.uppercased())
                .font(Theme.cinzel(15))
                .tracking(1)
                .foregroundStyle(Theme.gold)
                .shadow(color: .black, radius: 1, y: 1)
                .multilineTextAlignment(.center)
                .accessibilityAddTraits(.isHeader)
            GoldDivider()
        }
        .frame(maxWidth: .infinity)
    }
}

/// Burgundy banner behind a screen title. Uses `ribbon.png`, stretching only its plain middle.
struct RibbonTitle: View {
    let title: String
    var height: CGFloat = 56

    var body: some View {
        Text(title)
            .font(Theme.cinzel(25, weight: .heavy, relativeTo: .title2))
            .foregroundStyle(Theme.cream)
            .shadow(color: Color(hex: 0x3A0808), radius: 0, y: 2)
            .shadow(color: .black.opacity(0.8), radius: 6)
            .lineLimit(1)
            .minimumScaleFactor(0.6)
            .padding(.horizontal, height * 1.1)
            .frame(height: height)
            .frame(minWidth: height * 4.9)
            .background {
                StretchedArtView(art: .ribbon, height: height) { RibbonStandIn() }
            }
            .accessibilityAddTraits(.isHeader)
    }
}

struct RibbonStandIn: View {
    var body: some View {
        Canvas { context, size in
            context.scaleBy(x: size.width / 300, y: size.height / 58)
            let trim = Theme.goldTrim
            for d in ["M34 14H4l14 15L4 44h30z", "M266 14h30l-14 15 14 15h-30z"] {
                context.fill(SVGPath.path(d), with: .color(Theme.burgundyDark))
                context.stroke(SVGPath.path(d), with: .color(trim), lineWidth: 1.5)
            }
            let band = SVGPath.path("M26 8h248v42H26z")
            context.fill(band, with: .color(Theme.burgundy))
            context.stroke(band, with: .color(trim), lineWidth: 2)
            context.fill(SVGPath.path("M26 50l8 6V44zM274 50l-8 6V44z"), with: .color(Color(hex: 0x3A0A0A)))
        }
    }
}

/// A thin gold line between rows in a panel.
struct RowDivider: View {
    var body: some View {
        Rectangle().fill(Theme.rowDivider).frame(height: 1).accessibilityHidden(true)
    }
}

/// A short explanation shown in place of a list.
struct PanelNote: View {
    let title: String
    let message: String

    var body: some View {
        VStack(spacing: 4) {
            Text(title).font(.headline).foregroundStyle(Theme.text)
            Text(message).font(.subheadline).foregroundStyle(Theme.muted)
        }
        .multilineTextAlignment(.center)
        .frame(maxWidth: .infinity)
        .padding(.horizontal, 18)
        .padding(.vertical, 16)
        .accessibilityElement(children: .combine)
    }
}

/// A short explanation in a small sheet, opened from an info button.
struct InfoSheet: View {
    let title: String
    let message: String
    /// Tall enough for the message; longer explanations pass more.
    var height: CGFloat = 330
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(spacing: 16) {
            RibbonTitle(title: title, height: 48)
                .padding(.top, 26)
            GlassPanel {
                Text(message)
                    .font(.body)
                    .foregroundStyle(Theme.text)
                    .multilineTextAlignment(.leading)
                    .padding(16)
            }
            Button("Got It") { dismiss() }
                .buttonStyle(.tapBurgundy)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 20)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background { PaintedBackground(scene: .item) }
        .presentationBackground(Theme.ink)
        .presentationDetents([.height(height)])
        .presentationDragIndicator(.visible)
    }
}
