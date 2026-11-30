import FirebaseAILogic
import FirebaseCore
import FirebaseRemoteConfig
import Foundation
import FoundationModels
import Observation

/// The app's AI, hybrid by design: Apple's model on the phone for short private jobs, and Gemini in the cloud
/// (through Firebase AI Logic) for heavier ones or when the phone has no model. Each is the other's fallback.
///
/// The cloud half needs `GoogleService-Info.plist` in the app. Without it the app still runs, on-device only.
///
/// Nothing goes to the cloud until the person has said it may (see `CloudPermission`).
struct FirebaseAIEngine: AIEngine {
    private let cloud: FirebaseAI?
    private let permission: CloudPermission

    /// Nil when there is nothing to answer with: no Firebase setup, and no model on the phone.
    static func make(permission: CloudPermission) -> FirebaseAIEngine? {
        var cloud: FirebaseAI?
        if FirebaseSetup.start() {
            cloud = FirebaseAI.firebaseAI(backend: .googleAI())
            refreshModelNames()
        }
        let engine = FirebaseAIEngine(cloud: cloud, permission: permission)
        return cloud != nil || engine.hasDeviceModel ? engine : nil
    }

    /// Asks Remote Config for the current model names, at most once an hour. Until an answer arrives, and
    /// whenever the fetch fails, the app uses the names it fetched last time, or the built-in ones.
    private static func refreshModelNames() {
        let config = RemoteConfig.remoteConfig()
        let settings = RemoteConfigSettings()
        settings.minimumFetchInterval = 60 * 60
        settings.fetchTimeout = 10
        config.configSettings = settings
        var defaults = Dictionary(uniqueKeysWithValues: CloudModel.allCases.map { ($0.rawValue, $0.builtIn as NSObject) })
        defaults[DealScanning.wholeMarketSwitch] = true as NSNumber
        config.setDefaults(defaults)
        config.fetchAndActivate { _, _ in
            #if DEBUG
            // Says where each name came from, to check that Remote Config is answering.
            print("AI models:", CloudModel.allCases.map { model in
                let fromRemote = RemoteConfig.remoteConfig().configValue(forKey: model.rawValue).source == .remote
                return "\(model.rawValue) = \(modelName(model)) (\(fromRemote ? "remote" : "built in"))"
            }.joined(separator: ", "),
                  "| whole-market scan:", RemoteConfig.remoteConfig().configValue(forKey: DealScanning.wholeMarketSwitch).boolValue ? "on" : "off")
            #endif
        }
    }

    /// The model for a job: Remote Config's name when it has a usable one, otherwise the built-in name.
    private static func modelName(_ model: CloudModel) -> String {
        model.name(remote: RemoteConfig.remoteConfig().configValue(forKey: model.rawValue).stringValue)
    }

    /// Remote Config can turn the whole-market scan off. Without Firebase there is nothing to ask, so it stays on.
    var offersWholeMarketScan: Bool {
        cloud == nil || RemoteConfig.remoteConfig().configValue(forKey: DealScanning.wholeMarketSwitch).boolValue
    }

    var hasDeviceModel: Bool { FoundationModels.SystemLanguageModel.default.isAvailable }

    func answer(_ prompt: String, instructions: String, route: AIRoute) async throws -> AIAnswer {
        #if compiler(>=6.2.3)
        // On iOS 26, Firebase AI Logic runs both models itself and falls back for us. It decides by itself
        // when to go to the cloud, so it is only used once the cloud is allowed.
        if !Self.cloudRunsInAppleSession, let cloud, await permission.isAllowed == true {
            return try await hybrid(cloud, prompt, instructions: instructions, route: route)
        }
        #endif
        let permission = permission
        var device: (@Sendable () async throws -> String)?
        if hasDeviceModel { device = { try await onDevice(prompt, instructions: instructions) } }
        var inCloud: (@Sendable () async throws -> String)?
        if let cloud { inCloud = { try await self.inCloud(cloud, prompt, instructions: instructions, route: route) } }
        return try await AIRouting.answer(route: route, device: device, cloud: inCloud,
                                          mayUseCloud: { await permission.request() })
    }

    /// True from iOS 27, where Gemini can be a model inside Apple's own session (built with Xcode 27 or later).
    private static var cloudRunsInAppleSession: Bool {
        #if compiler(>=6.4)
        if #available(iOS 27.0, *) { return true }
        #endif
        return false
    }

    /// The cap stops the rare answer that never ends, which would otherwise fill the phone model's whole context.
    private static let deviceOptions = FoundationModels.GenerationOptions(temperature: 0.2, maximumResponseTokens: 500)

    private func onDevice(_ prompt: String, instructions: String) async throws -> String {
        // A new session each time: these are one-off questions, and history would eat the small context.
        let session = LanguageModelSession(instructions: instructions)
        return try await session.respond(to: prompt, options: Self.deviceOptions).content
    }

    private func inCloud(_ ai: FirebaseAI, _ prompt: String, instructions: String, route: AIRoute) async throws -> String {
        #if compiler(>=6.4)
        // From iOS 27 the cloud answers through the same Apple session as the phone's model: Firebase AI Logic
        // hands Gemini over as a Foundation Models model, and only the model differs between the two.
        if #available(iOS 27.0, *) {
            let model = ai.geminiLanguageModel(name: Self.modelName(route == .cloudFirst ? .planning : .quick))
            let session = LanguageModelSession(model: model, instructions: instructions)
            // Light reasoning for the planning model, as below. The quick model keeps its own default.
            let context = route == .cloudFirst ? ContextOptions(reasoningLevel: .light) : ContextOptions()
            return try await session.respond(to: prompt, options: FoundationModels.GenerationOptions(temperature: 0.2),
                                             contextOptions: context).content
        }
        #endif
        let model = ai.generativeModel(
            modelName: Self.modelName(route == .cloudFirst ? .planning : .quick),
            generationConfig: Self.cloudConfig(route),
            systemInstruction: ModelContent(role: "system", parts: instructions)
        )
        guard let text = try await model.generateContent(prompt).text else { throw AIUnavailable() }
        return text
    }

    /// The planning model thinks before it answers. On its default setting a brief took about 28 seconds;
    /// on low about 10, with picks just as good.
    private static func cloudConfig(_ route: AIRoute) -> GenerationConfig {
        route == .cloudFirst
            ? GenerationConfig(temperature: 0.2, thinkingConfig: ThinkingConfig(thinkingLevel: .low))
            : GenerationConfig(temperature: 0.2)
    }

    #if compiler(>=6.2.3)
    private func hybrid(_ ai: FirebaseAI, _ prompt: String, instructions: String, route: AIRoute) async throws -> AIAnswer {
        let device = FirebaseAI.SystemLanguageModel.default
        let gemini = ai.geminiModel(name: Self.modelName(route == .cloudFirst ? .planning : .quick))
        let model = route == .deviceFirst
            ? HybridModel(primary: device, secondary: gemini)
            : HybridModel(primary: gemini, secondary: device)
        // A new session each time, for the same reason as on the phone alone.
        let session = ai.generativeModelSession(model: model, instructions: instructions)
        let response = try await session.respond(
            to: prompt, options: .hybrid(gemini: Self.cloudConfig(route), foundationModels: Self.deviceOptions))
        let ranOnDevice = response.rawResponse.modelVersion == device._modelName
        return AIAnswer(text: response.content, source: ranOnDevice ? .device : .cloud)
    }
    #endif
}

/// Whether the assistant may ask the cloud, as the person answered, kept on the phone. Nothing is sent to
/// the cloud until they say yes, and Settings has a switch to change the answer.
@MainActor
@Observable
final class CloudPermission {
    private static let key = "ahf.cloudAnswers"

    /// Nil until they have answered.
    private(set) var isAllowed: Bool?
    /// True while the question is on screen. The root view shows the sheet.
    var isAsking = false
    @ObservationIgnored private var waiting: [CheckedContinuation<Bool, Never>] = []
    @ObservationIgnored private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        isAllowed = defaults.object(forKey: Self.key) as? Bool
    }

    /// Whether a request may go to the cloud. The first time, this puts the question and waits for the answer.
    func request() async -> Bool {
        if let isAllowed { return isAllowed }
        isAsking = true
        return await withCheckedContinuation { waiting.append($0) }
    }

    /// Keeps the answer, from the question or from the switch in Settings, and lets a waiting request carry on.
    func answer(_ allowed: Bool) {
        isAllowed = allowed
        defaults.set(allowed, forKey: Self.key)
        isAsking = false
        finish(allowed)
    }

    /// The question went away without an answer. Nothing is sent, and it is asked again next time.
    func closedUnanswered() {
        isAsking = false
        finish(false)
    }

    private func finish(_ allowed: Bool) {
        let waiting = waiting
        self.waiting = []
        for request in waiting { request.resume(returning: allowed) }
    }
}

#if DEBUG
/// Stands in for the models when the app is launched with `-fakeAI`, to check the screens without a network
/// or a Firebase project. Answers are fixed, and it says it ran on the phone.
struct ScriptedAIEngine: AIEngine {
    var hasDeviceModel: Bool { true }

    func answer(_ prompt: String, instructions: String, route: AIRoute) async throws -> AIAnswer {
        try await Task.sleep(for: .milliseconds(900))
        if instructions == AskSearch.instructions {
            return AIAnswer(text: #"{"kind": "Armor > Cloth", "name": null, "minLevel": null, "maxLevel": null}"#, source: .device)
        }
        if instructions == ItemInsight.instructions {
            return AIAnswer(text: "The reasons are in: " + prompt.split(separator: "\n").filter { $0.hasPrefix("- ") }.map { $0.dropFirst(2) }.joined(separator: " "), source: .device)
        }
        // The brief and the scan: pick the first few ids offered in the prompt. Each reads its own sentence.
        let ids = prompt.split(separator: "\n").compactMap { line in
            line.hasPrefix("id ") ? Int(line.dropFirst(3).prefix { $0.isNumber }) : nil
        }
        let picks = ids.prefix(4).map { #"{"id": \#($0), "why": "Good profit for the money, and it fits your budget."}"# }
        return AIAnswer(text: #"{"summary": "Start with the safest picks and keep some gold back. Together these should earn well for the budget without much risk.", "take": "The steepest discounts here are on gear that a vendor would buy back for much of its cost.", "picks": [\#(picks.joined(separator: ","))]}"#, source: .cloud)
    }
}
#endif
