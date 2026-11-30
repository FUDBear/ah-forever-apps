package com.tms.ahforever.data

import kotlinx.serialization.Required
import kotlinx.serialization.Serializable

/**
 * The farm list as it is published: names, numbers, locations and picture names only. The guide's
 * free-text notes are never published, so they can't reach the UI.
 */
@Serializable
data class FarmFile(val farms: List<Farm>)

/**
 * What the app downloads from Firestore (document `content/farms`) and keeps for the next launch. Farms are
 * not packed into the app, so they can be added, changed or switched off without a new version.
 *
 * The list and the drop table travel as JSON text, exactly as `tools/farms-publish` writes them, and each
 * farm has an on/off switch that can be flipped in the Firebase console.
 *
 * @property farms `{"farms": [...]}` as JSON text.
 * @property drops The drop table (`data/farm-drops.json`) as JSON text.
 * @property active Farm id to on/off. A farm with no switch is on.
 * @property artBase Where the pictures are, such as "https://example.web.app/art/". Phone-size ones are under "app/".
 */
@Serializable
data class FarmFeed(
    val farms: String,
    val drops: String? = null,
    val active: Map<String, Boolean> = emptyMap(),
    val artBase: String? = null,
    val version: Int? = null,
) {
    /** [artFolder] is the folder the phone-size pictures are in, ending in a slash. */
    class Resolved(val farms: List<Farm>, val drops: FarmDropFile?, val artFolder: String?)

    /**
     * The farms that are switched on, with their drop tables. Throws if the list can't be read; a drop
     * table that can't be read only costs the gold-per-hour estimates.
     */
    fun resolved(): Resolved {
        val shown = FarmCatalog.decode(farms).filter { active[it.id] != false }
        val ids = shown.mapTo(HashSet()) { it.id }
        val table = drops?.let { runCatching { FarmDropFile.decode(it) }.getOrNull() }
            ?.let { it.copy(farms = it.farms.filterKeys { id -> id in ids }) }
        val folder = artBase?.takeIf { it.isNotBlank() }?.let { (if (it.endsWith("/")) it else "$it/") + "app/" }
        return Resolved(shown, table, folder)
    }
}

/** Where the farm list comes from. The app's is Firestore; tests hand in their own. */
fun interface FarmSource {
    suspend fun fetch(): FarmFeed
}

/**
 * The farm list as it was last downloaded, kept on the phone so the Farms page opens at once and still works
 * with no connection. It is only ever replaced by a newer download that could be read.
 */
class FarmFeedCache(private val file: java.io.File) {
    fun load(): FarmFeed? = runCatching { dataJson.decodeFromString(FarmFeed.serializer(), file.readText()) }.getOrNull()

    fun save(feed: FarmFeed) {
        runCatching {
            file.parentFile?.mkdirs()
            val draft = java.io.File(file.path + ".new")
            draft.writeText(dataJson.encodeToString(FarmFeed.serializer(), feed))
            if (!draft.renameTo(file)) { file.delete(); draft.renameTo(file) }
        }
    }
}

@Serializable
data class FarmPoint(val x: Double, val y: Double) {
    /** "33, 32": the zone's own 0 to 100 map coordinates, as the game shows them. */
    val text: String get() = "${Math.round(x)}, ${Math.round(y)}"
}

/** One line of a farm's "Where" list. */
data class FarmPlace(
    /** "33, 32", or null when the spot was never placed. Every position in the data is approximate. */
    val coordinates: String?,
    /** The position was worked out from a description, not read off a map. */
    val isGuess: Boolean,
    val desc: String,
) {
    /** "Around 33, 32", or "Around 52, 40 (a guess)". */
    val coordinatesLabel: String? get() = coordinates?.let { if (isGuess) "Around $it (a guess)" else "Around $it" }
}

/** One gathering route: its name and the coordinates to walk, in order. */
data class FarmRouteLine(val title: String, val path: String)

@Serializable
data class FarmArea(
    val desc: String? = null,
    val x: Double? = null,
    val y: Double? = null,
    val confidence: String? = null,
) {
    val point: FarmPoint?
        get() {
            if (x == null || y == null) return null
            return FarmPoint(x = x, y = y)
        }

    val isGuess: Boolean get() = confidence == "guess"
}

@Serializable
data class FarmMob(val name: String, val inferred: Boolean)

@Serializable
data class FarmItem(val name: String, val vendor: Copper? = null)

/** A gathering route with a path to follow. */
data class FarmRoute(val name: String, val points: List<FarmPoint>)

@Serializable
data class Farm(
    val id: String,
    val title: String,
    val category: String,
    val level: Int? = null,
    val zone: String,
    val faction: String? = null,
    /**
     * The wide picture behind this farm's row in a list (what the farm hunts, close up), and the picture of the
     * land it is in, across the top of its page: file names such as "farm-row-bat" and "farm-zone-duskwood".
     * Farms that share a target or a zone share a picture, and a farm whose picture hasn't been made names
     * none. The pictures are downloaded, not packed into the app.
     */
    val rowArt: String? = null,
    val zoneArt: String? = null,
    @Required val areas: List<FarmArea> = emptyList(),
    @Required val mobs: List<FarmMob> = emptyList(),
    @Required val items: List<FarmItem> = emptyList(),
    @Required val professions: List<String> = emptyList(),
    val suggestedLevel: Int? = null,
    val route: Map<String, List<FarmPoint>>? = null,
) {
    /**
     * Open to a player of `playerFaction` ("Alliance", "Horde", or null for neutral): not the other
     * faction's, and never tied to one race's starting zone.
     */
    fun suits(playerFaction: String?): Boolean {
        if (faction == null) return true
        if (faction.startsWith("Both")) return true
        if (!(faction.startsWith("Alliance") || faction.startsWith("Horde"))) return false
        return playerFaction?.let { faction.startsWith(it) } ?: true
    }

    val displayTitle: String
        get() = if (title == title.uppercase()) title.lowercase().capitalized() else title

    val displayCategory: String
        get() = if (category == category.uppercase()) category.lowercase().capitalized() else category

    /** Zone without the bracketed notes in the data. */
    val displayZone: String get() = zone.substringBefore(" (")

    val levelValue: Int? get() = level ?: suggestedLevel

    /** Gathering routes that actually have a path. Some entries in the data are empty. */
    val drawableRoutes: List<FarmRoute>
        get() = (route ?: emptyMap())
            .filter { it.value.size > 1 }
            .entries.sortedBy { it.key }
            .map { FarmRoute(name = it.key, points = it.value) }

    /** "Skinning", "Mining": tidied so "mining" and "Mining (optional)" group together. */
    val professionNames: List<String>
        get() = professions.map { it.substringBefore(" (").trimmingWhitespaces().capitalized() }.distinct()

    /** The farm's spots as lines for its "Where" list, in the guide's order. */
    val places: List<FarmPlace>
        get() = areas.mapNotNull { area ->
            // One entry says the guide had no map for it, which means nothing to a reader here.
            val desc = (area.desc ?: "").replace(", no map", "").trim()
            val coordinates = area.point?.text
            if (desc.isEmpty() && coordinates == null) null else FarmPlace(coordinates, area.isGuess, desc)
        }

    /** Gathering routes as lists of coordinates to walk in order: "Mining route", "22, 25 → 50, 22 → 80, 40". */
    val routeLines: List<FarmRouteLine>
        get() = drawableRoutes.map { route ->
            FarmRouteLine(route.name.substringBefore("_").uppercasingFirst() + " route", route.points.joinToString(" → ") { it.text })
        }

    /**
     * The picture of what this farm hunts, by its file name in the art kit (`design/assets`). Only the three
     * farms listed as the best ones have a picture; the art is original, not the game's.
     */
    val mobArtName: String?
        get() = when (id) {
            "silithus-p75" -> "mob-scorpion"
            "eastern-plaguelands-p74" -> "mob-bat"
            "un-goro-crater-p73" -> "mob-raptor"
            else -> null
        }

    /** A short name for the farm in a list: the first mob the guide names, or the farm's title. */
    val mapLabel: String
        get() {
            val mob = mobs.firstOrNull { !it.inferred }?.name ?: return displayTitle
            val plain = mob.substringBefore(" (").substringBefore(" lvl")
            return plain.uppercasingFirst()
        }
}

/**
 * The drop table (`data/farm-drops.json` in the repository): what one kill at a farm is worth on average, worked out from the open cmangos
 * Classic database (drop chances, skinning and coin). Farms the estimate doesn't suit are not in it.
 */
@Serializable
data class FarmDropFile(val killsPerHour: Double, val farms: Map<String, FarmDrops>) {
    companion object {
        /** The table in the text of a `farm-drops.json`. */
        fun decode(json: String): FarmDropFile = dataJson.decodeFromString(serializer(), json)
    }
}

/**
 * [coin] is copper per kill, and [rest] is everything not listed, at vendor price. [drops] and [skin] are
 * `[item id, average number per kill, vendor price in copper]`; [rare] is recipes as `[item id, chance per
 * kill]`, shown apart and never averaged in.
 */
@Serializable
data class FarmDrops(
    val coin: Copper = 0.0,
    val rest: Copper = 0.0,
    val drops: List<List<Double>> = emptyList(),
    val skin: List<List<Double>>? = null,
    val skinRest: Copper? = null,
    val rare: List<List<Double>>? = null,
)

/** The recipe worth the most on the auction house right now, with its odds as "1 in N kills". */
data class RareRecipe(val item: ItemID, val oneIn: Int, val price: Copper)

/** A row under "Best farms": the farm, and its gold per hour (rounded as shown) when the list is ranked by it. */
data class RankedFarm(val farm: Farm, val perHour: Copper? = null) {
    val id: String get() = farm.id
}

/** A farm's gold per hour: an estimate from average drops, a fixed kill pace and today's prices. */
object FarmEarnings {
    /** A drop sells on the auction house (less the house's cut) when that beats the vendor. */
    const val AUCTION_KEEP = 0.95

    /** With no sale on record, an item needs this many listings before its cheapest one is believed. */
    const val LISTINGS_TO_TRUST = 10

    /**
     * What a drop can be expected to sell for on the auction house, or null when the listings don't show it
     * sells at all. One seller asking 2g for a bat's ear would otherwise put that farm at the top.
     * With sales on record it's the cheapest listing, held to what the item usually sold for.
     */
    fun sellPrice(price: ItemPrice?): Copper? = when {
        price == null -> null
        price.usual != null -> kotlin.math.min(price.min, price.usual)
        price.listingCount >= LISTINGS_TO_TRUST -> price.min
        else -> null
    }

    /** Copper per hour. [skins] adds the skinning table, for farms that list Skinning. */
    fun perHour(drops: FarmDrops, skins: Boolean, killsPerHour: Double, price: (ItemID) -> Copper?): Copper {
        fun worth(list: List<List<Double>>) = list.sumOf { drop ->
            drop[1] * kotlin.math.max(drop[2], (price(drop[0].toInt()) ?: 0.0) * AUCTION_KEEP)
        }
        var perKill = drops.coin + drops.rest + worth(drops.drops)
        if (skins) perKill += (drops.skinRest ?: 0.0) + worth(drops.skin ?: emptyList())
        return perKill * killsPerHour
    }

    /** Copper per hour for [farm], or null when it has no drop table. Skinning counts when the farm lists it. */
    fun perHour(farm: Farm, file: FarmDropFile, price: (ItemID) -> Copper?): Copper? {
        val drops = file.farms[farm.id] ?: return null
        return perHour(drops, "Skinning" in farm.professionNames, file.killsPerHour, price)
    }

    /** A recipe has to sell for at least this (5g) to be worth a line of its own. */
    const val RARE_WORTH_MENTIONING = 50_000.0

    fun rareFind(drops: FarmDrops, price: (ItemID) -> Copper?): RareRecipe? =
        (drops.rare ?: emptyList()).mapNotNull { rare ->
            price(rare[0].toInt())?.let { RareRecipe(rare[0].toInt(), kotlin.math.round(1 / rare[1]).toInt(), it) }
        }.filter { it.price >= RARE_WORTH_MENTIONING }.maxByOrNull { it.price }

    /** "About 41g": whole gold from 1g up, so the figure doesn't look more exact than it is. */
    fun rounded(copper: Copper): Copper =
        if (copper >= 10_000) kotlin.math.round(copper / 10_000) * 10_000 else kotlin.math.round(copper / 100) * 100
}

/**
 * A short explanation of a farm in the app's own words, built from its category and its first named mob.
 * Nothing here is the guide's text.
 */
object FarmPurpose {
    /** What kind of farm it is, for the ones that aren't "kill these mobs". */
    private val leads = listOf(
        "gathering route" to "A gathering route: follow the path below and pick up every node on the way.",
        "fishing" to "A fishing spot.",
        "dungeon" to "A dungeon farm: clear the mobs named below, then reset and go again.",
        "vendor pattern" to "A recipe that a vendor here sells in limited supply. Buy it and resell it on the auction house.",
    )

    private class Get(val any: List<String>, val none: List<String>, val text: String)

    /** What a farm pays out, by the words in its category: the words that bring a line in, the words that keep it out, and the line. */
    private val gets = listOf(
        Get(listOf("raw gold", "vendor trash"), emptyList(), "coin and loot that sells straight to a vendor"),
        Get(listOf("felcloth"), emptyList(), "felcloth, a high-level tailoring cloth"),
        Get(listOf("cloth"), listOf("felcloth"), "cloth to sell on the auction house"),
        Get(listOf("green", "boe"), emptyList(), "green items to sell or disenchant"),
        Get(listOf("skinning"), emptyList(), "leather from skinning the kills"),
        Get(listOf("mining"), emptyList(), "ore from the veins nearby"),
        Get(listOf("herbalism"), emptyList(), "herbs"),
        Get(listOf("essence"), emptyList(), "elemental essences for high-level crafting"),
        Get(listOf("pearl"), emptyList(), "pearls, a crafting material that sells on the auction house"),
        Get(listOf("material", "mats"), listOf("pearl"), "crafting materials that sell on the auction house"),
        Get(listOf("quest item"), emptyList(), "quest items that other players buy"),
        Get(listOf("pet"), emptyList(), "a rare companion pet"),
        Get(listOf("formula", "recipe"), emptyList(), "a rare recipe that sells for a lot"),
    )

    /** What you do at the farm, then what you get from it. Empty when the category says nothing useful. */
    fun sentences(farm: Farm): List<String> {
        val category = farm.category.lowercase()
        val sentences = ArrayList<String>()
        val lead = leads.firstOrNull { category.contains(it.first) }
        if (lead != null) sentences.add(lead.second)
        else if (farm.mobs.any { !it.inferred }) sentences.add("Target: ${farm.mapLabel}.")
        val got = gets.filter { line -> line.any.any { category.contains(it) } && line.none.none { category.contains(it) } }.map { it.text }
        if (got.isNotEmpty()) {
            val list = if (got.size == 1) got.last() else got.dropLast(1).joinToString(", ") + " and " + got.last()
            sentences.add("What you get: $list.")
        }
        return sentences
    }

    /** The drop with the highest price on the auction house right now, as a sentence. */
    fun bestSeller(listed: List<Pair<String, Copper>>): String? {
        val best = listed.maxByOrNull { it.second } ?: return null
        val money = MoneyParts.of(best.second) ?: return null
        return "Worth the most right now: ${best.first}, at ${money.text()} on the auction house."
    }
}

enum class FarmGrouping(val rawValue: String) {
    Zone("zone"), Level("level"), Profession("profession");

    val title: String get() = rawValue.capitalized()
}

data class FarmSection(
    val title: String,
    val farms: List<Farm>,
) {
    val id: String get() = title
}

object FarmCatalog {
    /** The farms in the text of a `farms.json`. */
    fun decode(json: String): List<Farm> = dataJson.decodeFromString(FarmFile.serializer(), json).farms

    /**
     * The farms that pay the most an hour at today's prices, one per zone so the list isn't three spots in
     * the same place. Only farms with a drop table can be ranked; with no drop table or no prices yet
     * ([price] is null) the list is [topFarms] and carries no figures.
     */
    fun bestFarms(farms: List<Farm>, drops: FarmDropFile?, faction: String? = "Alliance", count: Int = 3,
                  price: ((ItemID) -> Copper?)?): List<RankedFarm> {
        val byLevel = { topFarms(farms, faction, count).map { RankedFarm(it) } }
        if (drops == null || price == null) return byLevel()
        val zones = HashSet<String>()
        val ranked = farms
            .filter { it.suits(faction) }
            .mapNotNull { farm -> FarmEarnings.perHour(farm, drops, price)?.let { farm to it } }
            .sortedByDescending { it.second }
            .filter { zones.add(it.first.zone) }
            .take(count)
            .map { RankedFarm(it.first, FarmEarnings.rounded(it.second)) }
        return ranked.ifEmpty(byLevel)
    }

    /** The stand-in for [bestFarms] before prices load: raw-gold farms, highest level first, one per zone. */
    fun topFarms(farms: List<Farm>, faction: String? = "Alliance", count: Int = 3): List<Farm> {
        val zones = HashSet<String>()
        return farms
            .filter { it.suits(faction) && it.category.startsWith("Raw Gold") && it.level != null }
            .sortedByDescending { it.level ?: 0 }
            .filter { zones.add(it.zone) }
            .take(count)
    }

    fun sections(farms: List<Farm>, grouping: FarmGrouping): List<FarmSection> {
        val byLevel = compareBy<Farm> { it.levelValue ?: Int.MAX_VALUE }.thenBy { it.displayTitle }
        return when (grouping) {
            FarmGrouping.Zone ->
                farms.groupBy { it.displayZone }
                    .map { FarmSection(title = it.key, farms = it.value.sortedWith(byLevel)) }
                    .sortedBy { it.title }
            FarmGrouping.Level -> {
                val bands = listOf(
                    "Level 1–19" to 0..19, "Level 20–39" to 20..39,
                    "Level 40–49" to 40..49, "Level 50–60" to 50..Int.MAX_VALUE - 1,
                )
                val sections = bands.map { band ->
                    FarmSection(title = band.first, farms = farms.filter { farm -> farm.levelValue?.let { it in band.second } ?: false }.sortedWith(byLevel))
                } + FarmSection(title = "Any level", farms = farms.filter { it.levelValue == null }.sortedWith(byLevel))
                sections.filter { it.farms.isNotEmpty() }
            }
            FarmGrouping.Profession -> {
                val sections = farms.flatMap { it.professionNames }.toSet().sorted().map { name ->
                    FarmSection(title = name, farms = farms.filter { it.professionNames.contains(name) }.sortedWith(byLevel))
                }
                val none = farms.filter { it.professionNames.isEmpty() }.sortedWith(byLevel)
                if (none.isNotEmpty()) sections + FarmSection(title = "No profession needed", farms = none) else sections
            }
        }
    }
}

// region Loot with live prices

/** Finds auction items by exact name. When several items share a name, the listed one wins. */
class LootIndex(catalog: ItemCatalog, prices: Map<ItemID, ItemPrice>) {
    private val ids = HashMap<String, ItemID>()

    init {
        for ((id, info) in catalog) {
            val key = info.name.lowercase()
            val current = ids[key]
            if (current == null) {
                ids[key] = id
                continue
            }
            val new = prices[id]?.quantity ?: 0
            val old = prices[current]?.quantity ?: 0
            if (new > old || (new == old && id < current)) ids[key] = id
        }
    }

    fun item(named: String): ItemID? = ids[named.trimmingWhitespaces().lowercase()]
}

data class FarmLootRow(
    val id: String,
    val name: String,
    val itemID: ItemID?,
    val vendor: Copper?,
)

object FarmLoot {
    /**
     * Turns the farm's loot names into rows. Handles "cloth (Linen Cloth)" and "Wool Cloth / Silk Cloth";
     * general entries such as "grey items" stay as plain rows with no price.
     */
    fun rows(farm: Farm, index: LootIndex): List<FarmLootRow> {
        val rows = ArrayList<FarmLootRow>()
        val seenItems = HashSet<ItemID>()

        fun add(name: String, item: ItemID?, vendor: Copper?, key: String) {
            if (item != null && !seenItems.add(item)) return
            rows.add(FarmLootRow(id = key, name = tidy(name), itemID = item, vendor = vendor))
        }

        for ((position, entry) in farm.items.withIndex()) {
            val key = "$position"
            val whole = resolve(entry.name, index)
            if (whole != null) {
                add(entry.name, whole, vendor = entry.vendor, key = key)
                continue
            }
            val parts = entry.name.split(" / ")
            val found = parts.map { resolve(it, index) }
            if (found.any { it != null }) {
                for ((offset, part) in parts.withIndex()) {
                    add(part, found[offset], vendor = entry.vendor, key = "$key-$offset")
                }
            } else {
                add(entry.name, null, vendor = entry.vendor, key = key)
            }
        }
        return rows
    }

    private fun resolve(name: String, index: LootIndex): ItemID? {
        index.item(named = name)?.let { return it }
        val open = name.indexOf('(')
        val close = if (open >= 0) name.indexOf(')', startIndex = open) else -1
        if (open >= 0 && close >= 0) {
            val inner = name.substring(open + 1, close)
            return index.item(named = inner) ?: index.item(named = name.substring(0, open))
        }
        return null
    }

    private fun tidy(name: String): String = name.substringBefore(" (").trimmingWhitespaces().uppercasingFirst()
}

// endregion
