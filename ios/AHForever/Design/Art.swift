import SwiftUI
import UIKit

/// Every piece of the art kit, named as in `design/codex-asset-prompts.md`.
///
/// `design/assets` is bundled as a folder. Drop a file with one of these names in there and the matching
/// component switches from its code-drawn stand-in to the image on the next build, with no code change.
enum Art: String, CaseIterable {
    case corner, edge, divider, ribbon, tabbar
    case ribbonHorde = "ribbon-horde", ribbonAlliance = "ribbon-alliance", ribbonNeutral = "ribbon-neutral"
    case button, buttonPressed = "button-pressed", buttonSecondary = "button-secondary"
    case tabGlow = "tab-glow"
    case gemRed = "gem-red", gemBlue = "gem-blue", gemPurple = "gem-purple", gemGreen = "gem-green", gemAmber = "gem-amber"
    case coinGold = "coin-gold", coinSilver = "coin-silver", coinCopper = "coin-copper"
    case badgeGold = "badge-gold", badgeSilver = "badge-silver", badgeBronze = "badge-bronze"
    case parchment, leather, stone
    case backgroundHome = "bg-home", backgroundFarm = "bg-farm", backgroundItem = "bg-item"
    /// What the three best farms hunt, shown on those farms' pages.
    case mobScorpion = "mob-scorpion", mobBat = "mob-bat", mobRaptor = "mob-raptor"

    @MainActor var image: UIImage? { ArtLibrary.image(named: rawValue) }

    /// A kit image by its file name. The farms' pictures are not in the kit: see `FarmArt`.
    @MainActor static func image(named name: String) -> UIImage? { ArtLibrary.image(named: name) }
}

@MainActor
private enum ArtLibrary {
    private static var loaded: [String: UIImage?] = [:]

    static func image(named name: String) -> UIImage? {
        if let known = loaded[name] { return known }
        let image = ["png", "webp", "jpg", "jpeg"].lazy
            .compactMap { Bundle.main.url(forResource: name, withExtension: $0, subdirectory: "assets") }
            .compactMap { UIImage(contentsOfFile: $0.path) }
            .first
        loaded[name] = .some(image)
        return image
    }
}

/// Shows a kit image, or the stand-in until that image exists.
struct ArtView<StandIn: View>: View {
    let art: Art
    var contentMode: ContentMode = .fit
    @ViewBuilder var standIn: () -> StandIn

    var body: some View {
        if let image = art.image {
            Image(uiImage: image).resizable().interpolation(.high).aspectRatio(contentMode: contentMode)
        } else {
            standIn()
        }
    }
}

/// A wide kit image drawn at a fixed height with its ends kept and its plain middle stretched.
struct StretchedArtView<StandIn: View>: View {
    let source: UIImage?
    let height: CGFloat
    /// Share of the image's width kept unstretched at each end.
    var capFraction: CGFloat = 0.2
    @ViewBuilder var standIn: () -> StandIn

    init(art: Art, height: CGFloat, capFraction: CGFloat = 0.2, @ViewBuilder standIn: @escaping () -> StandIn) {
        self.init(image: art.image, height: height, capFraction: capFraction, standIn: standIn)
    }

    init(image: UIImage?, height: CGFloat, capFraction: CGFloat = 0.2, @ViewBuilder standIn: @escaping () -> StandIn) {
        source = image
        self.height = height
        self.capFraction = capFraction
        self.standIn = standIn
    }

    var body: some View {
        if let source, let cgImage = source.cgImage {
            let scale = CGFloat(cgImage.height) / height
            let image = UIImage(cgImage: cgImage, scale: scale, orientation: .up)
            let cap = image.size.width * capFraction
            Image(uiImage: image)
                .resizable(capInsets: EdgeInsets(top: 0, leading: cap, bottom: 0, trailing: cap), resizingMode: .stretch)
                .frame(height: height)
        } else {
            standIn()
        }
    }
}

/// A faction's ribbon. Its own art (`ribbon-alliance.png` and so on in the kit) is used when it's there;
/// otherwise the red `ribbon.png` is dyed by turning only the red cloth to a new hue, so the gold trim stays gold.
enum RibbonDye: Hashable {
    case horde, alliance, neutral

    /// The kit image made for this color, if there is one.
    fileprivate var art: Art {
        switch self {
        case .horde: .ribbonHorde
        case .alliance: .ribbonAlliance
        case .neutral: .ribbonNeutral
        }
    }

    /// Target hue (0–1), and how much to scale the cloth's saturation and brightness.
    fileprivate var shift: (hue: CGFloat, saturation: CGFloat, brightness: CGFloat)? {
        switch self {
        case .horde: nil
        case .alliance: (0.605, 0.95, 1.3)
        case .neutral: (0.12, 1.0, 1.8)
        }
    }

    @MainActor var image: UIImage? { RibbonDyeWorks.image(for: self) }
}

@MainActor
private enum RibbonDyeWorks {
    private static var dyed: [RibbonDye: UIImage?] = [:]

    static func image(for dye: RibbonDye) -> UIImage? {
        if let made = dye.art.image { return made }
        guard let shift = dye.shift else { return Art.ribbon.image }
        if let known = dyed[dye] { return known }
        let image = Art.ribbon.image.flatMap { recolor($0, shift) }
        dyed[dye] = .some(image)
        return image
    }

    private static func recolor(_ source: UIImage, _ shift: (hue: CGFloat, saturation: CGFloat, brightness: CGFloat)) -> UIImage? {
        guard let cg = source.cgImage else { return nil }
        let width = cg.width, height = cg.height
        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        let space = CGColorSpaceCreateDeviceRGB()
        let info = CGImageAlphaInfo.premultipliedLast.rawValue
        guard let context = CGContext(data: &pixels, width: width, height: height, bitsPerComponent: 8,
                                      bytesPerRow: width * 4, space: space, bitmapInfo: info) else { return nil }
        context.draw(cg, in: CGRect(x: 0, y: 0, width: width, height: height))
        for i in stride(from: 0, to: pixels.count, by: 4) {
            let a = CGFloat(pixels[i + 3]) / 255
            guard a > 0 else { continue }
            let r = CGFloat(pixels[i]) / 255 / a, g = CGFloat(pixels[i + 1]) / 255 / a, b = CGFloat(pixels[i + 2]) / 255 / a
            let (h, s, v) = hsv(r, g, b)
            // How red the pixel is: all of the cloth, none of the gold (about 40°), blended in between.
            let degrees = h * 360
            let distance = degrees > 180 ? 360 - degrees : degrees
            let redness = min(max((26 - distance) / 12, 0), 1) * min(max((s - 0.25) / 0.2, 0), 1)
            guard redness > 0 else { continue }
            let (nr, ng, nb) = rgb(shift.hue, min(s * shift.saturation, 1), min(v * shift.brightness, 1))
            let out = [r + (nr - r) * redness, g + (ng - g) * redness, b + (nb - b) * redness]
            for k in 0..<3 { pixels[i + k] = UInt8(max(0, min(255, out[k] * a * 255))) }
        }
        guard let made = context.makeImage() else { return nil }
        return UIImage(cgImage: made, scale: source.scale, orientation: .up)
    }

    private static func hsv(_ r: CGFloat, _ g: CGFloat, _ b: CGFloat) -> (CGFloat, CGFloat, CGFloat) {
        let high = max(r, g, b), low = min(r, g, b), range = high - low
        var h: CGFloat = 0
        if range > 0 {
            if high == r { h = ((g - b) / range).truncatingRemainder(dividingBy: 6) }
            else if high == g { h = (b - r) / range + 2 }
            else { h = (r - g) / range + 4 }
            h /= 6
            if h < 0 { h += 1 }
        }
        return (h, high == 0 ? 0 : range / high, high)
    }

    private static func rgb(_ h: CGFloat, _ s: CGFloat, _ v: CGFloat) -> (CGFloat, CGFloat, CGFloat) {
        let c = v * s, x = c * (1 - abs((h * 6).truncatingRemainder(dividingBy: 2) - 1)), m = v - c
        let (r, g, b): (CGFloat, CGFloat, CGFloat) = switch Int(h * 6) % 6 {
        case 0: (c, x, 0)
        case 1: (x, c, 0)
        case 2: (0, c, x)
        case 3: (0, x, c)
        case 4: (x, 0, c)
        default: (c, 0, x)
        }
        return (r + m, g + m, b + m)
    }
}

/// A seamless kit texture repeated across the available space. Nothing is drawn if the file is missing.
struct TextureLayer: View {
    let art: Art
    /// Pixels per point: higher means a finer texture.
    var density: CGFloat = 3

    var body: some View {
        if let cgImage = art.image?.cgImage {
            Image(uiImage: UIImage(cgImage: cgImage, scale: density, orientation: .up))
                .resizable(resizingMode: .tile)
        }
    }
}

/// Just enough of SVG path syntax to reuse the outlines from the Row E mockups in the stand-ins.
enum SVGPath {
    static func path(_ d: String) -> Path {
        var path = Path()
        let chars = Array(d.utf8)
        var i = 0
        var command: UInt8 = 0
        var current = CGPoint.zero
        var start = CGPoint.zero
        var lastCubic: CGPoint?

        func isCommand(_ c: UInt8) -> Bool { "MmLlHhVvCcSsQqZz".utf8.contains(c) }
        func skip() { while i < chars.count, chars[i] == 32 || chars[i] == 44 || chars[i] == 10 { i += 1 } }
        func number() -> CGFloat {
            skip()
            let from = i
            if i < chars.count, chars[i] == 45 || chars[i] == 43 { i += 1 }
            var seenDot = false
            while i < chars.count {
                if chars[i] == 46, !seenDot { seenDot = true } else if !(48...57).contains(chars[i]) { break }
                i += 1
            }
            return CGFloat(Double(String(decoding: chars[from..<i], as: UTF8.self)) ?? 0)
        }

        while true {
            skip()
            guard i < chars.count else { break }
            if isCommand(chars[i]) { command = chars[i]; i += 1 }
            let relative = command >= 97
            let base = relative ? current : .zero
            func point() -> CGPoint {
                let x = number(), y = number()
                return CGPoint(x: base.x + x, y: base.y + y)
            }
            var cubic: CGPoint?
            switch command | 32 {
            case UInt8(ascii: "m"):
                current = point(); start = current
                path.move(to: current)
                command = relative ? UInt8(ascii: "l") : UInt8(ascii: "L")
            case UInt8(ascii: "l"):
                current = point(); path.addLine(to: current)
            case UInt8(ascii: "h"):
                current.x = base.x + number(); path.addLine(to: current)
            case UInt8(ascii: "v"):
                current.y = base.y + number(); path.addLine(to: current)
            case UInt8(ascii: "c"):
                let a = point(), b = point(), end = point()
                path.addCurve(to: end, control1: a, control2: b)
                current = end; cubic = b
            case UInt8(ascii: "s"):
                let a = lastCubic.map { CGPoint(x: 2 * current.x - $0.x, y: 2 * current.y - $0.y) } ?? current
                let b = point(), end = point()
                path.addCurve(to: end, control1: a, control2: b)
                current = end; cubic = b
            case UInt8(ascii: "q"):
                let a = point(), end = point()
                path.addQuadCurve(to: end, control: a)
                current = end
            case UInt8(ascii: "z"):
                path.closeSubpath(); current = start
            default:
                i += 1
            }
            lastCubic = cubic
        }
        return path
    }
}
