package com.tms.ahforever.data

import java.util.Locale
import kotlinx.serialization.Serializable

/**
 * `data/houses.json`: every auction house the server builds. Each region (US, EU, KR, TW) has its own
 * houses; in each, every ruleset has its own market, split into Alliance, Horde and the neutral Blackwater house.
 */
@Serializable
data class HouseList(
    /** The home region, whose houses have plain keys. Older servers only built this one. */
    val region: String? = null,
    /** The house that `data/current.json` still serves, for older clients. */
    val legacy: String? = null,
    /** Missing from servers that only built US houses. */
    val regions: List<Region>? = null,
    val rulesets: List<Ruleset>,
    val houses: List<House>,
) {
    @Serializable
    data class Region(
        val key: String,
        val name: String,
        val short: String,
    ) {
        val id: String get() = key

        companion object {
            val us: Region = Region(key = "us", name = "Americas & Oceania", short = "US")
        }
    }

    @Serializable
    data class Ruleset(
        val key: String,
        val name: String,
        /** False while the server's ruleset-to-market mapping is a best guess. */
        val confirmed: Boolean,
    ) {
        val id: String get() = key
    }

    val homeRegion: String get() = region ?: Region.us.key

    fun regionKey(house: House): String = house.region ?: homeRegion

    /** The regions that have at least one house, in the server's order. */
    val availableRegions: List<Region>
        get() {
            val known = regions ?: listOf(Region.us)
            val used = houses.map { regionKey(it) }.toSet()
            val list = known.filter { used.contains(it.key) }
            return list.ifEmpty { listOf(known.firstOrNull() ?: Region.us) }
        }

    fun houses(ruleset: Ruleset, region: String? = null): List<House> {
        val wanted = region ?: homeRegion
        return houses.filter { it.ruleset == ruleset.key && regionKey(it) == wanted }
    }

    /** The region to open the picker on: the chosen house's, else the one that fits the phone's region setting. */
    fun startingRegion(selected: House?, locale: Locale = Locale.getDefault()): String {
        val keys = availableRegions.map { it.key }.toSet()
        if (selected != null) return regionKey(selected)
        val guess = regionFor(locale.country.ifEmpty { null })
        return if (keys.contains(guess)) guess else (availableRegions.firstOrNull()?.key ?: homeRegion)
    }

    /** "EU · PvP · Horde" outside the home region, the plain label in it. */
    fun displayLabel(house: House): String {
        val region = regionKey(house)
        if (region == homeRegion) return house.label
        val short = regions?.firstOrNull { it.key == region }?.short ?: region.uppercase()
        return "$short · ${house.label}"
    }

    fun house(key: String?): House? {
        if (key == null) return null
        return houses.firstOrNull { it.key == key }
    }

    val hasUnconfirmedRulesets: Boolean get() = rulesets.any { !it.confirmed }

    companion object {
        /**
         * Blizzard's region for a country: Korea and Taiwan have their own; Europe, the Middle East, Africa and
         * Russia play on EU; everyone else (the Americas, Oceania, Southeast Asia) on US.
         */
        fun regionFor(country: String?): String {
            val code = country?.uppercase() ?: return "us"
            if (code == "KR") return "kr"
            if (code in setOf("TW", "HK", "MO")) return "tw"
            return if (euCountries.contains(code)) "eu" else "us"
        }

        private val euCountries: Set<String> = setOf(
            "AD", "AL", "AT", "BA", "BE", "BG", "BY", "CH", "CY", "CZ", "DE", "DK", "EE", "ES", "FI", "FO", "FR", "GB",
            "GG", "GI", "GR", "HR", "HU", "IE", "IM", "IS", "IT", "JE", "LI", "LT", "LU", "LV", "MC", "MD", "ME", "MK",
            "MT", "NL", "NO", "PL", "PT", "RO", "RS", "RU", "SE", "SI", "SK", "SM", "UA", "VA", "XK",
            "AE", "BH", "EG", "IL", "IQ", "JO", "KW", "LB", "MA", "OM", "QA", "SA", "TN", "TR", "ZA",
        )
    }
}

@Serializable
data class House(
    val key: String,
    /** null on servers from before regions: a house in the home region. */
    val region: String? = null,
    val ruleset: String,
    val rulesetName: String,
    val faction: String,
    val house: Int,
    val label: String,
    val confirmed: Boolean,
    val updated: Double? = null,
    val listings: Int? = null,
) {
    val id: String get() = key

    /** Farms worth showing to someone on this house: their own faction's, plus ones open to both. */
    val farmFaction: String?
        get() = if (faction == "Alliance" || faction == "Horde") faction else null
}
