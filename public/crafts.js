// The Professions tool's sums: what a recipe's materials cost, what the finished item sells for, and what is
// left. Pure functions: no page, no network. The same sums are in the phone apps (Crafts.swift, Crafts.kt);
// change all three together. The recipe list is recipes.json (see tools/recipes).

/// The auction house keeps 5% of a sale.
export const AUCTION_KEEP = 0.95;

/// What one of a material costs: a vendor's price when a vendor always has it, the cheapest listing when it's on
/// the auction house, the lower of the two when both. Null when it can't be bought either way.
export function buyEach(id, book, price) {
  const vendor = book.vendor?.[id] ?? null, listed = price(id)?.min ?? null;
  if (vendor != null && (listed == null || vendor <= listed)) return { each: vendor, from: "vendor" };
  return listed != null ? { each: listed, from: "auction" } : null;
}

/// One recipe at today's prices. `price(id)` is the house's price for an item or null; `sellPrice(p)` is the
/// price an item can really be sold at (null when its listings can't be trusted, see app.js).
/// `state` is "priced", "noSale" (nobody sells the finished item at a price to trust) or "missing" (a material
/// isn't for sale). Profit and margin are null unless it is priced.
export function craft(recipe, book, price, sellPrice) {
  const mats = recipe.mats.map(([id, count]) => {
    const buy = buyEach(id, book, price);
    return { id, count, each: buy?.each ?? null, from: buy?.from ?? null, total: buy ? buy.each * count : null };
  });
  const cost = mats.every((m) => m.total != null) ? mats.reduce((sum, m) => sum + m.total, 0) : null;
  const sellEach = sellPrice(price(recipe.item));
  // A recipe that makes "2 to 4" is counted at 3.
  const made = (recipe.makes[0] + recipe.makes[1]) / 2;
  const income = sellEach == null ? null : sellEach * made * AUCTION_KEEP;
  const priced = cost != null && income != null;
  const profit = priced ? income - cost : null;
  return {
    recipe, mats, cost, sellEach, made, income, profit,
    margin: priced && cost > 0 ? profit / cost : null,
    state: cost == null ? "missing" : income == null ? "noSale" : "priced",
  };
}

const byProfit = (a, b) => b.profit - a.profit || (b.margin ?? 0) - (a.margin ?? 0) || a.recipe.id - b.recipe.id;
const byMargin = (a, b) => (b.margin ?? 0) - (a.margin ?? 0) || b.profit - a.profit || a.recipe.id - b.recipe.id;

/// One profession's recipes at today's prices, up to a skill level. `crafts` can be made as often as you like;
/// `cooldowns` only once per cooldown, so they are kept apart; `unpriced` counts the rest.
export function professionCrafts(book, profession, price, sellPrice, { maxSkill = Infinity, sort = "profit" } = {}) {
  const all = book.recipes.filter((r) => r.prof === profession && r.skill <= maxSkill).map((r) => craft(r, book, price, sellPrice));
  const priced = all.filter((c) => c.state === "priced").sort(sort === "margin" ? byMargin : byProfit);
  return {
    crafts: priced.filter((c) => !c.recipe.cooldown),
    cooldowns: priced.filter((c) => c.recipe.cooldown),
    unpriced: all.length - priced.length,
  };
}

/// Every profession with how many of its crafts make money right now and the best of them. Cooldown crafts
/// don't count: a transmute you can do once every two days isn't a way to make gold all evening.
export function professionSummaries(book, price, sellPrice) {
  return book.professions.map(({ id, name }) => {
    const { crafts } = professionCrafts(book, id, price, sellPrice);
    const winners = crafts.filter((c) => c.profit > 0);
    return { id, name, recipes: book.recipes.filter((r) => r.prof === id).length, inProfit: winners.length, best: winners[0] ?? null };
  });
}

/// "2 days", "day", "10 hours", "10 minutes": how often a cooldown craft can be made, to follow "once every".
export function cooldownText(seconds) {
  const unit = (n, word) => (n === 1 ? word : `${n} ${word}s`);
  if (seconds >= 86400) return unit(Math.round(seconds / 86400), "day");
  if (seconds >= 3600) return unit(Math.round(seconds / 3600), "hour");
  return unit(Math.round(seconds / 60), "minute");
}
