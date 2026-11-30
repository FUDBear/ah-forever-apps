package com.tms.ahforever.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Professions tool's sums. The same cases as `tools/crafts.test.mjs`, with the same numbers. */
class CraftsTests {
    private val alchemy = 171
    private val tailoring = 197

    private fun recipe(id: Int, prof: Int, skill: Int, item: Int, makes: List<Int>, mats: List<List<Int>>, recipe: Int? = null, cooldown: Int? = null) =
        Recipe(id = id, prof = prof, skill = skill, item = item, makes = makes, mats = mats, recipe = recipe, cooldown = cooldown)

    private val book = RecipeBook(
        professions = listOf(Profession(alchemy, "Alchemy"), Profession(tailoring, "Tailoring")),
        recipes = listOf(
            recipe(1, alchemy, 55, 100, listOf(1, 1), listOf(listOf(200, 2), listOf(201, 1))),
            recipe(2, alchemy, 250, 101, listOf(1, 1), listOf(listOf(200, 10)), recipe = 300),
            recipe(3, alchemy, 275, 102, listOf(1, 1), listOf(listOf(202, 1)), cooldown = 172_800),
            recipe(4, alchemy, 100, 103, listOf(2, 4), listOf(listOf(200, 1))),
            recipe(5, alchemy, 120, 104, listOf(1, 1), listOf(listOf(203, 1))),
            recipe(6, alchemy, 130, 105, listOf(1, 1), listOf(listOf(200, 1))),
            recipe(8, alchemy, 60, 107, listOf(1, 1), listOf(listOf(200, 3))),
            recipe(7, tailoring, 10, 106, listOf(1, 1), listOf(listOf(204, 1))),
        ),
        vendor = mapOf(201 to 20.0, 204 to 100.0),
    )

    /** Cheapest listing, market, quantity, listings, usual price. */
    private fun listed(min: Double, quantity: Int, listings: Int, usual: Double?) = ItemPrice(min, min, quantity, listings, usual)

    private val prices = mapOf(
        200 to listed(500.0, 900, 50, 600.0), 201 to listed(80.0, 40, 12, 80.0), 202 to listed(1_000.0, 10, 10, 1_000.0),
        204 to listed(60.0, 10, 10, 60.0),
        100 to listed(2_000.0, 30, 12, 1_800.0), 101 to listed(9_000.0, 5, 5, 9_000.0), 102 to listed(100_000.0, 3, 3, 100_000.0),
        103 to listed(1_000.0, 40, 12, null), 105 to listed(5_000.0, 3, 3, null), 106 to listed(200.0, 8, 8, 200.0),
        107 to listed(1_000.0, 9, 9, 1_000.0), 300 to listed(250_000.0, 1, 1, null),
    )
    private val price: (ItemID) -> ItemPrice? = { prices[it] }
    private fun one(id: Int): Craft = Crafts.craft(book.recipes.first { it.id == id }, book, price)

    @Test fun aMaterialCostsTheVendorsPriceOrTheCheapestListingWhicheverIsLower() {
        assertEquals(20.0 to MaterialSource.Vendor, Crafts.buyEach(201, book, price))     // listed at 80
        assertEquals(60.0 to MaterialSource.Auction, Crafts.buyEach(204, book, price))    // the vendor wants 100
        assertEquals(500.0 to MaterialSource.Auction, Crafts.buyEach(200, book, price))
        assertNull(Crafts.buyEach(203, book, price))
    }

    @Test fun profitIsTheSaleAfterTheCutLessTheMaterials() {
        val c = one(1)
        assertEquals(CraftState.Priced, c.state)
        assertEquals("2 × 500 + 1 × 20", 1_020.0, c.cost!!, 0.0)
        assertEquals("the usual price, not the 2,000 asked", 1_800.0, c.sellEach!!, 0.0)
        assertEquals(1_710.0, c.income!!, 1e-9)
        assertEquals(690.0, c.profit!!, 1e-9)
        assertEquals(690.0 / 1_020.0, c.margin!!, 1e-9)
    }

    @Test fun aRecipeThatMakesTwoToFourIsCountedAtThree() {
        val c = one(4)
        assertEquals(3.0, c.made, 0.0)
        assertEquals("1,000 × 3 × 0.95, trusted on 12 listings", 2_850.0, c.income!!, 1e-9)
        assertEquals(2_350.0, c.profit!!, 1e-9)
    }

    @Test fun aLossShowsAsALoss() {
        val c = one(8)
        assertEquals("950 back for 1,500 of materials", -550.0, c.profit!!, 1e-9)
        assertTrue(c.margin!! < 0)
    }

    @Test fun noPriceWhenAMaterialIsNotForSaleOrTheItemHasNoPriceToTrust() {
        assertEquals(CraftState.Missing, one(5).state)
        assertNull(one(5).profit)
        assertEquals("three listings and no sales on record", CraftState.NoSale, one(6).state)
        assertEquals(500.0, one(6).cost!!, 0.0)
        assertNull(one(6).profit)
    }

    @Test fun aProfessionsCraftsSortByProfitOrByMarginWithCooldownCraftsApart() {
        val byProfit = Crafts.professionCrafts(book, alchemy, price)
        assertEquals(listOf(2, 4, 1, 8), byProfit.crafts.map { it.recipe.id })
        assertEquals(listOf(3), byProfit.cooldowns.map { it.recipe.id })
        assertEquals(94_000.0, byProfit.cooldowns[0].profit!!, 1e-9)
        assertEquals(2, byProfit.unpriced)
        val byMargin = Crafts.professionCrafts(book, alchemy, price, sort = CraftSort.Margin)
        assertEquals(listOf(4, 2, 1, 8), byMargin.crafts.map { it.recipe.id })
    }

    @Test fun aSkillLevelLeavesOutWhatYouCannotMakeYet() {
        val low = Crafts.professionCrafts(book, alchemy, price, maxSkill = 100)
        assertEquals(listOf(4, 1, 8), low.crafts.map { it.recipe.id })
        assertTrue(low.cooldowns.isEmpty())
        assertEquals(0, low.unpriced)
    }

    @Test fun theSummaryCountsCraftsInProfitAndNamesTheBestCooldownsLeftOut() {
        val (first, second) = Crafts.summaries(book, price)
        assertEquals(listOf("Alchemy", 7, 3, 2), listOf(first.name, first.recipes, first.inProfit, first.best?.recipe?.id))
        assertEquals(listOf(1, 1), listOf(second.recipes, second.inProfit))
        assertEquals(130.0, second.best!!.profit!!, 1e-9)
        val nothing = Crafts.summaries(book) { null }[0]
        assertEquals(0, nothing.inProfit)
        assertNull(nothing.best)
    }

    @Test fun cooldownsReadAsDaysHoursOrMinutes() {
        assertEquals(listOf("2 days", "day", "10 hours", "10 minutes"), listOf(172_800, 86_400, 36_000, 600).map { Crafts.cooldownText(it) })
    }

    @Test fun marginsAndYieldsReadAsTheScreensShowThem() {
        assertEquals(listOf("+470%", "−24%", "+0%"), listOf(4.7, -0.24, 0.0).map { Crafts.marginText(it) })
        assertEquals("2 to 4", Crafts.makesText(book.recipes.first { it.id == 4 }))
        assertEquals("1", Crafts.makesText(book.recipes.first { it.id == 1 }))
    }

    @Test fun thePublishedRecipeListIsWhole() {
        val live = RecipeBook.decode(Fixture.recipesText())
        assertTrue(live.recipes.size > 1_000)
        val professions = live.professions.map { it.id }.toSet()
        for (r in live.recipes) {
            assertTrue("recipe ${r.id}", r.prof in professions && r.mats.isNotEmpty() && r.mats.all { it.size == 2 } &&
                r.makes.size == 2 && r.makesLeast >= 1 && r.makesMost >= r.makesLeast)
            for (id in listOf(r.item) + r.mats.map { it[0] } + listOfNotNull(r.recipe)) assertNotNull("name of item $id", live.names[id])
        }
        val mooncloth = live.recipes.first { live.names[it.item] == "Mooncloth" }
        assertEquals(4 * 86_400, mooncloth.cooldown)
        assertTrue("a vendor always has vials", live.vendor.isNotEmpty() && live.vendor.values.all { it > 0 })
    }

    @Test fun theKeptCopyIsOnlyReplacedByTextThatWasSaved() {
        val folder = java.io.File(System.getProperty("java.io.tmpdir"), "ahf-recipes-${java.util.UUID.randomUUID()}")
        try {
            val cache = RecipeCache(java.io.File(folder, "Recipes.json"))
            assertNull(cache.load())
            cache.save("""{"professions":[{"id":171,"name":"Alchemy"}],"recipes":[{"id":1,"prof":171,"skill":55,"item":100,"makes":[1,1],"mats":[[200,2]]}],"vendor":{"201":20},"names":{"100":"Elixir"}}""")
            val kept = RecipeBook.decode(RecipeCache(java.io.File(folder, "Recipes.json")).load()!!)
            assertEquals(listOf(1), kept.recipes.map { it.id })
            assertEquals(20.0, kept.vendor[201]!!, 0.0)
            assertEquals("Elixir", kept.names[100])
        } finally {
            folder.deleteRecursively()
        }
    }
}
