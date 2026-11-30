# Running your own copy

The three apps in this repository read their prices from a price service. That service is not included:
it runs on the owner's own Blizzard API key, and sharing it would go against Blizzard's Developer API Terms
of Use. To run your own copy end to end, you set up your own key, your own Firebase project and your own
price service. This page walks through it.

## 1. Get your own Blizzard API key

1. Sign in at https://develop.battle.net with a Battle.net account.
2. Open **API Access** and create a client. Any name and redirect address will do; the service only uses
   the client-credentials flow.
3. Keep the **client ID** and **client secret** somewhere private. Never put them in the apps or in a
   repository: anything shipped in an app can be read out of it.
4. Read the Developer API Terms of Use. Among other things they limit how long data may be kept (30 days),
   ask you to name Blizzard as the data source without implying endorsement, and rule out paid features
   built on the API.

## 2. Create a Firebase project

1. Create a project at https://console.firebase.google.com and upgrade it to the Blaze plan (scheduled
   functions need it).
2. Turn on **AI Logic** with the Gemini Developer API, **App Check**, **Remote Config**, **Firestore**,
   **Cloud Storage**, **Hosting** and **Cloud Functions**.
3. Register a web app, an iOS app (`com.tms.ahforever`, or your own bundle ID) and an Android app
   (`com.tms.ahforever`, or your own package), and put their settings where the README's
   [Running it](../README.md#running-it) section says.
4. Store your Blizzard client ID and secret in **Secret Manager** (for example as `BLIZZARD_CLIENT_ID` and
   `BLIZZARD_CLIENT_SECRET`), so only your service can read them.

## 3. Build a price service

Write a scheduled job (a Cloud Function on a 30-minute schedule works well) that:

1. **Gets a token:** `POST https://oauth.battle.net/token` with `grant_type=client_credentials`, using your
   client ID and secret.
2. **Fetches each auction house** you want to show, with `Authorization: Bearer <token>`:
   - `GET https://us.api.blizzard.com/data/wow/ruleset/{ruleset}/auctions/{house}?namespace=dynamic-forever-us&locale=en_US`
     for gear and other items priced per stack;
   - the same path with `/commodities` added, for items priced per unit.

   Use the region's host and namespace for EU, KR and TW (`eu.api.blizzard.com` and `dynamic-forever-eu`,
   and so on).
3. **Looks up items it hasn't seen** with `/data/wow/item/{id}` and their pictures with
   `/data/wow/media/item/{id}`, in the `static-forever-{region}` namespace.
4. **Works out each item's price** from the listings: the cheapest, a typical price and how many are up,
   and adds them to a running price history.
5. **Writes JSON files** in the shapes described in [DATA.md](DATA.md): `houses.json`, `items.json`, and
   for each house `current.json` and the `hist/` files. Put them in Cloud Storage or Hosting under `data/`.

Keep history to 30 days to stay inside the terms. Stay under Blizzard's limit of 36,000 calls an hour; a
house only changes about once an hour, so check the `Last-Modified` header and skip a house that hasn't
changed.

## 4. Point the apps at your service

| App | Where the address is |
| --- | --- |
| Website | Reads `data/` from the site it is served from. Serve your files there, or pass `/data/` on to your service. |
| iPhone | `liveBaseURL` and `liveRecipesURL` in `ios/AHForever/Data/DataLoader.swift` |
| Android | `liveBaseURL` and `liveRecipesURL` in `android/app/src/main/java/com/tms/ahforever/data/DataLoader.kt` |

The recipe list (`public/recipes.json`) is a plain file, so publish it with your website and point
`liveRecipesURL` at it.

## 5. The farm list and the AI settings

- **Farms:** store `data/farms.json` and `data/farm-drops.json` in Firestore as one document,
  `content/farms`, with the fields `farms`, `drops`, `active` (a map of farm id to `true` or `false`) and
  `version`. Allow anyone to read that one document and nobody to write it from an app.
- **Remote Config:** add `ai_quick_model` and `ai_planning_model` (Gemini model names) and
  `ai_whole_market_scan` (true or false). The apps fall back to their built-in values without them.
- **App Check:** register a reCAPTCHA Enterprise key for the website (as `appCheckSiteKey` in
  `public/firebase-config.json`), App Attest for iPhone and Play Integrity for Android, and enforce App
  Check on AI Logic. While developing, register each device's debug token instead.
