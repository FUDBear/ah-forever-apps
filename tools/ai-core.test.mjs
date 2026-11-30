// Tests for the web app's AI logic (public/ai-core.js). They mirror ios/AHForeverTests/MarketAITests.swift,
// so the two apps read a request, a price and a plan the same way. Run from the repo root:
//   node --test tools/ai-core.test.mjs
import assert from "node:assert/strict";
import { test } from "node:test";
import * as ai from "../public/ai-core.js";

/// Answers with whatever the test hands it, and remembers what it was asked.
function fakeEngine(reply, source = "device") {
  const engine = { reply, source, failure: null, prompts: [], routes: [],
    async answer(prompt, _instructions, route) {
      engine.prompts.push(prompt); engine.routes.push(route);
      if (engine.failure) throw engine.failure;
      return { text: engine.reply, source: engine.source };
    } };
  return engine;
}
/// An items.json row: [name, quality, class, subclass, vendor, icon, required level, item level, slot, bind].
const info = (name, { q = 1, cls = 7, sub = 0, level = 1, slot = "NON_EQUIP" } = {}) => [name, q, cls, sub, 0, 1, level, 1, slot, null];
const kindOf = (f) => (f.sub ? `${f.category} > ${f.sub}` : f.category);

test("adds up every coin named", () => {
  assert.equal(ai.requestFacts("swords under 5 gold").maxPrice, 50_000);
  assert.equal(ai.requestFacts("a ring under 2g 50s").maxPrice, 25_000);
  assert.equal(ai.requestFacts("bandages for 20s or less").maxPrice, 2_000);
  assert.equal(ai.requestFacts("herbs at 1.5 silver and 20 copper").maxPrice, 170);
  assert.equal(ai.requestFacts("2 swords for a level 30 character").maxPrice, null);
});

test("reads levels the ways people write them", () => {
  const levels = (text) => { const f = ai.requestFacts(text); return [f.minLevel, f.maxLevel]; };
  assert.deepEqual(levels("cloth chest under level 30"), [null, 30]);
  assert.deepEqual(levels("gloves for a level 40 rogue"), [null, 40]);
  assert.deepEqual(levels("mail between level 20 and 30"), [20, 30]);
  assert.deepEqual(levels("maces lvl 30-40"), [30, 40]);
  assert.deepEqual(levels("mace level 40 to level 30"), [30, 40]);
  assert.deepEqual(levels("plate boots level 45+"), [45, null]);
  assert.deepEqual(levels("at least level 50 axes"), [50, null]);
  assert.deepEqual(levels("swords under 5 gold"), [null, null]);
  assert.equal(ai.requestFacts("a wand, I'm 15 levels in").hasUnreadLevel, true);
  assert.equal(ai.requestFacts("something to level blacksmithing").hasUnreadLevel, false);
  assert.equal(ai.requestFacts("gloves for a level 40 rogue").hasUnreadLevel, false);
});

test("reads rarity, slot and cheap or expensive", () => {
  assert.equal(ai.requestFacts("green cloth chest").rarity, 2);
  assert.equal(ai.requestFacts("Blue swords").rarity, 3);
  assert.equal(ai.requestFacts("purple axe").rarity, 4);
  assert.equal(ai.requestFacts("uncommon rings").rarity, 2);
  assert.equal(ai.requestFacts("common herbs").rarity, 1);
  assert.equal(ai.requestFacts("copper ore").rarity, null);
  assert.equal(ai.requestFacts("leather gloves").slot, "hands");
  assert.equal(ai.requestFacts("mail shoulders").slot, "shoulder");
  assert.equal(ai.requestFacts("plate boots").slot, "feet");
  assert.equal(ai.requestFacts("a ring for my mage").slot, "finger");
  assert.equal(ai.requestFacts("cloaks").slot, "back");
  assert.equal(ai.requestFacts("two handed swords").slot, null);
  assert.equal(ai.requestFacts("healing potions").slot, null);
  assert.equal(ai.requestFacts("cheapest bags").wantsCheap, true);
  assert.equal(ai.requestFacts("most expensive epic daggers").wantsExpensive, true);
  assert.equal(ai.requestFacts("most expensive epic daggers").wantsCheap, false);
  assert.equal(ai.requestFacts("copper ore").wantsCheap, false);
});

test("takes the price out of what the model sees", () => {
  assert.equal(ai.requestFacts("a ring for a level 30 mage under 2g 50s").withoutPrice, "a ring for a level 30 mage");
  assert.equal(ai.requestFacts("Blue swords under 5 gold").withoutPrice, "Blue swords");
  assert.equal(ai.requestFacts("a cloak for under 1g").withoutPrice, "a cloak");
  assert.equal(ai.requestFacts("copper ore").withoutPrice, "copper ore");
  assert.equal(ai.requestFacts("under 5 silver").withoutPrice, "");
});

test("the model picks the kind and the request gives the rest", () => {
  const f = ai.filterFromReply('{"kind": "Armor > Cloth", "name": null, "minLevel": null, "maxLevel": 12}',
    "cheap green cloth chest under level 30 for under 2g 50s");
  assert.deepEqual(f, { text: "", category: "Armor", sub: "Cloth", slot: "chest", minLevel: null, maxLevel: 30,
    minQuality: 2, maxPrice: 25_000, sort: "price", descending: false });
});

test("numbers the model makes up are ignored", () => {
  const f = ai.filterFromReply('{"kind": "Armor > Shields", "name": null, "minLevel": 1, "maxLevel": 40, "rarity": "epic", "maxPriceGold": 10, "price": 3, "slot": "chest", "highestFirst": true}',
    "a shield for my warrior");
  assert.deepEqual(f, { ...ai.emptyFilter(), category: "Armor", sub: "Shields" });
});

test("the model's levels count only when the request's could not be read", () => {
  const reply = '{"kind": "Weapons > Wands", "name": null, "minLevel": null, "maxLevel": 15}';
  assert.equal(ai.filterFromReply(reply, "a wand, I'm 15 levels in").maxLevel, 15);
  assert.equal(ai.filterFromReply(reply, "a wand for my priest").maxLevel, null);
});

test("reads a reply in a code fence, and one that was cut off", () => {
  const fenced = ai.filterFromReply('Sure! Here\'s the search:\n```json\n{"kind": "consumables > POTIONS", "name": "swiftness"}\n```', "swiftness potions");
  assert.equal(fenced.text, "swiftness");
  assert.equal(kindOf(fenced), "Consumables > Potions");
  const cut = ai.filterFromReply('```json { "kind": "Weapons > Daggers", "name": null, "maxLevel": 60, "price": 2000000000000000000000000000000', "daggers");
  assert.equal(kindOf(cut), "Weapons > Daggers");
});

test("a type under the wrong heading is put right", () => {
  assert.equal(kindOf(ai.filterFromReply('{"kind": "Trade Goods > Food & Drink"}', "food for my pet")), "Consumables > Food & Drink");
  // "Cloth" is a type of both armor and trade goods, so a made-up heading can't be put right.
  assert.throws(() => ai.filterFromReply('{"kind": "Mounts > Cloth"}', "cloth"), ai.Unreadable);
  assert.equal(kindOf(ai.filterFromReply('{"kind": "Trade Goods > Horses"}', "horses")), "Trade Goods");
});

test("a name is kept only if an item has it and it adds something", () => {
  const knows = ai.nameChecker({ 1: info("Minor Healing Potion", { cls: 0, sub: 1 }), 2: info("Plate Boots of Might", { cls: 4, sub: 4 }),
    3: info("Linen Bag", { cls: 1 }), 4: info("Small Ammo Pouch", { cls: 11, sub: 3 }) });
  const name = (reply, request) => ai.filterFromReply(reply, request, knows).text;
  assert.equal(name('{"kind": "Consumables > Potions", "name": "healing"}', "cheap healing potions"), "healing");
  assert.equal(name('{"kind": "Weapons > Daggers", "name": "most expensive epic daggers"}', "most expensive epic daggers"), "");
  assert.equal(name('{"kind": "Armor > Plate", "name": "plate boots"}', "plate boots"), "");
  assert.equal(name('{"kind": "Containers > Bags", "name": "Bags"}', "bags"), "");
  assert.equal(name('{"kind": null, "name": "linen bags"}', "linen bags"), "linen bag");
  // A real name, but of nothing in the category chosen.
  assert.equal(name('{"kind": "Projectiles > Bullets", "name": "ammo"}', "ammo for my gun"), "");
  assert.equal(name('{"kind": "Quivers > Ammo Pouches", "name": "small"}', "a small ammo pouch"), "small");
});

test("jewellery and cloaks drop the armor type", () => {
  const ring = ai.filterFromReply('{"kind": "Armor > Librams", "name": null}', "a ring for a level 30 mage");
  assert.deepEqual([ring.category, ring.sub, ring.slot, ring.maxLevel], ["Armor", null, "finger", 30]);
  const gloves = ai.filterFromReply('{"kind": "Armor > Leather", "name": null}', "leather gloves");
  assert.deepEqual([kindOf(gloves), gloves.slot], ["Armor > Leather", "hands"]);
  // Somewhere it's worn means armor even when the model said otherwise.
  const boots = ai.filterFromReply('{"kind": "Weapons > Guns", "name": null}', "boots");
  assert.deepEqual([boots.category, boots.sub, boots.slot], ["Armor", null, "feet"]);
});

test("most expensive sorts highest first, and a reply that says nothing is unreadable", () => {
  const f = ai.filterFromReply('{"kind": "Weapons > Daggers"}', "most expensive epic daggers");
  assert.deepEqual([f.sort, f.descending, f.minQuality], ["price", true, 4]);
  assert.throws(() => ai.filterFromReply("I can't help with that.", "hello"), ai.Unreadable);
  assert.throws(() => ai.filterFromReply('{"name": null, "kind": null}', "hello"), ai.Unreadable);
  assert.throws(() => ai.filterFromReply('{"name": "a"}', "a"), ai.Unreadable);
});

test("the instructions name every kind and fit an on-device model", () => {
  assert.equal(ai.KINDS.length, ai.CATEGORIES.length + ai.CATEGORIES.reduce((n, c) => n + c.subs.length, 0));
  for (const kind of ai.KINDS) assert.ok(ai.ASK_INSTRUCTIONS.includes(`\n${kind}\n`), kind);
  assert.ok(ai.ASK_INSTRUCTIONS.length < 5_000);
});

test("ask shows the model the request without its price", async () => {
  const engine = fakeEngine('{"kind": "Trade Goods > Herbs", "name": null}');
  const result = await ai.ask("  cheap herbs under 10 silver ", engine);
  assert.deepEqual(engine.prompts, ["Request: cheap herbs"]);
  assert.deepEqual(engine.routes, ["deviceFirst"]);
  assert.equal(result.source, "device");
  assert.deepEqual([kindOf(result.filter), result.filter.maxPrice, result.filter.sort], ["Trade Goods > Herbs", 1_000, "price"]);
});

test("an item name or a bare price needs no model, and an unreadable answer is asked for once more", async () => {
  const engine = fakeEngine("never asked");
  const knows = ai.nameChecker({ 1: info("Copper Ore") });
  const named = await ai.ask("copper ore", engine, knows);
  assert.deepEqual([named.filter.text, named.source], ["copper ore", null]);
  const priced = await ai.ask("under 5 silver", engine, knows);
  assert.deepEqual([priced.filter.maxPrice, priced.source], [500, null]);
  assert.deepEqual(engine.prompts, []);
  const rambling = fakeEngine("I'd be happy to help!");
  await assert.rejects(ai.ask("swords", rambling), ai.Unreadable);
  assert.deepEqual(rambling.routes, ["deviceFirst", "cloudFirst"]);
});

test("summary says what the search became", () => {
  const f = ai.filterFromReply('{"kind": "Armor > Cloth", "name": "silk"}', "green silk cloth chest under level 30 under 2 gold");
  assert.equal(ai.askSummary(f), "“silk” · Cloth · Chest · Uncommon or better · up to level 30 · under 2g");
  assert.equal(ai.askSummary({ ...ai.emptyFilter(), minLevel: 10, maxLevel: 20 }), "level 10–20");
});

test("the filter keeps only listed items that match, cheapest first under a price limit", () => {
  const names = { 1: info("Linen Bag", { cls: 1 }), 2: info("Wool Bag", { cls: 1 }), 3: info("Silk Bag", { cls: 1 }), 4: info("Rune Bag", { cls: 1 }),
    5: info("Silk Robe", { q: 2, cls: 4, sub: 1, level: 20, slot: "ROBE" }), 6: info("Silk Boots", { q: 2, cls: 4, sub: 1, level: 20, slot: "FEET" }),
    7: info("Runecloth Robe", { q: 2, cls: 4, sub: 1, level: 50, slot: "CHEST" }), 8: info("Plain Robe", { q: 1, cls: 4, sub: 1, level: 5, slot: "ROBE" }) };
  const prices = { 1: 200, 2: 500, 3: 501, 5: 900, 6: 100, 7: 100, 8: 50 };
  const priceOf = (id) => (prices[id] ? { min: prices[id] } : null);
  const bags = ai.runFilter({ ...ai.emptyFilter(), category: "Containers", maxPrice: 500, sort: "price" }, names, priceOf);
  assert.deepEqual(bags.map((h) => h.id), ["1", "2"]);   // the unlisted bag has no price, so it can't be under any limit
  const chest = ai.runFilter({ ...ai.emptyFilter(), category: "Armor", sub: "Cloth", slot: "chest", maxLevel: 30, minQuality: 2 }, names, priceOf);
  assert.deepEqual(chest.map((h) => h.id), ["5"]);
  const dear = ai.runFilter({ ...ai.emptyFilter(), category: "Armor", sort: "price", descending: true }, names, priceOf);
  assert.deepEqual(dear.map((h) => h.id), ["5", "7", "6", "8"]);   // the two at the same price go by name
  assert.deepEqual(ai.runFilter(ai.emptyFilter(), names, priceOf), []);
});

// Hourly points whose lowest price and quantity run from the first value to the last.
const hourly = (prices, quantities) => prices.map((low, i) => [i, low, low, quantities?.[i] ?? 10]);

test("cheap against usual is a time to buy and dear a time to sell", () => {
  assert.deepEqual(ai.priceRead({ min: 8_000, qty: 60, usual: 10_000 }, 0), { verdict: "buy", notes: ["It's selling 20% below its usual price."] });
  assert.deepEqual(ai.priceRead({ min: 19_000, qty: 60, usual: 10_000 }, 0), { verdict: "sell", notes: ["It's selling 90% above its usual price."] });
  assert.deepEqual(ai.priceRead({ min: 10_900, qty: 60, usual: 10_000 }, 0), { verdict: "fair", notes: ["It's selling close to its usual price."] });
});

test("with no usual price the last three days decide", () => {
  const range = hourly([100, 200, 300, 400, 500, 600, 700, 800, 900, 1_000, 900, 800]);
  assert.equal(ai.priceRead({ min: 150, qty: 9, usual: null }, 0, range).verdict, "buy");
  assert.equal(ai.priceRead({ min: 950, qty: 9, usual: null }, 0, range).verdict, "sell");
  assert.equal(ai.priceRead({ min: 500, qty: 9, usual: null }, 0, range).verdict, "fair");
  assert.deepEqual(ai.priceRead({ min: 500, qty: 9, usual: null }, 0), { verdict: "unclear", notes: ["There isn't enough price history yet to say what it usually sells for."] });
});

test("notes cover trend, supply, vendor and thin supply, and none states a price", () => {
  assert.deepEqual(ai.priceRead({ min: 1_000, qty: 2, usual: 1_000 }, 950, hourly([1_250, 1_000], [40, 10])).notes, [
    "It's selling close to its usual price.",
    "The price has fallen 20% over the last 3 days.",
    "There is 75% less listed than 3 days ago, which tends to push the price up.",
    "A vendor pays nearly as much as it costs, so there's little to lose buying it.",
    "Only 2 are listed, so one sale can change the price a lot.",
  ]);
  assert.deepEqual(ai.priceRead({ min: 900, qty: 50, usual: 1_000 }, 950, hourly([800, 900], [10, 30])).notes, [
    "It's selling close to its usual price.",
    "The price has risen 13% over the last 3 days.",
    "There is 200% more listed than 3 days ago, which tends to push the price down.",
    "A vendor pays more than this costs, so it can be sold to a vendor at a profit.",
  ]);
  const read = ai.priceRead({ min: 123_456, qty: 1, usual: 500_000 }, 120_000, hourly([200_000, 123_456], [10, 1]));
  assert.equal(read.notes.length, 5);
  assert.equal(ai.inventsNumbers(read.notes.join(" "), "75% 38% 90% 3 1"), false);
});

test("an answer must keep the figures and the verdict", () => {
  const read = { verdict: "sell", notes: ["It's selling 90% above its usual price.", "The price has risen 20% over the last 3 days."] };
  const prompt = ai.readPrompt("Iron Bar", read);
  assert.equal(prompt, "Item: Iron Bar\nVerdict: A good time to sell\nNotes:\n- It's selling 90% above its usual price.\n- The price has risen 20% over the last 3 days.");
  assert.equal(ai.isFaithful("It's well above usual, 90% over, after rising 20% in 3 days. A good time to sell.", read, prompt), true);
  assert.equal(ai.isFaithful("It's selling for 2g 15s, which is 90% above usual.", read, prompt), false);
  assert.equal(ai.isFaithful("It's 95% above usual.", read, prompt), false);
  assert.equal(ai.isFaithful("At 90% above usual it's a good time to buy.", read, prompt), false);
  assert.equal(ai.isFaithful("It's 90% above usual, so it's a good time to purchase one.", read, prompt), false);
  const fair = { verdict: "fair", notes: ["It's selling close to its usual price."] };
  assert.equal(ai.isFaithful("It's a fair price to buy or sell right now.", fair, ai.readPrompt("Iron Bar", fair)), true);
  assert.equal(ai.isFaithful("It's near its usual price, a great time to list yours.", fair, ai.readPrompt("Iron Bar", fair)), false);
});

test("explain uses a faithful answer and falls back to the notes when none can be trusted", async () => {
  const read = { verdict: "buy", notes: ["It's selling 20% below its usual price.", "Only 1 is listed."] };
  const good = fakeEngine("\n  It's 20% under its usual price, so it's worth picking up.  \n");
  assert.deepEqual(await ai.explainRead("Iron Bar", read, good), { text: "It's 20% under its usual price, so it's worth picking up.", source: "device" });
  assert.deepEqual(good.routes, ["deviceFirst"]);
  const bad = fakeEngine("It's selling for 5s, which is a steal.");
  assert.deepEqual(await ai.explainRead("Iron Bar", read, bad), { text: "It's selling 20% below its usual price. Only 1 is listed.", source: null });
  assert.deepEqual(bad.routes, ["deviceFirst", "cloudFirst"]);
  bad.failure = new Error("offline");
  assert.equal((await ai.explainRead("Iron Bar", read, bad)).source, null);
});

test("prices and percentages must match in full", () => {
  const given = "It costs 2g 15s now, 20% below usual. Buy 8 over the last 3 days.";
  assert.equal(ai.inventsNumbers("At 2g 15s it is 20% under usual, after 3 days.", given), false);
  assert.equal(ai.inventsNumbers("At 2g it is a bargain.", given), true);
  assert.equal(ai.inventsNumbers("It is 15% under usual.", given), true);
  assert.equal(ai.inventsNumbers("It sells for 1.1g.", given), true);
  assert.equal(ai.inventsNumbers("Buy 9 of them.", given), true);
  assert.equal(ai.inventsNumbers("Buy 8 of them.", given), false);
  assert.equal(ai.inventsNumbers("No figures at all.", given), false);
  assert.equal(ai.inventsNumbers("It costs 1,250g.", "Price: 1,250g"), false);
});

const deal = (id, cost, profit) => ({ id, units: 3, cost, profit, off: 40 });
const flip = (id, cost, profit) => ({ id, units: 4, cost, profit });
const reset = (id, cost, profit) => ({ id, units: 9, cost, profit, floor: cost / 2 });

test("the brief offers only what the budget reaches, once per item, and stays small", () => {
  const options = ai.opportunities(10_000,
    [deal(1, 4_000, 900), deal(2, 20_000, 9_000), deal(3, 100, 0)], [flip(1, 500, 50), flip(4, 600, 60)], [reset(5, 10_000, 2_000), reset(6, 10_001, 5_000)]);
  assert.deepEqual(options.map((o) => [o.id, o.action]), [[1, "buy"], [4, "flip"], [5, "reset"]]);
  assert.equal(options[2].floor, 5_000);
  const range = (from, to, make) => Array.from({ length: to - from + 1 }, (_, i) => make(from + i, 100, 10));
  const many = ai.opportunities(1_000_000, range(1, 40, deal), range(41, 80, flip), range(81, 120, reset));
  assert.equal(many.length, 24);
  assert.ok((ai.briefPrompt(1_000_000, many, (id) => `Some Fairly Long Item Name ${id}`) + ai.BRIEF_INSTRUCTIONS).length < 6_000);
});

test("the brief prompt gives each opportunity its numbers", () => {
  const options = ai.opportunities(50_000, [deal(1, 4_000, 900)], [flip(2, 600, 60)], [reset(3, 10_000, 2_000)]);
  assert.equal(ai.briefPrompt(50_000, options, (id) => ["", "Iron Bar", "Wool Cloth", "Copper Ore"][id]), [
    "Budget: 5g", "", "Opportunities:",
    "id 1, buy, Iron Bar: buy 3 for 40s, expected profit 9s, 40% under usual",
    "id 2, flip, Wool Cloth: buy 4 for 6s, certain profit 60c",
    "id 3, reset, Copper Ore: buy 9 for 1g, expected profit 20s, a vendor would still pay 50s"].join("\n"));
});

test("the brief keeps the page's numbers and drops invented, repeated or over-budget picks", () => {
  const options = ai.opportunities(50_000, [deal(1, 4_000, 900)], [flip(2, 600, 60)], []);
  const brief = ai.briefFromReply('```json\n{"summary": " Flip first, then the bars. ", "picks": [{"id": 2, "why": "Certain money."}, {"id": "1", "why": "It\'s 40% under usual."}, {"id": 99, "why": "Made up."}, {"id": 2, "why": "Again."}, {"why": "No id."}]}\n```', options, 50_000);
  assert.equal(brief.summary, "Flip first, then the bars.");
  assert.deepEqual(brief.picks.map((p) => [p.id, p.action, p.why]), [[2, "flip", "Certain money."], [1, "buy", ""]]);
  assert.deepEqual([brief.cost, brief.profit], [4_600, 960]);

  const eight = ai.opportunities(10_000, Array.from({ length: 8 }, (_, i) => deal(i + 1, 3_000, 100)), [], []);
  const all = `{"summary": "Plan.", "picks": [${eight.map((o) => `{"id": ${o.id}, "why": "ok"}`).join(",")}]}`;
  assert.deepEqual(ai.briefFromReply(all, eight, 10_000).picks.map((p) => p.id), [1, 2, 3]);
  assert.equal(ai.briefFromReply(all, eight, 1_000_000).picks.length, ai.MAX_PICKS);
});

test("a summary with figures is replaced, and a plan with no picks is asked for once more", async () => {
  const options = ai.opportunities(50_000, [deal(1, 4_000, 900)], [], []);
  assert.equal(ai.briefFromReply('{"summary": "Spend 10g 1s on bars.", "picks": [{"id": 1}]}', options, 50_000).summary, ai.PLAIN_SUMMARY);
  assert.equal(ai.briefFromReply('{"picks": [{"id": 1}]}', options, 50_000).summary, ai.PLAIN_SUMMARY);
  assert.throws(() => ai.briefFromReply('{"summary": "Nothing fits.", "picks": [{"id": 99}]}', options, 50_000), ai.Unreadable);
  assert.throws(() => ai.briefFromReply("no plan", options, 50_000), ai.Unreadable);

  const good = fakeEngine('{"summary": "Buy the bars.", "picks": [{"id": 1, "why": "Cheap."}]}', "cloud");
  const brief = await ai.writeBrief(50_000, options, () => "Iron Bar", good);
  assert.deepEqual(good.routes, ["cloudFirst"]);
  assert.ok(good.prompts[0].includes("id 1, buy, Iron Bar"));
  assert.deepEqual([brief.source, brief.picks.map((p) => p.id)], ["cloud", [1]]);
  const rambling = fakeEngine("Here is my plan: buy things.");
  await assert.rejects(ai.writeBrief(50_000, options, () => "Iron Bar", rambling), ai.Unreadable);
  assert.deepEqual(rambling.routes, ["cloudFirst", "deviceFirst"]);
});
