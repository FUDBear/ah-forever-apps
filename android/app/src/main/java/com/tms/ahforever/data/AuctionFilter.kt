package com.tms.ahforever.data

// region Categories

/**
 * The auction house's item categories, built from each item's class and subclass in items.json.
 * The IDs are Blizzard's; the groups follow the in-game browse list so players find things where
 * they expect them.
 */
data class ItemCategory(
    val name: String,
    val subs: List<Sub>,
    /** Armor can also be narrowed by where it's worn. */
    val hasSlots: Boolean = false,
) {
    data class Sub(
        val name: String,
        val classID: Int,
        val subclassIDs: Set<Int>,
    ) {
        val id: String get() = "$classID:${subclassIDs.sorted().joinToString(",")}"

        fun contains(info: ItemInfo): Boolean = info.classID == classID && subclassIDs.contains(info.subclassID)
    }

    val id: String get() = name

    fun contains(info: ItemInfo): Boolean = subs.any { it.contains(info) }
    fun sub(id: String?): Sub? = subs.firstOrNull { it.id == id }

    companion object {
        private fun sub(name: String, classID: Int, vararg subclassIDs: Int): Sub =
            Sub(name = name, classID = classID, subclassIDs = subclassIDs.toSet())

        val all: List<ItemCategory> = listOf(
            ItemCategory(name = "Weapons", subs = listOf(
                sub("One-Handed Axes", 2, 0), sub("Two-Handed Axes", 2, 1), sub("Bows", 2, 2), sub("Guns", 2, 3),
                sub("One-Handed Maces", 2, 4), sub("Two-Handed Maces", 2, 5), sub("Polearms", 2, 6),
                sub("One-Handed Swords", 2, 7), sub("Two-Handed Swords", 2, 8), sub("Staves", 2, 10),
                sub("Fist Weapons", 2, 13), sub("Daggers", 2, 15), sub("Thrown", 2, 16), sub("Crossbows", 2, 18),
                sub("Wands", 2, 19), sub("Fishing Poles", 2, 20), sub("Miscellaneous", 2, 14),
            )),
            ItemCategory(name = "Armor", subs = listOf(
                sub("Cloth", 4, 1), sub("Leather", 4, 2), sub("Mail", 4, 3), sub("Plate", 4, 4), sub("Shields", 4, 6),
                sub("Librams", 4, 7), sub("Idols", 4, 8), sub("Totems", 4, 9), sub("Miscellaneous", 4, 0),
            ), hasSlots = true),
            ItemCategory(name = "Containers", subs = listOf(
                sub("Bags", 1, 0), sub("Soul Bags", 1, 1), sub("Herb Bags", 1, 2), sub("Enchanting Bags", 1, 3),
                sub("Reagent Bags", 1, 11),
            )),
            ItemCategory(name = "Consumables", subs = listOf(
                sub("Food & Drink", 0, 5), sub("Potions", 0, 1), sub("Elixirs", 0, 2), sub("Flasks", 0, 3),
                sub("Scrolls", 0, 4), sub("Bandages", 0, 7), sub("Item Enhancements", 0, 6),
                sub("Explosives & Devices", 0, 0, 14), sub("Other", 0, 8),
            )),
            ItemCategory(name = "Trade Goods", subs = listOf(
                sub("Cloth", 7, 5), sub("Leather", 7, 6), sub("Metal & Stone", 7, 7), sub("Herbs", 7, 9),
                sub("Meat", 7, 8), sub("Elemental", 7, 10), sub("Enchanting", 7, 12), sub("Parts", 7, 1),
                sub("Gems & Other", 7, 11),
            )),
            ItemCategory(name = "Projectiles", subs = listOf(sub("Arrows", 6, 2), sub("Bullets", 6, 3))),
            ItemCategory(name = "Quivers", subs = listOf(sub("Quivers", 11, 2), sub("Ammo Pouches", 11, 3))),
            ItemCategory(name = "Recipes", subs = listOf(
                sub("Alchemy", 9, 6), sub("Blacksmithing", 9, 4), sub("Cooking", 9, 5), sub("Enchanting", 9, 8),
                sub("Engineering", 9, 3), sub("First Aid", 9, 7), sub("Fishing", 9, 9), sub("Leatherworking", 9, 1),
                sub("Tailoring", 9, 2), sub("Books", 9, 0),
            )),
            ItemCategory(name = "Reagents", subs = listOf(sub("Reagents", 5, 0), sub("Class Reagents", 15, 1))),
            ItemCategory(name = "Miscellaneous", subs = listOf(
                sub("Junk", 15, 0), sub("Pets", 15, 2), sub("Other", 15, 4), sub("Quest Items", 12, 0), sub("Keys", 13, 0),
            )),
        )

        fun named(name: String?): ItemCategory? = all.firstOrNull { it.name == name }
    }
}

/** Where a piece of armor is worn, from items.json's inventory type. */
enum class ArmorSlot(val rawValue: String) {
    Head("head"), Neck("neck"), Shoulder("shoulder"), Back("back"), Chest("chest"), Shirt("shirt"), Tabard("tabard"),
    Wrist("wrist"), Hands("hands"), Waist("waist"), Legs("legs"), Feet("feet"), Finger("finger"), Trinket("trinket"),
    OffHand("offHand");

    val id: String get() = rawValue

    val title: String
        get() = when (this) {
            OffHand -> "Held in Off-hand"
            else -> rawValue.capitalized()
        }

    val inventoryTypes: Set<String>
        get() = when (this) {
            Head -> setOf("HEAD")
            Neck -> setOf("NECK")
            Shoulder -> setOf("SHOULDER")
            Back -> setOf("CLOAK")
            Chest -> setOf("CHEST", "ROBE")
            Shirt -> setOf("BODY")
            Tabard -> setOf("TABARD")
            Wrist -> setOf("WRIST")
            Hands -> setOf("HAND")
            Waist -> setOf("WAIST")
            Legs -> setOf("LEGS")
            Feet -> setOf("FEET")
            Finger -> setOf("FINGER")
            Trinket -> setOf("TRINKET")
            OffHand -> setOf("HOLDABLE")
        }
}

// endregion

// region Filter

/** The auction house search: a name, a category, and the usual level, rarity and slot filters. */
data class AuctionFilter(
    val text: String = "",
    val category: String? = null,
    val sub: String? = null,
    val slot: ArmorSlot? = null,
    /** Required level to use the item; null means no limit. */
    val minLevel: Int? = null,
    val maxLevel: Int? = null,
    /** This rarity or better, like the game's rarity menu; null is all. */
    val minQuality: Int? = null,
    /** The most to pay for one. Set by asking in plain words ("under 2 gold"); only listed items can match. */
    val maxPrice: Copper? = null,
    val listedOnly: Boolean = true,
    val sort: Sort = Sort.Relevance,
    val descending: Boolean = false,
) {
    enum class Sort(val rawValue: String) {
        Relevance("relevance"), Price("price"), Level("level"), Quantity("quantity"), Name("name");

        val id: String get() = rawValue

        val title: String
            get() = when (this) {
                Relevance -> "Best match"
                Price -> "Price"
                Level -> "Level"
                Quantity -> "Quantity"
                Name -> "Name"
            }
    }

    val trimmedText: String get() = text.trimmingWhitespacesAndNewlines()
    val categoryValue: ItemCategory? get() = ItemCategory.named(category)

    /** Anything beyond the name, so browsing a category works with no text at all. */
    val hasNarrowing: Boolean
        get() = category != null || minLevel != null || maxLevel != null || minQuality != null || maxPrice != null

    /** The name is long enough, or a filter narrows the list. */
    val canSearch: Boolean get() = trimmedText.characterCount >= Lists.minimumSearchLength || hasNarrowing

    /** How many filters beyond name and category are on, for the Filters button. */
    val extraCount: Int
        get() = listOf(minLevel != null || maxLevel != null, minQuality != null, slot != null, !listedOnly).count { it }

    /** The filter with this category and type chosen. Slots only stay for a category that has them. */
    fun choose(category: String?, sub: String? = null): AuctionFilter =
        copy(category = category, sub = sub, slot = if (ItemCategory.named(category)?.hasSlots != true) null else slot)

    fun matches(info: ItemInfo, listed: Boolean): Boolean {
        if (listedOnly && !listed) return false
        val cat = categoryValue
        if (cat != null) {
            val type = cat.sub(sub)
            if (type != null) {
                if (!type.contains(info)) return false
            } else if (!cat.contains(info)) {
                return false
            }
            if (slot != null && cat.hasSlots && !slot.inventoryTypes.contains(info.inventoryType)) return false
        }
        if (minLevel != null && info.requiredLevel < minLevel) return false
        if (maxLevel != null && info.requiredLevel > maxLevel) return false
        if (minQuality != null && info.quality < minQuality) return false
        return true
    }

    /** The matching items, sorted. Name matches that start with the text come first under "Best match". */
    fun results(catalog: ItemCatalog, prices: Map<ItemID, ItemPrice>): List<SearchHit> {
        if (!canSearch) return emptyList()
        val needle = trimmedText.lowercase()
        val useText = needle.characterCount >= Lists.minimumSearchLength
        val hits = ArrayList<SearchHit>()
        for ((id, info) in catalog) {
            if (!matches(info, listed = prices[id] != null)) continue
            if (maxPrice != null) {
                val price = prices[id]
                if (price == null || !(price.min <= maxPrice)) continue
            }
            val name = info.name.lowercase()
            var rank = if (prices[id] == null) 1 else 0
            if (useText) {
                val at = name.indexOf(needle)
                if (at < 0) continue
                if (at != 0) rank += 2
            }
            hits.add(SearchHit(id = id, rank = rank, name = name))
        }

        val order = LocalizedOrder()
        fun byName(a: SearchHit, b: SearchHit): Int =
            if (a.name != b.name) order.compare(a.name, b.name) else a.id.compareTo(b.id)

        // Unlisted items have no price or quantity; they always go last.
        fun <T : Comparable<T>> compare(a: SearchHit, b: SearchHit, value: (SearchHit) -> T?): Int {
            val x = value(a)
            val y = value(b)
            return when {
                x != null && y != null && x.compareTo(y) != 0 -> if (descending) y.compareTo(x) else x.compareTo(y)
                x != null && y == null -> -1
                x == null && y != null -> 1
                else -> byName(a, b)
            }
        }
        return hits.sortedWith { a, b ->
            when (sort) {
                Sort.Relevance -> if (a.rank != b.rank) a.rank.compareTo(b.rank) else byName(a, b)
                Sort.Price -> compare(a, b) { prices[it.id]?.min }
                Sort.Quantity -> compare(a, b) { prices[it.id]?.quantity }
                Sort.Level -> compare(a, b) { catalog[it.id]?.requiredLevel }
                Sort.Name -> if (descending) byName(b, a) else byName(a, b)
            }
        }
    }

    companion object {
        const val maxLevel: Int = 60
        val qualityNames: List<String> = listOf("Poor", "Common", "Uncommon", "Rare", "Epic")
    }
}

// endregion
