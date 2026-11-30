// The web app's AI features, kept apart from any particular model so they can be tested without one.
// It mirrors ios/AHForever/Data/MarketAI.swift: change one and change the other.
//
// The split is the same as on the iPhone. Small on-device models are good at working out what kind of item
// someone means and at putting reasons into words, and bad at leaving numbers alone. So the page reads prices,
// levels, rarity and slot from the request itself, works out the price verdict, and keeps the budget; the
// model only picks a category and writes sentences, and anything it writes with a made-up figure is dropped.

export class Unreadable extends Error {
  constructor() { super("The answer came back in a form the app couldn't read."); this.name = "Unreadable"; }
}

const round = (v) => Math.floor(v + 0.5);
const same = (a, b) => a.toLowerCase() === b.toLowerCase();

/// "3g 20s 5c", for prompts and summaries.
export function moneyText(copper) {
  if (copper == null || !isFinite(copper)) return "none";
  const total = Math.abs(round(copper));
  const g = Math.floor(total / 10000), s = Math.floor((total % 10000) / 100), c = total % 100;
  const parts = [];
  if (g) parts.push(`${g.toLocaleString("en-US")}g`);
  if (s) parts.push(`${s}s`);
  if (c || !parts.length) parts.push(`${c}c`);
  return (copper < 0 ? "−" : "") + parts.join(" ");
}

// ---------- categories: the in-game browse list, by Blizzard's class and subclass ids ----------
const sub = (name, cls, ...subs) => ({ name, cls, subs });
export const CATEGORIES = [
  { name: "Weapons", subs: [
    sub("One-Handed Axes", 2, 0), sub("Two-Handed Axes", 2, 1), sub("Bows", 2, 2), sub("Guns", 2, 3),
    sub("One-Handed Maces", 2, 4), sub("Two-Handed Maces", 2, 5), sub("Polearms", 2, 6),
    sub("One-Handed Swords", 2, 7), sub("Two-Handed Swords", 2, 8), sub("Staves", 2, 10),
    sub("Fist Weapons", 2, 13), sub("Daggers", 2, 15), sub("Thrown", 2, 16), sub("Crossbows", 2, 18),
    sub("Wands", 2, 19), sub("Fishing Poles", 2, 20), sub("Miscellaneous", 2, 14)] },
  { name: "Armor", hasSlots: true, subs: [
    sub("Cloth", 4, 1), sub("Leather", 4, 2), sub("Mail", 4, 3), sub("Plate", 4, 4), sub("Shields", 4, 6),
    sub("Librams", 4, 7), sub("Idols", 4, 8), sub("Totems", 4, 9), sub("Miscellaneous", 4, 0)] },
  { name: "Containers", subs: [
    sub("Bags", 1, 0), sub("Soul Bags", 1, 1), sub("Herb Bags", 1, 2), sub("Enchanting Bags", 1, 3), sub("Reagent Bags", 1, 11)] },
  { name: "Consumables", subs: [
    sub("Food & Drink", 0, 5), sub("Potions", 0, 1), sub("Elixirs", 0, 2), sub("Flasks", 0, 3), sub("Scrolls", 0, 4),
    sub("Bandages", 0, 7), sub("Item Enhancements", 0, 6), sub("Explosives & Devices", 0, 0, 14), sub("Other", 0, 8)] },
  { name: "Trade Goods", subs: [
    sub("Cloth", 7, 5), sub("Leather", 7, 6), sub("Metal & Stone", 7, 7), sub("Herbs", 7, 9), sub("Meat", 7, 8),
    sub("Elemental", 7, 10), sub("Enchanting", 7, 12), sub("Parts", 7, 1), sub("Gems & Other", 7, 11)] },
  { name: "Projectiles", subs: [sub("Arrows", 6, 2), sub("Bullets", 6, 3)] },
  { name: "Quivers", subs: [sub("Quivers", 11, 2), sub("Ammo Pouches", 11, 3)] },
  { name: "Recipes", subs: [
    sub("Alchemy", 9, 6), sub("Blacksmithing", 9, 4), sub("Cooking", 9, 5), sub("Enchanting", 9, 8), sub("Engineering", 9, 3),
    sub("First Aid", 9, 7), sub("Fishing", 9, 9), sub("Leatherworking", 9, 1), sub("Tailoring", 9, 2), sub("Books", 9, 0)] },
  { name: "Reagents", subs: [sub("Reagents", 5, 0), sub("Class Reagents", 15, 1)] },
  { name: "Miscellaneous", subs: [
    sub("Junk", 15, 0), sub("Pets", 15, 2), sub("Other", 15, 4), sub("Quest Items", 12, 0), sub("Keys", 13, 0)] },
];
const category = (name) => CATEGORIES.find((c) => c.name === name) || null;
const subOf = (cat, name) => cat?.subs.find((s) => s.name === name) || null;

/// Where a piece of armor is worn, and the inventory types in items.json that count as it.
export const SLOTS = {
  head: ["HEAD"], neck: ["NECK"], shoulder: ["SHOULDER"], back: ["CLOAK"], chest: ["CHEST", "ROBE"], shirt: ["BODY"],
  tabard: ["TABARD"], wrist: ["WRIST"], hands: ["HAND"], waist: ["WAIST"], legs: ["LEGS"], feet: ["FEET"],
  finger: ["FINGER"], trinket: ["TRINKET"], offHand: ["HOLDABLE"],
};
const slotTitle = (slot) => (slot === "offHand" ? "Held in Off-hand" : slot[0].toUpperCase() + slot.slice(1));
const QUALITY = ["Poor", "Common", "Uncommon", "Rare", "Epic"];
const MAX_LEVEL = 60, MIN_SEARCH = 2;

/// Every kind of item the search can browse, as "Category > Type" lines the model picks one of.
export const KINDS = CATEGORIES.flatMap((c) => [c.name, ...c.subs.map((s) => `${c.name} > ${s.name}`)]);

// ---------- the search filter ----------
export const emptyFilter = () => ({ text: "", category: null, sub: null, slot: null, minLevel: null, maxLevel: null,
  minQuality: null, maxPrice: null, sort: "relevance", descending: false });
const canSearch = (f) => f.text.trim().length >= MIN_SEARCH || f.category != null || f.minLevel != null || f.maxLevel != null
  || f.minQuality != null || f.maxPrice != null;

/// The listed items a filter matches, sorted. `names[id]` is an items.json row; `priceOf(id)` is its price or null.
export function runFilter(filter, names, priceOf) {
  if (!canSearch(filter)) return [];
  const needle = filter.text.trim().toLowerCase(), useText = needle.length >= MIN_SEARCH;
  const cat = category(filter.category), type = subOf(cat, filter.sub);
  const slotTypes = filter.slot && cat?.hasSlots ? SLOTS[filter.slot] : null;
  const inCat = (n) => (type ? [type] : cat.subs).some((s) => s.cls === n[2] && s.subs.includes(n[3]));
  const hits = [];
  for (const [id, n] of Object.entries(names)) {
    const p = priceOf(id);
    if (!p) continue;                                   // only what's up for sale
    if (cat && !inCat(n)) continue;
    if (slotTypes && !slotTypes.includes(n[8])) continue;
    if (filter.minLevel != null && n[6] < filter.minLevel) continue;
    if (filter.maxLevel != null && n[6] > filter.maxLevel) continue;
    if (filter.minQuality != null && n[1] < filter.minQuality) continue;
    if (filter.maxPrice != null && p.min > filter.maxPrice) continue;
    const name = n[0].toLowerCase();
    let rank = 0;
    if (useText) {
      const at = name.indexOf(needle);
      if (at < 0) continue;
      if (at > 0) rank = 2;
    }
    hits.push({ id, rank, name, min: p.min });
  }
  const byName = (a, b) => a.name.localeCompare(b.name) || Number(a.id) - Number(b.id);
  if (filter.sort === "price") return hits.sort((a, b) => (filter.descending ? b.min - a.min : a.min - b.min) || byName(a, b));
  return hits.sort((a, b) => a.rank - b.rank || byName(a, b));
}

// ---------- what a request says outright ----------
const LEVEL = String.raw`(?:level|lvl|lv)s?\.?`;
const COIN = String.raw`\d+(?:[.,]\d+)?\s*(?:gold|silver|copper|g|s|c)\b`;
const RARITIES = [["poor|gr[ae]y", 0], ["common|white", 1], ["uncommon|green", 2], ["rare|blue", 3], ["epic|purple", 4]];
const SLOT_WORDS = [
  ["head|helm|helmet|hat|hood|cap|crown|circlet", "head"],
  ["neck|necklace|amulet|pendant|choker", "neck"],
  ["shoulder|shoulderpad|pauldron|spaulder|mantle", "shoulder"],
  ["cloak|cape|back", "back"],
  ["chest|chestpiece|robe|tunic|vest|breastplate|jerkin|hauberk", "chest"],
  ["shirt", "shirt"],
  ["tabard", "tabard"],
  ["wrist|bracer|bracelet|cuff|wristguard|binding", "wrist"],
  ["hand|glove|gauntlet|mitt|handguard", "hands"],
  ["waist|belt|girdle|sash", "waist"],
  ["leg|pant|legging|kilt|legguard|trouser", "legs"],
  ["feet|foot|boot|shoe|sandal|slipper|sabaton", "feet"],
  ["finger|ring|band", "finger"],
  ["trinket", "trinket"],
  ["off-?hand", "offHand"],
];
const first = (pattern, text) => new RegExp(pattern, "i").exec(text);
const has = (pattern, text) => new RegExp(pattern, "i").test(text);

/// A price limit, levels, a rarity and where it's worn, read from the request's own words. The numbers in a
/// search only ever come from here; the model never gets to invent one.
export function requestFacts(request) {
  const text = request.toLowerCase();
  const facts = { maxPrice: null, minLevel: null, maxLevel: null, hasUnreadLevel: false, rarity: null, slot: null,
    wantsCheap: false, wantsExpensive: false, withoutPrice: "" };

  // "under 2 gold", "2g 50s", "50 silver": every coin amount named adds up to the limit.
  let price = 0;
  for (const m of text.matchAll(/(\d+(?:[.,]\d+)?)\s*(gold|silver|copper|g|s|c)\b/g)) {
    const amount = parseFloat(m[1].replace(",", "."));
    price += amount * (m[2][0] === "g" ? 10000 : m[2][0] === "s" ? 100 : 1);
  }
  if (price > 0) facts.maxPrice = round(price);
  // The request without its price is all the model is shown: it can't get wrong what it never sees.
  const phrase = new RegExp(String.raw`(?:\b(?:for\s+)?(?:under|below|less than|at most|no more than|cheaper than|up to|max|maximum)\s+)?(?:${COIN}\s*(?:and\s+)?)+(?:(?:each|or less|max)\b)?`, "gi");
  facts.withoutPrice = request.replace(phrase, " ").split(/\s+/).filter(Boolean).join(" ").replace(/^[ ,.;:-]+|[ ,.;:-]+$/g, "");

  const range = first(String.raw`${LEVEL}\s*(\d{1,2})\s*(?:-|–|to|and|through)\s*(?:${LEVEL}\s*)?(\d{1,2})\b`, text)
    || first(String.raw`between\s+${LEVEL}\s*(\d{1,2})\s+and\s+(?:${LEVEL}\s*)?(\d{1,2})\b`, text);
  const atLeast = !range && (first(String.raw`(?:at least|over|above|from|minimum|min)\s+${LEVEL}\s*(\d{1,2})\b`, text)
    || first(String.raw`${LEVEL}\s*(\d{1,2})\s*(?:\+|and up|and above|or higher|or above)`, text));
  const upTo = !range && !atLeast && first(String.raw`${LEVEL}\s*(\d{1,2})\b`, text);
  if (range) {
    facts.minLevel = Math.min(+range[1], +range[2]);
    facts.maxLevel = Math.max(+range[1], +range[2]);
  } else if (atLeast) {
    facts.minLevel = +atLeast[1];
  } else if (upTo) {
    // "under level 30" and "for a level 40 rogue" both mean things usable at that level.
    facts.maxLevel = +upTo[1];
  } else {
    facts.hasUnreadLevel = has(String.raw`\b${LEVEL}\b`, text) && /\d/.test(text);
  }

  facts.rarity = RARITIES.find(([words]) => has(String.raw`\b(?:${words})\b`, text))?.[1] ?? null;
  facts.slot = SLOT_WORDS.find(([words]) => has(String.raw`\b(?:${words})s?\b`, text))?.[1] ?? null;
  facts.wantsExpensive = has(String.raw`\b(?:expensive|priciest|highest|costliest|dearest)\b`, text);
  facts.wantsCheap = !facts.wantsExpensive && has(String.raw`\b(?:cheap|cheaper|cheapest|lowest|bargain|bargains|inexpensive|affordable|budget)\b`, text);
  return facts;
}
const isSlotOrRarityWord = (word) => [...SLOT_WORDS, ...RARITIES].some(([words]) => has(String.raw`^(?:${words})s?$`, word));

// ---------- reading a model's reply ----------
/// The JSON object in a reply, which models often wrap in a code fence or a sentence.
export function jsonObject(reply) {
  const start = reply.indexOf("{"), end = reply.lastIndexOf("}");
  if (start < 0 || end <= start) return null;
  try {
    const value = JSON.parse(reply.slice(start, end + 1));
    return value && typeof value === "object" && !Array.isArray(value) ? value : null;
  } catch { return null; }
}
/// A reply's top-level fields. When the JSON is broken, usually because a small model ran on until it was cut
/// off, the fields it did finish are still read.
export function fields(reply) {
  const json = jsonObject(reply);
  if (json) return json;
  const found = {};
  for (const m of reply.matchAll(/"(\w+)"\s*:\s*(?:"([^"]*)"|(-?\d{1,9}(?:\.\d{1,6})?)(?![\d.])|(null|true|false))/g)) {
    if (m[1] in found) continue;
    found[m[1]] = m[2] !== undefined ? m[2] : m[3] !== undefined ? Number(m[3]) : m[4] === "null" ? null : m[4] === "true";
  }
  return Object.keys(found).length ? found : null;
}
/// Whether some writing states a figure that isn't in what the model was given. Prices and percentages have to
/// match one that was given in full, so "2g" doesn't pass for "2g 15s"; other numbers just have to appear.
export function inventsNumbers(text, source) {
  const figures = (value) => {
    let rest = value.replace(/(?<=\d),(?=\d)/g, "");
    const exact = new Set();
    for (const re of [/\d+g(?: \d+s)?(?: \d+c)?\b|\d+s(?: \d+c)?\b|\d+c\b/g, /\d+(?:\.\d+)?%/g]) {
      rest = rest.replace(re, (m) => { exact.add(m); return " "; });
    }
    return { exact, loose: rest.split(/\D+/).filter(Boolean) };
  };
  const written = figures(text), given = figures(source);
  const everyDigit = new Set(source.split(/\D+/).filter(Boolean));
  return [...written.exact].some((f) => !given.exact.has(f)) || written.loose.some((n) => !everyDigit.has(n));
}

/// Whether some writing states a number at all, in digits or spelled out ("twenty-three listings"). Reasons are
/// shown beside the page's own figures, so a number in one can only repeat them or get them wrong. "One" is
/// left alone: it is far more often a word than a count.
const NUMBER_WORD = /\b(?:two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|(?:thir|four|fif|six|seven|eigh|nine)teen|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|hundred|thousand|million)\b/i;
export const statesNumber = (text) => /\d/.test(text) || NUMBER_WORD.test(text);

// ---------- Ask: plain words into a search ----------
export const ASK_INSTRUCTIONS = `You turn a player's request into a search of a fantasy game's auction house. Reply with one JSON object and nothing else. Use null for anything the request does not mention.

"kind": the one line from the list of kinds that fits best, copied exactly, or null.
"name": only when they name one specific item, such as "copper ore": those words. Otherwise null. Never put the kind, a colour, a level or a price in the name.
"minLevel", "maxLevel": the level needed to use the item, 1 to 60, only if they give a level. "for a level 40 character" is maxLevel. "at least level 50" is minLevel.

Kinds:
${KINDS.join("\n")}

Examples:
Request: cheap healing potions
{"kind": "Consumables > Potions", "name": "healing", "minLevel": null, "maxLevel": null}
Request: blue leather gloves for a level 40 rogue
{"kind": "Armor > Leather", "name": null, "minLevel": null, "maxLevel": 40}
Request: what herbs are for sale
{"kind": "Trade Goods > Herbs", "name": null, "minLevel": null, "maxLevel": null}
Request: iron bar
{"kind": null, "name": "iron bar", "minLevel": null, "maxLevel": null}
Request: most expensive epic two handed swords
{"kind": "Weapons > Two-Handed Swords", "name": null, "minLevel": null, "maxLevel": null}
Request: something to carry more stuff
{"kind": "Containers > Bags", "name": null, "minLevel": null, "maxLevel": null}`;

export const askPrompt = (question) => `Request: ${question.trim()}`;

/// Whether any item's name contains some text, for telling a real item name from a paraphrase. Given a
/// filter, only items of its category and type count: "ammo" is a real name, but not of any bullet.
export function nameChecker(names) {
  const all = Object.values(names).map((n) => [n[0].toLowerCase(), n[2], n[3]]);
  return (text, filter = null) => {
    const needle = text.trim().toLowerCase();
    if (needle.length < MIN_SEARCH) return false;
    const cat = category(filter?.category), type = subOf(cat, filter?.sub);
    const kinds = cat ? (type ? [type] : cat.subs) : null;
    return all.some(([name, cls, sub]) => name.includes(needle) && (!kinds || kinds.some((k) => k.cls === cls && k.subs.includes(sub))));
  };
}
/// The one category with a type of this name. Null for names several share, like Cloth or Leather.
function onlyCategoryWithType(name) {
  const homes = CATEGORIES.filter((c) => c.subs.some((s) => same(s.name, name)));
  return homes.length === 1 ? [homes[0], homes[0].subs.find((s) => same(s.name, name))] : null;
}
/// Every word of the name only repeats the category, type, slot or rarity already chosen.
function addsNothing(name, filter) {
  const words = (text) => text.toLowerCase().split(/[^\p{L}]+/u).filter(Boolean).map((w) => (w.endsWith("s") ? w.slice(0, -1) : w));
  if (!filter.category) return false;
  const chosen = new Set([...words(filter.category), ...words(filter.sub || "")]);
  return words(name).every((w) => chosen.has(w) || isSlotOrRarityWord(w));
}

/// Builds the search from the model's reply and the request itself. The model says what kind of item is meant
/// and whether an item was named; price, rarity and slot come from the request's own words, and so do levels
/// whenever they're written plainly. A name is kept only if some item really has it.
export function filterFromReply(reply, request, knows = null) {
  const facts = requestFacts(request);
  // A request that is only a price ("anything under 5 silver") never reaches a model.
  const json = fields(reply) || (facts.withoutPrice === "" ? {} : null);
  if (!json) throw new Unreadable();
  const filter = emptyFilter();
  const text = (key) => {
    const value = typeof json[key] === "string" ? json[key].trim() : "";
    return value && value.toLowerCase() !== "null" ? value : null;
  };
  const number = (key) => {
    const value = typeof json[key] === "string" ? Number(json[key]) : json[key];
    return typeof value === "number" && isFinite(value) ? Math.trunc(value) : null;
  };

  const kind = text("kind");
  if (kind) {
    const parts = kind.split(">").map((p) => p.trim());
    const cat = CATEGORIES.find((c) => same(c.name, parts[0]));
    const type = parts.length > 1 ? cat?.subs.find((s) => same(s.name, parts[1])) : null;
    // The right type under the wrong heading, such as "Trade Goods > Food & Drink".
    const home = !type && parts.length > 1 ? onlyCategoryWithType(parts[1]) : null;
    if (type) { filter.category = cat.name; filter.sub = type.name; }
    else if (home) { filter.category = home[0].name; filter.sub = home[1].name; }
    else if (cat) filter.category = cat.name;
  }
  // Somewhere it's worn means armor, whatever else was understood. Rings, necklaces, trinkets, cloaks and the
  // like aren't cloth, leather, mail or plate.
  if (facts.slot) {
    const hasMaterial = ["head", "shoulder", "chest", "wrist", "hands", "waist", "legs", "feet"].includes(facts.slot);
    if (!category(filter.category)?.hasSlots || !hasMaterial) { filter.category = "Armor"; filter.sub = null; }
    filter.slot = facts.slot;
  }
  const name = text("name");
  if (name && !addsNothing(name, filter)) {
    // Models like to hand the request back as a "name". Keep it only if an item is really called that.
    const singular = name.toLowerCase().endsWith("s") ? name.slice(0, -1) : name;
    if (!knows) filter.text = name;
    else if (knows(name, filter)) filter.text = name;
    else if (knows(singular, filter)) filter.text = singular;
  }

  const minLevel = facts.hasUnreadLevel ? number("minLevel") : facts.minLevel;
  const maxLevel = facts.hasUnreadLevel ? number("maxLevel") : facts.maxLevel;
  if (minLevel != null && minLevel > 1 && minLevel <= MAX_LEVEL) filter.minLevel = minLevel;
  if (maxLevel != null && maxLevel >= 1 && maxLevel < MAX_LEVEL) filter.maxLevel = maxLevel;
  if (filter.minLevel != null && filter.maxLevel != null && filter.minLevel > filter.maxLevel) filter.minLevel = null;

  if (facts.rarity > 0) filter.minQuality = facts.rarity;
  filter.maxPrice = facts.maxPrice;
  // Cheapest first whenever price is the point; most expensive first only when asked.
  if (facts.wantsCheap || facts.wantsExpensive || facts.maxPrice != null) filter.sort = "price";
  filter.descending = facts.wantsExpensive;
  if (!canSearch(filter)) throw new Unreadable();
  return filter;
}

/// Turns a request into a search. Something that is simply an item's name needs no model at all.
export async function ask(question, engine, knows = null) {
  question = question.trim();
  if (knows?.(question)) return { filter: { ...emptyFilter(), text: question }, source: null };
  const wanted = requestFacts(question).withoutPrice;
  if (!wanted) return { filter: filterFromReply("", question, knows), source: null };
  const attempt = async (route) => {
    const answer = await engine.answer(askPrompt(wanted), ASK_INSTRUCTIONS, route);
    return { filter: filterFromReply(answer.text, question, knows), source: answer.source };
  };
  try {
    return await attempt("deviceFirst");
  } catch (err) {
    if (!(err instanceof Unreadable)) throw err;
    // A small model now and then rambles instead of answering. Ask once more, the other model first.
    return attempt("cloudFirst");
  }
}

/// "Cloth · Chest · Uncommon or better · up to level 30 · under 2g": what the search became.
export function askSummary(filter) {
  const parts = [];
  if (filter.text.trim()) parts.push(`“${filter.text.trim()}”`);
  if (filter.category) {
    parts.push(filter.sub || filter.category);
    if (filter.slot) parts.push(slotTitle(filter.slot));
  }
  if (filter.minQuality != null && QUALITY[filter.minQuality]) parts.push(`${QUALITY[filter.minQuality]} or better`);
  if (filter.minLevel != null && filter.maxLevel != null) parts.push(`level ${filter.minLevel}–${filter.maxLevel}`);
  else if (filter.minLevel != null) parts.push(`level ${filter.minLevel}+`);
  else if (filter.maxLevel != null) parts.push(`up to level ${filter.maxLevel}`);
  if (filter.maxPrice != null) parts.push(`under ${moneyText(filter.maxPrice)}`);
  return parts.join(" · ");
}

// ---------- Price read: is now a good time? ----------
export const VERDICT_TITLE = { buy: "A good time to buy", sell: "A good time to sell", fair: "A fair price right now", unclear: "Too early to say" };
export const READ_INSTRUCTIONS = "You help a player trading on a fantasy game's auction house. You are given the verdict on an item's price and the notes behind it. Explain the verdict to the player in two short, friendly sentences, using only the notes. Keep every percentage exactly as written, and do not state any price or any other number. Do not change the verdict or give other advice. No lists, no headings.";
/// Below or above the usual price by this much is worth acting on.
const NOTABLE = 0.15;

/// The verdict and its reasons, worked out from the numbers; the model never decides this. Cheap against the
/// usual price is a time to buy, dear a time to sell; with no usual price yet, where it sits in the last three
/// days' range decides. The notes give percentages but no prices: the prices are on the page already, and a
/// model handed several will sooner or later swap them round.
/// `price` is { min, qty, usual }; `hourly` is the history's hourly points, [time, min, market, quantity].
export function priceRead(price, vendor, hourly = []) {
  const percent = (change) => Math.round(Math.abs(change) * 100);
  const lows = hourly.map((p) => p[1]);
  let verdict = "unclear";
  const notes = [];
  if (price.usual > 0) {
    const change = price.min / price.usual - 1;
    if (change <= -NOTABLE) { verdict = "buy"; notes.push(`It's selling ${percent(change)}% below its usual price.`); }
    else if (change >= NOTABLE) { verdict = "sell"; notes.push(`It's selling ${percent(change)}% above its usual price.`); }
    else { verdict = "fair"; notes.push("It's selling close to its usual price."); }
  } else if (hourly.length >= 12 && Math.max(...lows) > Math.min(...lows)) {
    const low = Math.min(...lows), high = Math.max(...lows), place = (price.min - low) / (high - low);
    if (place <= 0.2) { verdict = "buy"; notes.push("It's near its lowest price of the last 3 days."); }
    else if (place >= 0.8) { verdict = "sell"; notes.push("It's near its highest price of the last 3 days."); }
    else { verdict = "fair"; notes.push("It's in the middle of where its price has been over the last 3 days."); }
  } else {
    notes.push("There isn't enough price history yet to say what it usually sells for.");
  }
  if (hourly.length > 1) {
    const start = hourly[0], end = hourly[hourly.length - 1];
    if (start[1] > 0) {
      const change = end[1] / start[1] - 1;
      if (Math.abs(change) >= 0.1) notes.push(`The price has ${change > 0 ? "risen" : "fallen"} ${percent(change)}% over the last 3 days.`);
    }
    if (start[3] > 0) {
      const change = end[3] / start[3] - 1;
      if (change >= 0.25) notes.push(`There is ${percent(change)}% more listed than 3 days ago, which tends to push the price down.`);
      else if (change <= -0.25) notes.push(`There is ${percent(change)}% less listed than 3 days ago, which tends to push the price up.`);
    }
  }
  if (vendor > 0 && price.min < vendor) notes.push("A vendor pays more than this costs, so it can be sold to a vendor at a profit.");
  else if (vendor > 0 && price.min <= vendor * 1.15) notes.push("A vendor pays nearly as much as it costs, so there's little to lose buying it.");
  if (price.qty <= 3) notes.push(price.qty === 1 ? "Only 1 is listed, so one sale can change the price a lot." : `Only ${price.qty} are listed, so one sale can change the price a lot.`);
  return { verdict, notes };
}
export const readPrompt = (name, read) => [`Item: ${name}`, `Verdict: ${VERDICT_TITLE[read.verdict]}`, "Notes:", ...read.notes.map((n) => `- ${n}`)].join("\n");

/// The model may only reword. An answer that adds a figure or argues for another verdict is thrown out.
export function isFaithful(text, read, prompt) {
  const lowered = text.toLowerCase();
  if (inventsNumbers(text, prompt)) return false;
  if (read.verdict !== "buy" && /\btime to (?:buy|purchase|pick|grab|stock up)\b/.test(lowered)) return false;
  if (read.verdict !== "sell" && /\btime to (?:sell|list|cash)\b/.test(lowered)) return false;
  return true;
}
/// The read in the model's words. If neither model gives a faithful answer, the notes stand as they are, so
/// there is always something true to show.
export async function explainRead(name, read, engine) {
  const prompt = readPrompt(name, read);
  for (const route of ["deviceFirst", "cloudFirst"]) {
    try {
      const answer = await engine.answer(prompt, READ_INSTRUCTIONS, route);
      const text = answer.text.trim();
      if (text && isFaithful(text, read, prompt)) return { text, source: answer.source };
    } catch { /* try the other way round, then fall back to the notes */ }
  }
  return { text: read.notes.join(" "), source: null };
}

// ---------- Brief: what to do with a budget tonight ----------
export const ACTION_TITLE = { buy: "Buy under price, resell", flip: "Buy, sell to a vendor", reset: "Buy up, relist higher" };
export const MAX_PICKS = 5;
/// Said in place of a summary the model left out or filled with figures of its own.
export const PLAIN_SUMMARY = "These are the picks that fit your gold, best first.";
export const BRIEF_INSTRUCTIONS = `You plan one evening of trading for a player on a fantasy game's auction house. You get their budget and a list of opportunities with the numbers already worked out. Pick up to five that fit the budget together and make the most money for the least risk. Reply with one JSON object and nothing else:
{"summary": "two plain sentences on the plan, with no numbers in them", "picks": [{"id": item id as a number, "why": "one short sentence with no numbers in it"}]}
"buy" means buy under the usual price and resell, which can take a while. "flip" means buy and sell to a vendor, which is certain. "reset" means buy every cheap listing of a material and relist higher, the riskiest. Only use ids from the list, best pick first. Never spend more than the budget in total.`;

/// What the budget can reach right now: the best of each list, one entry per item, few enough to fit an
/// on-device model too. Each list is the page's own, most profit first.
export function opportunities(budget, deals, flips, resets) {
  const fits = (o) => o.cost <= budget && o.profit > 0;
  const all = [
    ...deals.filter(fits).slice(0, 10).map((d) => ({ id: Number(d.id), action: "buy", units: d.units, cost: d.cost, profit: d.profit, percentOff: d.off })),
    ...flips.filter(fits).slice(0, 6).map((f) => ({ id: Number(f.id), action: "flip", units: f.units, cost: f.cost, profit: f.profit })),
    ...resets.filter(fits).slice(0, 8).map((r) => ({ id: Number(r.id), action: "reset", units: r.units, cost: r.cost, profit: r.profit, floor: r.floor })),
  ];
  const seen = new Set();
  return all.filter((o) => !seen.has(o.id) && seen.add(o.id));
}
export function briefPrompt(budget, options, nameOf) {
  const lines = [`Budget: ${moneyText(budget)}`, "", "Opportunities:"];
  for (const o of options) {
    const tail = o.action === "buy" ? `expected profit ${moneyText(o.profit)}, ${o.percentOff ?? 0}% under usual`
      : o.action === "flip" ? `certain profit ${moneyText(o.profit)}`
      : `expected profit ${moneyText(o.profit)}, a vendor would still pay ${moneyText(o.floor)}`;
    lines.push(`id ${o.id}, ${o.action}, ${nameOf(o.id)}: buy ${o.units} for ${moneyText(o.cost)}, ${tail}`);
  }
  return lines.join("\n");
}
/// Reads the plan. The model only chooses and explains; the numbers stay the page's own. Picks it made up are
/// dropped, so is anything that would take the plan over budget, and so is any sentence with a figure in it.
export function briefFromReply(reply, options, budget) {
  const json = jsonObject(reply);
  if (!json) throw new Unreadable();
  // The page shows every figure itself, so a sentence with one in it only risks being wrong.
  const grounded = (value) => (typeof value === "string" && value.trim() && !statesNumber(value) ? value.trim() : null);
  const offered = new Map(options.map((o) => [o.id, o]));
  const seen = new Set(), picks = [];
  let spent = 0;
  for (const pick of Array.isArray(json.picks) ? json.picks : []) {
    if (picks.length >= MAX_PICKS) break;
    const id = Number(pick?.id), option = offered.get(id);
    if (!option || seen.has(id) || spent + option.cost > budget) continue;
    seen.add(id);
    spent += option.cost;
    picks.push({ ...option, why: grounded(pick.why) || "" });
  }
  if (!picks.length) throw new Unreadable();
  return { summary: grounded(json.summary) || PLAIN_SUMMARY, picks,
    cost: picks.reduce((sum, p) => sum + p.cost, 0), profit: picks.reduce((sum, p) => sum + p.profit, 0) };
}
export async function writeBrief(budget, options, nameOf, engine) {
  const prompt = briefPrompt(budget, options, nameOf);
  const attempt = async (route) => {
    const answer = await engine.answer(prompt, BRIEF_INSTRUCTIONS, route);
    return { ...briefFromReply(answer.text, options, budget), source: answer.source };
  };
  try {
    return await attempt("cloudFirst");
  } catch (err) {
    if (!(err instanceof Unreadable)) throw err;
    return attempt("deviceFirst");
  }
}

// ---------- Scan: the best deals in one category, or across the whole market ----------
export const SCAN_ALL = "Whole market";
/// What a scan can cover: the whole market, or one of the in-game browse categories.
export const SCAN_SCOPES = [SCAN_ALL, ...CATEGORIES.map((c) => c.name)];
/// The scopes to offer. The whole market can be switched off remotely (it always goes to the cloud first),
/// which leaves the categories.
export const scanScopes = (wholeMarket) => (wholeMarket ? SCAN_SCOPES : SCAN_SCOPES.slice(1));
export const MAX_SCAN_PICKS = 5;
/// One category's deals fit an on-device model. The whole market takes the best few of every category.
const SCAN_CANDIDATES = 10, SCAN_PER_CATEGORY = 3, SCAN_MARKET_CANDIDATES = 24;
/// With this few listed, an item's usual price rests on very little.
const THIN = 3;
export const SCAN_INSTRUCTIONS = `You scout a fantasy game's auction house for a trader. You get notes on one part of the market and a list of items selling under their usual price, with the numbers already worked out. Pick the five best to buy and resell, or all of them if there are fewer than five, weighing profit against risk. With very few listed, the usual price is less certain. With many listed, there are more sellers to compete with. An item a vendor would buy back for most of its cost is safe. Say nothing about demand or how fast an item sells: the list doesn't show it. Reply with one JSON object and nothing else:
{"take": "one plain sentence on what stands out among these deals, with no numbers in it, not even spelled out", "picks": [{"id": item id as a number, "why": "one short sentence with no numbers in it, not even spelled out"}]}
Only use ids from the list, best pick first.`;

const categoryOf = (n) => CATEGORIES.find((c) => c.subs.some((s) => s.cls === n[2] && s.subs.includes(n[3]))) || null;
const typeOf = (cat, n) => cat.subs.find((s) => s.cls === n[2] && s.subs.includes(n[3]));
const inScope = (scope, cat) => !!cat && (scope === SCAN_ALL || cat.name === scope);

/// The deals a scan weighs. `deals` is the page's own list, most profit first, so the settings already apply;
/// `names[id]` is an items.json row and `priceOf(id)` the item's price or null.
export function scanCandidates(scope, deals, names, priceOf) {
  const rows = [];
  for (const d of deals) {
    const n = names[d.id], cat = n && categoryOf(n);
    if (!inScope(scope, cat)) continue;
    rows.push({ id: Number(d.id), category: cat.name, quality: n[1], units: d.units, cost: d.cost, profit: d.profit, percentOff: d.off,
      listed: priceOf(d.id)?.qty ?? d.qty, vendorBack: (n[4] || 0) * d.units });
  }
  if (scope !== SCAN_ALL) return rows.slice(0, SCAN_CANDIDATES);
  const taken = {};
  return rows.filter((r) => (taken[r.category] = (taken[r.category] || 0) + 1) <= SCAN_PER_CATEGORY).slice(0, SCAN_MARKET_CANDIDATES);
}

/// What the numbers say about this part of the market, in sentences the page shows as they are. They are
/// worked out here and given to the model as background; it never counts anything, and it isn't asked to
/// reword them: a small model turned "16% of the items are selling under their usual price" into "a 16%
/// discount on many items".
export function scanNotes(scope, deals, names, priceOf) {
  const where = scope === SCAN_ALL ? "on the auction house" : `in ${scope}`;
  let known = 0, under = 0;
  for (const [id, n] of Object.entries(names)) {
    const p = priceOf(id);
    if (!p || !(p.usual > 0) || !inScope(scope, categoryOf(n))) continue;
    known++;
    if (p.min <= p.usual * (1 - NOTABLE)) under++;
  }
  const mine = deals.filter((d) => names[d.id] && inScope(scope, categoryOf(names[d.id])));
  const notes = [];
  if (known) notes.push(`${Math.round(under / known * 100)}% of the items listed ${where} are selling at least ${Math.round(NOTABLE * 100)}% under their usual price.`);
  if (mine.length) {
    const counts = {};
    for (const d of mine) {
      const n = names[d.id], cat = categoryOf(n), key = scope === SCAN_ALL ? cat.name : typeOf(cat, n).name;
      counts[key] = (counts[key] || 0) + 1;
    }
    const [top, most] = Object.entries(counts).sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0]))[0];
    if (Object.keys(counts).length > 1 && most / mine.length >= 0.3) notes.push(`More of the deals are in ${top} than anywhere else.`);
    const thin = mine.filter((d) => (priceOf(d.id)?.qty ?? d.qty) <= THIN).length / mine.length;
    if (thin >= 0.4) notes.push(`${Math.round(thin * 100)}% of the deals have ${THIN} or fewer listed, so their usual price is less certain.`);
  }
  return notes;
}

export function scanPrompt(scope, notes, candidates, nameOf) {
  const lines = [`Part of the market: ${scope}`, "Notes:", ...notes.map((n) => `- ${n}`), "", "Items under their usual price:"];
  for (const c of candidates) {
    const back = c.vendorBack > 0 ? `, a vendor would pay back ${moneyText(c.vendorBack)}` : "";
    lines.push(`id ${c.id}, ${QUALITY[c.quality] || "Common"}, ${nameOf(c.id)}: buy ${c.units} for ${moneyText(c.cost)}, ${c.percentOff}% under usual, expected profit ${moneyText(c.profit)}, ${c.listed} listed${back}`);
  }
  return lines.join("\n");
}

/// Reads the scan. The model only ranks and explains: picks it made up are dropped, and so is any sentence of
/// its own with a number in it, since the page shows every figure itself.
export function scanFromReply(reply, candidates) {
  const json = jsonObject(reply);
  if (!json) throw new Unreadable();
  // The quick model often answers in lower case with no full stop, so its sentences are tidied to read as one.
  const sentence = (text) => { const s = text[0].toUpperCase() + text.slice(1); return /[.!?]$/.test(s) ? s : `${s}.`; };
  const grounded = (value) => (typeof value === "string" && value.trim() && !statesNumber(value) ? sentence(value.trim()) : "");
  const offered = new Map(candidates.map((c) => [c.id, c]));
  const seen = new Set(), picks = [];
  for (const pick of Array.isArray(json.picks) ? json.picks : []) {
    if (picks.length >= MAX_SCAN_PICKS) break;
    const id = Number(pick?.id), candidate = offered.get(id);
    if (!candidate || seen.has(id)) continue;
    seen.add(id);
    picks.push({ ...candidate, why: grounded(pick.why) });
  }
  if (!picks.length) throw new Unreadable();
  return { take: grounded(json.take), picks };
}

/// One category goes to the device's own model first: it is a short list, and nothing leaves the device. The
/// whole market is a long one, so it goes to the cloud first. Either way the other model is the fallback.
export async function runScan(scope, candidates, notes, nameOf, engine) {
  const prompt = scanPrompt(scope, notes, candidates, nameOf);
  const order = scope === SCAN_ALL ? ["cloudFirst", "deviceFirst"] : ["deviceFirst", "cloudFirst"];
  const attempt = async (route) => {
    const answer = await engine.answer(prompt, SCAN_INSTRUCTIONS, route);
    return { ...scanFromReply(answer.text, candidates), notes, source: answer.source, scope };
  };
  try {
    return await attempt(order[0]);
  } catch (err) {
    if (!(err instanceof Unreadable)) throw err;
    return attempt(order[1]);
  }
}
