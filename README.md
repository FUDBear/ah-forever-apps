# Auction House Forever

![Auction House Forever: live auction house prices and a hybrid AI trading assistant on iPhone, Android and the web](docs/images/banner.jpg)

A trading companion for players of WoW Forever: live auction house prices, price history and an AI assistant
that finds what is worth buying tonight. It runs as a website, an iPhone app and an Android app, and its AI
is hybrid on all three: the device's own model answers when it can, and Gemini in the cloud answers when it
can't, both through Firebase AI Logic.

- **Try it:** https://auctionhouseforever.com (also at https://forever-ah-scout.web.app). Free, no account.
- **Licence:** Apache 2.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
- Built between November 18 and 30, 2026 for the #BuildHybridAI hackathon.

This repository holds the three apps: everything that runs on a person's device. There are no API keys in
it. The apps read prices from the live service, and each reads its Firebase settings from a file you supply
(see [Running it](#running-it)).

> **Why the price service isn't here:** it runs on the owner's own Blizzard API key, and sharing it would go
> against Blizzard's Developer API Terms of Use. To run the whole thing yourself, get your own key and follow
> [Running your own copy](docs/SELF-HOSTING.md).

Not affiliated with or endorsed by Blizzard Entertainment.

![The same app on iPhone, the web and Android, each answering on its own device model](docs/images/platforms.jpg)

## Why it exists

The auction house is where a player's gold is made or lost, and the game shows it one search at a time, with
no history. Knowing whether a price is good means remembering last week's, and finding a bargain means
paging through tens of thousands of listings. The usual answer is a desktop add-on and a spreadsheet.

Auction House Forever does that work on a phone:

- **Prices and history** for all 36 auction houses in four regions, refreshed every 30 minutes.
- **Deals, vendor flips, rare finds and resets**: listings under their usual price, items a vendor buys back
  for more than they cost, and markets small enough to buy out and relist.
- **Price alerts** that reach the phone when an item crosses a price.
- **Gold farms** with a gold-per-hour estimate at today's prices, and **Professions**, which shows what each
  profession can craft and what is left after buying the materials.
- **An assistant** that takes a request in plain words, explains a price, scans a market for the best buys and
  plans an evening's trading around a budget.

![The toolkit: Deal scan, Market brief, Ask in plain words, Price read, Farms, Professions, Vendor flips, Reset candidates, Rare finds and Writs](docs/images/toolkit.jpg)

## How it uses Firebase AI Logic

![Hybrid AI through Firebase AI Logic: the device model first for short private jobs, Gemini in the cloud for the heavy ones](docs/images/hybrid-ai.jpg)

Every AI answer goes through Firebase AI Logic's hybrid inference. Each feature names the model it would
rather have, and the other one is its fallback:

| Feature | What the model does | Asked first | Fallback |
| --- | --- | --- | --- |
| Ask in plain words | Turns "cheap cloth chest for level 20" into a category for the search | On device | Cloud |
| Price read | Explains in two sentences why now is a good or bad time to buy an item | On device | Cloud |
| Deal scan, one category | Ranks the items selling under their usual price and says why | On device | Cloud |
| Deal scan, whole market | The same across every category | Cloud | On device |
| Market brief | Fits a few dozen opportunities to a gold budget and writes the plan | Cloud | On device |

Short jobs go to the device first because they are private, free and work offline. The two jobs that weigh
a lot of market data go to the cloud first because a small model loses track of them.

| Platform | On-device model | How it is called | Code |
| --- | --- | --- | --- |
| Web (Chrome) | Gemini Nano | `getGenerativeModel(ai, { mode: InferenceMode.PREFER_ON_DEVICE })`, or `PREFER_IN_CLOUD` | [public/ai.js](public/ai.js) |
| Android | Gemini Nano | `Firebase.ai(...).generativeModel(..., onDeviceConfig = OnDeviceConfig(mode = InferenceMode.PREFER_ON_DEVICE))` | [PhoneAIEngine.kt](android/app/src/main/java/com/tms/ahforever/app/PhoneAIEngine.kt) |
| iPhone | Apple Foundation Models | `HybridModel(primary:secondary:)` of `FirebaseAI.SystemLanguageModel` and `geminiModel` on iOS 26; `LanguageModelSession(model: ai.geminiLanguageModel(name:))` from iOS 27 | [FirebaseAIEngine.swift](ios/AHForever/App/FirebaseAIEngine.swift) |

Four rules shape how the models are used:

1. **The app does the arithmetic.** Prices, discounts, profit and the budget are worked out in code. The
   model picks a category, ranks a short list and writes sentences. Small models are good at that and bad at
   leaving numbers alone.
2. **Answers are checked.** A sentence that states a figure the app didn't give the model is dropped, and a
   reply the app can't read is asked again with the other model first. The checks are plain code with tests:
   [public/ai-core.js](public/ai-core.js), [MarketAI.swift](ios/AHForever/Data/MarketAI.swift) and
   [MarketAI.kt](android/app/src/main/java/com/tms/ahforever/data/MarketAI.kt).
3. **Every answer says where it ran**: "On this device" or "In the cloud".
4. **The phone apps ask before the cloud.** Nothing typed leaves the phone until the person says it may, and
   Settings has a switch to change the answer. Until then the phone's own model is asked directly.

### Other Firebase products the apps use

| Product | What it does here |
| --- | --- |
| App Check | Enforced on AI Logic. reCAPTCHA Enterprise on the web, App Attest on iPhone, Play Integrity on Android, debug tokens in development. |
| Remote Config | Holds the two Gemini model names (`ai_quick_model`, `ai_planning_model`) and the switch for the whole-market scan (`ai_whole_market_scan`), so a model can be swapped without a new version. |
| Firestore | Holds the farm list as one document (`content/farms`), so farms can be added or switched off without a new version. |
| Hosting | Serves the website, the farm pictures and the recipe list. |

## What is in the repository

| Folder | What it is |
| --- | --- |
| `public/` | The web app |
| `ios/` | The iPhone app (SwiftUI, iOS 26 and up) |
| `android/` | The Android app (Kotlin and Jetpack Compose), built to match the iPhone app. See [android/README.md](android/README.md) |
| `design/assets/` | The art kit both phone apps pack in |
| `AppIcon.icon/` | The app icon, as made in Icon Composer |
| `data/` | The farm list and the drop table behind its gold-per-hour estimate, as the tests read them |
| `tools/` | Test cases the three apps share |
| `docs/` | [Running your own copy](docs/SELF-HOSTING.md) and the [data formats](docs/DATA.md) |

The three apps read the same public JSON and follow the same rules. The logic that checks AI answers exists
once per platform and must stay in step: `ios/AHForever/Data/MarketAI.swift`,
`android/app/src/main/java/com/tms/ahforever/data/MarketAI.kt` and `public/ai-core.js`. The same goes for the
Professions tool's sums: `ios/AHForever/Data/Crafts.swift`, `android/app/src/main/java/com/tms/ahforever/data/Crafts.kt`
and `public/crafts.js`, which share one set of test cases (`tools/crafts.test.mjs`).

**Not here:** the price service. Scheduled Cloud Functions fetch every auction house each 30 minutes and
publish the JSON the apps read at `https://forever-ah-scout.web.app/data/`. It runs on the owner's Blizzard
API key, which lives only in that service's secret storage, and sharing it would go against Blizzard's
Developer API Terms of Use. [Running your own copy](docs/SELF-HOSTING.md) explains how to set up your own,
and [DATA.md](docs/DATA.md) describes every file the apps read.

## Running it

The quickest way to see it working is the live site. To see an answer come from the device, open it in a
Chrome that has the built-in Gemini Nano model; the answer is then marked "On this device".

Each app needs Firebase settings for the AI. They are not in the repository:

| App | File you supply | Where it goes |
| --- | --- | --- |
| Website | Your web app's settings, filled into the placeholders | `public/firebase-config.json` |
| iPhone | `GoogleService-Info.plist` for the bundle ID `com.tms.ahforever` | `ios/AHForever/Resources/` |
| Android | `google-services.json` for the package `com.tms.ahforever` | `android/app/` |

In your Firebase project, turn on AI Logic (Gemini Developer API), App Check and Remote Config. Without a
settings file the phone apps still build and run, answering with the phone's own model only.

### The website

It is a folder of static files. Serve `public/` with any web server, for example:

```bash
python3 -m http.server 5055 --directory public
```

Then open http://localhost:5055. Add `?fakeai` to the address to see the AI screens with fixed answers and no
model. Two things to know about a copy on your own computer:

- **Prices.** The page reads prices from `data/` on the site it is served from, so a local copy has none.
  Host it behind a server that passes `/data/` on to `https://forever-ah-scout.web.app/data/` to see them.
- **Farms and cloud answers** need your Firebase settings in `public/firebase-config.json`. With the
  placeholders the Farms page says the list didn't load, and everything else works.
- **App Check.** If you set `appCheckSiteKey` (a reCAPTCHA Enterprise site key), `localhost` needs its
  App Check debug token registered: the browser console prints it. On-device answers need neither.

### The iPhone app

You need Xcode 27 or newer.

```bash
open ios/AHForever.xcodeproj
```

Run the `AHForever` scheme. After adding `GoogleService-Info.plist`, regenerate the project with
[XcodeGen](https://github.com/yonaskolb/XcodeGen) (`xcodegen generate` in `ios/`) so it is packed in. A
debug build prints an App Check debug token in Xcode's console; register it in the Firebase console to get
cloud answers.

Apple's on-device model needs a phone with Apple Intelligence. The simulator has none, so there every answer
comes from the cloud.

### The Android app

You need JDK 17 or newer and the Android SDK, with `sdk.dir` in `android/local.properties`. From `android/`:

```bash
./gradlew :app:assembleDebug
```

Gemini Nano needs a phone that supports it; the emulator has none. [android/README.md](android/README.md)
has the rest, including the debug switches.

## Tests

```bash
node --test tools/*.test.mjs
```

The iPhone app's tests run from Xcode (the `AHForever` scheme), and the Android app's with
`./gradlew :app:testDebugUnitTest` from `android/`.

## Data and credits

- **Prices, item names and item pictures** come from Blizzard's developer API and image servers, under
  Blizzard's Developer API Terms of Use. The apps never hold the API key: the price service does the fetching.
- **Drop chances and recipes** are from the open [cmangos Classic database](https://github.com/cmangos/classic-db)
  (GPL-3.0). The two files built from it keep that licence; see [NOTICE](NOTICE).
- **Farm spots** were put together by hand from a community gold guide and community videos (places,
  creatures and item names only), with spawn areas checked on Wowhead. `data/farms.json` says which is which.
- **Artwork** was generated for this project.
- **Typeface:** Cinzel, under the SIL Open Font License.

## About Tower Mountain Studios

<a href="https://towermountainstudios.com/"><img src="docs/tower-mountain-studios-logo.svg" alt="Tower Mountain Studios logo" width="120"></a>

Auction House Forever is made by [Tower Mountain Studios](https://towermountainstudios.com/), a custom AI
software agency in Spokane, Washington. The studio designs and builds AI software and tools for businesses
across the Inland Northwest and beyond, from strategy to shipped systems: on-device and cloud AI, mobile apps
and the services behind them, like this one.

- **Website:** [towermountainstudios.com](https://towermountainstudios.com/)
- **Contact:** hello@towermountainstudios.com
