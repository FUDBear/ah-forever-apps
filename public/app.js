// Forever AH Scout: the web app. Reads the files the builder writes to /data and shows one auction house's
// deals, with the tools (farms, vendor flips, reset candidates, rare finds, writ costs), search and a
// watch list. Everything runs in the browser. Laid out like the iPhone app: Auctions, Tools and Settings.
import { aiEngine } from "./ai.js";
import { cooldownText, craft, professionCrafts, professionSummaries } from "./crafts.js";
import { fetchFarms, keptFarms } from "./farms.js";
import { ACTION_TITLE, SCAN_ALL, SCAN_SCOPES, Unreadable, VERDICT_TITLE, ask, askSummary, explainRead, nameChecker, opportunities, priceRead,
  runFilter, runScan, scanCandidates, scanNotes, scanScopes, writeBrief } from "./ai-core.js";

const AH_CUT = 0.05;
const FIRST = 20, PAGE = 80;
const ICON_URL = (id) => `https://render.worldofwarcraft.com/forever-us/icons/56/${id || 134400}.jpg`;
const WOWHEAD = (id) => `https://www.wowhead.com/forever/item=${id}`;
const CLASS = { 0: "Consumable", 1: "Container", 2: "Weapon", 3: "Gem", 4: "Armor", 5: "Reagent", 6: "Projectile",
  7: "Trade Goods", 9: "Recipe", 11: "Quiver", 12: "Quest", 13: "Key", 15: "Miscellaneous", 16: "Glyph" };
const QNAME = ["Poor", "Common", "Uncommon", "Rare", "Epic", "Legendary", "Artifact", "Heirloom"];
const TIER = { J: "Journeyman", E: "Expert", A: "Artisan" };
const DEFAULTS = { discount: 30, dealProfit: 1000, flipProfit: 100 };
const UI_DEFAULTS = { prof: "ALL", hideBop: false, rareFilter: "all", flipSort: "profit", resetSort: "profit", farmGroup: "zone",
  craftSort: "profit", craftSkill: "300" };
const HOME_REGION = { key: "us", name: "Americas & Oceania", short: "US" };
// Blizzard's region for a country: Korea and Taiwan have their own; Europe, the Middle East, Africa and
// Russia play on EU; everyone else on US.
const EU_COUNTRIES = new Set(("AD AL AT BA BE BG BY CH CY CZ DE DK EE ES FI FO FR GB GG GI GR HR HU IE IM IS IT JE LI LT LU LV MC MD ME MK " +
  "MT NL NO PL PT RO RS RU SE SI SK SM UA VA XK AE BH EG IL IQ JO KW LB MA OM QA SA TN TR ZA").split(" "));

// A browser can keep the old page for a while and still fetch this script fresh. The old page has none of the
// elements this script draws into, so load the page again by its uncached name (twice at most).
if (!document.getElementById("top")) {
  let tries = 0;
  try { tries = Number(sessionStorage.getItem("ahs.reload")) || 0; sessionStorage.setItem("ahs.reload", tries + 1); } catch { tries = 2; }
  if (tries < 2) location.replace(`index.html?v=${Date.now()}${location.hash}`);
  throw new Error("This page is out of date. Reload it.");
}
try { sessionStorage.removeItem("ahs.reload"); } catch { /* private mode */ }

const $ = (sel, root = document) => root.querySelector(sel);
const top = $("#top"), view = $("#view"), sheet = $("#sheet"), picker = $("#picker"), info = $("#info"), notice = $("#notice");

// ---------- storage (never required: the app works without it) ----------
function load(key, fallback) {
  try { const v = localStorage.getItem(key); return v ? JSON.parse(v) : fallback; } catch { return fallback; }
}
function save(key, value) {
  try { localStorage.setItem(key, JSON.stringify(value)); } catch { /* private mode: keep it in memory */ }
}

const state = {
  houses: null,                   // houses.json, or null on a server that only builds one house
  house: load("ahs.house", null), // the chosen house's key
  cur: null, names: {}, farms: [],
  recipes: null, recipesFailed: false,   // recipes.json: what each profession makes, and from what
  loading: true, error: null, fetched: 0,
  route: { page: "auctions", arg: null },
  settings: { ...DEFAULTS, ...load("ahs.settings", {}) },
  watch: load("ahs.watch", []),
  ui: { ...UI_DEFAULTS, ...load("ahs.ui", {}) },
  shown: FIRST, query: "",
  hist: new Map(), loot: null,
  pickRegion: null,
  // The AI features: `ai` answers prompts, or is null when this browser has nothing to answer with, and the
  // features are then left out. `ask` is a request turned into a search; `read` is one item's price verdict
  // and its explanation; `brief` is the Market brief.
  ai: null,
  ask: null, asking: false, askError: null,
  read: null,
  brief: null, briefing: false, briefError: null, briefBudget: load("ahs.briefBudget", 500000),
  // The Deal scan: the last scan, and the part of the market picked for the next one.
  scan: null, scanning: false, scanError: null, scanScope: load("ahs.scanScope", "Armor"),
  // Whether the whole market is on offer, as last heard from Remote Config.
  scanAll: load("ahs.scanAll", true),
};

// ---------- formatting ----------
const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);

function money(c, { short = false } = {}) {
  if (c == null || !isFinite(c)) return `<span class="m">—</span>`;
  c = Math.round(c);
  const neg = c < 0; c = Math.abs(c);
  const g = Math.floor(c / 10000), s = Math.floor((c % 10000) / 100), k = c % 100;
  const parts = [];
  if (g) parts.push(`${g.toLocaleString()}<i class="g">g</i>`);
  if (s && !(short && g >= 100)) parts.push(`${s}<i class="s">s</i>`);
  if ((k && !(short && g)) || !parts.length) parts.push(`${k}<i class="c">c</i>`);
  return `<span class="m">${neg ? "−" : ""}${parts.join(" ")}</span>`;
}
/// "just now", "11 min ago", "1 hr 38 min ago", "7 hr ago", "4 days ago". Hours and days are whole ones already
/// passed, never rounded up: 98 minutes is "1 hr 38 min", not "2 hr". For the first few hours the minutes are
/// given too, since prices are about an hour apart.
function ago(ms) {
  const m = Math.round((Date.now() - ms) / 60000);
  if (m < 1) return "just now";
  if (m < 60) return `${m} min ago`;
  const h = Math.floor(m / 60), rest = m % 60;
  if (h < 6) return rest ? `${h} hr ${rest} min ago` : `${h} hr ago`;
  if (h < 48) return `${h} hr ago`;
  return `${Math.floor(h / 24)} days ago`;
}
const titleCase = (s) => s.toLowerCase().replace(/\b\w/g, (c) => c.toUpperCase());
const profName = (p) => p.split(",").map(titleCase).join(" / ");
const beforeBracket = (s) => String(s).split(" (")[0];

function item(id) {
  const n = state.names[id];
  return n ? { id, name: n[0], q: n[1], cls: n[2], sub: n[3], sell: n[4], icon: n[5], req: n[6], ilvl: n[7], inv: n[8], bind: n[9] }
    : { id, name: state.recipes?.names?.[id] || `Item #${id}`, q: 1, sell: 0, icon: null };   // only the recipe list names an item never seen on sale
}
function price(id) {
  const p = state.cur?.items?.[id];
  return p ? { min: p[0], mkt: p[1], qty: p[2], n: p[3], usual: p[4] } : null;
}
function iconImg(it, size = "") {
  return `<img class="icon q${it.q} ${size}" src="${ICON_URL(it.icon)}" alt="" loading="lazy" width="40" height="40"
    onerror="this.onerror=null;this.src='${ICON_URL(134400)}'">`;
}
function row(id, metaHtml, rightHtml, extra = "", title = null) {
  const it = item(id);
  const meta = [].concat(metaHtml).map((m) => `<span class="meta">${m}</span>`).join("");
  return `<li><button class="row" data-item="${id}">${iconImg(it)}
    <span class="mid"><span class="name q${it.q}">${esc(title ?? it.name)}${extra}</span>${meta}</span>
    <span class="right">${rightHtml}</span></button></li>`;
}
function list(rows, total) {
  if (!rows.length) return "";
  const left = total - state.shown;
  const more = left > 0 ? `<button class="btn plain more" data-more>Show more (${left.toLocaleString()} left)</button>` : "";
  return `<ul class="list">${rows.join("")}</ul>${more}`;
}
function empty(title, text) { return `<div class="empty"><b>${esc(title)}</b>${text}</div>`; }
function head(title, count, explain) {
  return `<div class="head"><h2>${esc(title)}</h2>${count != null ? `<span class="count">${count.toLocaleString()}</span>` : ""}</div>
    ${explain ? `<p class="explain">${explain}</p>` : ""}`;
}
// Grey shimmering rows that stand in for a list while the prices load.
function skeleton(n = 8) {
  return `<ul class="list skel" aria-hidden="true">${`<li class="row"><span class="sk sk-icon"></span>
    <span class="mid"><span class="sk sk-line"></span><span class="sk sk-line short"></span></span><span class="sk sk-pill"></span></li>`.repeat(n)}</ul>
    <p class="sr" role="status">Loading prices…</p>`;
}
const skBar = `<span class="sk sk-line short inline" aria-hidden="true"></span>`;

// ---------- houses ----------
const regionOf = (h) => h.region || state.houses?.region || HOME_REGION.key;
function regions() {
  const known = state.houses?.regions?.length ? state.houses.regions : [HOME_REGION];
  const used = new Set((state.houses?.houses || []).map(regionOf));
  const listed = known.filter((r) => used.has(r.key));
  return listed.length ? listed : [known[0]];
}
function selectedHouse() { return state.houses?.houses.find((h) => h.key === state.house) || null; }
/// "EU · PvP · Horde": the region leads everywhere but the home region.
function houseLabel(h) {
  const region = regionOf(h), home = state.houses?.region || HOME_REGION.key;
  if (region === home) return h.label;
  const short = regions().find((r) => r.key === region)?.short || region.toUpperCase();
  return `${short} · ${h.label}`;
}
function marketLabel() {
  const h = selectedHouse();
  if (h) return houseLabel(h);
  const m = state.cur?.meta;
  if (!m) return "Pick a market";
  return m.region && m.region !== "us" ? `${m.region.toUpperCase()} · ${m.label}` : m.label;
}
/// "alliance", "horde" or "neutral" (the Blackwater house), for the banner's color.
function faction() {
  const f = selectedHouse()?.faction || state.cur?.meta?.faction || (/Alliance|Horde|Blackwater/.exec(state.cur?.meta?.label || "") || [])[0];
  return f === "Alliance" ? "alliance" : f === "Horde" ? "horde" : f ? "neutral" : "";
}
function guessRegion() {
  let country = "";
  try { country = (new Intl.Locale(navigator.language).maximize().region || "").toUpperCase(); } catch { /* old browser */ }
  const guess = country === "KR" ? "kr" : ["TW", "HK", "MO"].includes(country) ? "tw" : EU_COUNTRIES.has(country) ? "eu" : "us";
  const keys = regions().map((r) => r.key);
  return keys.includes(guess) ? guess : keys[0];
}
const needsChoice = () => !!state.houses && !selectedHouse();

/// Rows for items the item list has a name for. An item it doesn't know shows as "Item #284282" with no
/// icon, which tells nobody what it is, so the lists leave those out. Until the item list has loaded,
/// nothing is left out. A watched item stays on the watch list either way.
function named(rows) {
  for (const _ in state.names) return rows.filter((r) => state.names[r.id]);
  return rows;
}

// ---------- deals: worked out here so the settings apply straight away ----------
function buyable(cheap, limit) {
  let units = 0, cost = 0;
  for (const [p, q] of cheap || []) { if (p > limit) break; units += q; cost += p * q; }
  return { units, cost };
}
function deals() {
  const { discount, dealProfit } = state.settings;
  const out = [];
  for (const d of named(state.cur.deals || [])) {
    const limit = d.usual * (1 - discount / 100);
    if (d.min > limit) continue;
    const { units, cost } = buyable(d.cheap, limit);
    if (!units) continue;
    const profit = units * d.usual * (1 - AH_CUT) - cost;
    if (profit < dealProfit) continue;
    out.push({ ...d, units, cost, profit, off: Math.round((1 - d.min / d.usual) * 100) });
  }
  return out.sort((a, b) => b.profit - a.profit);
}
function flips() {
  const sort = state.ui.flipSort;
  return named(state.cur.flips || []).filter((f) => f.profit >= state.settings.flipProfit)
    .sort(sort === "each" ? (a, b) => (b.sell - b.min) - (a.sell - a.min) : (a, b) => b.profit - a.profit);
}
// Materials near their vendor price that usually sell for more: buy them up, relist, and set the market.
function resets() {
  const sort = state.ui.resetSort;
  const risk = (r) => Math.max(r.cost - r.floor, 0) / Math.max(r.cost, 1);
  return named(state.cur.resets || []).filter((r) => r.profit >= state.settings.dealProfit)
    .sort(sort === "safest" ? (a, b) => risk(a) - risk(b) : sort === "cheapest" ? (a, b) => a.cost - b.cost : (a, b) => b.profit - a.profit);
}
function rares() {
  const f = state.ui.rareFilter;
  return named(state.cur.rare || []).filter((r) =>
    f === "all" || (f === "epic" && r.q >= 4) || (f === "recipe" && /Recipe/.test(r.why)) || (f === "new" && /First time|Back after/.test(r.why)))
    .sort((a, b) => b.q - a.q || a.qty - b.qty || b.min - a.min);
}
const professionsOf = (writs) => [...new Set(writs.flatMap((w) => w.prof.split(",")))].sort();
function hit(w) { const p = w.p ?? price(w.id); return !!p && p.min <= w.price; }

// ---------- farms ----------
const farmTitle = (f) => (f.title === f.title.toUpperCase() ? titleCase(f.title) : f.title);
const farmCategory = (f) => (f.category === f.category.toUpperCase() ? titleCase(f.category) : f.category);
const farmZone = (f) => beforeBracket(f.zone);
const farmLevel = (f) => f.level ?? f.suggestedLevel ?? null;
const farmProfessions = (f) => [...new Set((f.professions || []).map((p) => titleCase(beforeBracket(p).trim())))];
const farmFaction = (f) => (f.faction ? beforeBracket(f.faction) : "");
function farmMapLabel(f) {
  const mob = (f.mobs || []).find((m) => !m.inferred)?.name;
  if (!mob) return farmTitle(f);
  const plain = beforeBracket(mob).split(" lvl")[0];
  return plain.charAt(0).toUpperCase() + plain.slice(1);
}
/// Open to a player of `side` ("Alliance", "Horde" or null for the neutral house).
function farmSuits(f, side) {
  if (!f.faction || f.faction.startsWith("Both")) return true;
  if (!f.faction.startsWith("Alliance") && !f.faction.startsWith("Horde")) return false;
  return side ? f.faction.startsWith(side) : true;
}
// The farms that pay the most an hour at this house's prices, one per zone so the list isn't three spots in
// the same place. Only farms with a drop table can be ranked. Until the prices are in, "best" is a stand-in
// with no figures: raw-gold farms, highest level first. Rows are { farm, perHour } (perHour rounded as shown).
function bestFarms(count = 3) {
  const h = selectedHouse();
  const side = h ? (h.faction === "Alliance" || h.faction === "Horde" ? h.faction : null) : "Alliance";
  const zones = new Set();
  const onePerZone = (rows) => rows.filter(({ farm }) => !zones.has(farm.zone) && zones.add(farm.zone)).slice(0, count);
  const open = state.farms.map((farm, i) => ({ farm, i })).filter(({ farm }) => farmSuits(farm, side));
  if (state.cur && state.farmDrops) {
    const ranked = open.map((row) => ({ ...row, earn: farmEarnings(row.farm) })).filter((row) => row.earn)
      .sort((a, b) => b.earn.exact - a.earn.exact || a.i - b.i);
    if (ranked.length) return onePerZone(ranked).map(({ farm, earn }) => ({ farm, perHour: earn.perHour }));
  }
  return onePerZone(open.filter(({ farm }) => farm.category.startsWith("Raw Gold") && farm.level != null)
    .sort((a, b) => b.farm.level - a.farm.level || a.i - b.i)).map(({ farm }) => ({ farm, perHour: null }));
}
function farmSections(group) {
  const byLevel = (a, b) => (farmLevel(a) ?? Infinity) - (farmLevel(b) ?? Infinity) || farmTitle(a).localeCompare(farmTitle(b));
  const section = (title, farms) => ({ title, farms: farms.sort(byLevel) });
  const farms = state.farms;
  if (group === "level") {
    const bands = [["Level 1–19", 0, 19], ["Level 20–39", 20, 39], ["Level 40–49", 40, 49], ["Level 50–60", 50, Infinity]];
    const out = bands.map(([title, lo, hi]) => section(title, farms.filter((f) => farmLevel(f) != null && farmLevel(f) >= lo && farmLevel(f) <= hi)));
    out.push(section("Any level", farms.filter((f) => farmLevel(f) == null)));
    return out.filter((s) => s.farms.length);
  }
  if (group === "profession") {
    const names = [...new Set(farms.flatMap(farmProfessions))].sort();
    const out = names.map((n) => section(n, farms.filter((f) => farmProfessions(f).includes(n))));
    const none = farms.filter((f) => !farmProfessions(f).length);
    if (none.length) out.push(section("No profession needed", none));
    return out;
  }
  const zones = new Map();
  for (const f of farms) zones.set(farmZone(f), [...(zones.get(farmZone(f)) || []), f]);
  return [...zones].map(([title, list]) => section(title, list)).sort((a, b) => a.title.localeCompare(b.title));
}
// Finds auction items by exact name. When several items share a name, the listed one wins.
function lootIndex() {
  if (state.loot) return state.loot;
  const ids = new Map();
  const qty = (id) => state.cur?.items?.[id]?.[2] || 0;
  for (const [id, n] of Object.entries(state.names)) {
    const key = n[0].toLowerCase(), current = ids.get(key);
    if (current == null || qty(id) > qty(current) || (qty(id) === qty(current) && Number(id) < Number(current))) ids.set(key, id);
  }
  return (state.loot = ids);
}
// Turns a farm's loot names into rows. Handles "cloth (Linen Cloth)" and "Wool Cloth / Silk Cloth";
// general entries such as "grey items" stay as plain rows with no price.
function farmLoot(farm) {
  const index = lootIndex(), rows = [], seen = new Set();
  const named = (name) => index.get(name.trim().toLowerCase()) ?? null;
  const resolve = (name) => {
    const exact = named(name);
    if (exact != null) return exact;
    const m = /^(.*?)\(([^)]*)\)/.exec(name);
    return m ? named(m[2]) ?? named(m[1]) : null;
  };
  const tidy = (name) => { const plain = beforeBracket(name).trim(); return plain.charAt(0).toUpperCase() + plain.slice(1); };
  const add = (name, id, vendor) => {
    if (id != null) { if (seen.has(id)) return; seen.add(id); }
    rows.push({ name: tidy(name), id, vendor });
  };
  for (const entry of farm.items || []) {
    const whole = resolve(entry.name);
    if (whole != null) { add(entry.name, whole, entry.vendor); continue; }
    const parts = entry.name.split(" / "), found = parts.map(resolve);
    if (found.some((id) => id != null)) parts.forEach((part, i) => add(part, found[i], entry.vendor));
    else add(entry.name, null, entry.vendor);
  }
  return rows;
}
// The farm's spots as lines for its "Where" list: rough coordinates, when a spot has any, and the guide's words.
// Coordinates are the zone's own 0 to 100 map coordinates, as the game shows them, and all are approximate.
const coordsText = (p) => `${Math.round(p.x)}, ${Math.round(p.y)}`;
function farmPlaces(farm) {
  return (farm.areas || []).map((a) => {
    // One entry says the guide had no map for it, which means nothing to a reader here.
    const desc = (a.desc || "").replace(", no map", "").trim();
    const coords = a.x != null && a.y != null ? coordsText(a) : null;
    const guess = a.confidence === "guess";
    return { desc, label: coords ? `Around ${coords}${guess ? " (a guess)" : ""}` : null };
  }).filter((p) => p.desc || p.label);
}
// The picture of what a farm hunts, shown on the farm's page, in public/art. Only the three farms listed as
// the best ones have one; the art is original, not the game's.
const FARM_ART = { "silithus-p75": "mob-scorpion", "eastern-plaguelands-p74": "mob-bat", "un-goro-crater-p73": "mob-raptor" };
// The wide picture behind a farm's row in a list (what the farm hunts, close up) and the picture of the land it
// is in, across the top of its page. Each farm names its own pictures (`rowArt`, `zoneArt`) in the farm list
// from Firestore, and a farm whose picture hasn't been made names none. They are .webp files in public/art,
// described in sections 9 and 10 of design/codex-asset-prompts.md. Farms that hunt the same kind of creature,
// or share a zone, share a picture.
const artName = (name) => (/^[a-z0-9-]+$/.test(name || "") ? name : null);
const farmRowArtName = (farm) => artName(farm.rowArt);
// The picture removes itself if its file fails to load, and the row then looks as it did.
const farmRowArt = (farm) => farmRowArtName(farm)
  ? `<img class="rowart" src="art/${farmRowArtName(farm)}.webp" alt="" loading="lazy" onerror="this.parentNode.classList.remove('banner');this.remove()">` : "";
const farmZoneArt = (farm) => (artName(farm.zoneArt) ? `<img class="zoneart" src="art/${artName(farm.zoneArt)}.webp" alt="" onerror="this.remove()">` : "");
// A short explanation of a farm in the app's own words, built from its category and its first named mob.
// Nothing here is the guide's text.
const FARM_LEADS = [
  ["gathering route", "A gathering route: follow the path below and pick up every node on the way."],
  ["fishing", "A fishing spot."],
  ["dungeon", "A dungeon farm: clear the mobs named below, then reset and go again."],
  ["vendor pattern", "A recipe that a vendor here sells in limited supply. Buy it and resell it on the auction house."],
];
// What a farm pays out, by the words in its category: the words that bring a line in, the words that keep it
// out, and the line.
const FARM_GETS = [
  [["raw gold", "vendor trash"], [], "coin and loot that sells straight to a vendor"],
  [["felcloth"], [], "felcloth, a high-level tailoring cloth"],
  [["cloth"], ["felcloth"], "cloth to sell on the auction house"],
  [["green", "boe"], [], "green items to sell or disenchant"],
  [["skinning"], [], "leather from skinning the kills"],
  [["mining"], [], "ore from the veins nearby"],
  [["herbalism"], [], "herbs"],
  [["essence"], [], "elemental essences for high-level crafting"],
  [["pearl"], [], "pearls, a crafting material that sells on the auction house"],
  [["material", "mats"], ["pearl"], "crafting materials that sell on the auction house"],
  [["quest item"], [], "quest items that other players buy"],
  [["pet"], [], "a rare companion pet"],
  [["formula", "recipe"], [], "a rare recipe that sells for a lot"],
];
function farmPurpose(farm) {
  const category = farm.category.toLowerCase(), has = (w) => category.includes(w), out = [];
  const lead = FARM_LEADS.find(([w]) => has(w));
  if (lead) out.push(lead[1]);
  else if ((farm.mobs || []).some((m) => !m.inferred)) out.push(`Target: ${farmMapLabel(farm)}.`);
  const got = FARM_GETS.filter(([any, none]) => any.some(has) && !none.some(has)).map((g) => g[2]);
  if (got.length) out.push(`What you get: ${got.length === 1 ? got[0] : `${got.slice(0, -1).join(", ")} and ${got.at(-1)}`}.`);
  return out;
}
// A farm's gold per hour: an estimate from average drops (farm-drops.json, from the open cmangos Classic
// database), a fixed kill pace and today's prices. A drop sells on the auction house, less the house's cut,
// when that beats the vendor. Recipes are jackpots: the dearest one is reported apart and never averaged in.
const AUCTION_KEEP = 0.95;
// What a drop can be expected to sell for on the auction house, or null when the listings don't show it sells
// at all: one seller asking 2g for a bat's ear would otherwise put that farm at the top. With sales on record
// it's the cheapest listing, held to what the item usually sold for; with none, it takes LISTINGS_TO_TRUST listings.
const LISTINGS_TO_TRUST = 10;
function sellPrice(p) {
  if (!p) return null;
  if (p.usual != null) return Math.min(p.min, p.usual);
  return p.n >= LISTINGS_TO_TRUST ? p.min : null;
}
function farmEarnings(farm) {
  const file = state.farmDrops, d = file?.farms?.[farm.id];
  if (!d) return null;
  const worth = (list) => (list || []).reduce((sum, [id, per, vendor]) => sum + per * Math.max(vendor, (sellPrice(price(id)) ?? 0) * AUCTION_KEEP), 0);
  const skins = farmProfessions(farm).includes("Skinning");
  const perKill = d.coin + d.rest + worth(d.drops) + (skins ? (d.skinRest || 0) + worth(d.skin) : 0);
  const perHour = perKill * file.killsPerHour;
  // A recipe is quoted at its listing: there may only ever be one for sale.
  const rare = (d.rare || []).map(([id, chance]) => ({ id, oneIn: Math.round(1 / chance), price: price(id)?.min }))
    .filter((r) => r.price >= 50000).sort((a, b) => b.price - a.price)[0] || null; // under 5g isn't worth a line of its own
  // Whole gold from 1g up, so the figure doesn't look more exact than it is.
  return { perHour: perHour >= 10000 ? Math.round(perHour / 10000) * 10000 : Math.round(perHour / 100) * 100, exact: perHour, skins, kills: file.killsPerHour, rare };
}
// ---------- professions: what each can make, and what is left after the materials (sums in crafts.js) ----------
// Worked out once for each set of prices: the Tools page and the Professions page both ask.
let craftMemo = { cur: null, book: null, list: [] };
function craftSummaries() {
  if (craftMemo.cur !== state.cur || craftMemo.book !== state.recipes) {
    craftMemo = { cur: state.cur, book: state.recipes, list: professionSummaries(state.recipes, price, sellPrice) };
  }
  return craftMemo.list;
}
const craftsInProfit = () => craftSummaries().reduce((n, p) => n + p.inProfit, 0);
const plusMoney = (c) => `${c >= 0 ? "+" : ""}${money(c, { short: true })}`;   // money() writes the minus itself
const percent = (m) => `${m >= 0 ? "+" : "−"}${Math.abs(Math.round(m * 100)).toLocaleString()}%`;
const madeText = (made) => (made === 1 ? "" : ` × ${+made.toFixed(1)}`);
function craftRow(c) {
  const it = item(c.recipe.item);
  const every = c.recipe.cooldown ? [`<span class="meta">Once every ${cooldownText(c.recipe.cooldown)}</span>`] : [];
  return `<li><a class="row" href="#craft/${c.recipe.id}">${iconImg(it)}
    <span class="mid"><span class="name q${it.q}">${esc(it.name)}</span>
      <span class="meta">Skill ${c.recipe.skill} · materials ${money(c.cost, { short: true })}</span>
      <span class="meta">Sells for ${money(c.sellEach, { short: true })}${madeText(c.made)}</span>${every.join("")}</span>
    <span class="right"><span class="big ${c.profit >= 0 ? "good" : "bad"}">${plusMoney(c.profit)}</span>${c.margin == null ? ""
      : `<span class="badge ${c.margin >= 0 ? "up" : "down"}">${percent(c.margin)}</span>`}</span></a></li>`;
}
// Until the recipe list has arrived or failed, its pages show the grey loading rows.
const noRecipes = () => (state.recipesFailed ? empty("No recipes yet", "The recipe list didn't load. Check your connection and reload.") : skeleton());

// Gathering routes as lists of coordinates to walk in order. Some routes in the data are empty.
function farmRouteLines(farm) {
  return Object.entries(farm.route || {}).filter(([, pts]) => pts.length > 1).sort(([a], [b]) => (a < b ? -1 : 1))
    .map(([name, pts]) => ({ title: `${titleCase(name.split("_")[0])} route`, path: pts.map(coordsText).join(" → ") }));
}

// ---------- pages ----------
const GLYPH = {
  map: `<path d="M9 4 3 6.5v13.5l6-2.5 6 2.5 6-2.5V4l-6 2.5zM9 4v13.5M15 6.5V20"/>`,
  hammer: `<path d="m14 7-9.300 9.300a1.700 1.700 0 0 0 0 2.400l.600.600a1.700 1.700 0 0 0 2.400 0L17 10M11.500 6.500l3-3h4l2 2v4l-3 3z"/>`,
  coin: `<circle cx="12" cy="12" r="8.5"/><path d="M14.8 9.2c-.5-.9-1.5-1.4-2.8-1.4-1.6 0-2.8.8-2.8 2s1 1.8 2.8 2.1 2.9.9 2.9 2.2-1.2 2.1-2.9 2.1c-1.400 0-2.500-.6-3-1.600M12 6v12"/>`,
  cycle: `<path d="M19.500 12a7.500 7.500 0 0 1-13.300 4.800M4.500 12a7.500 7.500 0 0 1 13.300-4.800M17.500 3.500l.4 3.900-3.900.4M6.500 20.500l-.4-3.900 3.900-.4"/>`,
  sparkle: `<path d="M10 3.500c.6 4 2.500 5.900 6.500 6.500-4 .6-5.900 2.500-6.500 6.500-.6-4-2.500-5.900-6.500-6.500 4-.6 5.900-2.500 6.500-6.500ZM18 14.500c.3 2 1.200 2.900 3.200 3.200-2 .3-2.900 1.200-3.200 3.200-.3-2-1.200-2.900-3.200-3.200 2-.3 2.900-1.200 3.200-3.200Z"/>`,
  scroll: `<path d="M7 4.500h10.500a2 2 0 0 1 2 2V8h-3M7 4.500a2 2 0 0 0-2 2v11a2 2 0 0 0 2 2h9.500a2 2 0 0 0 2-2V8M7 4.500a2 2 0 0 1 2 2V17M11.500 10h4M11.500 13.500h4"/>`,
  bell: `<path d="M6 16.500V11a6 6 0 0 1 12 0v5.500l1.500 2h-15zM10 20.500a2.200 2.200 0 0 0 4 0"/>`,
  search: `<circle cx="10.500" cy="10.500" r="6"/><path d="m15 15 5 5"/>`,
  info: `<circle cx="12" cy="12" r="8.500"/><path d="M12 11v5.500M12 7.500v.5"/>`,
};
const glyph = (name) => `<svg class="glyph" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">${GLYPH[name]}</svg>`;

const PAGES = {
  auctions: {
    tab: "auctions",
    body() {
      const all = deals(), s = state.settings;
      const learning = (state.cur.meta.snapshots || 0) < 3;
      const intro = `Listings at least ${s.discount}% under the usual price, with ${money(s.dealProfit)} or more to make by reselling (after the 5% AH cut).`;
      if (!all.length) {
        return head("Under usual price", 0, intro) + (learning
          ? empty("Still learning prices", `Deals need a few hours of price history to know what's normal. ${state.cur.meta.snapshots || 0} of 3 hourly snapshots so far.`)
          : empty("No deals right now", "Nothing is far enough under its usual price. Try a smaller discount in Settings."));
      }
      const rows = all.slice(0, state.shown).map((d) => row(d.id,
        `${money(d.min)} vs usual ${money(d.usual, { short: true })} · ${d.units.toLocaleString()} to buy`,
        `<span class="big good">+${money(d.profit, { short: true })}</span><span class="badge new">−${d.off}%</span>`));
      return head("Under usual price", all.length, intro) + list(rows, all.length);
    },
    loading: () => head("Under usual price", null) + skeleton(),
  },

  tools: {
    tab: "tools", title: "Tools",
    loading: () => PAGES.tools.body(),
    body() {
      const cur = state.cur;
      const count = (n, noun) => (n == null ? skBar : `${n.toLocaleString()} ${noun}`);
      const link = (href, icon, title, detail) => `<li><a class="row link" href="#${href}">${glyph(icon)}
        <span class="mid"><span class="name">${title}</span><span class="meta">${detail}</span></span><span class="chev" aria-hidden="true">›</span></a></li>`;
      const best = bestFarms();
      // With gold on the right, the level moves under the zone.
      const bestHtml = best.length ? `<div class="head spaced"><h2>Best farms</h2></div><ul class="list">${best.map(({ farm: f, perHour }) =>
        `<li><a class="row link${farmRowArtName(f) ? " banner" : ""}" href="#farm/${esc(f.id)}">${farmRowArt(f)}
          <span class="mid"><span class="name">${esc(farmZone(f))}</span><span class="meta">${perHour != null && f.level != null ? `Level ${f.level}+ · ` : ""}${esc(farmTitle(f))}</span></span>
          ${perHour != null ? `<span class="right"><span class="big gold">${money(perHour, { short: true })}</span><span class="meta">an hour</span></span>`
            : f.level != null ? `<span class="right"><span class="big gold">${f.level}+</span><span class="meta">level</span></span>` : ""}</a></li>`).join("")}</ul>` : "";
      return `<ul class="list">
        ${state.ai ? link("scan", "search", "Deal scan", "The best deals in a category, weighed for you") : ""}
        ${state.ai ? link("brief", "sparkle", "Market brief", "A plan for tonight, fitted to your gold") : ""}
        ${link("farms", "map", "Farms", count(state.farms.length || null, "spots to farm"))}
        ${link("professions", "hammer", "Professions", state.recipesFailed ? "What each profession can make" : count(cur && state.recipes && craftsInProfit(), "crafts in profit"))}
        ${link("flips", "coin", "Vendor flips", count(cur && flips().length, "to flip"))}
        ${link("resets", "cycle", "Reset candidates", count(cur && resets().length, "to buy up and relist"))}
        ${link("rare", "sparkle", "Rare finds", count(cur && named(cur.rare || []).length, "listed"))}
        ${link("writs", "scroll", "Writs", count(cur && named(cur.writs || []).length, "on the market"))}
      </ul>${bestHtml}`;
    },
  },

  settings: {
    tab: "settings", title: "Settings",
    loading: () => PAGES.settings.body(),
    body() {
      const s = state.settings, m = state.cur?.meta;
      const market = state.houses
        ? `<h3>Auction house</h3>
          <button class="row link" data-pick><span class="mid"><span class="name">${esc(marketLabel())}</span>
            <span class="meta wrap">Prices, deals and your watch list follow the market you pick.</span></span><span class="chev" aria-hidden="true">›</span></button>` : "";
      const data = m ? `${esc(marketLabel())} Auction House. Snapshot from ${new Date(m.updated).toLocaleString()}:
        ${m.listings.toLocaleString()} listings, ${m.itemCount.toLocaleString()} items.
        ${m.snapshots || 0} hourly snapshot${m.snapshots === 1 ? "" : "s"} of history.` : "";
      return `${market}
        <h3>Deals and flips</h3>
        <form id="settingsForm" class="panel">
          <div class="field"><label for="sDiscount">Deal discount (%)</label>
            <input id="sDiscount" name="discount" type="number" min="5" max="90" step="1" value="${s.discount}">
            <small>How far under its usual price a listing must be.</small></div>
          <div class="field"><label for="sDeal">Smallest deal profit (gold)</label>
            <input id="sDeal" name="dealProfit" type="number" min="0" step="any" value="${s.dealProfit / 10000}">
            <small>What reselling must make after the 5% cut. Reset candidates use it too.</small></div>
          <div class="field"><label for="sFlip">Smallest vendor flip (gold)</label>
            <input id="sFlip" name="flipProfit" type="number" min="0" step="any" value="${s.flipProfit / 10000}"></div>
          <div class="actions"><button class="btn">Save</button><button type="button" class="btn plain" data-reset>Defaults</button>
            <span id="saved" class="note" role="status"></span></div>
        </form>
        <h3>Get the app</h3>
        <ul class="list">
          <li><a class="row link" href="https://apps.apple.com/us/app/id6836656223" target="_blank" rel="noopener"><span class="mid"><span class="name">App Store</span>
            <span class="meta wrap">For iPhone, with price alerts and Apple's on-device model</span></span><span class="chev" aria-hidden="true">↗</span></a></li>
          <li><a class="row link" href="https://play.google.com/store/apps/details?id=com.tms.ahforever" target="_blank" rel="noopener"><span class="mid"><span class="name">Google Play</span>
            <span class="meta wrap">For Android, with price alerts and Gemini Nano on the phone</span></span><span class="chev" aria-hidden="true">↗</span></a></li>
        </ul>
        <h3>Data</h3><p class="note">${data}</p>
        <h3>About</h3><p class="note">Prices come from Blizzard's Game Data API. Not affiliated with Blizzard Entertainment.</p>
        <p class="note"><a href="support.html">Support</a> · <a href="terms.html">Terms of Service</a> · <a href="privacy.html">Privacy Policy</a></p>`;
    },
  },

  search: {
    tab: "auctions", title: "Search", back: "auctions",
    loading: () => PAGES.search.body(),
    body() {
      const q = state.query.trim().toLowerCase(), askable = !!state.ai;
      const input = `<input id="q" class="search" type="search" placeholder="${askable ? "Search, or ask in plain words" : "Search items"}" autocomplete="off" value="${esc(state.query)}" aria-label="Search items">`;
      // With a model to ask, the sparkle turns what was typed into a search.
      const box = askable ? `<form id="askForm" class="askbox">${input}<button class="askbtn" aria-label="${state.asking ? "Working out what you're after" : "Ask in plain words"}"
        ${state.asking ? "disabled" : ""}>${state.asking ? `<span class="spin" aria-hidden="true"></span>` : glyph("sparkle")}</button></form>` : input;
      if (state.asking) return box + `<p class="note thinking" role="status">Working out what you're after…</p>`;
      if (state.ask) {
        const { question, filter, source } = state.ask;
        const hits = runFilter(filter, state.names, price);
        const rows = hits.slice(0, state.shown).map((h) => {
          const p = price(h.id), req = state.names[h.id][6];
          return row(h.id, `${req > 1 ? `Level ${req} · ` : ""}${p.qty.toLocaleString()} up`, `<span class="big">${money(p.min, { short: true })}</span>`);
        });
        return box + `<div class="asked panel"><div class="asked-top">${glyph("sparkle")}<b>“${esc(question)}”</b><button class="linkbtn" data-ask-clear>Clear</button></div>
          <p class="note">${esc(askSummary(filter))}</p>${sourceTag(source)}</div>`
          + head("Results", hits.length) + (rows.length ? list(rows, hits.length) : empty("No matches", "Nothing up for sale matches that."));
      }
      const failed = state.askError ? empty(state.askError[0], esc(state.askError[1])) : "";
      if (q.length < 2) {
        const examples = askable ? `<div class="head spaced"><h2>Ask in plain words</h2></div><ul class="list">${ASK_EXAMPLES.map((e) =>
          `<li><button class="row link" data-ask="${esc(e)}">${glyph("sparkle")}<span class="mid"><span class="name">${esc(e)}</span></span></button></li>`).join("")}</ul>
          <p class="note center">Type what you're after and press the sparkle. Short requests are read on this device when it can.</p>` : "";
        return box + failed + `<p class="note">Type at least two letters. Every item seen on the auction house is searchable, with its price history.</p>` + examples;
      }
      const hits = [];
      for (const [id, n] of Object.entries(state.names)) {
        const name = n[0].toLowerCase(), at = name.indexOf(q);
        if (at < 0) continue;
        hits.push({ id, rank: (at === 0 ? 0 : 2) + (price(id) ? 0 : 1), name });
      }
      hits.sort((a, b) => a.rank - b.rank || a.name.localeCompare(b.name));
      const rows = hits.slice(0, state.shown).map((h) => {
        const p = price(h.id);
        return row(h.id, p ? `${p.qty.toLocaleString()} up` : "Not listed right now",
          p ? `<span class="big">${money(p.min, { short: true })}</span>` : "");
      });
      // A sentence typed into the name box finds nothing by name; offer to read it as a request.
      const instead = askable && !rows.length && q.includes(" ") ? `<button class="btn wide" data-ask="${esc(state.query)}">${glyph("sparkle")}Ask for this instead</button>` : "";
      return box + failed + head("Results", hits.length) + (rows.length ? list(rows, hits.length) : empty("No matches", `Nothing called “${esc(state.query)}”.`)) + instead;
    },
  },

  brief: {
    tab: "tools", title: "Market Brief", back: "tools",
    about: ["About the brief", "A plan for one evening of trading, picked from this hour's deals, vendor flips and reset candidates to fit your gold. The assistant only chooses and explains; every number shown is worked out by the app. Prices move, so check a listing before you buy."],
    loading: () => PAGES.brief.body(),
    body() {
      const b = state.brief;
      const form = `<form id="briefForm" class="panel">
        <div class="field"><label for="bGold">Gold to spend</label>
          <input id="bGold" name="gold" inputmode="decimal" value="${+(state.briefBudget / 10000).toFixed(4)}">
          <small>The plan never spends more than this.</small></div>
        <div class="actions"><button class="btn" ${state.briefing || !state.cur ? "disabled" : ""}>${glyph("sparkle")}${b ? "Write it again" : "Write my brief"}</button></div>
      </form>`;
      if (state.briefing) return form + `<p class="note thinking" role="status">Weighing tonight's deals, flips and resets…</p>`;
      if (state.briefError) return form + empty("No brief this time", esc(state.briefError));
      if (!b) return form;
      const totals = [["Spend", money(b.cost)], ["Left over", money(b.budget - b.cost)], ["Could make", money(b.profit)]];
      const rows = b.picks.map((p) => row(p.id,
        [`<span class="gold">${ACTION_TITLE[p.action]}</span>`, `Buy ${p.units.toLocaleString()} for ${money(p.cost, { short: true })}`, ...(p.why ? [esc(p.why)] : [])],
        `<span class="big good">+${money(p.profit, { short: true })}</span>`));
      return form + `<div class="panel plan"><h3>Tonight's plan</h3><p class="body">${esc(b.summary)}</p>
        <div class="stats">${totals.map(([k, v]) => `<div class="stat"><span>${k}</span><b${k === "Could make" ? ` class="good"` : ""}>${v}</b></div>`).join("")}</div>
        <div class="readfoot">${sourceTag(b.source)}<span class="note">Prices move. Check before you buy.</span></div></div>` + list(rows, 0);
    },
  },

  scan: {
    tab: "tools", title: "Deal Scan", back: "tools",
    about: ["About the scan", "Looks through the items selling under their usual price in one category, or across the whole market, and picks the best to buy and resell. One category is weighed on this device when it can be; the whole market is weighed in the cloud. The assistant only ranks and explains; every number shown is worked out by the app. Prices move, so check a listing before you buy."],
    loading: () => PAGES.scan.body(),
    body() {
      const scan = state.scan;
      checkWholeMarket();
      const scopes = scanScopes(state.scanAll);
      const scope = scopes.includes(state.scanScope) ? state.scanScope : SCAN_SCOPES[1];
      const form = `<form id="scanForm" class="panel">
        <div class="field"><label for="scanScope">Where to look</label>
          <select id="scanScope" name="scope">${scopes.map((name) => `<option${name === scope ? " selected" : ""}>${esc(name)}</option>`).join("")}</select>
          <small>${scope === SCAN_ALL ? "The best few deals of every category, weighed together." : "The deals in this category, by the discount and profit set in Settings."}</small></div>
        <div class="actions"><button class="btn" ${state.scanning || !state.cur ? "disabled" : ""}>${glyph("search")}${scan ? "Scan again" : "Scan for deals"}</button></div>
      </form>`;
      if (state.scanning) return form + `<p class="note thinking" role="status">Weighing the deals ${scope === SCAN_ALL ? "across the market" : `in ${esc(scope)}`}…</p>`;
      if (state.scanError) return form + empty("No scan this time", esc(state.scanError));
      if (!scan) return form;
      const rows = scan.picks.map((p) => row(p.id,
        [`Buy ${p.units.toLocaleString()} for ${money(p.cost, { short: true })} · ${p.percentOff}% under usual`,
          `${p.listed.toLocaleString()} listed${scan.scope === SCAN_ALL ? ` · ${esc(p.category)}` : ""}`, ...(p.why ? [esc(p.why)] : [])],
        `<span class="big good">+${money(p.profit, { short: true })}</span>`));
      return form + `<div class="panel plan"><h3>${esc(scan.scope === SCAN_ALL ? "The market right now" : `${scan.scope} right now`)}</h3>
        ${[...scan.notes, scan.take].filter(Boolean).length ? `<p class="body">${esc([...scan.notes, scan.take].filter(Boolean).join(" "))}</p>` : ""}
        <div class="readfoot">${sourceTag(scan.source)}<span class="note">Prices move. Check before you buy.</span></div></div>` + list(rows, 0);
    },
  },

  watch: {
    tab: "auctions", title: "Watch List", back: "auctions",
    about: ["About the watch list", "Open any item and set a price. It lights up here when something is listed at or under it."],
    body() {
      if (!state.watch.length) return empty("Nothing watched yet", "Find an item in Search, open it, and set an alert price.");
      const rows = state.watch.map((w) => ({ ...w, p: price(w.id) }))
        .sort((a, b) => Number(hit(b)) - Number(hit(a)))
        .map((w) => row(w.id,
          `Alert at ${money(w.price)} · ${w.p ? `${w.p.qty.toLocaleString()} up` : "not listed"}`,
          w.p ? `<span class="big ${hit(w) ? "good" : ""}">${money(w.p.min, { short: true })}</span>` : "—",
          hit(w) ? ` <span class="badge hit">Buy</span>` : ""));
      return list(rows, 0);
    },
  },

  farms: {
    tab: "tools", title: "Farms", back: "tools",
    options: [{ name: "farmGroup", choices: () => [["zone", "By zone"], ["level", "By level"], ["profession", "By profession"]] }],
    loading: () => PAGES.farms.body(),
    body() {
      const group = state.ui.farmGroup;
      if (!state.farms.length) return empty("No farms yet", "The farm list didn't load. Check your connection and reload.");
      return farmSections(group).map((s) => `<section class="panel group"><h3>${esc(s.title)}</h3><ul class="list flat">${s.farms.map((f) => {
        const primary = group === "zone" ? farmTitle(f) : farmZone(f);
        // The first detail that doesn't just repeat the row's name.
        const candidates = group === "zone" ? [farmCategory(f), farmMapLabel(f)] : [farmTitle(f), farmCategory(f), farmMapLabel(f)];
        const parts = [candidates.find((c) => c.toLowerCase() !== primary.toLowerCase()), farmFaction(f)].filter(Boolean);
        const level = farmLevel(f);
        return `<li><a class="row link${farmRowArtName(f) ? " banner" : ""}" href="#farm/${esc(f.id)}">${farmRowArt(f)}<span class="mid"><span class="name">${esc(primary)}</span>
          <span class="meta">${esc(parts.join(" · "))}</span></span>
          <span class="right">${level != null ? `<span class="big gold" aria-label="Level ${level} and up">${level}+</span>` : ""}</span><span class="chev" aria-hidden="true">›</span></a></li>`;
      }).join("")}</ul></section>`).join("");
    },
  },

  farm: {
    tab: "tools", title: "Farm", back: "farms",
    loading: () => PAGES.farm.body(),
    body() {
      const farm = state.farms.find((f) => f.id === state.route.arg);
      if (!farm) return empty("Farm not found", "This farm is no longer in the list.");
      const level = farmLevel(farm);
      const summary = [farmZone(farm), level != null ? `Lvl ${level}+` : "", farmFaction(farm)].filter(Boolean);
      const profs = farmProfessions(farm);
      const places = farmPlaces(farm), routes = farmRouteLines(farm);
      const spot = (title, text) => `${title ? `<b class="coords">${esc(title)}</b>` : ""}${text ? `<span>${esc(text)}</span>` : ""}`;
      const loot = farmLoot(farm);
      const lootRows = loot.map((l) => {
        const vendor = l.vendor ? `Vendor ${money(l.vendor)}` : "";
        if (l.id == null) return `<li class="row plain"><span class="mid"><span class="name">${esc(l.name)}</span></span><span class="right meta">${vendor}</span></li>`;
        const p = price(l.id);
        return row(l.id, vendor || (p ? `${p.qty.toLocaleString()} up` : ""), p ? `<span class="big">${money(p.min, { short: true })}</span>`
          : state.cur ? `<span class="meta">Not listed</span>` : skBar);
      });
      // The picture hides itself if its file isn't there yet.
      // What the farm is and what it pays out, in a few plain sentences, ending with its best seller today.
      const best = loot.map((l) => ({ name: l.name, p: l.id == null ? null : price(l.id) })).filter((l) => l.p).sort((a, b) => b.p.min - a.p.min)[0];
      const purpose = farmPurpose(farm).map(esc)
        .concat(best ? [`Worth the most right now: ${esc(best.name)}, at ${money(best.p.min)} on the auction house.`] : []);
      const earn = state.cur ? farmEarnings(farm) : null;
      const earnHtml = earn ? `<h3>Gold per hour</h3><p class="body earn">About <span class="big">${money(earn.perHour, { short: true })}</span></p>
        <p class="note">An estimate: ${earn.kills} kills an hour at today's prices${earn.skins ? ", skinning included" : ""}. Your pace and luck will differ.</p>
        ${earn.rare ? `<p class="note bright">Not counted: ${esc(item(earn.rare.id).name)}, about 1 in ${earn.rare.oneIn} kills, ${money(earn.rare.price, { short: true })} on the auction house.</p>` : ""}` : "";
      const art = FARM_ART[farm.id] ? `<img class="farmart" src="art/${FARM_ART[farm.id]}.webp" alt="" width="120" height="120" onerror="this.remove()">` : "";
      return `${farmZoneArt(farm)}<div class="farmhead"><div><div class="head"><h2>${esc(farmTitle(farm))}</h2></div><p class="explain">${esc(summary.join(" · "))}</p></div>${art}</div>
        ${purpose.length ? `<h3>What it's for</h3><p class="body">${purpose.join(" ")}</p>` : ""}
        ${earnHtml}
        ${profs.length ? `<div class="chips">${profs.map((p) => `<span class="chip still">${esc(p)}</span>`).join("")}</div>` : ""}
        ${places.length || routes.length ? `<h3>Where</h3>` : ""}
        ${places.length ? `<ol class="where${places.length > 1 ? "" : " single"}">${places.map((p) => `<li>${spot(p.label, p.desc)}</li>`).join("")}</ol>` : ""}
        ${routes.length ? `<ul class="where single">${routes.map((r) => `<li>${spot(r.title, r.path)}</li>`).join("")}</ul>` : ""}
        ${places.some((p) => p.label) || routes.length ? `<p class="note">Coordinates are approximate. They are the zone's own map coordinates, as shown in game.</p>` : ""}
        ${farm.mobs?.length ? `<h3>Mobs</h3><p class="body">${esc(farm.mobs.map((m) => m.name).join(" · "))}</p>` : ""}
        ${lootRows.length ? `<h3>Loot</h3><ul class="list">${lootRows.join("")}</ul>` : ""}
        ${state.farmDrops?.farms?.[farm.id] ? "" : `<p class="note center">No gold-per-hour estimate for this farm: a steady pace of kills doesn't describe it.</p>`}`;
    },
  },

  professions: {
    tab: "tools", title: "Professions", back: "tools",
    about: ["About professions", "What each profession can make, and what is left after buying the materials at this auction house's prices and paying the 5% cut. Materials are counted at the cheapest listing, or a vendor's price when a vendor sells them. The finished item is only counted at a price it really sells for."],
    loading: () => (state.recipes ? skeleton(state.recipes.professions.length) : noRecipes()),
    body() {
      if (!state.recipes) return noRecipes();
      return `<ul class="list">${craftSummaries().map((p) => `<li><a class="row link" href="#profession/${p.id}">
        <span class="mid"><span class="name">${esc(p.name)}</span><span class="meta">${p.inProfit.toLocaleString()} of ${p.recipes.toLocaleString()} crafts in profit</span></span>
        <span class="right">${p.best ? `<span class="big good">${plusMoney(p.best.profit)}</span><span class="meta">best</span>` : `<span class="meta">—</span>`}</span>
        <span class="chev" aria-hidden="true">›</span></a></li>`).join("")}</ul>`;
    },
  },

  profession: {
    tab: "tools", title: "Profession", back: "professions",
    options: [
      { name: "craftSort", choices: () => [["profit", "Most profit"], ["margin", "Best margin"]] },
      { name: "craftSkill", choices: () => [["300", "Any skill level"], ["225", "Skill 225 or less"], ["150", "Skill 150 or less"], ["75", "Skill 75 or less"]] },
    ],
    loading: () => (state.recipes ? head("Crafts", null) + skeleton() : noRecipes()),
    body() {
      const prof = state.recipes?.professions.find((p) => String(p.id) === state.route.arg);
      if (!prof) return state.recipes ? empty("Profession not found", "This profession isn't in the recipe list.") : noRecipes();
      const { crafts, cooldowns, unpriced } = professionCrafts(state.recipes, prof.id, price, sellPrice,
        { maxSkill: Number(state.ui.craftSkill) || Infinity, sort: state.ui.craftSort });
      const rest = unpriced ? `<p class="note center">${unpriced.toLocaleString()} more ${unpriced === 1 ? "isn't" : "aren't"} shown: the finished item has no sale price to trust, or a material isn't for sale.</p>` : "";
      if (!crafts.length && !cooldowns.length) return empty("Nothing to price right now", "None of these recipes has both a sale price to trust and every material for sale.") + rest;
      const shown = crafts.slice(0, state.shown);
      return head("Crafts", crafts.length, "Profit for one craft, after the materials and the 5% AH cut.") + list(shown.map(craftRow), crafts.length)
        + (cooldowns.length && shown.length === crafts.length ? `<div class="head spaced"><h2>On a cooldown</h2><span class="count">${cooldowns.length}</span></div><ul class="list">${cooldowns.map(craftRow).join("")}</ul>` : "")
        + rest;
    },
  },

  craft: {
    tab: "tools", title: "Recipe", back: "professions",
    loading: () => (state.recipes ? skeleton(4) : noRecipes()),
    body() {
      const recipe = state.recipes?.recipes.find((r) => String(r.id) === state.route.arg);
      if (!recipe) return state.recipes ? empty("Recipe not found", "This recipe is no longer in the list.") : noRecipes();
      const c = craft(recipe, state.recipes, price, sellPrice), it = item(recipe.item);
      const prof = state.recipes.professions.find((p) => p.id === recipe.prof);
      const [low, high] = recipe.makes;
      const summary = [prof?.name, `skill ${recipe.skill}`, low === high ? (low > 1 ? `makes ${low}` : "") : `makes ${low} to ${high}`].filter(Boolean);
      const stat = (label, value, cls = "") => `<div class="stat"><span>${label}</span><b${cls ? ` class="${cls}"` : ""}>${value}</b></div>`;
      const stats = [
        stat("Materials", c.cost == null ? "—" : money(c.cost)),
        stat("Sells for", c.sellEach == null ? "—" : `${money(c.sellEach)}${madeText(c.made)}`),
        ...(c.state === "priced" ? [stat("After the 5% cut", money(c.income)), stat(c.profit >= 0 ? "Profit" : "Loss", money(Math.abs(c.profit)), c.profit >= 0 ? "good" : "bad"),
          ...(c.margin == null ? [] : [stat("Margin", percent(c.margin), c.margin >= 0 ? "good" : "bad")])] : []),
      ];
      const why = c.state === "missing" ? "A material isn't for sale right now." : c.state === "noSale" ? "No sale price to trust right now." : "";
      const mats = c.mats.map((m) => row(m.id,
        m.each == null ? "Not for sale right now" : `${m.count.toLocaleString()} × ${money(m.each, { short: true })} ${m.from === "vendor" ? "from a vendor" : "on the auction house"}`,
        m.total == null ? `<span class="meta">—</span>` : `<span class="big">${money(m.total, { short: true })}</span>`));
      const scroll = recipe.recipe ? price(recipe.recipe) : null;
      const learn = recipe.recipe
        ? `<ul class="list">${row(recipe.recipe, scroll ? `${scroll.qty.toLocaleString()} up` : "Not listed right now", scroll ? `<span class="big">${money(scroll.min, { short: true })}</span>` : "")}</ul>
          <p class="note">The recipe's price isn't counted in the profit.</p>`
        : `<p class="body">Taught by a profession trainer.</p>`;
      return `<div class="farmhead">${iconImg(it)}<div><div class="head"><h2 class="q${it.q}">${esc(it.name)}</h2></div><p class="explain">${esc(summary.join(" · "))}</p></div></div>
        <div class="stats">${stats.join("")}</div>
        ${why ? `<p class="note bright">${why}</p>` : ""}
        ${recipe.cooldown ? `<p class="note bright">Can be made once every ${cooldownText(recipe.cooldown)}.</p>` : ""}
        <h3>Materials</h3><ul class="list">${mats.join("")}</ul>
        <h3>How you learn it</h3>${learn}
        <p class="note center">Prices move. Materials are counted at the cheapest listing; buying a lot will cost more.</p>`;
    },
  },

  flips: {
    tab: "tools", title: "Vendor Flips", back: "tools",
    about: ["About flips", "Buy from the auction house, sell to any vendor. Profit counts every listing under the vendor price."],
    options: [{ name: "flipSort", choices: () => [["profit", "Most profit"], ["each", "Best per item"]] }],
    body() {
      const all = flips();
      if (!all.length) return empty("No flips right now", "Nothing on the auction house clears your smallest flip profit.");
      const rows = all.slice(0, state.shown).map((f) => row(f.id,
        `Buy ${f.units.toLocaleString()} for ${money(f.cost, { short: true })} · vendor ${money(f.sell)} each`,
        `<span class="big good">+${money(f.profit, { short: true })}</span>`));
      return head("Flips", all.length) + list(rows, all.length);
    },
  },

  resets: {
    tab: "tools", title: "Resets", back: "tools",
    about: ["About resets", "Materials like cloth, herbs and ore selling close to their vendor price that usually sell for more. Buy every listing under 80% of the usual price, then relist at the usual price and you set the market. If they don't sell, a vendor still pays back the amount shown."],
    options: [{ name: "resetSort", choices: () => [["profit", "Most profit"], ["safest", "Least to lose"], ["cheapest", "Cheapest to start"]] }],
    body() {
      const all = resets();
      if (!all.length) return empty("No resets right now", "No cloth, herbs, ore or other materials are selling near their vendor price with room to rise.");
      const rows = all.slice(0, state.shown).map((r) => row(r.id,
        [`Buy ${r.units.toLocaleString()} for ${money(r.cost, { short: true })}`, `Relist at ${money(r.usual)} · vendor floor ${money(r.floor, { short: true })}`],
        `<span class="big good">+${money(r.profit, { short: true })}</span><span class="meta">${Math.round(r.units / Math.max(r.qty, 1) * 100)}% of ${r.qty.toLocaleString()}</span>`));
      return head("Reset candidates", all.length) + list(rows, all.length);
    },
  },

  rare: {
    tab: "tools", title: "Rare Finds", back: "tools",
    about: ["About rare finds", "Epics and better, scarce rares and recipes, and things that haven't been up in a while."],
    options: [{ name: "rareFilter", choices: () => [["all", "All"], ["epic", "Epic and better"], ["recipe", "Recipes"], ["new", "New or back"]] }],
    body() {
      const all = rares();
      if (!all.length) return empty("Nothing here right now", "Check back after the next snapshot.");
      const rows = all.slice(0, state.shown).map((r) => row(r.id, esc(r.why), `<span class="big">${money(r.min, { short: true })}</span>`));
      return head("Rare finds", all.length) + list(rows, all.length);
    },
  },

  writs: {
    tab: "tools", title: "Writs", back: "tools",
    about: ["About writs", "Cheapest reputation first: the writ plus the items it asks for. BoP items can't be bought, so you'd craft those yourself."],
    options: [
      { name: "prof", choices: () => [["ALL", "All professions"], ...professionsOf(named(state.cur?.writs || [])).map((p) => [p, titleCase(p)])] },
      { name: "hideBop", choices: () => [["false", "Show BoP writs"], ["true", "Hide BoP writs"]] },
    ],
    body() {
      const { prof, hideBop } = state.ui;
      const shown = named(state.cur.writs || []).filter((w) => (prof === "ALL" || w.prof.split(",").includes(prof)) && !(hideBop && w.bop))
        .map((w) => ({ ...w, per: w.total == null ? Infinity : w.total / w.rep * 100 }))
        .sort((a, b) => a.per - b.per);
      if (!shown.length) return empty("No writs listed", "None of these writs are on the auction house right now.");
      const rows = shown.slice(0, state.shown).map((w) => {
        const qty = w.count > 1 ? `${w.count}× ` : "";
        const parts = [`<span class="tier${w.tier}">${TIER[w.tier] || w.tier}</span>`, `writ ${money(w.writPrice, { short: true })}`];
        parts.push(w.bop ? `<span class="badge bop">BoP</span> craft it` :
          w.itemPrice != null ? `${qty}item ${money(w.itemPrice * w.count, { short: true })}` : `item not listed`);
        const right = w.total == null
          ? `<span class="big">${money(w.writPrice, { short: true })}</span><span class="meta">+ item</span>`
          : `<span class="big">${money(w.total, { short: true })}</span><span class="meta">${money(w.per, { short: true })}/100 rep</span>`;
        return row(w.id, parts.join(" · "), right, "", `${qty}${w.name}`);
      });
      return head("Craftsman's Writs", shown.length) + list(rows, shown.length);
    },
  },
};
const TAB_ORDER = ["auctions", "tools", "settings"];

// ---------- AI: asking in plain words, a price read, and the Market brief (see ai-core.js) ----------
const ASK_EXAMPLES = ["Green cloth chest under level 30", "Blue swords under 5 gold", "Bags, cheapest first"];
/// Where an answer was worked out: in this browser, or in the cloud.
const sourceTag = (source) => (source ? `<span class="note src">${source === "device" ? "On this device" : "In the cloud"}</span>` : "");
const aiFailure = (err) => (err instanceof Unreadable ? "The answer came back in a form the app couldn't read. Try again."
  : "The assistant couldn't answer just now. Try again in a moment.");
/// A browser's built-in model is a download of several gigabytes the first time. Nothing starts it without a
/// yes: this asks, and on a yes downloads it and then carries on with what was wanted.
let afterDownload = null;
async function modelReady(carryOn) {
  if (!(await state.ai.needsDownload?.())) return true;
  afterDownload = carryOn;
  info.innerHTML = `<div class="sheet-in"><div class="sheet-top"><h2 id="infoTitle">One-time download</h2>
    <button class="iconbtn close" data-close aria-label="Close">✕</button></div>
    <p class="body">This runs on your browser's built-in AI, so what you type stays on this device. Your browser has to download the model first. It's several gigabytes, so it's best done on Wi-Fi, and it only happens once.</p>
    <div class="actions"><button class="btn" data-ai-download>Download</button><button class="btn plain" data-close>Not now</button></div>
    <p id="dlNote" class="note" role="status"></p></div>`;
  if (!info.open) info.showModal();
  return false;
}
async function downloadModel(button) {
  const note = $("#dlNote", info);
  button.disabled = true;
  note.textContent = "Starting the download…";
  try {
    await state.ai.download((part) => { note.textContent = `Downloading… ${Math.round(part * 100)}%`; });
    info.close();
    const carryOn = afterDownload; afterDownload = null;
    carryOn?.();
  } catch {
    button.disabled = false;
    note.textContent = "The download didn't finish. Check your connection and free space, then try again.";
  }
}
let knownNames, knownFor;
/// Hands a plain-language request to the assistant and shows the search it worked out.
async function askFor(question) {
  if (!state.ai || state.asking) return;
  question = question.trim();
  if (question.length < 3) return $("#q")?.focus();
  if (!(await modelReady(() => askFor(question)))) return;
  if (knownFor !== state.names) { knownFor = state.names; knownNames = nameChecker(state.names); }
  Object.assign(state, { query: question, asking: true, ask: null, askError: null, shown: FIRST });
  render();
  try {
    state.ask = { question, ...await ask(question, state.ai, knownNames) };
  } catch (err) {
    state.askError = err instanceof Unreadable ? ["Not sure what you meant", "Try wording it another way."] : ["Couldn't ask just now", aiFailure(err)];
  }
  state.asking = false;
  if (state.route.page === "search") render();
}
/// The price verdict on the item sheet: the app's own verdict at once, then the assistant's wording of why.
function readBox(id) {
  const r = state.read?.id === id ? state.read : null;
  if (!r) return `<button class="row link readbtn" data-read="${id}">${glyph("sparkle")}<span class="mid"><span class="name">Is now a good time?</span>
    <span class="meta">A quick read of this item's prices</span></span><span class="chev" aria-hidden="true">›</span></button>`;
  const body = r.answer ? `<p class="body">${esc(r.answer.text)}</p><div class="readfoot">${sourceTag(r.answer.source)}<span class="note">A guess, not a promise</span></div>`
    : `<p class="note thinking" role="status">Putting it into words…</p>`;
  return `<div class="panel read"><h3>${glyph("sparkle")}${VERDICT_TITLE[r.read.verdict]}</h3>${body}</div>`;
}
async function readPrices(id) {
  const p = price(id);
  if (!state.ai || !p || !(await modelReady(() => readPrices(id)))) return;
  const redraw = () => { const box = $("#readBox", sheet); if (box && sheet.dataset.item === id) box.innerHTML = readBox(id); };
  const h = await histFor(id);
  const entry = state.read = { id, read: priceRead(p, item(id).sell, h?.h || []), answer: null };
  redraw();
  entry.answer = await explainRead(item(id).name, entry.read, state.ai);
  redraw();
}
/// Asks, once per visit, whether the whole-market scan is still on offer, and redraws the page if that changed.
let wholeMarketAsked = false;
function checkWholeMarket() {
  if (wholeMarketAsked || !state.ai) return;
  wholeMarketAsked = true;
  state.ai.offersWholeMarketScan().then((on) => {
    if (on === state.scanAll) return;
    state.scanAll = on; save("ahs.scanAll", on);
    if (state.route.page === "scan" && !state.scanning) render();
  }).catch(() => {});
}
async function scanForDeals(scope) {
  if (!state.ai || state.scanning || !state.cur || !(await modelReady(() => scanForDeals(scope)))) return;
  if (!scanScopes(state.scanAll).includes(scope)) scope = SCAN_SCOPES[1];   // the whole market has been switched off
  const all = deals();
  const candidates = scanCandidates(scope, all, state.names, price);
  Object.assign(state, { scan: null, scanError: null });
  if (!candidates.length) {
    state.scanError = scope === SCAN_ALL ? "Nothing on the auction house is far enough under its usual price right now. Try a smaller discount in Settings, or check back after the next update."
      : `Nothing in ${scope} is far enough under its usual price right now. Try another category, or a smaller discount in Settings.`;
    return render();
  }
  state.scanning = true; render();
  try {
    state.scan = await runScan(scope, candidates, scanNotes(scope, all, state.names, price), (id) => item(id).name, state.ai);
  } catch (err) {
    state.scanError = aiFailure(err);
  }
  state.scanning = false;
  if (state.route.page === "scan") render();
}
async function writeMyBrief(budget) {
  if (!state.ai || state.briefing || !state.cur || !(await modelReady(() => writeMyBrief(budget)))) return;
  const byProfit = (rows) => [...rows].sort((a, b) => b.profit - a.profit);
  const options = opportunities(budget, deals(), byProfit(flips()), byProfit(resets()));
  state.briefBudget = budget; save("ahs.briefBudget", budget);
  Object.assign(state, { brief: null, briefError: null });
  if (!options.length) {
    state.briefError = "Nothing on the auction house right now fits that budget. Try a bigger one, or check back after the next update.";
    return render();
  }
  state.briefing = true; render();
  try {
    state.brief = { ...await writeBrief(budget, options, (id) => item(id).name, state.ai), budget };
  } catch (err) {
    state.briefError = aiFailure(err);
  }
  state.briefing = false;
  if (state.route.page === "brief") render();
}

// ---------- the header: a faction-colored banner on Auctions, a title with Back and "•••" elsewhere ----------
function optionLabel(o) {
  const current = String(state.ui[o.name]);
  return (o.choices().find(([v]) => String(v) === current) || [])[1];
}
const isChanged = (o) => String(state.ui[o.name]) !== String(UI_DEFAULTS[o.name]);
function menu(page) {
  if (!page.about && !page.options) return `<span class="seal ghost"></span>`;
  const active = (page.options || []).some(isChanged);
  const about = page.about ? `<button class="menu-item" data-about>${glyph("info")}${esc(page.about[0])}</button>` : "";
  const groups = (page.options || []).map((o) => `<div class="menu-group" role="group">${o.choices().map(([v, label]) =>
    `<button class="menu-item" data-chip="${o.name}" data-value="${esc(v)}" aria-pressed="${String(v) === String(state.ui[o.name])}"><span class="tick" aria-hidden="true">✓</span>${esc(label)}</button>`).join("")}</div>`).join("");
  return `<details class="menu"><summary class="seal" aria-label="${esc(page.title)} options"><span aria-hidden="true">•••</span>${active ? `<i class="dot"></i>` : ""}</summary>
    <div class="menu-pop">${about}${groups}</div></details>`;
}
/// A page's title and where Back goes. A profession's page is named after it, and a recipe's page goes back to
/// its profession.
function pageTitle(page) {
  const { page: name, arg } = state.route, book = state.recipes;
  if (name === "profession") return [book?.professions.find((p) => String(p.id) === arg)?.name || page.title, page.back];
  if (name === "craft") {
    const recipe = book?.recipes.find((r) => String(r.id) === arg);
    return [page.title, recipe ? `profession/${recipe.prof}` : page.back];
  }
  return [page.title, page.back];
}
function renderHeader(page) {
  const name = state.route.page;
  document.body.dataset.faction = name === "auctions" ? faction() : "";
  if (name === "auctions") {
    const hits = state.cur ? state.watch.filter((w) => hit(w)).length : 0;
    const m = state.cur?.meta;
    const sub = state.error ? "Couldn't load prices" : m ? `updated ${ago(m.updated)}` : needsChoice() ? "Choose where you play" : "Loading…";
    top.innerHTML = `<div class="ribbon">
      <a class="seal" href="#watch" aria-label="Watch list${hits ? `, ${hits} at your price` : ""}">${glyph("bell")}${hits ? `<i class="dot good"></i>` : ""}</a>
      <button class="market" data-pick ${state.houses ? "" : "disabled"}><span class="market-name">${esc(marketLabel())}</span><span id="updated" class="market-sub">${esc(sub)}</span></button>
      <a class="seal" href="#search" aria-label="Search items">${glyph("search")}</a></div>`;
  } else if (!page.back) {
    top.innerHTML = `<div class="ribbon"><h1 class="title">${esc(page.title)}</h1></div>`;
  } else {
    const [title, back] = pageTitle(page);
    top.innerHTML = `<div class="bar"><a class="seal" href="#${back}" aria-label="Back">‹</a><h1 class="title">${esc(title)}</h1>${menu(page)}</div>`;
  }
}
/// "Sorted by best per item" with a Reset button, when a list isn't showing its usual order.
function filterSummary(page) {
  const changed = (page.options || []).filter(isChanged);
  if (!changed.length) return "";
  return `<p class="filter"><span>${esc(changed.map(optionLabel).join(" · "))}</span><button class="linkbtn" data-clear>Reset</button></p>`;
}

function render() {
  const page = PAGES[state.route.page];
  renderHeader(page);
  for (const a of document.querySelectorAll(".tabs a")) {
    if (a.dataset.tab === page.tab) a.setAttribute("aria-current", "page"); else a.removeAttribute("aria-current");
  }
  if (state.error && !state.cur && !["settings", "farms", "farm"].includes(state.route.page)) {
    view.innerHTML = empty("Couldn't load the auction house", `Check your connection and reload. <span class="note">(${esc(state.error.message)})</span>`);
    return;
  }
  const ready = !!state.cur;
  view.innerHTML = filterSummary(page) + (ready ? page.body() : page.loading ? page.loading() : skeleton());
  const hours = ready ? (Date.now() - state.cur.meta.updated) / 3600000 : 0;
  notice.hidden = !(hours > 3);
  if (hours > 3) notice.textContent = `These prices are ${ago(state.cur.meta.updated).replace(" ago", "")} old. The auction house may have changed since.`;
}

function parseRoute() {
  const [typed, ...rest] = decodeURIComponent(location.hash.slice(1)).split("/");
  const name = typed === "pro" ? "tools" : typed;   // "#pro" was this tab's old address
  const page = name === "deals" || !PAGES[name] ? "auctions" : name;   // "#deals" was the old home tab
  return { page, arg: rest.join("/") || null };
}
function go() {
  const next = parseRoute(), prev = state.route;
  const moved = next.page !== prev.page || next.arg !== prev.arg;
  if (moved) { state.shown = FIRST; window.scrollTo(0, 0); }
  state.route = next;
  render();
  if (moved) {
    // Tabs slide in from the side they sit on; deeper pages rise in.
    const from = TAB_ORDER.indexOf(PAGES[prev.page].tab), to = TAB_ORDER.indexOf(PAGES[next.page].tab);
    view.dataset.enter = to > from ? "right" : to < from ? "left" : "up";
    view.classList.remove("enter"); void view.offsetWidth; view.classList.add("enter");
  }
  if (next.page === "search") $("#q")?.focus({ preventScroll: true });
}

// ---------- item sheet ----------
const dataBase = () => (state.house && state.houses ? `data/${state.house}/` : "data/");
async function histFor(id) {
  const shard = Number(id) % (state.cur.meta.shards || 64);
  if (!state.hist.has(shard)) {
    state.hist.set(shard, fetch(`${dataBase()}hist/${shard}.json`, { cache: "no-cache" }).then((r) => r.ok ? r.json() : {}).catch(() => ({})));
  }
  return (await state.hist.get(shard))[id] || null;
}

/// The most days of daily history a chart shows.
const CHART_DAYS = 30;
function chart(h, range) {
  // points: [x, min, mkt]
  let pts, unit, label;
  if (range === "day") { pts = (h?.h || []).map((p) => [p[0], p[1], p[2]]); unit = 3600000; label = "Last 3 days, hourly"; }
  else {
    const days = h?.d || [], last = days.length ? days[days.length - 1][0] : 0;
    // The server sends no more than 30 days; anything older in a copy the browser kept is left out too.
    pts = days.filter((p) => last - p[0] < CHART_DAYS).map((p) => [p[0], p[1], p[2]]);
    unit = 86400000; label = `Last ${CHART_DAYS} days, daily`;
  }
  if (pts.length < 2) {
    return `<div class="chart"><p class="note" style="padding:18px 8px;text-align:center">${pts.length ? "One price point so far." : "No history yet."}
      History builds up with every hourly snapshot.</p></div>`;
  }
  const W = 320, H = 150, L = 4, R = 4, T = 10, B = 18;
  const xs = pts.map((p) => p[0]), ys = pts.flatMap((p) => [p[1], p[2]]);
  const x0 = Math.min(...xs), x1 = Math.max(...xs);
  let y0 = Math.min(...ys), y1 = Math.max(...ys);
  if (y0 === y1) { y0 *= 0.9; y1 *= 1.1; }
  const pad = (y1 - y0) * 0.08; y0 = Math.max(0, y0 - pad); y1 += pad;
  const X = (x) => L + (x - x0) / (x1 - x0 || 1) * (W - L - R);
  const Y = (y) => T + (1 - (y - y0) / (y1 - y0)) * (H - T - B);
  const path = (i) => pts.map((p, k) => `${k ? "L" : "M"}${X(p[0]).toFixed(1)},${Y(p[i]).toFixed(1)}`).join("");
  const fmtDate = (x) => new Date(x * unit).toLocaleString([], range === "day" ? { weekday: "short", hour: "numeric" }
    : { month: "short", day: "numeric" });
  const plain = (c) => { const g = c / 10000; return g >= 1 ? `${g >= 100 ? Math.round(g) : g.toFixed(1)}g` : c >= 100 ? `${Math.round(c / 100)}s` : `${Math.round(c)}c`; };
  return `<div class="chart">
    <svg viewBox="0 0 ${W} ${H}" role="img" aria-label="${label}">
      <line x1="${L}" x2="${W - R}" y1="${Y(y1 - pad)}" y2="${Y(y1 - pad)}" stroke="#3a3124" stroke-dasharray="2 3"/>
      <line x1="${L}" x2="${W - R}" y1="${Y(y0 + pad)}" y2="${Y(y0 + pad)}" stroke="#3a3124" stroke-dasharray="2 3"/>
      <text x="${W - R}" y="${Y(y1 - pad) - 3}" text-anchor="end" fill="#a8997c" font-size="9">${plain(y1 - pad)}</text>
      <text x="${W - R}" y="${Y(y0 + pad) - 3}" text-anchor="end" fill="#a8997c" font-size="9">${plain(Math.max(0, y0 + pad))}</text>
      <path d="${path(2)}" fill="none" stroke="#6cb6ff" stroke-width="1.8" stroke-linejoin="round"/>
      <path d="${path(1)}" fill="none" stroke="#f0c94a" stroke-width="1.8" stroke-linejoin="round"/>
      <text x="${L}" y="${H - 4}" fill="#a8997c" font-size="9">${fmtDate(x0)}</text>
      <text x="${W - R}" y="${H - 4}" text-anchor="end" fill="#a8997c" font-size="9">${fmtDate(x1)}</text>
    </svg>
    <div class="legend"><span><i style="background:#f0c94a"></i>Lowest</span><span><i style="background:#6cb6ff"></i>Market</span><span style="margin-left:auto">${label}</span></div>
  </div>`;
}

async function openItem(id, range = "day") {
  if (!state.cur) return;
  id = String(id);
  const it = item(id), p = price(id);
  const w = state.watch.find((x) => String(x.id) === id);
  const deal = (state.cur.deals || []).find((d) => String(d.id) === id);
  const writ = (state.cur.writs || []).find((x) => String(x.id) === id);
  const reset = (state.cur.resets || []).find((x) => String(x.id) === id);
  const kind = [QNAME[it.q], CLASS[it.cls], it.req > 1 ? `req. level ${it.req}` : "", it.bind === 1 ? "Binds when picked up" : ""].filter(Boolean).join(" · ");
  const stats = [
    ["Lowest", money(p?.min)], ["Market", money(p?.mkt)],
    ["Usual", p?.usual ? money(p.usual) : `<span class="note">learning…</span>`], ["Listed", p ? `${p.qty.toLocaleString()} in ${p.n} listing${p.n === 1 ? "" : "s"}` : "none"],
    ["Vendor pays", it.sell ? money(it.sell) : "nothing"], ["Item level", it.ilvl || "—"],
  ];
  const cheap = deal?.cheap?.length ? `<h3>Cheapest listings</h3><table class="cheap">${deal.cheap.slice(0, 6).map(([u, q]) =>
    `<tr><td>${q} × ${money(u)}</td><td>${money(u * q)}</td></tr>`).join("")}</table>` : "";
  const resetInfo = reset ? `<h3>Reset</h3><p class="note">Buy ${reset.units.toLocaleString()} of the ${reset.qty.toLocaleString()} listed for ${money(reset.cost)},
    relist at ${money(reset.usual)} each and make about ${money(reset.profit)}. A vendor pays ${money(reset.floor)} for them if they don't sell.</p>` : "";
  const turnIn = writ?.npc ? ` Turn in to ${esc(writ.npc)}${writ.zone ? ` in ${esc(writ.zone)}` : ""}.` : "";
  const writInfo = writ ? `<h3>Writ</h3><p class="note">${TIER[writ.tier]} ${profName(writ.prof)} writ for ${writ.rep} rep:
    ${writ.count}× ${esc(writ.name)}${writ.bop ? " (Binds when picked up, so craft it yourself)" : ""}.${turnIn}</p>
    <button class="btn plain" data-item="${writ.item}">${esc(writ.name)}: ${writ.itemPrice != null ? `${money(writ.itemPrice)} each` : "not listed"} ›</button>` : "";
  sheet.innerHTML = `<div class="sheet-in">
    <div class="sheet-top">${iconImg(it)}<div><h2 id="sheetTitle" class="q${it.q}">${esc(it.name)}</h2><div class="meta">${esc(kind)}</div></div>
      <a class="iconbtn wowhead" href="${WOWHEAD(id)}" target="_blank" rel="noopener" aria-label="Open on Wowhead" title="Open on Wowhead">↗</a>
      <button class="iconbtn close" data-close aria-label="Close">✕</button></div>
    ${p ? "" : `<p class="note">Nobody is selling this right now.</p>`}
    <div class="stats">${stats.map(([k, v]) => `<div class="stat"><span>${k}</span><b>${v}</b></div>`).join("")}</div>
    ${state.ai && p ? `<div id="readBox">${readBox(id)}</div>` : ""}
    <div class="chips" role="group">${[["day", "3 days"], ["month", `${CHART_DAYS} days`]].map(([v, label]) =>
      `<button class="chip" data-range="${v}" aria-pressed="${v === range}">${label}</button>`).join("")}</div>
    <div id="chartBox">${chart(null, range).replace("No history yet.", "Loading history…")}</div>
    ${cheap}${resetInfo}${writInfo}
    <h3>Watch</h3>
    <form class="watchform" data-watch="${id}">
      <input name="price" inputmode="decimal" placeholder="Alert price in gold, e.g. 1.5" value="${w ? +(w.price / 10000).toFixed(4) : ""}" aria-label="Alert price in gold">
      <button class="btn">${w ? "Update" : "Watch"}</button>
      ${w ? `<button type="button" class="btn plain" data-unwatch="${id}">Remove</button>` : ""}
    </form>
  </div>`;
  sheet.dataset.item = id;
  if (!sheet.open) sheet.showModal();
  const h = await histFor(id);
  if (sheet.dataset.item === id) $("#chartBox", sheet).innerHTML = chart(h, range);
}

// ---------- choosing a market: a region, a ruleset, then Alliance, Horde or the neutral Blackwater house ----------
function renderPicker() {
  const setup = needsChoice(), all = regions(), many = all.length > 1;
  // The first time, nothing is chosen for the visitor: they pick their region, then their house.
  const shown = state.pickRegion ?? (setup && many ? null : selectedHouse() ? regionOf(selectedHouse()) : guessRegion());
  const intro = setup && many && !shown ? "First, where do you play? Each region has its own auction houses and prices."
    : setup ? "Now pick the auction house you trade on: each ruleset has one for each faction, plus the neutral Blackwater house."
    : "Every region and ruleset has its own auction houses: one for each faction, plus the neutral Blackwater house. Pick the one you trade on.";
  const choice = (attrs, selected, title, sub) => `<button class="choice" ${attrs} aria-pressed="${selected}"><b>${esc(title)}</b><span>${esc(sub)}</span></button>`;
  const regionPanel = many ? `<section class="panel group"><h3>Region</h3><div class="choices two">${all.map((r) =>
    choice(`data-region="${esc(r.key)}"`, r.key === shown, r.short, r.name)).join("")}</div></section>` : "";
  const rulesets = shown ? state.houses.rulesets.map((rs) => {
    const houses = state.houses.houses.filter((h) => h.ruleset === rs.key && regionOf(h) === shown);
    if (!houses.length) return "";
    return `<section class="panel group"><h3>${esc(rs.name)}${rs.confirmed ? "" : `<span class="guess">best guess</span>`}</h3>
      <div class="choices">${houses.map((h) => choice(`data-house="${esc(h.key)}" aria-label="${esc(houseLabel(h))}"`, h.key === state.house, h.faction,
        h.faction === "Blackwater" ? "neutral" : h.listings != null ? `${h.listings.toLocaleString()} listed` : " ")).join("")}</div></section>`;
  }).join("") : "";
  const unconfirmed = shown && state.houses.rulesets.some((r) => !r.confirmed)
    ? `<p class="note center">Blizzard's data doesn't say which market belongs to which ruleset, so the names marked “best guess” may change once they're checked against prices in game.</p>` : "";
  picker.innerHTML = `<div class="sheet-in">
    <div class="sheet-top"><h2 id="pickerTitle" class="ribbon-title">Your Market</h2>
      ${setup ? "" : `<button class="iconbtn close" data-close aria-label="Close">✕</button>`}</div>
    <p class="body center">${intro}</p>${regionPanel}${rulesets}${unconfirmed}
    ${setup ? `<p class="note center">You can change this later in Settings.</p>` : ""}</div>`;
}
function openPicker() {
  if (!state.houses) return;
  state.pickRegion = null;
  renderPicker();
  if (!picker.open) picker.showModal();
}
function selectHouse(key) {
  state.house = key;
  save("ahs.house", key);
  picker.close();
  loadHouse();
}
function openInfo([title, text]) {
  info.innerHTML = `<div class="sheet-in"><div class="sheet-top"><h2 id="infoTitle">${esc(title)}</h2>
    <button class="iconbtn close" data-close aria-label="Close">✕</button></div><p class="body">${esc(text)}</p></div>`;
  info.showModal();
}

// ---------- events ----------
function closeMenus(except) {
  for (const d of document.querySelectorAll("details.menu[open]")) if (d !== except) d.open = false;
}
document.addEventListener("click", (e) => {
  closeMenus(e.target.closest("details.menu"));
  const t = e.target.closest("button, a");
  if (!t) {
    // A tap on the backdrop closes a sheet, except the market picker while a choice is still needed.
    if (e.target === sheet || e.target === info || (e.target === picker && !needsChoice())) e.target.close();
    return;
  }
  if (t.dataset.tab) {              // the selected tab's glow bursts once per tap
    t.classList.remove("burst"); void t.offsetWidth; t.classList.add("burst");
    if (t.dataset.tab === PAGES[state.route.page].tab && location.hash === t.getAttribute("href")) window.scrollTo({ top: 0, behavior: "smooth" });
    return;
  }
  if (t.dataset.item) return openItem(t.dataset.item);
  if (t.dataset.ask) return askFor(t.dataset.ask);
  if (t.hasAttribute("data-ask-clear")) { Object.assign(state, { ask: null, askError: null, query: "", shown: FIRST }); render(); return $("#q")?.focus(); }
  if (t.dataset.read) return readPrices(t.dataset.read);
  if (t.hasAttribute("data-ai-download")) return downloadModel(t);
  if (t.hasAttribute("data-close")) return t.closest("dialog").close();
  if (t.hasAttribute("data-more")) { state.shown = state.shown < PAGE ? PAGE : state.shown + PAGE; return render(); }
  if (t.hasAttribute("data-pick")) return openPicker();
  if (t.dataset.region) { state.pickRegion = t.dataset.region; return renderPicker(); }
  if (t.dataset.house) return selectHouse(t.dataset.house);
  if (t.hasAttribute("data-about")) { closeMenus(); return openInfo(PAGES[state.route.page].about); }
  if (t.dataset.range) return openItem(sheet.dataset.item, t.dataset.range);
  if (t.dataset.chip) {
    const v = t.dataset.value;
    state.ui[t.dataset.chip] = v === "true" ? true : v === "false" ? false : v;
    save("ahs.ui", state.ui); state.shown = FIRST; closeMenus();
    return render();
  }
  if (t.hasAttribute("data-clear")) {
    for (const o of PAGES[state.route.page].options || []) state.ui[o.name] = UI_DEFAULTS[o.name];
    save("ahs.ui", state.ui); state.shown = FIRST;
    return render();
  }
  if (t.dataset.unwatch) {
    state.watch = state.watch.filter((w) => String(w.id) !== t.dataset.unwatch);
    save("ahs.watch", state.watch); render(); return openItem(t.dataset.unwatch);
  }
  if (t.hasAttribute("data-reset")) { state.settings = { ...DEFAULTS }; save("ahs.settings", state.settings); return render(); }
});
// Escape can't close the market picker until a market is chosen.
picker.addEventListener("cancel", (e) => { if (needsChoice()) e.preventDefault(); });
document.addEventListener("keydown", (e) => { if (e.key === "Escape") closeMenus(); });

document.addEventListener("submit", (e) => {
  e.preventDefault();
  const f = e.target;
  if (f.dataset.watch) {
    const g = parseFloat(String(f.price.value).replace(",", "."));
    if (!(g > 0)) { f.price.focus(); return; }
    const id = f.dataset.watch;
    state.watch = state.watch.filter((w) => String(w.id) !== id);
    state.watch.push({ id: Number(id), price: Math.round(g * 10000) });
    save("ahs.watch", state.watch); render(); openItem(id);
  } else if (f.id === "askForm") {
    askFor($("#q").value);
  } else if (f.id === "scanForm") {
    state.scanScope = f.scope.value; save("ahs.scanScope", state.scanScope);
    scanForDeals(state.scanScope);
  } else if (f.id === "briefForm") {
    const g = parseFloat(String(f.gold.value).replace(",", "."));
    if (!(g > 0)) { f.gold.focus(); return; }
    writeMyBrief(Math.round(g * 10000));
  } else if (f.id === "settingsForm") {
    const num = (v, d) => (isFinite(parseFloat(v)) ? parseFloat(v) : d);
    state.settings = {
      discount: Math.min(90, Math.max(5, Math.round(num(f.discount.value, DEFAULTS.discount)))),
      dealProfit: Math.max(0, Math.round(num(f.dealProfit.value, 0.1) * 10000)),
      flipProfit: Math.max(0, Math.round(num(f.flipProfit.value, 0.01) * 10000)),
    };
    save("ahs.settings", state.settings); render();
    $("#saved").textContent = "Saved";
  }
});

let typing;
document.addEventListener("input", (e) => {
  if (e.target.id === "scanScope") {                  // remember the pick, and show what a scan of it covers
    state.scanScope = e.target.value; save("ahs.scanScope", state.scanScope);
    if (!state.scanning) { render(); $("#scanScope")?.focus(); }
    return;
  }
  if (e.target.id !== "q") return;
  clearTimeout(typing);
  typing = setTimeout(() => {
    if (state.asking) return;                       // the answer on its way will redraw the page
    state.query = e.target.value; state.shown = FIRST;
    state.ask = null; state.askError = null;        // typing something new drops the last question's results
    const pos = e.target.selectionStart;
    render();
    const q = $("#q"); q.focus(); q.setSelectionRange(pos, pos);
  }, 150);
});
window.addEventListener("hashchange", go);

// ---------- loading ----------
async function getJSON(url) {
  const r = await fetch(url, { cache: "no-cache" });
  if (!r.ok) throw new Error(`${url}: ${r.status}`);
  return r.json();
}
let loadToken = 0;
/// Loads the chosen house's prices. `quiet` keeps the current list on screen while a fresher copy arrives.
async function loadHouse({ quiet = false } = {}) {
  const token = ++loadToken;
  if (!quiet) { state.cur = null; state.error = null; state.hist.clear(); state.loot = null; state.loading = true; render(); }
  try {
    const cur = await getJSON(`${dataBase()}current.json`);
    if (token !== loadToken) return;
    state.cur = cur; state.error = null; state.loot = null; state.fetched = Date.now();
    if (quiet) state.hist.clear();
  } catch (err) {
    if (token !== loadToken) return;
    if (!quiet) state.error = err;
  }
  state.loading = false;
  // A list someone is reading or typing into isn't redrawn under them by a background refresh.
  if (!quiet || (!sheet.open && state.route.page !== "search" && state.route.page !== "settings")) render();
}
/// Takes a farm list (the kept copy or a fresh one): the farms that are switched on, and what a kill at each
/// is worth for the gold-per-hour estimate. Without drop tables the farm pages just don't show an estimate.
function useFarms(list) {
  if (!list) return;
  state.farms = list.farms; state.farmDrops = list.drops; state.loot = null;
}
async function start() {
  state.route = parseRoute();
  render();
  // Farms come from Firestore. The copy kept from the last visit shows at once; the current list replaces it
  // when it arrives, and a list that can't be fetched leaves the kept one in place.
  useFarms(keptFarms());
  fetchFarms().then((fresh) => { useFarms(fresh); if (!sheet.open) render(); }).catch((err) => console.warn("Farm list:", err.message));
  // The recipe list only changes with the site, and the Professions pages are the only ones that need it.
  getJSON("recipes.json").then((book) => { state.recipes = book; if (!sheet.open) render(); }).catch((err) => { state.recipesFailed = true; console.warn("Recipe list:", err.message); if (!sheet.open) render(); });
  const [houses, names] = await Promise.allSettled([getJSON("data/houses.json"), getJSON("data/items.json")]);
  if (names.status === "rejected") { state.error = names.reason; state.loading = false; return render(); }
  state.names = names.value;
  // A server that only builds one house has no list: the app shows that house and offers no picker.
  state.houses = houses.status === "fulfilled" && houses.value.houses?.length ? houses.value : null;
  if (needsChoice()) { state.loading = false; render(); return openPicker(); }
  await loadHouse();
  if (state.route.page === "search") $("#q")?.focus({ preventScroll: true });
}
start();
// The AI features appear once it's known there is a model to ask; without one the app is as it always was.
aiEngine().then((engine) => { if (engine) { state.ai = engine; render(); } }).catch(() => {});
/// How long a copy of the prices is shown before the page asks again. Asking is cheap: the server answers
/// "not changed" with no body unless there is a newer snapshot.
const REFRESH_EVERY = 5 * 60000;
const stale = () => !document.hidden && state.cur && Date.now() - state.fetched >= REFRESH_EVERY;
// Every minute the "updated" line moves on, and a page left open asks for a newer snapshot when its copy is
// five minutes old. Without this a page that stayed open kept showing the prices it loaded with.
setInterval(() => {
  const el = $("#updated"); if (el && state.cur) el.textContent = `updated ${ago(state.cur.meta.updated)}`;
  if (stale()) loadHouse({ quiet: true });
}, 60000);
// Coming back to the tab does the same straight away.
document.addEventListener("visibilitychange", () => { if (stale()) loadHouse({ quiet: true }); });

if ("serviceWorker" in navigator && location.protocol === "https:") {
  navigator.serviceWorker.register("sw.js").catch(() => {});
}
