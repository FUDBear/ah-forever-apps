import SwiftUI

extension Color {
    init(hex: UInt32, opacity: Double = 1) {
        self.init(.sRGB,
                  red: Double((hex >> 16) & 0xFF) / 255,
                  green: Double((hex >> 8) & 0xFF) / 255,
                  blue: Double(hex & 0xFF) / 255,
                  opacity: opacity)
    }
}

/// Row E palette and type, from `docs/IOS-BRIEF.md` and `design/row-e/*.html`.
enum Theme {
    static let ink = Color(hex: 0x120F0B)
    /// The warm dark brown that dims rows passing under the status bar and tab bar, over the parchment map.
    static let shade = Color(hex: 0x24160A)
    /// Lettering that sits straight on the parchment map, outside any panel.
    static let onParchment = Color(hex: 0x3A2410)
    static let text = Color(hex: 0xF4EAD6)
    static let muted = Color(hex: 0xE9DCC0, opacity: 0.8)
    static let gold = Color(hex: 0xF0CF7A)
    static let goldTrim = Color(hex: 0xE6C065)
    static let goldDeep = Color(hex: 0xB0883A)
    static let hairline = Color(hex: 0xE6C065, opacity: 0.35)
    static let rowDivider = Color(hex: 0xE6C065, opacity: 0.15)
    static let burgundy = Color(hex: 0x8C1D1D)
    static let burgundyDark = Color(hex: 0x5A1212)
    static let cream = Color(hex: 0xFFE7B0)
    static let parchment = Color(hex: 0xDCC596)
    static let good = Color(hex: 0x6CFF5A)
    /// A loss, where `good` is a profit: a warm red that stays readable on the dark glass.
    static let bad = Color(hex: 0xFF8C78)
    static let marketBlue = Color(hex: 0x7FC8FF)
    static let glassTint = Color(hex: 0x1A120C, opacity: 0.36)
    /// The warm brown that tinted glass shows over the parchment map, for panels too long for glass.
    static let panelSolid = Color(hex: 0x4D2E0E, opacity: 0.97)

    /// Border colour for an item's quality, as documented in `docs/DATA.md`.
    static func qualityBorder(_ quality: Int) -> Color {
        switch quality {
        case 0: Color(hex: 0x9D9D9D)
        case 2: Color(hex: 0x1EFF00)
        case 3: Color(hex: 0x0070DD)
        case 4: Color(hex: 0xA335EE)
        case 5: Color(hex: 0xFF8000)
        default: .white
        }
    }

    /// Name colour. Rare and epic are lifted, as in the mockups, so they stay readable on dark glass.
    static func qualityName(_ quality: Int) -> Color {
        switch quality {
        case 2: good
        case 3: Color(hex: 0x5AA8FF)
        case 4: Color(hex: 0xC58BFF)
        default: qualityBorder(quality)
        }
    }

    static func cinzel(_ size: CGFloat, weight: Font.Weight = .bold, relativeTo style: Font.TextStyle = .headline) -> Font {
        .custom("Cinzel", size: size, relativeTo: style).weight(weight)
    }
}
