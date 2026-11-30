import SwiftUI

/// A small tag saying where an answer was worked out: on the phone, or in the cloud.
struct AISourceTag: View {
    let source: AISource?

    var body: some View {
        if let source {
            Label(source.label, systemImage: source == .device ? "iphone" : "cloud")
                .font(.caption.weight(.semibold))
                .foregroundStyle(Theme.muted)
                .accessibilityLabel("Answered \(source.label.lowercased())")
        }
    }
}

/// A spinner and a line of text while a model is answering.
struct AIThinking: View {
    let text: String

    var body: some View {
        HStack(spacing: 10) {
            ProgressView().tint(Theme.gold)
            Text(text).font(.subheadline).foregroundStyle(Theme.muted)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 14)
        .accessibilityElement(children: .combine)
    }
}

/// What to say when a model call fails, in the user's terms.
enum AIFailure {
    static func message(for error: any Error) -> String {
        if let error = error as? MarketAIError { return error.localizedDescription }
        if error is AIUnavailable || error is CloudNotAllowed { return error.localizedDescription }
        return "The assistant couldn't answer just now. Try again in a moment."
    }
}

/// What the app says about cloud answers, in one place so the question and Settings can't drift apart.
enum CloudNotice {
    static let recipient = "Google's Gemini, through Google's Firebase service, to write the answer."
    static let sent = "What you type, the part of the market you pick, and the items and public auction prices being weighed."
    static let kept = "Your watch list and price alerts. They stay on this iPhone."

    /// The note under the switch in Settings.
    static func settings(isOn: Bool, hasDeviceModel: Bool) -> String {
        let what = "When this iPhone can't answer by itself, the assistant asks Google's Gemini, through Firebase. That sends what you type, the part of the market you pick, and the items and public auction prices being weighed. Your watch list and price alerts are never sent."
        if isOn { return what }
        return what + (hasDeviceModel ? " While this is off, the assistant only uses this iPhone's own model."
                       : " This iPhone has no model of its own, so the assistant can't answer while this is off.")
    }
}

/// Asked once, before the first request that would leave the phone: what is sent, who gets it, and two answers.
struct CloudPermissionSheet: View {
    let permission: CloudPermission

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                RibbonTitle(title: "Ask the Cloud?", height: 48)
                    .padding(.top, 26)
                GlassPanel {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("This answer would come from the cloud. To get it, the app has to send your request off this iPhone.")
                            .font(.body)
                            .foregroundStyle(Theme.text)
                        fact("Who gets it", CloudNotice.recipient, "cloud")
                        fact("What's sent", CloudNotice.sent, "arrow.up.circle")
                        fact("What isn't", CloudNotice.kept, "lock")
                        HStack(spacing: 6) {
                            Text("You can change this in Settings.")
                                .foregroundStyle(Theme.muted)
                            Link("Privacy Policy", destination: LegalLinks.privacy)
                                .fontWeight(.semibold)
                                .tint(Theme.gold)
                        }
                        .font(.footnote)
                    }
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(16)
                }
            }
            .padding(.horizontal, 20)
        }
        .scrollBounceBehavior(.basedOnSize)
        .safeAreaInset(edge: .bottom) {
            VStack(spacing: 10) {
                Button("Allow Cloud Answers") { permission.answer(true) }
                    .buttonStyle(.tapBurgundy)
                Button("Not Now") { permission.answer(false) }
                    .buttonStyle(.tapGlass)
                    .foregroundStyle(Theme.gold)
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 12)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background { PaintedBackground(scene: .item) }
        .presentationBackground(Theme.ink)
        .presentationDetents([.height(590), .large])
    }

    private func fact(_ title: String, _ text: String, _ symbol: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 10) {
            Image(systemName: symbol)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(Theme.gold)
                .frame(width: 22)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 1) {
                Text(title).font(.subheadline.weight(.bold)).foregroundStyle(Theme.gold)
                Text(text).font(.subheadline).foregroundStyle(Theme.text)
            }
        }
        .accessibilityElement(children: .combine)
    }
}

/// The switch in Settings that changes the answer later, with the same account of what is sent.
struct CloudAnswersPanel: View {
    let permission: CloudPermission
    let hasDeviceModel: Bool

    var body: some View {
        let isOn = permission.isAllowed == true
        GlassPanel {
            VStack(alignment: .leading, spacing: 10) {
                SectionHeading(title: "Assistant")
                Toggle(isOn: Binding(get: { isOn }, set: { permission.answer($0) })) {
                    Text("Cloud answers").font(.body.weight(.semibold)).foregroundStyle(Theme.text)
                }
                .tint(Theme.gold)
                .sensoryFeedback(.selection, trigger: isOn)
                Text(CloudNotice.settings(isOn: isOn, hasDeviceModel: hasDeviceModel))
                    .font(.footnote)
                    .foregroundStyle(Theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
                Link("Privacy Policy", destination: LegalLinks.privacy)
                    .font(.footnote.weight(.semibold))
                    .tint(Theme.gold)
            }
            .padding(14)
        }
    }
}
