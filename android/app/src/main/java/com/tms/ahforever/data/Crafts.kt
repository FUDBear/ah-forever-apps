package com.tms.ahforever.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The recipe list behind the Professions tool (`recipes.json` on the website, built by `tools/recipes`): what
 * each profession can make, from what, and what a vendor charges for the materials a vendor always has.
 *
 * @property vendor Item id to copper for one, for materials a vendor sells without limit.
 * @property names A name for every item in the list, for the ones the live item list doesn't know (it only
 *   knows items that have been seen on sale).
 */
@Serializable
data class RecipeBook(
    val version: Int? = null,
    val professions: List<Profession> = emptyList(),
    val recipes: List<Recipe> = emptyList(),
    val vendor: Map<ItemID, Copper> = emptyMap(),
    val names: Map<ItemID, String> = emptyMap(),
) {
    fun profession(id: Int): Profession? = professions.firstOrNull { it.id == id }
    fun recipe(id: Int): Recipe? = recipes.firstOrNull { it.id == id }

    companion object {
        /** The list in the text of a `recipes.json`. Throws if it can't be read. */
        fun decode(json: String): RecipeBook = dataJson.decodeFromString(serializer(), json)
    }
}

@Serializable
data class Profession(val id: Int, val name: String)

/**
 * One recipe.
 *
 * @property prof The profession's id, and [skill] the skill it takes.
 * @property makes The fewest and the most one craft makes: `[1, 1]`, or `[2, 4]`.
 * @property mats `[item id, how many]` for each material.
 * @property recipe The recipe item that teaches it, when a trainer doesn't.
 * @property cooldown Seconds between crafts, for the few that can't be made at will.
 */
@Serializable
data class Recipe(
    val id: Int,
    val prof: Int,
    val skill: Int = 0,
    val item: ItemID,
    val makes: List<Int> = listOf(1, 1),
    val mats: List<List<Int>> = emptyList(),
    val recipe: ItemID? = null,
    val cooldown: Int? = null,
) {
    val makesLeast: Int get() = makes.firstOrNull() ?: 1
    val makesMost: Int get() = makes.getOrNull(1) ?: makesLeast

    /** A recipe that makes "2 to 4" is counted at 3. */
    val made: Double get() = (makesLeast + makesMost) / 2.0
}

/** Where the recipe list comes from, as JSON text. The app's is the website; tests hand in their own. */
fun interface RecipeSource {
    suspend fun fetch(): String
}

/** Downloads the list from the website. */
class WebRecipeSource(
    private val url: String = DataLoader.liveRecipesURL,
    private val transport: HTTPTransport = URLConnectionTransport(),
) : RecipeSource {
    override suspend fun fetch(): String {
        val response = transport.get(url, emptyMap())
        if (response.statusCode !in 200..299) throw DataLoaderError.Http(response.statusCode, "recipes.json")
        return response.body.toString(Charsets.UTF_8)
    }
}

/**
 * The recipe list as it was last downloaded, kept on the phone so the Professions pages open at once and still
 * work with no connection. It is only ever replaced by a newer download that could be read.
 */
class RecipeCache(private val file: java.io.File) {
    fun load(): String? = runCatching { file.readText() }.getOrNull()

    fun save(json: String) {
        runCatching {
            file.parentFile?.mkdirs()
            val draft = java.io.File(file.path + ".new")
            draft.writeText(json)
            if (!draft.renameTo(file)) { file.delete(); draft.renameTo(file) }
        }
    }
}

/** How a material is bought: from a vendor who always has it, or at the cheapest listing. */
enum class MaterialSource { Vendor, Auction }

/** One material of a recipe at today's prices. [each] and [total] are null when it can't be bought either way. */
data class MaterialCost(val id: ItemID, val count: Int, val each: Copper?, val from: MaterialSource?) {
    val total: Copper? get() = each?.let { it * count }
}

/**
 * Whether a recipe could be priced: [NoSale] when nobody sells the finished item at a price to trust,
 * [Missing] when a material isn't for sale.
 */
enum class CraftState { Priced, NoSale, Missing }

/**
 * One recipe at today's prices. [profit] and [margin] are null unless it is [CraftState.Priced].
 *
 * @property sellEach What one of the finished item really sells for, and [income] what a craft brings in after
 *   the auction house's cut.
 */
data class Craft(
    val recipe: Recipe,
    val mats: List<MaterialCost>,
    val cost: Copper?,
    val sellEach: Copper?,
    val made: Double,
    val income: Copper?,
    val profit: Copper?,
    val margin: Double?,
    val state: CraftState,
)

/**
 * One profession's recipes at today's prices: [crafts] can be made as often as you like, [cooldowns] only once
 * per cooldown, so they are kept apart, and [unpriced] counts the rest.
 */
data class ProfessionCrafts(val crafts: List<Craft>, val cooldowns: List<Craft>, val unpriced: Int)

/** A profession with how many of its crafts make money right now, and the best of them. */
data class ProfessionSummary(val id: Int, val name: String, val recipes: Int, val inProfit: Int, val best: Craft?)

@Serializable
enum class CraftSort(val rawValue: String) {
    @SerialName("profit") Profit("profit"),
    @SerialName("margin") Margin("margin"),
}

/**
 * The Professions tool's sums: what a recipe's materials cost, what the finished item sells for, and what is
 * left. The same sums are in the web app (`public/crafts.js`) and the iPhone app; change all three together.
 */
object Crafts {
    /**
     * What one of a material costs: a vendor's price when a vendor always has it, the cheapest listing when
     * it's on the auction house, the lower of the two when both. Null when it can't be bought either way.
     */
    fun buyEach(id: ItemID, book: RecipeBook, price: (ItemID) -> ItemPrice?): Pair<Copper, MaterialSource>? {
        val vendor = book.vendor[id]
        val listed = price(id)?.min
        if (vendor != null && (listed == null || vendor <= listed)) return vendor to MaterialSource.Vendor
        return listed?.let { it to MaterialSource.Auction }
    }

    /**
     * One recipe at today's prices. The finished item is only counted at a price it can really be sold at
     * ([FarmEarnings.sellPrice]), less the auction house's cut.
     */
    fun craft(recipe: Recipe, book: RecipeBook, price: (ItemID) -> ItemPrice?): Craft {
        val mats = recipe.mats.map { mat ->
            val buy = buyEach(mat[0], book, price)
            MaterialCost(id = mat[0], count = mat[1], each = buy?.first, from = buy?.second)
        }
        val cost = if (mats.all { it.total != null }) mats.sumOf { it.total ?: 0.0 } else null
        val sellEach = FarmEarnings.sellPrice(price(recipe.item))
        val made = recipe.made
        val income = sellEach?.let { it * made * FarmEarnings.AUCTION_KEEP }
        val profit = if (cost != null && income != null) income - cost else null
        return Craft(
            recipe = recipe, mats = mats, cost = cost, sellEach = sellEach, made = made, income = income, profit = profit,
            margin = if (profit != null && cost != null && cost > 0) profit / cost else null,
            state = when {
                cost == null -> CraftState.Missing
                income == null -> CraftState.NoSale
                else -> CraftState.Priced
            },
        )
    }

    private val byProfit = compareByDescending<Craft> { it.profit ?: 0.0 }.thenByDescending { it.margin ?: 0.0 }.thenBy { it.recipe.id }
    private val byMargin = compareByDescending<Craft> { it.margin ?: 0.0 }.thenByDescending { it.profit ?: 0.0 }.thenBy { it.recipe.id }

    /** One profession's recipes at today's prices, up to a skill level. */
    fun professionCrafts(book: RecipeBook, profession: Int, price: (ItemID) -> ItemPrice?,
                         maxSkill: Int = Int.MAX_VALUE, sort: CraftSort = CraftSort.Profit): ProfessionCrafts {
        val all = book.recipes.filter { it.prof == profession && it.skill <= maxSkill }.map { craft(it, book, price) }
        val priced = all.filter { it.state == CraftState.Priced }.sortedWith(if (sort == CraftSort.Margin) byMargin else byProfit)
        return ProfessionCrafts(
            crafts = priced.filter { it.recipe.cooldown == null },
            cooldowns = priced.filter { it.recipe.cooldown != null },
            unpriced = all.size - priced.size,
        )
    }

    /**
     * Every profession with how many of its crafts make money right now and the best of them. Cooldown crafts
     * don't count: a transmute you can do once every two days isn't a way to make gold all evening.
     */
    fun summaries(book: RecipeBook, price: (ItemID) -> ItemPrice?): List<ProfessionSummary> =
        book.professions.map { profession ->
            val winners = professionCrafts(book, profession.id, price).crafts.filter { (it.profit ?: 0.0) > 0 }
            ProfessionSummary(
                id = profession.id, name = profession.name, recipes = book.recipes.count { it.prof == profession.id },
                inProfit = winners.size, best = winners.firstOrNull(),
            )
        }

    /** "2 days", "day", "10 hours", "10 minutes": how often a cooldown craft can be made, to follow "once every". */
    fun cooldownText(seconds: Int): String {
        fun unit(n: Int, word: String) = if (n == 1) word else "$n ${word}s"
        return when {
            seconds >= 86_400 -> unit(jsRound(seconds / 86_400.0).toInt(), "day")
            seconds >= 3_600 -> unit(jsRound(seconds / 3_600.0).toInt(), "hour")
            else -> unit(jsRound(seconds / 60.0).toInt(), "minute")
        }
    }

    /** "+470%" or "−24%": the margin as a whole percent. */
    fun marginText(margin: Double): String {
        val percent = jsRound(margin * 100).toLong()
        return if (percent < 0) "−${-percent}%" else "+$percent%"
    }

    /** "3", or "2 to 4": how many one craft makes. */
    fun makesText(recipe: Recipe): String =
        if (recipe.makesLeast == recipe.makesMost) "${recipe.makesLeast}" else "${recipe.makesLeast} to ${recipe.makesMost}"
}
