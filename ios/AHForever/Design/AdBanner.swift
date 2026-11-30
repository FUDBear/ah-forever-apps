import SwiftUI

/// Where ads go, and the stand-ins that show until an ad network is chosen. Every slot sits beside the content
/// and never covers or blocks it: Blizzard's API terms rule out ads that must be watched before a feature opens.
/// Members of the no-ads membership see none of them.
@MainActor
enum Ads {
    /// Turn every ad slot on or off for the whole app. Off also hides the no-ads membership in Settings, since
    /// there is nothing for it to remove. Off for now; ads are planned for a later update.
    static let isOn = false
    static let bannerSpacing: CGFloat = 6

    /// Whether ads show for this person right now. Without a membership store (a sheet, a preview) they don't.
    static func showing(_ membership: Membership?) -> Bool {
        isOn && membership.map { !$0.isMember } == true
    }

    /// Extra room pages leave at the bottom so their last row clears the banner.
    static func bannerClearance(_ membership: Membership?) -> CGFloat {
        showing(membership) ? AdSlot.Kind.banner.size.height + bannerSpacing : 0
    }
}

/// One ad, in one of the standard phone sizes. Shows nothing for members.
struct AdSlot: View {
    enum Kind {
        /// 320 × 50, above the tab bar.
        case banner
        /// 320 × 100, between rows of a long list.
        case listCard
        /// 300 × 250, inside a page between panels.
        case box

        var size: CGSize {
            switch self {
            case .banner: CGSize(width: 320, height: 50)
            case .listCard: CGSize(width: 320, height: 100)
            case .box: CGSize(width: 300, height: 250)
            }
        }

        fileprivate var name: String {
            switch self {
            case .banner: "banner"
            case .listCard: "list card"
            case .box: "box"
            }
        }
    }

    @Environment(Membership.self) private var membership: Membership?
    let kind: Kind

    var body: some View {
        if Ads.showing(membership) { standIn }
    }

    /// Clearly not a real ad, so it can't be mistaken for one while the layout is being judged.
    private var standIn: some View {
        let stacked = kind != .banner
        let layout = stacked ? AnyLayout(VStackLayout(spacing: 6)) : AnyLayout(HStackLayout(spacing: 10))
        return layout {
            Text("AD")
                .font(.caption2.weight(.heavy))
                .foregroundStyle(Theme.ink)
                .padding(.horizontal, 6)
                .padding(.vertical, 2)
                .background(Theme.gold, in: .rect(cornerRadius: 4))
            VStack(alignment: stacked ? .center : .leading, spacing: 1) {
                Text("An ad would show here")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(Theme.text)
                Text("Stand-in \(kind.name) · \(Int(kind.size.width)) × \(Int(kind.size.height)) · no ad network yet")
                    .font(.caption2)
                    .foregroundStyle(Theme.muted)
                    .multilineTextAlignment(stacked ? .center : .leading)
            }
            if !stacked { Spacer(minLength: 0) }
        }
        .padding(.horizontal, 12)
        .frame(width: kind.size.width, height: kind.size.height)
        .background(Theme.shade.opacity(0.92), in: .rect(cornerRadius: 8))
        .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(Theme.goldTrim.opacity(0.5), style: StrokeStyle(lineWidth: 1, dash: [4, 3])))
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Advertisement placeholder")
    }
}
