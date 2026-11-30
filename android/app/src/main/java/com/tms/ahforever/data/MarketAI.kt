package com.tms.ahforever.data

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// The app's AI features, kept apart from any particular model so they can be tested without one.
// Each feature builds a prompt from data already on the phone and reads the model's reply back into app types.

/** Where an answer was worked out. */
enum class AISource(val rawValue: String) {
    /** The model on the phone: private, free, and works offline. */
    Device("device"),

    /** Gemini in the cloud, for longer reasoning or phones without an on-device model. */
    Cloud("cloud");

    val label: String
        get() = when (this) {
            Device -> "On this phone"
            Cloud -> "In the cloud"
        }
}

/**
 * The cloud models, by job. Each has a name built into the app and a Firebase Remote Config key that can
 * replace it, so a model can be swapped without shipping a new version (see `remoteconfig.template.json`).
 */
enum class CloudModel(val rawValue: String, val builtIn: String) {
    /** Quick and cheap: reading a search request, or two sentences about one item. */
    Quick("ai_quick_model", "gemini-3.5-flash-lite"),

    /** Weighs a few dozen opportunities against a budget. */
    Planning("ai_planning_model", "gemini-3.8-flash");

    /**
     * The name to use, given what Remote Config holds for this model. A remote name is used only if it
     * looks like a Gemini model; anything else keeps the built-in one.
     */
    fun name(remote: String?): String {
        val name = (remote ?: "").trim()
        return if (MODEL_NAME.matches(name)) name else builtIn
    }

    private companion object {
        val MODEL_NAME = Regex("gemini-[a-z0-9.-]+")
    }
}

/** Which model a feature would rather use. The other one is the fallback. */
enum class AIRoute {
    /** Short, private jobs: try the phone's model, fall back to the cloud. */
    DeviceFirst,

    /** Jobs that weigh a lot of market data: try the cloud, fall back to the phone when offline. */
    CloudFirst,
}

data class AIAnswer(
    val text: String,
    /** Null when the model didn't say which one answered. */
    val source: AISource?,
)

/** Something that can answer a prompt. The app's is its model engine; tests use a scripted one. */
interface AIEngine {
    /** Whether the phone has an on-device model ready, for telling the user what to expect. */
    val hasDeviceModel: Boolean

    suspend fun answer(prompt: String, instructions: String, route: AIRoute): AIAnswer

    /**
     * Whether the Deal scan should offer the whole market. It can be turned off remotely, because a
     * whole-market scan always goes to the cloud first.
     */
    val offersWholeMarketScan: Boolean get() = true
}

sealed class MarketAIError(message: String) : Exception(message) {
    object Unreadable : MarketAIError("The answer came back in a form the app couldn't read. Try asking again.")

    val errorDescription: String? get() = message
}

/** Neither model could answer. */
class AIUnavailable : Exception("The assistant isn't available right now. Try again in a moment.")

/** Only the cloud could have answered, and the person hasn't said it may be asked. */
class CloudNotAllowed : Exception("This one needs the cloud, and cloud answers are off. You can turn them on in Settings.")

/**
 * Tries the phone's model and the cloud in the order a feature asks for, and keeps the cloud behind the
 * person's permission.
 */
object AIRouting {
    /**
     * [device] and [cloud] are null when there is no such model to ask. [mayUseCloud] is only asked when the
     * cloud's turn comes, so a request the phone answers itself never raises the question, and the cloud is
     * never called unless it says yes.
     */
    suspend fun answer(
        route: AIRoute,
        device: (suspend () -> String)?,
        cloud: (suspend () -> String)?,
        mayUseCloud: suspend () -> Boolean,
    ): AIAnswer {
        val order = if (route == AIRoute.DeviceFirst) listOf(AISource.Device, AISource.Cloud) else listOf(AISource.Cloud, AISource.Device)
        var failure: Exception? = null
        var wasRefused = false
        for (source in order) {
            try {
                when (source) {
                    AISource.Device -> if (device != null) return AIAnswer(device(), AISource.Device)
                    AISource.Cloud -> if (cloud != null) {
                        if (mayUseCloud()) return AIAnswer(cloud(), AISource.Cloud)
                        wasRefused = true
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                failure = error
            }
        }
        // Without the cloud the phone was the only one to ask, so that is what to say, whatever went wrong on it.
        if (wasRefused) throw CloudNotAllowed()
        throw failure ?: AIUnavailable()
    }
}

object MarketAI {
    /**
     * Pulls the JSON object out of a reply, which models often wrap in a code fence or a sentence.
     * Text comes back as `String`, whole numbers as `Long`, other numbers as `Double`, true and false as
     * `Boolean`, lists as `List` and objects as `Map`.
     */
    fun jsonObject(reply: String): Map<String, Any?>? {
        val start = reply.indexOf('{')
        val end = reply.lastIndexOf('}')
        if (start < 0 || end < 0 || start >= end) return null
        return StrictJson(reply.substring(start, end + 1)).objectOrNull()
    }

    /**
     * A reply's top-level fields. When the JSON is broken, usually because a small model ran on until it was
     * cut off, the fields it did finish are still read.
     */
    fun fields(reply: String): Map<String, Any?>? = jsonObject(reply) ?: salvagedFields(reply)

    /** The fields that can be picked out of a reply that isn't whole JSON. Numbers come back as `Double`. */
    internal fun salvagedFields(reply: String): Map<String, Any?>? {
        val regex = regex(""""(\w+)"\s*:\s*(?:"([^"]*)"|(-?\d{1,9}(?:\.\d{1,6})?)(?![\d.])|(null|true|false))""")
        val found = LinkedHashMap<String, Any?>()
        for (match in regex.findAll(reply)) {
            val key = match.groups[1]?.value ?: continue
            if (found.containsKey(key)) continue
            val text = match.groups[2]?.value
            val number = match.groups[3]?.value?.let { swiftDouble(it) }
            val word = match.groups[4]?.value
            found[key] = when {
                text != null -> text
                number != null -> number
                word != null && word != "null" -> word == "true"
                else -> null
            }
        }
        return found.ifEmpty { null }
    }

    /**
     * Whether some writing states a figure that isn't in what the model was given. The models are told not to
     * do sums or make up figures; this is how the app holds them to it. Prices and percentages have to match
     * one that was given in full, so "2g" doesn't pass for "2g 15s"; other numbers just have to appear.
     */
    fun inventsNumbers(text: String, source: String): Boolean {
        fun figures(text: String): Pair<Set<String>, Set<String>> {
            var rest = regex("""(?<=\d),(?=\d)""").replace(text, "")
            val exact = HashSet<String>()
            for (pattern in listOf("""\d+g(?: \d+s)?(?: \d+c)?\b|\d+s(?: \d+c)?\b|\d+c\b""", """\d+(?:\.\d+)?%""")) {
                val figure = regex(pattern)
                while (true) {
                    val match = figure.find(rest) ?: break
                    exact.add(match.value)
                    rest = rest.replaceRange(match.range, " ")
                }
            }
            return exact to numbers(rest)
        }
        val written = figures(text)
        val given = figures(source)
        val everyDigit = numbers(source)
        return !given.first.containsAll(written.first) || !everyDigit.containsAll(written.second)
    }

    /** "3g 20s", for prompts. */
    fun money(copper: Copper?): String = MoneyParts.of(copper)?.text(locale = Locale.US) ?: "none"

    /**
     * Whether some writing states a number at all, in digits or spelled out ("twenty-three listings").
     * Reasons are shown beside the app's own figures, so a number in one can only repeat them or get them
     * wrong. "One" is left alone: it is far more often a word than a count.
     */
    fun statesNumber(text: String): Boolean = text.containsNumber() || numberWord.containsMatchIn(text)

    private val numberWord = Regex(
        "\\b(?:two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|(?:thir|four|fif|six|seven|eigh|nine)teen|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|hundred|thousand|million)\\b",
        RegexOption.IGNORE_CASE)

    /** Every run of number characters in some text. */
    private fun numbers(text: String): Set<String> = text.splitCodePoints { !isSwiftNumber(it) }.toSet()

    private val compiled = ConcurrentHashMap<String, Regex>()

    /**
     * A pattern written the way the iPhone app writes it, matching the way it matches there on every phone:
     * `\d` is a digit in any script, `\w` a letter, mark, digit or underscore-like joiner in any script,
     * `\s` any space or line break, and `\b` the edge between a `\w` character and anything else.
     */
    internal fun regex(pattern: String, ignoreCase: Boolean = false): Regex =
        compiled.getOrPut(if (ignoreCase) "i:$pattern" else "c:$pattern") {
            val translated = StringBuilder(pattern.length * 2)
            var index = 0
            while (index < pattern.length) {
                val character = pattern[index]
                if (character == '\\' && index + 1 < pattern.length) {
                    translated.append(
                        when (val escaped = pattern[index + 1]) {
                            'd' -> digit
                            'w' -> word
                            's' -> space
                            'b' -> "(?:(?<=$word)(?!$word)|(?<!$word)(?=$word))"
                            else -> "\\$escaped"
                        }
                    )
                    index += 2
                } else {
                    translated.append(character)
                    index += 1
                }
            }
            if (ignoreCase) Regex(translated.toString(), RegexOption.IGNORE_CASE) else Regex(translated.toString())
        }

    private const val digit = "\\p{Nd}"
    private const val word = "[\\p{L}\\p{M}\\p{Nd}\\p{Nl}\\p{Pc}\\u200C\\u200D]"
    private const val space = "[\\t\\n\\f\\r\\p{Z}]"
}

/**
 * Reads JSON the strict way: quoted keys and text, plain numbers, no stray words. Like the iPhone's reader it
 * lets one comma trail a list, and keeps the first of two fields with the same name.
 */
private class StrictJson(private val text: String) {
    private class Malformed : Exception() {
        override fun fillInStackTrace(): Throwable = this
    }

    private var index = 0

    fun objectOrNull(): Map<String, Any?>? =
        try {
            skipSpace()
            val value = if (peek() == '{') readObject() else throw Malformed()
            skipSpace()
            if (index != text.length) throw Malformed()
            value
        } catch (_: Malformed) {
            null
        } catch (_: StackOverflowError) {
            null
        }

    private fun peek(): Char = if (index < text.length) text[index] else throw Malformed()

    private fun skipSpace() {
        while (index < text.length && (text[index] == ' ' || text[index] == '\t' || text[index] == '\n' || text[index] == '\r')) index += 1
    }

    private fun expect(word: String) {
        if (!text.startsWith(word, index)) throw Malformed()
        index += word.length
    }

    private fun readValue(): Any? {
        skipSpace()
        return when (val character = peek()) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> readString()
            't' -> { expect("true"); true }
            'f' -> { expect("false"); false }
            'n' -> { expect("null"); null }
            else -> if (character == '-' || character in '0'..'9') readNumber() else throw Malformed()
        }
    }

    private fun readObject(): Map<String, Any?> {
        index += 1
        val fields = LinkedHashMap<String, Any?>()
        skipSpace()
        if (peek() == '}') {
            index += 1
            return fields
        }
        while (true) {
            skipSpace()
            if (peek() != '"') throw Malformed()
            val key = readString()
            skipSpace()
            if (peek() != ':') throw Malformed()
            index += 1
            val value = readValue()
            if (!fields.containsKey(key)) fields[key] = value
            skipSpace()
            when (peek()) {
                ',' -> {
                    index += 1
                    skipSpace()
                    if (peek() == '}') {
                        index += 1
                        return fields
                    }
                }
                '}' -> {
                    index += 1
                    return fields
                }
                else -> throw Malformed()
            }
        }
    }

    private fun readArray(): List<Any?> {
        index += 1
        val items = ArrayList<Any?>()
        skipSpace()
        if (peek() == ']') {
            index += 1
            return items
        }
        while (true) {
            items.add(readValue())
            skipSpace()
            when (peek()) {
                ',' -> {
                    index += 1
                    skipSpace()
                    if (peek() == ']') {
                        index += 1
                        return items
                    }
                }
                ']' -> {
                    index += 1
                    return items
                }
                else -> throw Malformed()
            }
        }
    }

    private fun readString(): String {
        index += 1
        val result = StringBuilder()
        while (true) {
            val character = peek()
            index += 1
            when {
                character == '"' -> return result.toString()
                character < ' ' -> throw Malformed()
                character == '\\' -> {
                    val escaped = peek()
                    index += 1
                    when (escaped) {
                        '"', '\\', '/' -> result.append(escaped)
                        'b' -> result.append('\b')
                        'f' -> result.append('\u000C')
                        'n' -> result.append('\n')
                        'r' -> result.append('\r')
                        't' -> result.append('\t')
                        'u' -> {
                            val unit = readHex()
                            if (unit.isHighSurrogate()) {
                                if (!text.startsWith("\\u", index)) throw Malformed()
                                index += 2
                                val low = readHex()
                                if (!low.isLowSurrogate()) throw Malformed()
                                result.append(unit).append(low)
                            } else if (unit.isLowSurrogate()) {
                                throw Malformed()
                            } else {
                                result.append(unit)
                            }
                        }
                        else -> throw Malformed()
                    }
                }
                else -> result.append(character)
            }
        }
    }

    private fun readHex(): Char {
        if (index + 4 > text.length) throw Malformed()
        val digits = text.substring(index, index + 4)
        if (digits.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) throw Malformed()
        index += 4
        return digits.toInt(16).toChar()
    }

    private fun readNumber(): Any {
        val start = index
        var isWhole = true
        if (peek() == '-') index += 1
        if (peek() == '0') {
            index += 1
        } else {
            readDigits()
        }
        if (index < text.length && text[index] == '.') {
            isWhole = false
            index += 1
            readDigits()
        }
        if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
            isWhole = false
            index += 1
            if (index < text.length && (text[index] == '+' || text[index] == '-')) index += 1
            readDigits()
        }
        val written = text.substring(start, index)
        if (isWhole) written.toLongOrNull()?.let { return it }
        return written.toDouble()
    }

    private fun readDigits() {
        val start = index
        while (index < text.length && text[index] in '0'..'9') index += 1
        if (index == start) throw Malformed()
    }
}

// region Ask: plain words into a search

/** A search worked out from a question such as "cheap green cloth chest under 2 gold for level 20". */
data class AskResult(
    val filter: AuctionFilter,
    val source: AISource?,
)

/**
 * What a request says outright, read by the app itself: a price limit, levels, a rarity, where it's worn.
 * Small models are good at working out what kind of item someone means and bad at leaving numbers alone, so
 * the numbers in a search only ever come from here. The model never gets to invent one.
 */
data class RequestFacts(
    val maxPrice: Copper? = null,
    val minLevel: Int? = null,
    val maxLevel: Int? = null,
    /** The request talks about levels in a way the patterns here didn't catch, so the model's reading is used. */
    val hasUnreadLevel: Boolean = false,
    /** An index into `AuctionFilter.qualityNames`. */
    val rarity: Int? = null,
    val slot: ArmorSlot? = null,
    val wantsCheap: Boolean = false,
    val wantsExpensive: Boolean = false,
    /**
     * The request without its price, which is all the model is shown: a model that never sees a price has
     * nothing to get wrong about it.
     */
    val withoutPrice: String = "",
) {
    companion object {
        private const val coin = """\d+(?:[.,]\d+)?\s*(?:gold|silver|copper|g|s|c)\b"""
        private const val level = """(?:level|lvl|lv)s?\.?"""

        private val rarities: List<Pair<String, Int>> = listOf(
            "poor|gr[ae]y" to 0, "common|white" to 1, "uncommon|green" to 2, "rare|blue" to 3, "epic|purple" to 4,
        )

        private val slots: List<Pair<String, ArmorSlot>> = listOf(
            "head|helm|helmet|hat|hood|cap|crown|circlet" to ArmorSlot.Head,
            "neck|necklace|amulet|pendant|choker" to ArmorSlot.Neck,
            "shoulder|shoulderpad|pauldron|spaulder|mantle" to ArmorSlot.Shoulder,
            "cloak|cape|back" to ArmorSlot.Back,
            "chest|chestpiece|robe|tunic|vest|breastplate|jerkin|hauberk" to ArmorSlot.Chest,
            "shirt" to ArmorSlot.Shirt,
            "tabard" to ArmorSlot.Tabard,
            "wrist|bracer|bracelet|cuff|wristguard|binding" to ArmorSlot.Wrist,
            "hand|glove|gauntlet|mitt|handguard" to ArmorSlot.Hands,
            "waist|belt|girdle|sash" to ArmorSlot.Waist,
            "leg|pant|legging|kilt|legguard|trouser" to ArmorSlot.Legs,
            "feet|foot|boot|shoe|sandal|slipper|sabaton" to ArmorSlot.Feet,
            "finger|ring|band" to ArmorSlot.Finger,
            "trinket" to ArmorSlot.Trinket,
            "off-?hand" to ArmorSlot.OffHand,
        )

        fun of(request: String): RequestFacts {
            val text = request.lowercase()

            // "under 2 gold", "2g 50s", "50 silver": every coin amount named adds up to the limit.
            var price: Copper = 0.0
            for (match in matches("""(\d+(?:[.,]\d+)?)\s*(gold|silver|copper|g|s|c)\b""", text)) {
                val amount = swiftDouble(match[1].replace(",", ".")) ?: continue
                price += when (match[2].firstOrNull()) {
                    'g' -> amount * 10_000
                    's' -> amount * 100
                    else -> amount
                }
            }
            val maxPrice = if (price > 0) jsRound(price) else null
            val pricePhrase = """(?:\b(?:for\s+)?(?:under|below|less than|at most|no more than|cheaper than|up to|max|maximum)\s+)?(?:$coin\s*(?:and\s+)?)+(?:(?:each|or less|max)\b)?"""
            val withoutPrice = MarketAI.regex(pricePhrase, ignoreCase = true).replace(request, " ")
                .splitCodePoints { isSwiftWhitespace(it) }.joinToString(" ")
                .trimmingCharacters(" ,.;:-")

            var minLevel: Int? = null
            var maxLevel: Int? = null
            var hasUnreadLevel = false
            val range = matches("""$level\s*(\d{1,2})\s*(?:-|–|to|and|through)\s*(?:$level\s*)?(\d{1,2})\b""", text).firstOrNull()
                ?: matches("""between\s+$level\s*(\d{1,2})\s+and\s+(?:$level\s*)?(\d{1,2})\b""", text).firstOrNull()
            val low = range?.let { swiftInt(it[1]) }?.toInt()
            val high = range?.let { swiftInt(it[2]) }?.toInt()
            if (low != null && high != null) {
                minLevel = minOf(low, high)
                maxLevel = maxOf(low, high)
            } else {
                val atLeast = matches("""(?:at least|over|above|from|minimum|min)\s+$level\s*(\d{1,2})\b""", text).firstOrNull()
                    ?: matches("""$level\s*(\d{1,2})\s*(?:\+|and up|and above|or higher|or above)""", text).firstOrNull()
                if (atLeast != null) {
                    minLevel = swiftInt(atLeast[1])?.toInt()
                } else {
                    val upTo = matches("""$level\s*(\d{1,2})\b""", text).firstOrNull()
                    if (upTo != null) {
                        // "under level 30" and "for a level 40 rogue" both mean things usable at that level.
                        maxLevel = swiftInt(upTo[1])?.toInt()
                    } else {
                        hasUnreadLevel = matches("""\b$level\b""", text).isNotEmpty() && text.containsNumber()
                    }
                }
            }

            val rarity = rarities.firstOrNull { has("""\b(?:${it.first})\b""", text) }?.second
            val slot = slots.firstOrNull { has("""\b(?:${it.first})s?\b""", text) }?.second
            val wantsExpensive = has("""\b(?:expensive|priciest|highest|costliest|dearest)\b""", text)
            val wantsCheap = !wantsExpensive &&
                has("""\b(?:cheap|cheaper|cheapest|lowest|bargain|bargains|inexpensive|affordable|budget)\b""", text)
            return RequestFacts(
                maxPrice = maxPrice, minLevel = minLevel, maxLevel = maxLevel, hasUnreadLevel = hasUnreadLevel, rarity = rarity,
                slot = slot, wantsCheap = wantsCheap, wantsExpensive = wantsExpensive, withoutPrice = withoutPrice,
            )
        }

        /** Whether a word says where something is worn or how rare it is, so it adds nothing as part of a name. */
        fun isSlotOrRarityWord(word: String): Boolean {
            val patterns = slots.map { it.first } + rarities.map { it.first }
            return patterns.any { has("""^(?:$it)s?$""", word) }
        }

        private fun has(pattern: String, text: String): Boolean = MarketAI.regex(pattern, ignoreCase = true).containsMatchIn(text)

        /** Each match as its capture groups, the whole match first. */
        private fun matches(pattern: String, text: String): List<List<String>> =
            MarketAI.regex(pattern, ignoreCase = true).findAll(text).map { match -> match.groups.map { it?.value ?: "" } }.toList()
    }
}

/** Tells whether an item is called something. Given a filter, only items of its category and type count. */
typealias NameCheck = (String, AuctionFilter?) -> Boolean

object AskSearch {
    /** Every kind of item the search can browse, as "Category > Type" lines the model picks one of. */
    val kinds: List<String> = ItemCategory.all.flatMap { category ->
        listOf(category.name) + category.subs.map { "${category.name} > ${it.name}" }
    }

    /**
     * Small enough for an on-device model: the kinds the app knows, the exact shape to answer in, and a few
     * worked examples, which a small model follows far better than rules alone.
     */
    val instructions: String
        get() = listOf(
            "You turn a player's request into a search of a fantasy game's auction house. Reply with one JSON object " +
                "and nothing else. Use null for anything the request does not mention.",
            "",
            "\"kind\": the one line from the list of kinds that fits best, copied exactly, or null.",
            "\"name\": only when they name one specific item, such as \"copper ore\": those words. Otherwise null. Never " +
                "put the kind, a colour, a level or a price in the name.",
            "\"minLevel\", \"maxLevel\": the level needed to use the item, 1 to 60, only if they give a level. \"for a " +
                "level 40 character\" is maxLevel. \"at least level 50\" is minLevel.",
            "",
            "Kinds:",
            kinds.joinToString("\n"),
            "",
            "Examples:",
            "Request: cheap healing potions",
            """{"kind": "Consumables > Potions", "name": "healing", "minLevel": null, "maxLevel": null}""",
            "Request: blue leather gloves for a level 40 rogue",
            """{"kind": "Armor > Leather", "name": null, "minLevel": null, "maxLevel": 40}""",
            "Request: what herbs are for sale",
            """{"kind": "Trade Goods > Herbs", "name": null, "minLevel": null, "maxLevel": null}""",
            "Request: iron bar",
            """{"kind": null, "name": "iron bar", "minLevel": null, "maxLevel": null}""",
            "Request: most expensive epic two handed swords",
            """{"kind": "Weapons > Two-Handed Swords", "name": null, "minLevel": null, "maxLevel": null}""",
            "Request: something to carry more stuff",
            """{"kind": "Containers > Bags", "name": null, "minLevel": null, "maxLevel": null}""",
        ).joinToString("\n")

    fun prompt(question: String): String = "Request: ${question.trimmingWhitespacesAndNewlines()}"

    /**
     * Whether any item's name contains some text, for telling a real item name from a paraphrase. "Ammo" is
     * a real name, but not of any bullet, so on top of Bullets it would find nothing.
     */
    fun nameChecker(catalog: ItemCatalog): NameCheck {
        val items = catalog.values.toList()
        val names = items.map { it.name.lowercase() }
        return check@{ text, filter ->
            val needle = text.trimmingWhitespacesAndNewlines().lowercase()
            if (needle.characterCount < Lists.minimumSearchLength) return@check false
            val category = filter?.categoryValue
            val sub = if (filter != null && category != null) category.sub(filter.sub) else null
            names.indices.any { index ->
                if (!names[index].contains(needle)) return@any false
                if (category == null) return@any true
                sub?.contains(items[index]) ?: category.contains(items[index])
            }
        }
    }

    /**
     * Builds the search from the model's reply and the request itself. The model says what kind of item is
     * meant and whether an item was named; price, rarity and slot come from the request's own words, and so
     * do levels whenever they're written plainly. A name is kept only if some item really has it.
     */
    fun filter(reply: String, request: String, knows: NameCheck? = null): AuctionFilter {
        val facts = RequestFacts.of(request)
        val whole = MarketAI.jsonObject(reply)
        // A request that is only a price ("anything under 5 silver") never reaches a model.
        val json = whole ?: MarketAI.salvagedFields(reply)
            ?: (if (facts.withoutPrice.isEmpty()) emptyMap() else throw MarketAIError.Unreadable)
        var filter = AuctionFilter()
        fun text(key: String): String? {
            val value = (json[key] as? String)?.trimmingWhitespacesAndNewlines() ?: return null
            return if (value.isEmpty() || value.lowercase() == "null") null else value
        }
        fun number(key: String): Long? = when (val value = json[key]) {
            is Long -> value
            is Double -> value.toLong()
            // True and false count as 1 and 0 in whole JSON, and as nothing in fields picked out of broken JSON.
            is Boolean -> if (whole != null) (if (value) 1L else 0L) else null
            is String -> swiftInt(value)
            else -> null
        }

        val kind = text("kind")
        if (kind != null) {
            val parts = kind.splitOmittingEmpty('>').map { it.trimmingWhitespaces() }
            val category = parts.firstOrNull()?.let { first -> ItemCategory.all.firstOrNull { it.name.isSameIgnoringCase(first) } }
            val sub = if (parts.size > 1) category?.subs?.firstOrNull { it.name.isSameIgnoringCase(parts[1]) } else null
            // The right type under the wrong heading, such as "Trade Goods > Food & Drink".
            val home = if (sub == null && parts.size > 1) onlyCategory(withType = parts[1]) else null
            if (category != null && sub != null) {
                filter = filter.choose(category = category.name, sub = sub.id)
            } else if (home != null) {
                filter = filter.choose(category = home.first.name, sub = home.second.id)
            } else if (category != null) {
                filter = filter.choose(category = category.name)
            }
        }
        // Somewhere it's worn means armor, whatever else was understood.
        val slot = facts.slot
        if (slot != null) {
            // Rings, necklaces, trinkets, cloaks and the like aren't cloth, leather, mail or plate.
            val hasMaterial = slot in listOf(
                ArmorSlot.Head, ArmorSlot.Shoulder, ArmorSlot.Chest, ArmorSlot.Wrist, ArmorSlot.Hands, ArmorSlot.Waist,
                ArmorSlot.Legs, ArmorSlot.Feet,
            )
            if (filter.categoryValue?.hasSlots != true || !hasMaterial) filter = filter.choose(category = "Armor")
            filter = filter.copy(slot = slot)
        }
        val name = text("name")
        if (name != null) {
            // Models like to hand the request back as a "name". Keep it only if an item is really called that.
            val singular = if (name.lowercase().endsWith("s")) name.dropLastCharacter() else name
            if (addsNothing(name, to = filter)) {
                // "Plate boots" as a name on top of Plate and Feet would hide every boot not called that.
            } else if (knows != null) {
                if (knows(name, filter)) filter = filter.copy(text = name) else if (knows(singular, filter)) filter = filter.copy(text = singular)
            } else {
                filter = filter.copy(text = name)
            }
        }

        val levels = 1L..AuctionFilter.maxLevel.toLong()
        val minLevel = if (facts.hasUnreadLevel) number("minLevel") else facts.minLevel?.toLong()
        val maxLevel = if (facts.hasUnreadLevel) number("maxLevel") else facts.maxLevel?.toLong()
        if (minLevel != null && minLevel in levels && minLevel > 1) filter = filter.copy(minLevel = minLevel.toInt())
        if (maxLevel != null && maxLevel in levels && maxLevel < AuctionFilter.maxLevel) filter = filter.copy(maxLevel = maxLevel.toInt())
        val lowest = filter.minLevel
        val highest = filter.maxLevel
        if (lowest != null && highest != null && lowest > highest) filter = filter.copy(minLevel = null)

        val rarity = facts.rarity
        if (rarity != null && rarity > 0) filter = filter.copy(minQuality = rarity)
        filter = filter.copy(maxPrice = facts.maxPrice)
        // Cheapest first whenever price is the point; most expensive first only when asked.
        if (facts.wantsCheap || facts.wantsExpensive || facts.maxPrice != null) filter = filter.copy(sort = AuctionFilter.Sort.Price)
        filter = filter.copy(descending = facts.wantsExpensive)
        if (!filter.canSearch) throw MarketAIError.Unreadable
        return filter
    }

    /** The one category with a type of this name. Null for names several share, like Cloth or Leather. */
    private fun onlyCategory(withType: String): Pair<ItemCategory, ItemCategory.Sub>? {
        val homes = ItemCategory.all.mapNotNull { category ->
            category.subs.firstOrNull { it.name.isSameIgnoringCase(withType) }?.let { category to it }
        }
        return if (homes.size == 1) homes[0] else null
    }

    /** Every word of the name only repeats the category, type, slot or rarity already chosen. */
    private fun addsNothing(name: String, to: AuctionFilter): Boolean {
        fun words(text: String): List<String> =
            text.lowercase().splitCodePoints { !isSwiftLetter(it) }.map { if (it.endsWith("s")) it.dropLastCharacter() else it }
        val category = to.categoryValue ?: return false
        val chosen = (words(category.name) + words(category.sub(to.sub)?.name ?: "")).toSet()
        return words(name).all { chosen.contains(it) || RequestFacts.isSlotOrRarityWord(it) }
    }

    private fun String.dropLastCharacter(): String = if (isEmpty()) this else substring(0, offsetByCodePoints(length, -1))

    /** Turns a request into a search. Something that is simply an item's name needs no model at all. */
    suspend fun ask(question: String, knows: NameCheck? = null, engine: AIEngine): AskResult {
        val asked = question.trimmingWhitespacesAndNewlines()
        if (knows != null && knows(asked, null)) {
            return AskResult(filter = AuctionFilter(text = asked), source = null)
        }
        val wanted = RequestFacts.of(asked).withoutPrice
        if (wanted.isEmpty()) return AskResult(filter = filter(reply = "", request = asked, knows = knows), source = null)
        suspend fun attempt(route: AIRoute): AskResult {
            val answer = engine.answer(prompt(wanted), instructions = instructions, route = route)
            return AskResult(filter = filter(reply = answer.text, request = asked, knows = knows), source = answer.source)
        }
        return try {
            attempt(AIRoute.DeviceFirst)
        } catch (_: MarketAIError.Unreadable) {
            // A small model now and then rambles instead of answering. Ask once more, the other model first.
            attempt(AIRoute.CloudFirst)
        }
    }

    /** "Armor · Cloth · Chest · Uncommon or better · up to level 20 · under 2g": what the search became. */
    fun summary(filter: AuctionFilter): String {
        val parts = ArrayList<String>()
        if (filter.trimmedText.isNotEmpty()) parts.add("“${filter.trimmedText}”")
        val category = filter.categoryValue
        if (category != null) {
            parts.add(category.sub(filter.sub)?.name ?: category.name)
            filter.slot?.let { parts.add(it.title) }
        }
        val quality = filter.minQuality
        if (quality != null && quality in AuctionFilter.qualityNames.indices) {
            parts.add("${AuctionFilter.qualityNames[quality]} or better")
        }
        val min = filter.minLevel
        val max = filter.maxLevel
        when {
            min != null && max != null -> parts.add("level $min–$max")
            min != null -> parts.add("level $min+")
            max != null -> parts.add("up to level $max")
        }
        filter.maxPrice?.let { parts.add("under ${MarketAI.money(it)}") }
        return parts.joinToString(" · ")
    }
}

// endregion

// region Price read: is now a good time?

/** What the app makes of an item's price, worked out from its numbers. The model never decides this. */
data class PriceRead(
    val verdict: Verdict,
    /**
     * The reasons, each a full sentence, most important first. They give percentages but no prices: the
     * prices are on the page already, and a model handed several will sooner or later swap them round.
     */
    val notes: List<String>,
) {
    enum class Verdict(val rawValue: String) {
        Buy("buy"), Sell("sell"), Fair("fair"), Unclear("unclear");

        val title: String
            get() = when (this) {
                Buy -> "A good time to buy"
                Sell -> "A good time to sell"
                Fair -> "A fair price right now"
                Unclear -> "Too early to say"
            }
    }

    /** The notes as they are, for when no model can put them better. */
    val plainText: String get() = notes.joinToString(" ")
}

object ItemInsight {
    const val instructions: String =
        "You help a player trading on a fantasy game's auction house. You are given the verdict on an item's price " +
            "and the notes behind it. Explain the verdict to the player in two short, friendly sentences, using only the " +
            "notes. Keep every percentage exactly as written, and do not state any price or any other number. Do not " +
            "change the verdict or give other advice. No lists, no headings."

    /** Below or above the usual price by this much is worth acting on. */
    const val notable: Double = 0.15

    /**
     * The verdict and its reasons. Cheap against the usual price is a time to buy, dear a time to sell; with
     * no usual price yet, where it sits in the last three days' range decides.
     */
    fun read(price: ItemPrice, vendor: Copper, history: ItemHistory?): PriceRead {
        fun percent(change: Double): Long = roundHalfAway(kotlin.math.abs(change) * 100).toLong()
        val hourly = history?.hourly ?: emptyList()
        val lows = hourly.map { it.min }
        var verdict = PriceRead.Verdict.Unclear
        val notes = ArrayList<String>()

        val usual = price.usual
        val low = lows.minOrNull()
        val high = lows.maxOrNull()
        if (usual != null && usual > 0) {
            val change = price.min / usual - 1
            if (change <= -notable) {
                verdict = PriceRead.Verdict.Buy
                notes.add("It's selling ${percent(change)}% below its usual price.")
            } else if (change >= notable) {
                verdict = PriceRead.Verdict.Sell
                notes.add("It's selling ${percent(change)}% above its usual price.")
            } else {
                verdict = PriceRead.Verdict.Fair
                notes.add("It's selling close to its usual price.")
            }
        } else if (hourly.size >= 12 && low != null && high != null && high > low) {
            val place = (price.min - low) / (high - low)
            if (place <= 0.2) {
                verdict = PriceRead.Verdict.Buy
                notes.add("It's near its lowest price of the last 3 days.")
            } else if (place >= 0.8) {
                verdict = PriceRead.Verdict.Sell
                notes.add("It's near its highest price of the last 3 days.")
            } else {
                verdict = PriceRead.Verdict.Fair
                notes.add("It's in the middle of where its price has been over the last 3 days.")
            }
        } else {
            notes.add("There isn't enough price history yet to say what it usually sells for.")
        }

        if (hourly.size > 1) {
            val first = hourly.first()
            val last = hourly.last()
            if (first.min > 0) {
                val change = last.min / first.min - 1
                if (kotlin.math.abs(change) >= 0.1) {
                    notes.add("The price has ${if (change > 0) "risen" else "fallen"} ${percent(change)}% over the last 3 days.")
                }
            }
            if (first.quantity > 0) {
                val change = last.quantity.toDouble() / first.quantity.toDouble() - 1
                if (change >= 0.25) {
                    notes.add("There is ${percent(change)}% more listed than 3 days ago, which tends to push the price down.")
                } else if (change <= -0.25) {
                    notes.add("There is ${percent(change)}% less listed than 3 days ago, which tends to push the price up.")
                }
            }
        }
        if (vendor > 0 && price.min < vendor) {
            notes.add("A vendor pays more than this costs, so it can be sold to a vendor at a profit.")
        } else if (vendor > 0 && price.min <= vendor * 1.15) {
            notes.add("A vendor pays nearly as much as it costs, so there's little to lose buying it.")
        }
        if (price.quantity <= 3) {
            notes.add(
                if (price.quantity == 1) "Only 1 is listed, so one sale can change the price a lot."
                else "Only ${price.quantity} are listed, so one sale can change the price a lot."
            )
        }
        return PriceRead(verdict = verdict, notes = notes)
    }

    fun prompt(name: String, read: PriceRead): String =
        (listOf("Item: $name", "Verdict: ${read.verdict.title}", "Notes:") + read.notes.map { "- $it" }).joinToString("\n")

    /** The model may only reword. An answer that adds a figure or argues for another verdict is thrown out. */
    fun isFaithful(text: String, read: PriceRead, prompt: String): Boolean {
        val lowered = text.lowercase()
        if (MarketAI.inventsNumbers(text, source = prompt)) return false
        fun advises(words: String): Boolean = MarketAI.regex("""\btime to (?:$words)\b""").containsMatchIn(lowered)
        if (read.verdict != PriceRead.Verdict.Buy && advises("buy|purchase|pick|grab|stock up")) return false
        if (read.verdict != PriceRead.Verdict.Sell && advises("sell|list|cash")) return false
        return true
    }

    /**
     * The read in the model's words. If neither model gives a faithful answer, the notes stand as they are,
     * so there is always something true to show.
     */
    suspend fun explain(name: String, read: PriceRead, engine: AIEngine): AIAnswer {
        val prompt = prompt(name = name, read = read)
        for (route in listOf(AIRoute.DeviceFirst, AIRoute.CloudFirst)) {
            currentCoroutineContext().ensureActive()
            val answer = try {
                engine.answer(prompt, instructions = instructions, route = route)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                continue
            }
            val text = answer.text.trimmingWhitespacesAndNewlines()
            if (text.isNotEmpty() && isFaithful(text, read = read, prompt = prompt)) return AIAnswer(text = text, source = answer.source)
        }
        return AIAnswer(text = read.plainText, source = null)
    }
}

// endregion

// region Brief: what to do with a budget tonight

/** Something the brief can recommend, with its numbers already worked out by the app. */
data class Opportunity(
    val id: ItemID,
    val action: Action,
    val units: Int,
    val cost: Copper,
    val profit: Copper,
    /** What a vendor would pay back if a reset doesn't sell. */
    val floor: Copper? = null,
    val percentOff: Int? = null,
) {
    enum class Action(val rawValue: String) {
        Buy("buy"), Flip("flip"), Reset("reset");

        val title: String
            get() = when (this) {
                Buy -> "Buy under price, resell"
                Flip -> "Buy, sell to a vendor"
                Reset -> "Buy up, relist higher"
            }
    }
}

data class BriefPick(
    val opportunity: Opportunity,
    val why: String,
) {
    val id: ItemID get() = opportunity.id
}

data class MarketBrief(
    val summary: String,
    val picks: List<BriefPick>,
    val source: AISource? = null,
) {
    val cost: Copper get() = picks.fold(0.0) { sum, pick -> sum + pick.opportunity.cost }
    val profit: Copper get() = picks.fold(0.0) { sum, pick -> sum + pick.opportunity.profit }
}

object MarketBriefing {
    const val maxPicks: Int = 5

    const val instructions: String =
        "You plan one evening of trading for a player on a fantasy game's auction house. You get their budget and a " +
            "list of opportunities with the numbers already worked out. Pick up to five that fit the budget together and " +
            "make the most money for the least risk. Reply with one JSON object and nothing else:\n" +
            "{\"summary\": \"two plain sentences on the plan, with no numbers in them\", \"picks\": [{\"id\": item id as a " +
            "number, \"why\": \"one short sentence with no numbers in it\"}]}\n" +
            "\"buy\" means buy under the usual price and resell, which can take a while. \"flip\" means buy and sell to a " +
            "vendor, which is certain. \"reset\" means buy every cheap listing of a material and relist higher, the " +
            "riskiest. Only use ids from the list, best pick first. Never spend more than the budget in total."

    /**
     * What the budget can reach right now: the best of each list, one entry per item, few enough to fit an
     * on-device model too.
     */
    fun opportunities(budget: Copper, deals: List<ScoredDeal>, flips: List<Flip>, resets: List<ResetCandidate>): List<Opportunity> {
        val all = ArrayList<Opportunity>()
        all += deals.filter { it.cost <= budget && it.profit > 0 }.take(10).map {
            Opportunity(id = it.id, action = Opportunity.Action.Buy, units = it.units, cost = it.cost, profit = it.profit, percentOff = it.percentOff)
        }
        all += flips.filter { it.cost <= budget && it.profit > 0 }.take(6).map {
            Opportunity(id = it.id, action = Opportunity.Action.Flip, units = it.units, cost = it.cost, profit = it.profit)
        }
        all += resets.filter { it.cost <= budget && it.profit > 0 }.take(8).map {
            Opportunity(id = it.id, action = Opportunity.Action.Reset, units = it.units, cost = it.cost, profit = it.profit, floor = it.floor)
        }
        val seen = HashSet<ItemID>()
        return all.filter { seen.add(it.id) }
    }

    fun prompt(budget: Copper, opportunities: List<Opportunity>, name: (ItemID) -> String): String {
        val lines = arrayListOf("Budget: ${MarketAI.money(budget)}", "", "Opportunities:")
        for (item in opportunities) {
            var line = "id ${item.id}, ${item.action.rawValue}, ${name(item.id)}: buy ${item.units} for ${MarketAI.money(item.cost)}, "
            line += when (item.action) {
                Opportunity.Action.Buy -> "expected profit ${MarketAI.money(item.profit)}, ${item.percentOff ?: 0}% under usual"
                Opportunity.Action.Flip -> "certain profit ${MarketAI.money(item.profit)}"
                Opportunity.Action.Reset -> "expected profit ${MarketAI.money(item.profit)}, a vendor would still pay ${MarketAI.money(item.floor)}"
            }
            lines.add(line)
        }
        return lines.joinToString("\n")
    }

    /** Said in place of a summary the model left out or filled with figures of its own. */
    const val plainSummary: String = "These are the picks that fit your gold, best first."

    /**
     * Reads the plan. The model only chooses and explains; the numbers stay the app's own. Picks it made up
     * are dropped, so is anything that would take the plan over budget, and so is any sentence with a figure
     * in it.
     */
    fun brief(reply: String, opportunities: List<Opportunity>, budget: Copper): MarketBrief {
        val json = MarketAI.jsonObject(reply) ?: throw MarketAIError.Unreadable
        // The screen shows every figure itself, so a sentence with one in it only risks being wrong.
        fun grounded(value: Any?): String? {
            val text = (value as? String)?.trimmingWhitespacesAndNewlines() ?: return null
            return if (text.isEmpty() || MarketAI.statesNumber(text)) null else text
        }
        val offered = opportunities.associateBy { it.id }
        val seen = HashSet<Long>()
        var spent: Copper = 0.0
        val picks = ArrayList<BriefPick>()
        // The list only counts when every entry in it is an object.
        val listed = (json["picks"] as? List<*>)?.takeIf { list -> list.all { it is Map<*, *> } } ?: emptyList<Any?>()
        for (pick in listed) {
            if (picks.size >= maxPicks) continue
            val fields = pick as Map<*, *>
            val raw: Long = when (val id = fields["id"]) {
                is Long -> id
                is Double -> id.toLong()
                is Boolean -> if (id) 1L else 0L
                is String -> swiftInt(id)
                else -> null
            } ?: continue
            val opportunity = (if (raw >= Int.MIN_VALUE && raw <= Int.MAX_VALUE) offered[raw.toInt()] else null) ?: continue
            if (!seen.add(raw) || !(spent + opportunity.cost <= budget)) continue
            spent += opportunity.cost
            picks.add(BriefPick(opportunity = opportunity, why = grounded(fields["why"]) ?: ""))
        }
        if (picks.isEmpty()) throw MarketAIError.Unreadable
        return MarketBrief(summary = grounded(json["summary"]) ?: plainSummary, picks = picks)
    }

    suspend fun write(budget: Copper, opportunities: List<Opportunity>, name: (ItemID) -> String, engine: AIEngine): MarketBrief {
        val text = prompt(budget = budget, opportunities = opportunities, name = name)
        suspend fun attempt(route: AIRoute): MarketBrief {
            val answer = engine.answer(text, instructions = instructions, route = route)
            return brief(reply = answer.text, opportunities = opportunities, budget = budget).copy(source = answer.source)
        }
        return try {
            attempt(AIRoute.CloudFirst)
        } catch (_: MarketAIError.Unreadable) {
            attempt(AIRoute.DeviceFirst)
        }
    }
}

// endregion

// region Scan: the best deals in one category, or across the whole market

/** A deal the scan can pick, with its numbers already worked out by the app. */
data class ScanCandidate(
    val id: ItemID,
    /** The browse category it belongs to, such as "Armor". */
    val category: String,
    val quality: Int,
    val units: Int,
    val cost: Copper,
    val profit: Copper,
    val percentOff: Int,
    /** How many are up for sale in all. */
    val listed: Int,
    /** What a vendor would pay for the units bought. */
    val vendorBack: Copper,
)

data class ScanPick(val candidate: ScanCandidate, val why: String) {
    val id: ItemID get() = candidate.id
}

data class DealScan(
    val scope: String,
    /** What the numbers say about this part of the market, in the app's own words. */
    val notes: List<String>,
    /** The model's one sentence on what stands out, or empty. */
    val take: String,
    val picks: List<ScanPick>,
    val source: AISource? = null,
)

object DealScanning {
    const val wholeMarket: String = "Whole market"

    /** What a scan can cover: the whole market, or one of the in-game browse categories. */
    val scopes: List<String> = listOf(wholeMarket) + ItemCategory.all.map { it.name }

    /** The Remote Config key that turns the whole-market scan off (see `remoteconfig.template.json`). */
    const val wholeMarketSwitch: String = "ai_whole_market_scan"

    /** The scopes to offer: every one, or only the categories when the whole market is switched off. */
    fun scopes(wholeMarket: Boolean): List<String> = if (wholeMarket) scopes else scopes.drop(1)
    const val maxPicks: Int = 5

    /** One category's deals fit an on-device model. The whole market takes the best few of every category. */
    private const val candidateLimit = 10
    private const val perCategory = 3
    private const val marketLimit = 24

    /** With this few listed, an item's usual price rests on very little. */
    private const val thin = 3

    const val instructions: String =
        "You scout a fantasy game's auction house for a trader. You get notes on one part of the market and a " +
            "list of items selling under their usual price, with the numbers already worked out. Pick the five " +
            "best to buy and resell, or all of them if there are fewer than five, weighing profit against risk. " +
            "With very few listed, the usual price is less certain. With many listed, there are more sellers to " +
            "compete with. An item a vendor would buy back for most of its cost is safe. Say nothing about demand " +
            "or how fast an item sells: the list doesn't show it. Reply with one JSON object and nothing " +
            "else:\n{\"take\": \"one plain sentence on what stands out among these deals, with no numbers in it, not " +
            "even spelled out\", \"picks\": [{\"id\": item id as a number, \"why\": \"one short sentence with no numbers " +
            "in it, not even spelled out\"}]}\nOnly use ids from the list, best pick first."

    private fun category(info: ItemInfo): ItemCategory? = ItemCategory.all.firstOrNull { it.contains(info) }
    private fun inScope(scope: String, category: ItemCategory?): Boolean =
        category != null && (scope == wholeMarket || category.name == scope)

    /** The deals a scan weighs. `deals` is the app's own list, most profit first, so the settings already apply. */
    fun candidates(scope: String, deals: List<ScoredDeal>, catalog: ItemCatalog, prices: Map<ItemID, ItemPrice>): List<ScanCandidate> {
        val rows = ArrayList<ScanCandidate>()
        for (deal in deals) {
            val info = catalog[deal.id] ?: continue
            val category = category(info)?.takeIf { inScope(scope, it) } ?: continue
            rows.add(ScanCandidate(id = deal.id, category = category.name, quality = info.quality, units = deal.units,
                cost = deal.cost, profit = deal.profit, percentOff = deal.percentOff,
                listed = prices[deal.id]?.quantity ?: deal.deal.qty, vendorBack = info.vendorSell * deal.units))
        }
        if (scope != wholeMarket) return rows.take(candidateLimit)
        val taken = HashMap<String, Int>()
        return rows.filter { row ->
            val count = (taken[row.category] ?: 0) + 1
            taken[row.category] = count
            count <= perCategory
        }.take(marketLimit)
    }

    /**
     * What the numbers say about this part of the market, in sentences the screen shows as they are. They are
     * worked out here and given to the model as background; it never counts anything, and it isn't asked to
     * reword them: a small model turned "16% of the items are selling under their usual price" into "a 16%
     * discount on many items".
     */
    fun notes(scope: String, deals: List<ScoredDeal>, catalog: ItemCatalog, prices: Map<ItemID, ItemPrice>): List<String> {
        fun percent(part: Int, whole: Int): Long = Math.round(part.toDouble() / whole * 100)
        val place = if (scope == wholeMarket) "on the auction house" else "in $scope"
        var known = 0
        var under = 0
        for ((id, info) in catalog) {
            val price = prices[id] ?: continue
            val usual = price.usual ?: continue
            if (usual <= 0 || !inScope(scope, category(info))) continue
            known += 1
            if (price.min <= usual * (1 - ItemInsight.notable)) under += 1
        }
        val notes = ArrayList<String>()
        if (known > 0) {
            notes.add("${percent(under, known)}% of the items listed $place are selling at least ${Math.round(ItemInsight.notable * 100)}% under their usual price.")
        }
        val counts = HashMap<String, Int>()
        var mine = 0
        var thinCount = 0
        for (deal in deals) {
            val info = catalog[deal.id] ?: continue
            val category = category(info)?.takeIf { inScope(scope, it) } ?: continue
            mine += 1
            val key = if (scope == wholeMarket) category.name else category.subs.firstOrNull { it.contains(info) }?.name ?: category.name
            counts[key] = (counts[key] ?: 0) + 1
            if ((prices[deal.id]?.quantity ?: deal.deal.qty) <= thin) thinCount += 1
        }
        if (mine > 0) {
            val top = counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).first()
            if (counts.size > 1 && top.value.toDouble() / mine >= 0.3) notes.add("More of the deals are in ${top.key} than anywhere else.")
            if (thinCount.toDouble() / mine >= 0.4) {
                notes.add("${percent(thinCount, mine)}% of the deals have $thin or fewer listed, so their usual price is less certain.")
            }
        }
        return notes
    }

    fun prompt(scope: String, notes: List<String>, candidates: List<ScanCandidate>, name: (ItemID) -> String): String {
        val lines = arrayListOf("Part of the market: $scope", "Notes:")
        lines += notes.map { "- $it" }
        lines += listOf("", "Items under their usual price:")
        for (item in candidates) {
            val quality = AuctionFilter.qualityNames.getOrNull(item.quality) ?: "Common"
            var line = "id ${item.id}, $quality, ${name(item.id)}: buy ${item.units} for ${MarketAI.money(item.cost)}, "
            line += "${item.percentOff}% under usual, expected profit ${MarketAI.money(item.profit)}, ${item.listed} listed"
            if (item.vendorBack > 0) line += ", a vendor would pay back ${MarketAI.money(item.vendorBack)}"
            lines.add(line)
        }
        return lines.joinToString("\n")
    }

    /** What a reply gave: the model's one sentence, or empty, and its picks. */
    data class Read(val take: String, val picks: List<ScanPick>)

    /**
     * Reads the scan. The model only ranks and explains: picks it made up are dropped, and so is any sentence
     * of its own with a number in it, since the screen shows every figure itself.
     */
    fun scan(reply: String, candidates: List<ScanCandidate>): Read {
        val json = MarketAI.jsonObject(reply) ?: throw MarketAIError.Unreadable
        fun grounded(value: Any?): String {
            val text = (value as? String)?.trimmingWhitespacesAndNewlines() ?: return ""
            if (text.isEmpty() || MarketAI.statesNumber(text)) return ""
            // The quick model often answers in lower case with no full stop, so its sentences are tidied to read as one.
            val sentence = text.uppercasingFirst()
            return if (sentence.endsWith(".") || sentence.endsWith("!") || sentence.endsWith("?")) sentence else "$sentence."
        }
        val offered = candidates.associateBy { it.id }
        val seen = HashSet<Long>()
        val picks = ArrayList<ScanPick>()
        // The list only counts when every entry in it is an object.
        val listed = (json["picks"] as? List<*>)?.takeIf { list -> list.all { it is Map<*, *> } } ?: emptyList<Any?>()
        for (pick in listed) {
            if (picks.size >= maxPicks) continue
            val fields = pick as Map<*, *>
            val raw: Long = when (val id = fields["id"]) {
                is Long -> id
                is Double -> id.toLong()
                is String -> swiftInt(id)
                else -> null
            } ?: continue
            val candidate = (if (raw >= Int.MIN_VALUE && raw <= Int.MAX_VALUE) offered[raw.toInt()] else null) ?: continue
            if (!seen.add(raw)) continue
            picks.add(ScanPick(candidate = candidate, why = grounded(fields["why"])))
        }
        if (picks.isEmpty()) throw MarketAIError.Unreadable
        return Read(take = grounded(json["take"]), picks = picks)
    }

    /**
     * One category goes to the phone's own model first: it is a short list, and nothing leaves the phone. The
     * whole market is a long one, so it goes to the cloud first. Either way the other model is the fallback.
     */
    suspend fun run(scope: String, candidates: List<ScanCandidate>, notes: List<String>, name: (ItemID) -> String, engine: AIEngine): DealScan {
        val text = prompt(scope = scope, notes = notes, candidates = candidates, name = name)
        val order = if (scope == wholeMarket) listOf(AIRoute.CloudFirst, AIRoute.DeviceFirst) else listOf(AIRoute.DeviceFirst, AIRoute.CloudFirst)
        suspend fun attempt(route: AIRoute): DealScan {
            val answer = engine.answer(text, instructions = instructions, route = route)
            val read = scan(reply = answer.text, candidates = candidates)
            return DealScan(scope = scope, notes = notes, take = read.take, picks = read.picks, source = answer.source)
        }
        return try {
            attempt(order[0])
        } catch (_: MarketAIError.Unreadable) {
            attempt(order[1])
        }
    }
}

// endregion
