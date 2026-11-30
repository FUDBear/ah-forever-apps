package com.tms.ahforever.app

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.FirebaseAI
import com.google.firebase.ai.InferenceMode
import com.google.firebase.ai.InferenceSource
import com.google.firebase.ai.OnDeviceConfig
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.thinkingConfig
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.appcheck.appCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.remoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Feature
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.SystemInstruction
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import com.tms.ahforever.BuildConfig
import com.tms.ahforever.data.AIAnswer
import com.tms.ahforever.data.AIEngine
import com.tms.ahforever.data.AIRoute
import com.tms.ahforever.data.AIRouting
import com.tms.ahforever.data.AISource
import com.tms.ahforever.data.AIUnavailable
import com.tms.ahforever.data.AskSearch
import com.tms.ahforever.data.CloudModel
import com.tms.ahforever.data.DealScanning
import com.tms.ahforever.data.ItemInsight
import com.tms.ahforever.data.KeyValueStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay

/**
 * Whether the assistant may ask the cloud, as the person answered, kept on the phone. Nothing is sent to the
 * cloud until they say yes, and Settings has a switch to change the answer.
 */
class CloudPermission(private val store: KeyValueStore) {
    private companion object {
        const val KEY = "ahf.cloudAnswers"
    }

    /** Null until they have answered. */
    var isAllowed: Boolean? by mutableStateOf(store.getString(KEY)?.let { it == "true" })
        private set
    /** True while the question is on screen. The root view shows the sheet. */
    var isAsking: Boolean by mutableStateOf(false)
        private set
    private val waiting = ArrayList<CompletableDeferred<Boolean>>()

    /** Whether a request may go to the cloud. The first time, this puts the question and waits for the answer. */
    suspend fun request(): Boolean {
        isAllowed?.let { return it }
        val answer = CompletableDeferred<Boolean>()
        synchronized(waiting) { waiting.add(answer) }
        isAsking = true
        return answer.await()
    }

    /** Keeps the answer, from the question or from the switch in Settings, and lets a waiting request carry on. */
    fun answer(allowed: Boolean) {
        isAllowed = allowed
        store.putString(KEY, allowed.toString())
        isAsking = false
        val asked = synchronized(waiting) { waiting.toList().also { waiting.clear() } }
        asked.forEach { it.complete(allowed) }
    }
}

/**
 * The app's AI, hybrid by design: Gemini Nano on the phone for short private jobs, and Gemini in the cloud
 * (through Firebase AI Logic) for heavier ones or when the phone has no model. Each is the other's fallback.
 *
 * With `google-services.json` in the app, both halves run through Firebase AI Logic, which picks the model and
 * falls back by itself. Without it the app still runs, on the phone's own model only.
 *
 * Nothing goes to the cloud until the person has said it may (see [CloudPermission]).
 */
class PhoneAIEngine private constructor(
    private val cloud: FirebaseAI?,
    private val device: GenerativeModel?,
    override val hasDeviceModel: Boolean,
    private val permission: CloudPermission,
) : AIEngine {
    companion object {
        /** Stops the rare answer that never ends, which would otherwise fill the small model's whole context. */
        private const val MAX_ANSWER_TOKENS = 500

        /** What the phone can do, worked out once at launch. */
        class Setup(
            /** Null when there is nothing to answer with: no Firebase setup, and no model on the phone yet. */
            val engine: AIEngine?,
            /** Set when the phone could run its own model after a one-time download, and nothing else can answer. */
            val download: ModelDownload?,
        )

        /**
         * Asks Remote Config for the current model names, at most once an hour. Until an answer arrives, and
         * whenever the fetch fails, the app uses the names it fetched last time, or the built-in ones.
         */
        private fun refreshModelNames() {
            val config = Firebase.remoteConfig
            config.setConfigSettingsAsync(remoteConfigSettings { minimumFetchIntervalInSeconds = 60 * 60; fetchTimeoutInSeconds = 10 })
            config.setDefaultsAsync(CloudModel.entries.associate<CloudModel, String, Any> { it.rawValue to it.builtIn } + (DealScanning.wholeMarketSwitch to true))
            config.fetchAndActivate().addOnCompleteListener {
                // Says where each name came from, to check that Remote Config is answering.
                if (BuildConfig.DEBUG) Log.d("AIModels", CloudModel.entries.joinToString {
                    val fromRemote = config.getValue(it.rawValue).source == FirebaseRemoteConfig.VALUE_SOURCE_REMOTE
                    "${it.rawValue} = ${modelName(it)} (${if (fromRemote) "remote" else "built in"})"
                } + " | whole-market scan: " + if (config.getBoolean(DealScanning.wholeMarketSwitch)) "on" else "off")
            }
        }

        /** The model for a job: Remote Config's name when it has a usable one, otherwise the built-in name. */
        private fun modelName(model: CloudModel): String = model.name(remote = Firebase.remoteConfig.getString(model.rawValue))

        suspend fun setUp(context: Context, permission: CloudPermission): Setup {
            var cloud: FirebaseAI? = null
            if (FirebaseApp.getApps(context).isNotEmpty()) {
                // Debug builds prove themselves with a debug token, printed once in the log to be registered
                // in the Firebase console. Release builds use Play Integrity.
                Firebase.appCheck.installAppCheckProviderFactory(
                    if (BuildConfig.DEBUG) DebugAppCheckProviderFactory.getInstance() else PlayIntegrityAppCheckProviderFactory.getInstance())
                cloud = Firebase.ai(backend = GenerativeBackend.googleAI())
                refreshModelNames()
            }
            val device = runCatching { Generation.getClient() }.getOrNull()
            val status = device?.let { runCatching { it.checkStatus() }.getOrNull() } ?: FeatureStatus.UNAVAILABLE
            val ready = status == FeatureStatus.AVAILABLE
            val engine = if (cloud != null || ready) PhoneAIEngine(cloud, device, ready, permission) else null
            val canDownload = device != null && (status == FeatureStatus.DOWNLOADABLE || status == FeatureStatus.DOWNLOADING)
            val download = if (engine == null && canDownload) ModelDownload { onProgress ->
                var failure: Throwable? = null
                var total = 0L
                device.download().collect { step ->
                    when (step) {
                        is DownloadStatus.DownloadStarted -> total = step.bytesToDownload
                        is DownloadStatus.DownloadProgress -> if (total > 0) onProgress(step.totalBytesDownloaded.toFloat() / total)
                        is DownloadStatus.DownloadFailed -> failure = step.e
                        else -> Unit
                    }
                }
                failure?.let { throw it }
                if (device.checkStatus() != FeatureStatus.AVAILABLE) throw AIUnavailable()
                PhoneAIEngine(null, device, true, permission)
            } else null
            return Setup(engine, download)
        }
    }

    /** Remote Config can turn the whole-market scan off. Without Firebase there is nothing to ask, so it stays on. */
    override val offersWholeMarketScan: Boolean
        get() = cloud == null || Firebase.remoteConfig.getBoolean(DealScanning.wholeMarketSwitch)

    override suspend fun answer(prompt: String, instructions: String, route: AIRoute): AIAnswer {
        // Firebase AI Logic decides by itself when to go to the cloud, so it only runs both models once the
        // cloud is allowed. Until then the phone's model is asked directly, and the cloud only after a yes.
        if (cloud != null && permission.isAllowed == true) return hybrid(cloud, prompt, instructions, route)
        val device = device.takeIf { hasDeviceModel }
        return AIRouting.answer(
            route = route,
            device = device?.let { { onDevice(it, prompt, instructions) } },
            cloud = cloud?.let { { hybrid(it, prompt, instructions, route, cloudOnly = true).text } },
            mayUseCloud = { permission.request() },
        )
    }

    private suspend fun onDevice(device: GenerativeModel, prompt: String, instructions: String): String {
        // A new request each time: these are one-off questions, and history would eat the small context.
        val request = if (Feature.SYSTEM_PROMPT in device.getAvailableFeatures()) {
            generateContentRequest(SystemInstruction(instructions), TextPart(prompt)) { temperature = 0.2f; maxOutputTokens = MAX_ANSWER_TOKENS }
        } else {
            generateContentRequest(TextPart("$instructions\n\n$prompt")) { temperature = 0.2f; maxOutputTokens = MAX_ANSWER_TOKENS }
        }
        return device.generateContent(request).candidates.firstOrNull()?.text ?: throw AIUnavailable()
    }

    /** Firebase AI Logic runs both models itself and falls back for us, or asks only the cloud. */
    @OptIn(PublicPreviewAPI::class)
    private suspend fun hybrid(ai: FirebaseAI, prompt: String, instructions: String, route: AIRoute, cloudOnly: Boolean = false): AIAnswer {
        val model = ai.generativeModel(
            modelName = modelName(if (route == AIRoute.CloudFirst) CloudModel.Planning else CloudModel.Quick),
            // The planning model thinks before it answers. On its default setting a brief took about 28
            // seconds; on low about 10, with picks just as good.
            generationConfig = generationConfig {
                temperature = 0.2f
                if (route == AIRoute.CloudFirst) thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            },
            systemInstruction = content { text(instructions) },
            onDeviceConfig = OnDeviceConfig(
                mode = when {
                    cloudOnly -> InferenceMode.ONLY_IN_CLOUD
                    route == AIRoute.DeviceFirst -> InferenceMode.PREFER_ON_DEVICE
                    else -> InferenceMode.PREFER_IN_CLOUD
                },
                maxOutputTokens = MAX_ANSWER_TOKENS, temperature = 0.2f),
        )
        val response = model.generateContent(prompt)
        val text = response.text ?: throw AIUnavailable()
        return AIAnswer(text, if (response.inferenceSource == InferenceSource.ON_DEVICE) AISource.Device else AISource.Cloud)
    }
}

/**
 * The one-time download of the phone's own model. It is several gigabytes, shared between apps and kept by
 * Android, so the app asks before starting it.
 */
class ModelDownload(private val fetch: suspend (onProgress: (Float) -> Unit) -> AIEngine) {
    var isRunning: Boolean by mutableStateOf(false)
        private set
    /** From 0 to 1, or null before the size is known. */
    var progress: Float? by mutableStateOf(null)
        private set
    var problem: String? by mutableStateOf(null)
        private set

    /** Downloads the model and returns the engine that uses it, or null if it didn't finish. */
    suspend fun run(): AIEngine? {
        if (isRunning) return null
        isRunning = true
        problem = null
        return try {
            fetch { progress = it }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "The download didn't finish. Check your connection and free space, then try again."
            null
        } finally {
            isRunning = false
        }
    }
}

/**
 * Stands in for the models when a debug build is started with `--ez fakeAI true`, to check the screens without
 * a model or a Firebase project. Answers are fixed.
 */
class ScriptedAIEngine : AIEngine {
    override val hasDeviceModel: Boolean = true

    override suspend fun answer(prompt: String, instructions: String, route: AIRoute): AIAnswer {
        delay(900)
        if (instructions == AskSearch.instructions) {
            return AIAnswer("""{"kind": "Armor > Cloth", "name": null, "minLevel": null, "maxLevel": null}""", AISource.Device)
        }
        if (instructions == ItemInsight.instructions) {
            val reasons = prompt.lines().filter { it.startsWith("- ") }.joinToString(" ") { it.drop(2) }
            return AIAnswer("The reasons are in: $reasons", AISource.Device)
        }
        // The brief: pick the first few ids offered in the prompt.
        val picks = prompt.lines().filter { it.startsWith("id ") }.mapNotNull { it.drop(3).takeWhile(Char::isDigit).toIntOrNull() }.take(4)
            .joinToString(",") { """{"id": $it, "why": "Good profit for the money, and it fits your budget."}""" }
        return AIAnswer("""{"summary": "Start with the safest picks and keep some gold back. Together these should earn well for the budget without much risk.", "take": "The steepest discounts here are on gear that a vendor would buy back for much of its cost.", "picks": [$picks]}""", AISource.Cloud)
    }
}
