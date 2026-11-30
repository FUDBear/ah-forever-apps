// The models behind the AI features, reached through Firebase AI Logic's hybrid inference: the browser's own
// built-in model when it has one (Gemini Nano in Chrome), and Gemini in the cloud otherwise. Each is the
// other's fallback. What is asked and how answers are checked lives in ai-core.js; this file only talks to
// the models. Nothing here loads until someone uses an AI feature.
const SDK = "https://www.gstatic.com/firebasejs/13.4.0/";
/// The cloud models, by job. These are the names built into the page; Firebase Remote Config can replace them
/// ("ai_quick_model", "ai_planning_model" in remoteconfig.template.json), so a model can be swapped without
/// shipping a new version.
const MODELS = {
  /// Quick and cheap: reading a search request, or two sentences about one item.
  ai_quick_model: "gemini-3.5-flash-lite",
  /// Weighs a few dozen opportunities against a budget.
  ai_planning_model: "gemini-3.8-flash",
};
/// Whether the Deal scan offers the whole market. Remote Config can turn it off ("ai_whole_market_scan").
const WHOLE_MARKET_SCAN = "ai_whole_market_scan";
/// A remote name is used only if it looks like a Gemini model; anything else keeps the built-in one.
const MODEL_NAME = /^gemini-[a-z0-9.-]+$/;
/// Whether Gemini in the cloud is switched on. The Firebase project has AI Logic enabled with the Gemini
/// Developer API, and App Check enforced on it. Set this to false and only browsers with a built-in model get
/// the AI features, every answer is worked out on the device, and nothing typed leaves it.
const CLOUD = true;

const TEXT = [{ type: "text", languages: ["en"] }];
const builtIn = () => globalThis.LanguageModel;

/// "available", "downloadable", "downloading" or "unavailable": the browser's built-in model.
export async function deviceState() {
  try { return (await builtIn()?.availability({ expectedInputs: TEXT, expectedOutputs: TEXT })) || "unavailable"; } catch { return "unavailable"; }
}

let firebase;
/// Loads the Firebase SDK and this project's settings, once.
function loadFirebase() {
  firebase ||= (async () => {
    const [{ initializeApp, getApps, getApp }, aiSdk, remote, config] = await Promise.all([
      import(`${SDK}firebase-app.js`), import(`${SDK}firebase-ai.js`), CLOUD ? import(`${SDK}firebase-remote-config.js`) : null,
      fetch("firebase-config.json").then((r) => { if (!r.ok) throw new Error("No Firebase settings"); return r.json(); }),
    ]);
    // The farm list may have started Firebase already; there is one app either way.
    const app = getApps().length ? getApp() : initializeApp(config);
    // App Check proves requests come from this site. It needs a reCAPTCHA Enterprise site key in
    // firebase-config.json ("appCheckSiteKey"); on localhost it uses a debug token printed in the console,
    // to be registered in the Firebase console.
    if (CLOUD && config.appCheckSiteKey) {
      const { initializeAppCheck, ReCaptchaEnterpriseProvider } = await import(`${SDK}firebase-app-check.js`);
      if (["localhost", "127.0.0.1"].includes(location.hostname)) self.FIREBASE_APPCHECK_DEBUG_TOKEN = true;
      initializeAppCheck(app, { provider: new ReCaptchaEnterpriseProvider(config.appCheckSiteKey), isTokenAutoRefreshEnabled: true });
    }
    return { ...aiSdk, ai: aiSdk.getAI(app, { backend: new aiSdk.GoogleAIBackend() }), ...(CLOUD ? await remoteSettings(app, remote) : BUILT_IN) };
  })();
  firebase.catch(() => { firebase = null; });   // a failed load can be tried again
  return firebase;
}

/// What the page uses when Remote Config can't be asked.
const BUILT_IN = { models: MODELS, wholeMarketScan: true };

/// The settings Remote Config holds: the model names, replaced where it has a usable value, and whether the
/// Deal scan offers the whole market. A fetch that fails or takes too long leaves the last values fetched, or
/// the built-in ones on a first visit.
async function remoteSettings(app, { getRemoteConfig, fetchAndActivate, getValue }) {
  try {
    const config = getRemoteConfig(app);
    config.settings.minimumFetchIntervalMillis = 60 * 60 * 1000;   // ask at most once an hour
    config.settings.fetchTimeoutMillis = 4000;
    config.defaultConfig = { ...MODELS, [WHOLE_MARKET_SCAN]: true };
    await fetchAndActivate(config).catch(() => {});
    const models = Object.fromEntries(Object.keys(MODELS).map((key) => {
      const name = getValue(config, key).asString().trim();
      return [key, MODEL_NAME.test(name) ? name : MODELS[key]];
    }));
    return { models, wholeMarketScan: getValue(config, WHOLE_MARKET_SCAN).asBoolean() };
  } catch {
    return BUILT_IN;
  }
}

const engine = {
  /// Whether the Deal scan should offer the whole market: yes, unless Remote Config has turned it off.
  async offersWholeMarketScan() {
    return (await loadFirebase()).wholeMarketScan;
  },
  /// Whether the browser has to fetch its built-in model before anything can be answered. The model is
  /// several gigabytes, so the page asks first and calls `download` on a yes. With the cloud on this is never
  /// needed: answers come from there, and from the device only once its model is already in place.
  async needsDownload() {
    return !CLOUD && ["downloadable", "downloading"].includes(await deviceState());
  },
  /// Has the browser fetch its model, reporting progress from 0 to 1. Must follow a click.
  async download(onProgress) {
    const { ai, getGenerativeModel, InferenceMode } = await loadFirebase();
    const model = getGenerativeModel(ai, { mode: InferenceMode.ONLY_ON_DEVICE, onDeviceParams: { createOptions: { expectedInputs: TEXT, expectedOutputs: TEXT } } });
    await model.initializeDeviceModel(onProgress);
    if ((await deviceState()) !== "available") throw new Error("The model didn't finish downloading.");
  },
  /// Answers a prompt. `route` is "deviceFirst" for short private jobs and "cloudFirst" for ones that weigh a
  /// lot of market data. Resolves to { text, source }, where source is "device" or "cloud".
  async answer(prompt, instructions, route) {
    const { ai, models, getGenerativeModel, InferenceMode, InferenceSource } = await loadFirebase();
    const mode = !CLOUD ? InferenceMode.ONLY_ON_DEVICE : route === "deviceFirst" ? InferenceMode.PREFER_ON_DEVICE : InferenceMode.PREFER_IN_CLOUD;
    const model = getGenerativeModel(ai, {
      mode,
      // The planning model thinks before it answers. On its default setting a brief took about 28 seconds;
      // on "LOW" about 10, with picks just as good.
      inCloudParams: route === "cloudFirst"
        ? { model: models.ai_planning_model, systemInstruction: instructions, generationConfig: { temperature: 0.2, thinkingConfig: { thinkingLevel: "LOW" } } }
        : { model: models.ai_quick_model, systemInstruction: instructions, generationConfig: { temperature: 0.2 } },
      // A new session each time: these are one-off questions, and history would eat the small context.
      onDeviceParams: { createOptions: { expectedInputs: TEXT, expectedOutputs: TEXT,
        initialPrompts: [{ role: "system", content: [{ type: "text", value: instructions }] }] } },
    });
    const { response } = await model.generateContent(prompt);
    return { text: response.text(), source: response.inferenceSource === InferenceSource.ON_DEVICE ? "device" : "cloud" };
  },
};

/// Stands in for the models when a page on this computer is opened with "?fakeai", to check the screens
/// without a model. Answers are fixed.
const scripted = {
  // "?fakeai=download" also acts out the one-time model download.
  needed: new URLSearchParams(location.search).get("fakeai") === "download",
  async needsDownload() { return scripted.needed; },
  async offersWholeMarketScan() { return true; },
  async download(onProgress) {
    for (let step = 1; step <= 10; step++) { await new Promise((done) => setTimeout(done, 200)); onProgress(step / 10); }
    scripted.needed = false;
  },
  async answer(prompt, instructions, route) {
    await new Promise((done) => setTimeout(done, 900));
    if (instructions.startsWith("You turn a player's request")) return { text: '{"kind": "Armor > Cloth", "name": null, "minLevel": null, "maxLevel": null}', source: "device" };
    if (instructions.startsWith("You help a player")) {
      return { text: `The reasons are in: ${prompt.split("\n").filter((l) => l.startsWith("- ")).map((l) => l.slice(2)).join(" ")}`, source: "device" };
    }
    const picks = prompt.split("\n").filter((l) => l.startsWith("id ")).slice(0, 4).map((l) => `{"id": ${parseInt(l.slice(3), 10)}, "why": "Good profit for the money, and it fits your budget."}`);
    return { text: `{"summary": "Start with the safest picks and keep some gold back. Together these should earn well for the budget without much risk.", "take": "The steepest discounts here are on gear that a vendor would buy back for much of its cost.", "picks": [${picks.join(",")}]}`, source: route === "cloudFirst" ? "cloud" : "device" };
  },
};

/// The engine to use, or null when there is nothing to answer with: no built-in model and the cloud not on.
export async function aiEngine() {
  const local = ["localhost", "127.0.0.1"].includes(location.hostname);
  if (local && new URLSearchParams(location.search).has("fakeai")) return scripted;
  return CLOUD || (await deviceState()) !== "unavailable" ? engine : null;
}
