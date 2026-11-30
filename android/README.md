# Auction House Forever for Android

The Android app, built to match the iPhone app in `ios/`: the same screens, the same data and the same rules.
Kotlin and Jetpack Compose, Android 8 (API 26) and up. Home-screen name "AH Forever", package `com.tms.ahforever`.

| Folder | What it is |
| --- | --- |
| `app/src/main/java/com/tms/ahforever/data/` | Prices, filters, lists, alerts and the AI checks. Plain Kotlin, a line-for-line port of `ios/AHForever/Data/`, and it must stay in step with it and with `public/ai-core.js`. |
| `app/src/main/java/com/tms/ahforever/design/` | The look: colours, panels, ribbon, buttons, tab bar, coins, item rows, chart. |
| `app/src/main/java/com/tms/ahforever/screens/` | One file per group of screens, named like the iPhone app's. |
| `app/src/main/java/com/tms/ahforever/app/` | The app's state, navigation, notifications, membership and the AI engine. |
| `app/src/test/` | The iPhone app's data tests, ported. They read the same fixtures in `ios/AHForeverTests/Fixtures`. |

Nothing is copied into this folder that already lives elsewhere in the repo. The art kit (`design/assets`) is packed
into the app from where it is on every build. Farms and their pictures are not packed in: the app downloads the farm
list from Firestore (`FirestoreFarmSource`) and each picture once from the website (`FarmArt`). The tests read
`data/farms.json` where it lives. The Professions tool's recipe list is downloaded the same way, from the website's
`recipes.json` (`WebRecipeSource`, kept in `RecipeCache`); its tests read `public/recipes.json`.

## Build and run

You need a JDK (17 or newer) and the Android SDK, with `sdk.dir` in `android/local.properties`.

```bash
./gradlew :app:assembleDebug
```

```bash
./gradlew :app:testDebugUnitTest
```

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Switches for checking the app

Debug builds read these from the launch command. A release build ignores them.

```bash
adb shell am start -n com.tms.ahforever/.MainActivity --ez fakeAI true --ez fakeStore true
```

| Switch | What it does |
| --- | --- |
| `--ez fakeAI true` | Fixed answers in place of the AI models, to see the Ask, price read and Market brief screens. |
| `--ez fakeStore true` | A stand-in store for the no-ads membership that charges nothing. |
| `--ez sampleDeals true` | Labelled sample rows while the live deals list is empty. |
| `--ez slowData true` | No saved copies and a few seconds' wait on every load, to see the loading placeholders. |
| `--es dataBaseURL http://127.0.0.1:8765/data/` | Reads another copy of the data (use `adb reverse tcp:8765 tcp:8765` for one on this computer). |

## What still needs an account

- **AI in the cloud.** The app answers with Gemini Nano on phones that have it. For Gemini in the cloud, enable
  AI Logic in the Firebase console, register an Android app with the package `com.tms.ahforever`, and put its
  `google-services.json` in `android/app/` (it is git-ignored). The app then runs both through Firebase AI Logic.
- **The no-ads membership.** Create a subscription in the Play Console with the product id
  `com.tms.ahforever.noads.yearly` and one yearly base plan. Until then the store reports it as unavailable.
- **Releasing.** A release build needs your own signing key, which is never in this repo. `./release.sh` builds
  the signed app bundle for Google Play: it asks for the upload key's password, makes the key on its first run
  (`~/.android/ahforever-upload.jks`), and leaves the bundle in `app/build/outputs/bundle/release/`. Raise
  `versionCode` in `app/build.gradle.kts` first; Google Play takes each number once.
