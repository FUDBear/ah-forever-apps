import SwiftUI
import UIKit

/// Taps you can feel. iOS skips them on its own when System Haptics is off in Settings.
@MainActor
enum Haptics {
    enum Feel {
        /// A light tap, for buttons and links.
        case tap
        /// A tick, for picking one of several options: tabs, chips, chart ranges.
        case selection
        case none
    }

    private static let light = UIImpactFeedbackGenerator(style: .light)
    private static let selector = UISelectionFeedbackGenerator()

    static func play(_ feel: Feel) {
        switch feel {
        case .tap: light.impactOccurred()
        case .selection: selector.selectionChanged()
        case .none: break
        }
    }
}

/// One of the app's button looks, plus a haptic when the button actually fires. It plays on the
/// action rather than on touch-down, so scrolling past a list of rows stays quiet.
struct HapticButtonStyle: PrimitiveButtonStyle {
    enum Look { case plain, glass, burgundy }

    var look: Look
    var feel: Haptics.Feel

    @ViewBuilder
    func makeBody(configuration: Configuration) -> some View {
        let button = Button(role: configuration.role) {
            Haptics.play(feel)
            configuration.trigger()
        } label: {
            configuration.label
        }
        switch look {
        case .plain: button.buttonStyle(.plain)
        case .glass: button.buttonStyle(.glass)
        case .burgundy: button.buttonStyle(BurgundyButtonStyle())
        }
    }
}

extension PrimitiveButtonStyle where Self == HapticButtonStyle {
    /// `.plain` with a light tap.
    static var tapPlain: Self { .init(look: .plain, feel: .tap) }
    /// `.glass` with a light tap.
    static var tapGlass: Self { .init(look: .glass, feel: .tap) }
    /// The burgundy button with a light tap.
    static var tapBurgundy: Self { .init(look: .burgundy, feel: .tap) }
    /// `.plain` with a selection tick, for tabs, chips and other one-of-several choices.
    static var selectPlain: Self { .init(look: .plain, feel: .selection) }
}
