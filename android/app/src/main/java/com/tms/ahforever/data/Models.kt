package com.tms.ahforever.data

import java.text.Normalizer
import java.time.Instant
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.math.sign
import kotlin.math.truncate
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

typealias ItemID = Int

/** Prices are in copper. The server rounds them to two decimals, so they are not always whole numbers. */
typealias Copper = Double

/**
 * Reads and writes every JSON file and saved value in the data layer. Keys the app doesn't know are skipped,
 * a missing or null list reads as empty, and what it writes has the same shape as the iPhone app's.
 */
val dataJson: Json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    encodeDefaults = true
    explicitNulls = false
}

// region current.json

@Serializable
data class Snapshot(
    val meta: Meta,
    val items: Map<ItemID, ItemPrice> = emptyMap(),
    val deals: List<Deal> = emptyList(),
    val flips: List<Flip> = emptyList(),
    val rare: List<RareFind> = emptyList(),
    /** Servers from before resets leave them out. */
    val resets: List<ResetCandidate> = emptyList(),
    val writs: List<Writ> = emptyList(),
) {
    @Serializable
    data class Meta(
        val updated: Double,
        val built: Double,
        val label: String,
        val region: String,
        /** A number in files from before multi-house support, the ruleset's name after. */
        @Serializable(with = RulesetSerializer::class) val ruleset: String = "",
        val house: Int,
        val listings: Int,
        val units: Int,
        val itemCount: Int,
        val snapshots: Int? = null,
        val historyStart: Int? = null,
        val shards: Int? = null,
        val key: String? = null,
        val faction: String? = null,
    ) {
        /** "EU · PvP · Horde" outside the US, the plain label in it. */
        val displayLabel: String get() = if (region.lowercase() == "us") label else "${region.uppercase()} · $label"

        val updatedDate: Instant get() = instantOfEpochSeconds(updated / 1000)
        val shardCount: Int get() = maxOf(shards ?: 64, 1)

        /** Deals need a few hourly snapshots of sales before "usual" prices exist. */
        val isLearningPrices: Boolean get() = (snapshots ?: 0) < 3
    }
}

/** `[min, market, quantity, listingCount, usual|null]` */
@Serializable(with = ItemPriceSerializer::class)
data class ItemPrice(
    val min: Copper,
    val market: Copper,
    val quantity: Int,
    val listingCount: Int,
    val usual: Copper?,
)

/** `[unitPrice, quantity]` */
@Serializable(with = CheapListingSerializer::class)
data class CheapListing(val unitPrice: Copper, val quantity: Int)

@Serializable
data class Deal(
    val id: ItemID,
    val min: Copper,
    val usual: Copper,
    val qty: Int,
    val cheap: List<CheapListing>,
)

@Serializable
data class Flip(
    val id: ItemID,
    val min: Copper,
    val sell: Copper,
    val units: Int,
    val cost: Copper,
    val profit: Copper,
    val qty: Int,
)

/**
 * A material selling near its vendor price that usually sells for more: buy every unit under 80% of the
 * usual price (`units` for `cost`), relist at `usual`, and earn `profit` after the 5% cut. If they don't
 * sell, a vendor still pays `floor`. `qty` is everything listed.
 */
@Serializable
data class ResetCandidate(
    val id: ItemID,
    val min: Copper,
    val usual: Copper,
    val sell: Copper,
    val qty: Int,
    val units: Int,
    val cost: Copper,
    val profit: Copper,
    val floor: Copper,
) {
    /** The most that could be lost: what it costs, less what a vendor would pay back. */
    val risk: Copper get() = maxOf(cost - floor, 0.0)
}

@Serializable
data class RareFind(
    val id: ItemID,
    val min: Copper,
    val qty: Int,
    val q: Int,
    val why: String,
)

@Serializable
data class Writ(
    val id: ItemID,
    val item: ItemID,
    val count: Int,
    val name: String,
    val tier: String,
    val rep: Int,
    val prof: String,
    val npc: String? = null,
    val zone: String? = null,
    val writPrice: Copper,
    val writQty: Int,
    val itemPrice: Copper? = null,
    val itemQty: Int,
    val bop: Boolean,
    val total: Copper? = null,
) {
    val tierName: String get() = mapOf("J" to "Journeyman", "E" to "Expert", "A" to "Artisan")[tier] ?: tier

    val professionName: String
        get() = prof.splitOmittingEmpty(',').joinToString(" / ") { it.lowercase().capitalized() }
}

// endregion

// region items.json

/** `[name, quality, classId, subclassId, vendorSell, iconFileId, requiredLevel, itemLevel, inventoryType, bindType|null]` */
@Serializable(with = ItemInfoSerializer::class)
data class ItemInfo(
    val name: String,
    val quality: Int,
    val classID: Int,
    val subclassID: Int,
    val vendorSell: Copper,
    val iconFileID: Int,
    val requiredLevel: Int,
    val itemLevel: Int,
    val inventoryType: String,
    val bindType: Int?,
)

typealias ItemCatalog = Map<ItemID, ItemInfo>

/** An item as the screens use it. Unknown ids still get a usable row, as in the web app. */
data class CatalogItem(
    val id: ItemID,
    val name: String,
    val quality: Int,
    val iconFileID: Int?,
) {
    val iconURL: String get() = iconURL(iconFileID)
    val wowheadURL: String get() = "https://www.wowhead.com/forever/item=$id"

    /** Two letters for the stand-in shown until (or instead of) the remote icon. */
    val initials: String
        get() {
            val words = name.splitCodePoints { !isSwiftLetter(it) && !isSwiftNumber(it) }
            val letters = if (words.size > 1) {
                words.take(2).joinToString("") { it.firstCharacter() }
            } else {
                name.firstCharacters(2)
            }
            return letters.uppercase()
        }

    companion object {
        const val fallbackIconID: Int = 134400

        fun of(id: ItemID, info: ItemInfo?): CatalogItem =
            CatalogItem(id = id, name = info?.name ?: "Item #$id", quality = info?.quality ?: 1, iconFileID = info?.iconFileID)

        fun iconURL(fileID: Int?): String {
            val id = if ((fileID ?: 0) == 0) fallbackIconID else fileID!!
            return "https://render.worldofwarcraft.com/forever-us/icons/56/$id.jpg"
        }
    }
}

// endregion

// region hist/{n}.json

/** `[hour or day, min, market, quantity]` */
@Serializable(with = HistoryPointSerializer::class)
data class HistoryPoint(
    val time: Int,
    val min: Copper,
    val market: Copper,
    val quantity: Int,
)

@Serializable
data class ItemHistory(
    @SerialName("h") val hourly: List<HistoryPoint> = emptyList(),
    @SerialName("d") val daily: List<HistoryPoint> = emptyList(),
)

typealias HistoryShard = Map<ItemID, ItemHistory>

// endregion

// region Reading the files' arrays

/** The ruleset as text, whether the file has a number or a name. */
internal object RulesetSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Ruleset", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeString()
        if (element is JsonNull) return ""
        val value = element as? JsonPrimitive ?: throw SerializationException("The ruleset is neither a number nor a name")
        if (value.isString) return value.content
        return wholeNumber(value)?.toString() ?: throw SerializationException("The ruleset is neither a number nor a name")
    }

    override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)
}

/** A whole number written in JSON, also when it has a zero fraction ("12.0"). Nil for anything else. */
private fun wholeNumber(value: JsonPrimitive): Long? {
    if (value.isString || value is JsonNull) return null
    value.content.toLongOrNull()?.let { return it }
    val number = jsonNumber(value) ?: return null
    return if (number == truncate(number) && abs(number) < 9.2e18) number.toLong() else null
}

private fun jsonNumber(value: JsonPrimitive): Double? {
    if (value.isString || value is JsonNull) return null
    val first = value.content.firstOrNull() ?: return null
    if (first != '-' && first !in '0'..'9') return null
    return value.content.toDoubleOrNull()?.takeIf { it.isFinite() }
}

/** The values of a JSON array, read in order. */
internal class JsonRow(decoder: Decoder) {
    private val items: JsonArray
    private var index = 0

    init {
        val json = decoder as? JsonDecoder ?: throw SerializationException("This value can only be read from JSON")
        items = json.decodeJsonElement() as? JsonArray ?: throw SerializationException("Expected an array")
    }

    private fun next(): JsonPrimitive {
        if (index >= items.size) throw SerializationException("The array ends before value ${index + 1}")
        return items[index++] as? JsonPrimitive ?: throw SerializationException("Expected a single value at ${index - 1}")
    }

    private val isAtEndOrNull: Boolean
        get() {
            if (index >= items.size) return true
            if (items[index] is JsonNull) {
                index += 1
                return true
            }
            return false
        }

    fun string(): String {
        val value = next()
        if (!value.isString) throw SerializationException("Expected text at ${index - 1}")
        return value.content
    }

    fun double(): Double = jsonNumber(next()) ?: throw SerializationException("Expected a number at ${index - 1}")

    fun int(): Int {
        val number = wholeNumber(next()) ?: throw SerializationException("Expected a whole number at ${index - 1}")
        if (number < Int.MIN_VALUE || number > Int.MAX_VALUE) throw SerializationException("The number at ${index - 1} is too large")
        return number.toInt()
    }

    fun doubleOrNull(): Double? = if (isAtEndOrNull) null else double()
    fun intOrNull(): Int? = if (isAtEndOrNull) null else int()
}

private fun Encoder.encodeRow(vararg values: Any?) {
    val json = this as? JsonEncoder ?: throw SerializationException("This value can only be written as JSON")
    json.encodeJsonElement(JsonArray(values.map<Any?, JsonElement> { value ->
        when (value) {
            null -> JsonNull
            is String -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            else -> throw SerializationException("Unsupported value")
        }
    }))
}

private val rowDescriptor: SerialDescriptor = JsonArray.serializer().descriptor

internal object ItemPriceSerializer : KSerializer<ItemPrice> {
    override val descriptor: SerialDescriptor = rowDescriptor

    override fun deserialize(decoder: Decoder): ItemPrice {
        val row = JsonRow(decoder)
        return ItemPrice(min = row.double(), market = row.double(), quantity = row.int(), listingCount = row.int(), usual = row.doubleOrNull())
    }

    override fun serialize(encoder: Encoder, value: ItemPrice) =
        encoder.encodeRow(value.min, value.market, value.quantity, value.listingCount, value.usual)
}

internal object CheapListingSerializer : KSerializer<CheapListing> {
    override val descriptor: SerialDescriptor = rowDescriptor

    override fun deserialize(decoder: Decoder): CheapListing {
        val row = JsonRow(decoder)
        return CheapListing(unitPrice = row.double(), quantity = row.int())
    }

    override fun serialize(encoder: Encoder, value: CheapListing) = encoder.encodeRow(value.unitPrice, value.quantity)
}

internal object ItemInfoSerializer : KSerializer<ItemInfo> {
    override val descriptor: SerialDescriptor = rowDescriptor

    override fun deserialize(decoder: Decoder): ItemInfo {
        val row = JsonRow(decoder)
        return ItemInfo(
            name = row.string(), quality = row.int(), classID = row.int(), subclassID = row.int(), vendorSell = row.double(),
            iconFileID = row.int(), requiredLevel = row.int(), itemLevel = row.int(), inventoryType = row.string(),
            bindType = row.intOrNull(),
        )
    }

    override fun serialize(encoder: Encoder, value: ItemInfo) = encoder.encodeRow(
        value.name, value.quality, value.classID, value.subclassID, value.vendorSell, value.iconFileID,
        value.requiredLevel, value.itemLevel, value.inventoryType, value.bindType,
    )
}

internal object HistoryPointSerializer : KSerializer<HistoryPoint> {
    override val descriptor: SerialDescriptor = rowDescriptor

    override fun deserialize(decoder: Decoder): HistoryPoint {
        val row = JsonRow(decoder)
        return HistoryPoint(time = row.int(), min = row.double(), market = row.double(), quantity = row.int())
    }

    override fun serialize(encoder: Encoder, value: HistoryPoint) =
        encoder.encodeRow(value.time, value.min, value.market, value.quantity)
}

// endregion

// region Text and numbers, the way the iPhone app reads them

/** A point in time from seconds since 1970. */
internal fun instantOfEpochSeconds(seconds: Double): Instant {
    val whole = floor(seconds)
    return Instant.ofEpochSecond(whole.toLong(), ((seconds - whole) * 1e9).roundToLong())
}

/** Seconds from one moment to a later one. */
internal fun secondsBetween(start: Instant, end: Instant): Double =
    (end.epochSecond - start.epochSecond).toDouble() + (end.nano - start.nano) / 1e9

/** Rounds to the nearest whole number, halves away from zero. */
internal fun roundHalfAway(value: Double): Double {
    if (!value.isFinite()) return value
    val whole = truncate(value)
    return if (abs(value - whole) >= 0.5) whole + sign(value) else whole
}

/** A whole number written with plain digits and an optional sign, nothing else around it. */
internal fun swiftInt(text: String): Long? {
    if (text.isEmpty()) return null
    val digits = if (text[0] == '+' || text[0] == '-') text.substring(1) else text
    if (digits.isEmpty() || digits.any { it !in '0'..'9' }) return null
    return text.toLongOrNull()
}

private val decimalNumber = Regex("[+-]?(?:[0-9]+\\.?[0-9]*|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?")
private val hexNumber = Regex("[+-]?0[xX](?:[0-9a-fA-F]+\\.?[0-9a-fA-F]*|\\.[0-9a-fA-F]+)(?:[pP][+-]?[0-9]+)?")

/** A number as typed, with no spaces around it. */
internal fun swiftDouble(text: String): Double? {
    if (decimalNumber.matches(text)) return text.toDoubleOrNull()
    if (hexNumber.matches(text)) return (if (text.contains('p', ignoreCase = true)) text else text + "p0").toDoubleOrNull()
    val negative = text.startsWith("-")
    val word = (if (text.startsWith("+") || negative) text.substring(1) else text).lowercase()
    return when (word) {
        "inf", "infinity" -> if (negative) Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY
        "nan" -> Double.NaN
        else -> null
    }
}

private fun isNewline(codePoint: Int): Boolean =
    codePoint in 0x000A..0x000D || codePoint == 0x0085 || codePoint == 0x2028 || codePoint == 0x2029

/** Spaces and tabs, but not line breaks. */
internal fun isSwiftSpace(codePoint: Int): Boolean =
    codePoint == 0x0009 || codePoint == 0x0020 || codePoint == 0x00A0 || codePoint == 0x1680 || codePoint in 0x2000..0x200A ||
        codePoint == 0x202F || codePoint == 0x205F || codePoint == 0x3000

internal fun isSwiftWhitespace(codePoint: Int): Boolean = isSwiftSpace(codePoint) || isNewline(codePoint)

internal fun isSwiftLetter(codePoint: Int): Boolean = Character.isAlphabetic(codePoint)

/** Numbers that general categories miss: the Chinese numerals. */
private const val otherNumbers =
    "㐅㒃㠪㭍一七万三两九二五亖京亿什仟仨伍佰俩倆億兆兩八六十千卄卅卌叁参參叄四壱壹幺廾廿弌弍弎弐拐拾捌柒洞漆玖百皕秭肆萬貮貳贰鈎钩阡陆陌陸零"

/** Anything that stands for a number: digits in any script, fractions, Roman and Chinese numerals. */
internal fun isSwiftNumber(codePoint: Int): Boolean = when (Character.getType(codePoint).toByte()) {
    Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
    else -> codePoint in 0x3400..0x9FFF && otherNumbers.indexOf(codePoint.toChar()) >= 0
}

internal fun String.containsNumber(): Boolean = codePoints().anyMatch { isSwiftNumber(it) }

private inline fun String.trimming(isTrimmed: (Int) -> Boolean): String {
    var start = 0
    var end = length
    while (start < end) {
        val codePoint = codePointAt(start)
        if (!isTrimmed(codePoint)) break
        start += Character.charCount(codePoint)
    }
    while (end > start) {
        val codePoint = codePointBefore(end)
        if (!isTrimmed(codePoint)) break
        end -= Character.charCount(codePoint)
    }
    return substring(start, end)
}

internal fun String.trimmingWhitespaces(): String = trimming(::isSwiftSpace)
internal fun String.trimmingWhitespacesAndNewlines(): String = trimming(::isSwiftWhitespace)
internal fun String.trimmingCharacters(characters: String): String = trimming { it <= 0xFFFF && characters.indexOf(it.toChar()) >= 0 }

/** The pieces between separators, leaving out empty ones. */
internal inline fun String.splitCodePoints(isSeparator: (Int) -> Boolean): List<String> {
    val parts = ArrayList<String>()
    var start = 0
    var index = 0
    while (index < length) {
        val codePoint = codePointAt(index)
        val next = index + Character.charCount(codePoint)
        if (isSeparator(codePoint)) {
            if (index > start) parts.add(substring(start, index))
            start = next
        }
        index = next
    }
    if (length > start) parts.add(substring(start))
    return parts
}

internal fun String.splitOmittingEmpty(separator: Char): List<String> = split(separator).filter { it.isNotEmpty() }

/** How many characters a person would count, so an emoji is one. */
internal val String.characterCount: Int get() = codePointCount(0, length)

internal fun String.firstCharacters(count: Int): String {
    val end = if (characterCount <= count) length else offsetByCodePoints(0, count)
    return substring(0, end)
}

internal fun String.firstCharacter(): String = firstCharacters(1)

/** The same text with its first letter as a capital. */
internal fun String.uppercasingFirst(): String {
    val first = firstCharacter()
    return first.uppercase() + substring(first.length)
}

/**
 * Each word with a capital first letter and the rest small. A word runs until anything that isn't a letter,
 * other than an apostrophe or an accent: "mining (optional)" is "Mining (Optional)", "un'goro" is "Un'goro".
 */
internal fun String.capitalized(): String {
    val result = StringBuilder(length)
    var inWord = false
    var index = 0
    while (index < length) {
        val codePoint = codePointAt(index)
        index += Character.charCount(codePoint)
        val isCased = Character.isUpperCase(codePoint) || Character.isLowerCase(codePoint) || Character.isTitleCase(codePoint)
        if (isCased) {
            val character = String(Character.toChars(codePoint))
            if (inWord) {
                result.append(character.lowercase())
            } else {
                val title = Character.toTitleCase(codePoint)
                val upper = character.uppercase()
                if (title != codePoint || !Character.isLowerCase(codePoint) || upper == character) {
                    result.appendCodePoint(title)
                } else {
                    // One letter that becomes two as a capital, such as ß.
                    result.append(upper.firstCharacter()).append(upper.substring(upper.firstCharacter().length).lowercase())
                }
            }
            inWord = true
        } else {
            result.appendCodePoint(codePoint)
            val keepsWord = codePoint == '\''.code || codePoint == 0x2019 || when (Character.getType(codePoint).toByte()) {
                Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.FORMAT, Character.MODIFIER_LETTER,
                Character.MODIFIER_SYMBOL -> true
                else -> false
            }
            if (!keepsWord) inWord = false
        }
    }
    return result.toString()
}

private fun String.foldingCase(): String = Normalizer.normalize(this, Normalizer.Form.NFC).uppercase().lowercase()

/** Whether two texts are the same apart from capitals. */
internal fun String.isSameIgnoringCase(other: String): Boolean = foldingCase() == other.foldingCase()

/**
 * Puts text in the order a US-English phone lists it: spaces first, then punctuation, digits and letters,
 * with accents and capitals only settling ties. The same on every device, whatever its language.
 */
internal class LocalizedOrder : Comparator<String> {
    private class Key(val primary: IntArray, val secondary: IntArray, val tertiary: IntArray)

    private val keys = HashMap<String, Key>()

    override fun compare(a: String, b: String): Int {
        if (a == b) return 0
        val (x, y) = key(a) to key(b)
        return compare(x.primary, y.primary).takeIf { it != 0 }
            ?: compare(x.secondary, y.secondary).takeIf { it != 0 }
            ?: compare(x.tertiary, y.tertiary)
    }

    private fun compare(a: IntArray, b: IntArray): Int {
        for (index in 0 until minOf(a.size, b.size)) {
            if (a[index] != b[index]) return a[index].compareTo(b[index])
        }
        return a.size.compareTo(b.size)
    }

    private fun key(text: String): Key = keys.getOrPut(text) {
        val primary = ArrayList<Int>(text.length)
        val secondary = ArrayList<Int>(text.length)
        val tertiary = ArrayList<Int>(text.length)
        val plain = Normalizer.normalize(text, Normalizer.Form.NFD)
        var index = 0
        while (index < plain.length) {
            val codePoint = plain.codePointAt(index)
            index += Character.charCount(codePoint)
            val type = Character.getType(codePoint).toByte()
            if (type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK || type == Character.ENCLOSING_MARK) {
                // An accent only matters between words that are otherwise the same.
                if (secondary.isNotEmpty()) secondary[secondary.size - 1] = secondary[secondary.size - 1] * 31 + codePoint
                continue
            }
            val lower = Character.toLowerCase(codePoint)
            val punctuation = if (codePoint <= 0xFFFF) punctuationOrder.indexOf(codePoint.toChar()) else -1
            primary.add(
                when {
                    isSwiftWhitespace(codePoint) -> 1
                    punctuation >= 0 -> 10 + punctuation
                    Character.isDigit(codePoint) -> digits + Character.digit(codePoint, 10)
                    Character.isLetter(codePoint) -> letters + lower
                    else -> symbols + codePoint
                }
            )
            secondary.add(0)
            tertiary.add(if (lower != codePoint) 1 else 0)
        }
        Key(primary.toIntArray(), secondary.toIntArray(), tertiary.toIntArray())
    }

    private companion object {
        const val punctuationOrder = "_-,;:!?.'‘’\"“”()[]{}@*/\\&#%`^+<=>|~$"
        const val symbols = 1_000
        const val digits = 0x200000
        const val letters = 0x300000
    }
}

// endregion
