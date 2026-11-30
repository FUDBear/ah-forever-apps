// Tests for the Professions tool's sums (public/crafts.js). Run: node --test tools/crafts.test.mjs
// The phone apps run the same cases (CraftsTests.swift, CraftsTests.kt).
import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import { buyEach, cooldownText, craft, professionCrafts, professionSummaries } from "../public/crafts.js";

const ALCHEMY = 171, TAILORING = 197;
const book = {
  professions: [{ id: ALCHEMY, name: "Alchemy" }, { id: TAILORING, name: "Tailoring" }],
  recipes: [
    { id: 1, prof: ALCHEMY, skill: 55, item: 100, makes: [1, 1], mats: [[200, 2], [201, 1]] },
    { id: 2, prof: ALCHEMY, skill: 250, item: 101, makes: [1, 1], mats: [[200, 10]], recipe: 300 },
    { id: 3, prof: ALCHEMY, skill: 275, item: 102, makes: [1, 1], mats: [[202, 1]], cooldown: 172800 },
    { id: 4, prof: ALCHEMY, skill: 100, item: 103, makes: [2, 4], mats: [[200, 1]] },
    { id: 5, prof: ALCHEMY, skill: 120, item: 104, makes: [1, 1], mats: [[203, 1]] },
    { id: 6, prof: ALCHEMY, skill: 130, item: 105, makes: [1, 1], mats: [[200, 1]] },
    { id: 8, prof: ALCHEMY, skill: 60, item: 107, makes: [1, 1], mats: [[200, 3]] },
    { id: 7, prof: TAILORING, skill: 10, item: 106, makes: [1, 1], mats: [[204, 1]] },
  ],
  vendor: { 201: 20, 204: 100 },
};
// [cheapest listing, market, quantity, listings, usual price]
const PRICES = {
  200: [500, 500, 900, 50, 600], 201: [80, 80, 40, 12, 80], 202: [1000, 1000, 10, 10, 1000], 204: [60, 60, 10, 10, 60],
  100: [2000, 2000, 30, 12, 1800], 101: [9000, 9000, 5, 5, 9000], 102: [100000, 100000, 3, 3, 100000],
  103: [1000, 1000, 40, 12, null], 105: [5000, 5000, 3, 3, null], 106: [200, 200, 8, 8, 200], 107: [1000, 1000, 9, 9, 1000],
  300: [250000, 250000, 1, 1, null],
};
const price = (id) => { const p = PRICES[id]; return p ? { min: p[0], mkt: p[1], qty: p[2], n: p[3], usual: p[4] } : null; };
const sellPrice = (p) => (!p ? null : p.usual != null ? Math.min(p.min, p.usual) : p.n >= 10 ? p.min : null);
const one = (id) => craft(book.recipes.find((r) => r.id === id), book, price, sellPrice);

test("a material costs the vendor's price or the cheapest listing, whichever is lower", () => {
  assert.deepEqual(buyEach(201, book, price), { each: 20, from: "vendor" });    // listed at 80
  assert.deepEqual(buyEach(204, book, price), { each: 60, from: "auction" });   // the vendor wants 100
  assert.deepEqual(buyEach(200, book, price), { each: 500, from: "auction" });
  assert.equal(buyEach(203, book, price), null);
});

test("profit is the sale after the 5% cut, less the materials", () => {
  const c = one(1);
  assert.equal(c.state, "priced");
  assert.equal(c.cost, 1020);              // 2 × 500 + 1 × 20
  assert.equal(c.sellEach, 1800);          // the usual price, not the 2,000 asked
  assert.equal(c.income, 1710);
  assert.equal(c.profit, 690);
  assert.ok(Math.abs(c.margin - 690 / 1020) < 1e-9);
});

test("a recipe that makes 2 to 4 is counted at 3", () => {
  const c = one(4);
  assert.equal(c.made, 3);
  assert.equal(c.income, 2850);            // 1,000 × 3 × 0.95, trusted on 12 listings
  assert.equal(c.profit, 2350);
});

test("a loss shows as a loss", () => {
  const c = one(8);
  assert.equal(c.profit, -550);            // 950 back for 1,500 of materials
  assert.ok(c.margin < 0);
});

test("no price when a material isn't for sale or the item has no price to trust", () => {
  assert.equal(one(5).state, "missing");
  assert.equal(one(5).profit, null);
  assert.equal(one(6).state, "noSale");    // three listings and no sales on record
  assert.equal(one(6).cost, 500);
  assert.equal(one(6).profit, null);
});

test("a profession's crafts sort by profit or by margin, with cooldown crafts apart", () => {
  const byProfit = professionCrafts(book, ALCHEMY, price, sellPrice);
  assert.deepEqual(byProfit.crafts.map((c) => c.recipe.id), [2, 4, 1, 8]);
  assert.deepEqual(byProfit.cooldowns.map((c) => c.recipe.id), [3]);
  assert.equal(byProfit.cooldowns[0].profit, 94000);
  assert.equal(byProfit.unpriced, 2);
  const byMargin = professionCrafts(book, ALCHEMY, price, sellPrice, { sort: "margin" });
  assert.deepEqual(byMargin.crafts.map((c) => c.recipe.id), [4, 2, 1, 8]);
});

test("a skill level leaves out what you can't make yet", () => {
  const low = professionCrafts(book, ALCHEMY, price, sellPrice, { maxSkill: 100 });
  assert.deepEqual(low.crafts.map((c) => c.recipe.id), [4, 1, 8]);
  assert.deepEqual(low.cooldowns, []);
  assert.equal(low.unpriced, 0);
});

test("the summary counts crafts in profit and names the best, cooldowns left out", () => {
  const [alchemy, tailoring] = professionSummaries(book, price, sellPrice);
  assert.deepEqual([alchemy.name, alchemy.recipes, alchemy.inProfit, alchemy.best.recipe.id], ["Alchemy", 7, 3, 2]);
  assert.deepEqual([tailoring.recipes, tailoring.inProfit, tailoring.best.profit], [1, 1, 130]);
  const nothing = professionSummaries(book, () => null, sellPrice)[0];
  assert.deepEqual([nothing.inProfit, nothing.best], [0, null]);
});

test("cooldowns read as days, hours or minutes", () => {
  assert.deepEqual([172800, 86400, 36000, 600].map(cooldownText), ["2 days", "day", "10 hours", "10 minutes"]);
});

test("the published recipe list is whole", () => {
  const live = JSON.parse(fs.readFileSync(new URL("../public/recipes.json", import.meta.url)));
  assert.ok(live.recipes.length > 1000);
  const professions = new Set(live.professions.map((p) => p.id));
  for (const r of live.recipes) {
    assert.ok(professions.has(r.prof) && r.mats.length && r.makes[0] >= 1 && r.makes[1] >= r.makes[0], `recipe ${r.id}`);
    for (const id of [r.item, ...r.mats.map((m) => m[0]), ...(r.recipe ? [r.recipe] : [])]) assert.ok(live.names[id], `name of item ${id}`);
  }
  const mooncloth = live.recipes.find((r) => live.names[r.item] === "Mooncloth");
  assert.equal(mooncloth.cooldown, 4 * 86400);
});
