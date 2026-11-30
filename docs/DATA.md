# Data the apps read

A Cloud Function (`functions/`, `updateAuctionHouse`) fetches the Auction House from Blizzard's Game Data API
every 30 minutes, skips the work when Blizzard has no new snapshot (they refresh about hourly), and writes JSON
to Cloud Storage. Firebase Hosting serves those files publicly:

```
https://forever-ah-scout.web.app/data/houses.json      ~3 KB   the houses (see "Houses" below)
https://forever-ah-scout.web.app/data/current.json     ~1 MB   everything for the list screens
https://forever-ah-scout.web.app/data/items.json       ~450 KB item names and static info
https://forever-ah-scout.web.app/data/hist/{0..63}.json ~7 KB  price history, sharded by itemId % 64
https://forever-ah-scout.web.app/data/vol/{0..63}.json         volume history (sold, expired, listed), same sharding
```

Responses carry `Cache-Control: public, max-age=60, s-maxage=300`. No key or login is needed to read them.
The Blizzard API key lives only in Firebase Secret Manager; client apps never need it.

All prices are in **copper** (1g = 10,000c, 1s = 100c).

## Houses

WoW Forever runs in all four of the regions Blizzard's Game Data API covers: US (Americas & Oceania), EU,
KR and TW. Each region has its own auction houses and prices. In each region every ruleset has one auction
market, split into Alliance, Horde and the neutral Blackwater house. The house IDs are the same in every
region; the region in the request (`{region}.api.blizzard.com`, namespace `dynamic-forever-{region}`) picks
whose house you get. Blizzard's API ignores the ruleset in the request path; the house ID alone decides the
market, and the API doesn't say which ruleset a house belongs to. `functions/config.json` records that
mapping. As of 2026-11-19 none of it is confirmed:

| Market | Alliance | Horde | Blackwater | Basis | Regions |
|---|---|---|---|---|---|
| PvP | 110 | 113 | 116 | an EU price tool's label; this project's original assumption | all |
| Normal | 111 | 114 | 117 | the other large market, by elimination | all |
| Roleplay market 1 | 119 | 120 | 121 | Roleplay or Roleplay PvP, unknown which | US, EU |
| Roleplay market 2 | 123 | 124 | 125 | the other one | US, EU |

That makes 12 houses each in US and EU and 6 each in KR and TW (KR and TW have no listings in 119–125).
Houses 112, 115 and 118 are empty everywhere and not built. To confirm a market, compare a common item's
lowest price in game with `data/<key>/current.json`, then set `confirmed` (and fix the names) in `config.json`.

House keys: US houses keep their plain keys (`normal-horde`); other regions put the region in front
(`eu-normal-horde`, `kr-pvp-blackwater`). Item data (`items.json`) is shared: it's the same game everywhere.

```
data/houses.json                     the regions and houses (see below)
data/items.json                      item names and static info, shared by every house
data/<key>/current.json              one house, same format as below (key e.g. "normal-horde", "eu-normal-horde")
data/<key>/hist/{0..63}.json         that house's price history
data/<key>/vol/{0..63}.json          that house's volume history
data/current.json, data/hist/*.json, data/vol/*.json  still the legacy house (US pvp-alliance), for old copies of the web app
```

```jsonc
// houses.json
{ "region": "us",                    // the home region, whose houses have plain keys
  "regions":  [{ "key": "eu", "name": "Europe", "short": "EU" }, ...],
  "rulesets": [{ "key": "pvp", "name": "PvP", "confirmed": false }, ...],
  "houses":   [{ "key": "eu-pvp-horde", "region": "eu", "ruleset": "pvp", "faction": "Horde", "house": 113,
                 "label": "PvP · Horde", "confirmed": false, "updated": ..., "listings": ... }, ...] }
```

A house without `region` (older servers) is a US house. `label` leaves the region out; show it alongside.

`meta` in a house's `current.json` adds `key`, `faction`, `region` and `regionName`, and `ruleset` is now the ruleset's name (it was the
number 1 before). Apps should accept either.

## current.json

```jsonc
{
  "meta": {
    "updated": 1795037104000,   // ms: time of Blizzard's snapshot (show "updated N min ago" from this)
    "built": 1795038186056,     // ms: when the function wrote the file
    "label": "PvP · Alliance", "region": "us", "ruleset": 1, "house": 110,
    "listings": 188259, "units": 1909815, "itemCount": 6730,
    "snapshots": 2,             // hourly snapshots recorded so far; deals need 3+
    "historyStart": 498620,     // hour index (ms / 3,600,000) of the first snapshot
    "shards": 64
  },
  "items": { "<itemId>": [min, market, quantity, listingCount, usual|null] },
  "deals": [ { "id", "min", "usual", "qty", "cheap": [[unitPrice, quantity], ...] } ],
  "flips": [ { "id", "min", "sell", "units", "cost", "profit", "qty" } ],
  "resets": [ { "id", "min", "usual", "sell", "qty", "units", "cost", "profit", "floor" } ],
  "rare":  [ { "id", "min", "qty", "q", "why" } ],
  "writs": [ { "id", "item", "count", "name", "tier", "rep", "prof", "npc", "zone",
               "writPrice", "writQty", "itemPrice"|null, "itemQty", "bop", "total"|null } ]
}
```

- `items[id]`: `min` lowest unit price, `market` a volume-weighted price near the bottom of the book,
  `usual` what the item really sells for: the median unit price of its sales over the last 14 days
  (one vote per sale, however many units it moved). Asking prices never count, so a listing nobody
  buys can't make cheap ones look like deals. Null until the item has 3 sales seen in at least 2
  snapshots; items that don't sell have no usual price and never show as deals.
- `deals`: candidates only. The app filters them with the user's settings; see "Deal maths" below.
  `cheap` is the cheapest listings, ascending by unit price.
- `flips`: buy on the AH, sell to a vendor. `sell` is the vendor price each; `units`/`cost`/`profit` cover every
  listing under the vendor price.
- `resets`: materials (Trade Goods and Reagents) cheap enough to buy up and relist, resetting the market. An
  item is in when its cheapest listing is at most 3× the vendor price `sell` and its `usual` price is at least
  1.3× that. `units`/`cost` are every unit listed under 0.8 × usual (counted over all listings, not just the
  cheapest few), `profit` = units × usual × 0.95 − cost, and `floor` = units × sell, what a vendor would pay
  for them if they don't sell. `qty` is all units listed. Older servers leave `resets` out.
- `rare`: `q` is quality (0 poor … 5 legendary), `why` is a ready-to-show reason ("Recipe, only 2 up").
- `writs`: Craftsman's Writs. `id` is the writ item, `item` the item it asks for (`count` of them), `tier` is
  `J`/`E`/`A` (Journeyman/Expert/Artisan), `prof` may be comma-separated, `bop` means the asked-for item can't be
  bought, `total` = writ + items (null when the item isn't listed). Sort by `total / rep`.

## items.json

```jsonc
{ "<itemId>": [name, quality, classId, subclassId, vendorSell, iconFileId, requiredLevel, itemLevel, inventoryType, bindType|null] }
```

- Quality colours: 0 `#9d9d9d`, 1 `#ffffff`, 2 `#1eff00`, 3 `#0070dd`, 4 `#a335ee`, 5 `#ff8000`.
- Class ids: 0 Consumable, 1 Container, 2 Weapon, 3 Gem, 4 Armor, 5 Reagent, 6 Projectile, 7 Trade Goods,
  9 Recipe, 11 Quiver, 12 Quest, 13 Key, 15 Miscellaneous.
- `bindType` 1 = binds when picked up.
- Icon image: `https://render.worldofwarcraft.com/forever-us/icons/56/{iconFileId}.jpg` (fallback id 134400).
  Load icons from that URL at runtime; don't bundle them.
- Item page: `https://www.wowhead.com/forever/item={itemId}`.

## hist/{n}.json (n = itemId % 64)

```jsonc
{ "<itemId>": {
    "h": [[hour, min, market, quantity], ...],     // hourly, last 72 hours; time = hour * 3,600,000 ms
    "d": [[day,  min, avgMarket, maxQuantity], ...] // daily, the last 30 days; time = day * 86,400,000 ms
} }
```

Chart ranges in the apps: "3 days" = `h`, "30 days" = `d`. The server publishes no more than 30 days of
daily points (`PUBLISH_DAYS` in `functions/analyze.mjs`). Its own longer history, and the archive of every
fetch, stay under `state/` and `archive/` in the bucket, which are never served.

## vol/{n}.json (n = itemId % 64)

Kept apart from `hist/` so price charts stay small. Not published at the moment: no app reads it, and it
doubles the files written on every update, so `publishVolume` in `functions/config.json` is off. While it
is off these paths answer 404.

```jsonc
{ "<itemId>": {
    "v":  [[hour, quantity, sold, expired, unclear, listed, soldValue, cancelled], ...],  // hourly, last 72 hours
    "dv": [[day, sold, expired, unclear, listed, snapshots, soldValue, cancelled], ...]   // daily totals, the last 30 days
} }
```

All counts are units, not listings. The server follows every listing from one snapshot to the next by
its auction ID:

- `sold`: the listing disappeared while it still had time left, or a commodity listing's quantity went
  down. A seller cancelling at a fair price looks the same, so this is still an upper bound on real sales.
- `cancelled`: the listing disappeared early while one of the same item at under two-thirds of its
  price stayed up. Buyers take the cheapest first, so it was taken down, not bought.
- `expired`: the listing disappeared after its time was up.
- `unclear`: it disappeared while it might have just run out. Blizzard's `time_left` buckets are coarse
  (under 30 min, 30 min–2 h, 2–12 h, 12–48 h); each snapshot that sees a listing narrows when it must
  end, so once listings have been watched for a few hours this is under a tenth of what disappears.
- `listed`: units in listings that weren't in the previous snapshot. An auction that disappears while an
  identical one (same item, units and price) appears is a relist and counts as neither.
- `soldValue`: copper paid for the `sold` units, so `soldValue / sold` is the average sale price.

Per snapshot, `quantity = previous quantity + listed − sold − expired − unclear − cancelled`.

`v` has a point for every snapshot while the item is listed, and keeps adding points with
`quantity` 0 for 72 hours after it sells out, so selling out shows as 0 and not as a gap. In the
item's first snapshot the four flows are `null` (nothing to compare with). `dv` adds up each day's
flows; `snapshots` says how many snapshots that day's totals cover. An item is missing until it has
volume data.

The permanent archive (`archive/<key>/prices/...`) stores the same flows per snapshot:
`[min, market, quantity, listings, sold, expired, unclear, listed, soldValue, cancelled]`, with `null`
prices for an item that sold out.

## Deal maths (ported from `public/app.js`)

Settings and defaults: `discount` 30 (%), `dealProfit` 1000 (copper), `flipProfit` 100 (copper). AH cut 5%.

```
limit  = usual × (1 − discount/100)
skip if min > limit
units, cost = walk `cheap` while unitPrice ≤ limit, summing quantity and unitPrice × quantity
profit = units × usual × 0.95 − cost
keep if profit ≥ dealProfit; show −round((1 − min/usual) × 100)%; sort by profit, highest first
```

Flips: keep `profit ≥ flipProfit`. Watch list: `[{id, price}]`, a "hit" when `items[id].min ≤ price`.

Money formatting: gold/silver/copper with coin icons; in short form drop copper once there is gold and drop
silver at 100g or more.

## Farms

`data/farms.json`: 105 farm spots in 44 zones (title, category, level, zone, faction, picture names, areas with
rough map percent coordinates and a confidence, mobs, item names, professions). Most come from a third-party
guide: use only names, numbers and locations from it, never its images or text. Farms marked
`"origin": "community video"` come from videos instead, on the same terms.

`data/farm-drops.json` is what one kill at a farm is worth on average (see `tools/farm-drops/`). The apps turn
it into a gold-per-hour estimate with the selected house's prices.

Neither file is packed into an app. `node tools/farms-publish/publish.mjs` sends both to Firestore, document
`content/farms`, with the guide's notes, page numbers and source line left out:

| Field | What it is |
| --- | --- |
| `farms` | `{"farms": [...]}` as JSON text |
| `drops` | the drop table as JSON text |
| `active` | farm id to `true`/`false`: the on/off switch. A farm with no switch is on |
| `artBase` | where the pictures are; website size at `<artBase><name>.webp`, phone size at `<artBase>app/<name>.webp` |
| `version`, `updated` | a counter and the time of the last publish |

The lists travel as text because Firestore can't hold a list inside a list, and the drop table and routes are
exactly that. The apps read the text with the same code that read the files.

## Recipes

`https://forever-ah-scout.web.app/recipes.json` (the file `public/recipes.json`, built by `tools/recipes/build.py`).
The Professions tool reads it; it changes only when the site is deployed, so apps keep a copy and ask again
at most every few hours.

```jsonc
{
  "version": 1,
  "source": "...",                                   // where the data comes from and its licence
  "professions": [ { "id": 171, "name": "Alchemy" } ],   // in the order to show them
  "recipes": [ {
    "id": 17635,              // the craft's spell id
    "prof": 171,              // profession id
    "skill": 300,             // skill needed to learn it
    "item": 13510,            // what it makes
    "makes": [1, 1],          // fewest and most made by one craft
    "mats": [[8846, 30], [13423, 10], [13468, 1], [8925, 1]],   // [itemId, count]
    "recipe": 13495,          // the recipe item that teaches it; left out when a trainer does
    "cooldown": 172800        // seconds between crafts; left out when there is none
  } ],
  "vendor": { "8925": 500 },  // copper for one, for materials a vendor always has in stock
  "names": { "13510": "Flask of the Titans" }   // every item above: `items.json` only knows items seen on sale
}
```

The sums (the same in `public/crafts.js`, `Crafts.swift` and `Crafts.kt`):

- A material costs the vendor's price when it is in `vendor`, the cheapest listing (`min`) when it is listed,
  the lower of the two when both. With neither, the recipe can't be priced.
- The finished item is counted at the price it can really be sold at, the same rule as the farm estimate:
  `min(min, usual)` when it has a usual price, `min` when it has none but at least 10 listings, otherwise no
  price at all.
- Income = that price × the average of `makes` × 0.95. Profit = income − materials. Margin = profit ÷ materials.
- Crafts with a `cooldown` are listed apart and never counted as "in profit" in a profession's summary.
- The recipe item's own price is shown but never counted.

Left out of the file: recipes no trainer or recipe item teaches, finished items that bind when picked up
(they can't be sold), and enchantments (they aren't items).

