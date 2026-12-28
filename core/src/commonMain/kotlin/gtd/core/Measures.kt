// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Something to note each time an action is done: a value of a scale, such as energy from 1 to 5, or any
 * number, such as 72.5 kg. Actions with the same measure under the same key can be compared.
 */
@Serializable
data class Measure(
    val name: String,
    val from: Int = 1,
    val to: Int = 5,
    val order: Double = 0.0,
    /** No longer asked for. It stays to give a name to what was noted. */
    val retired: Boolean = false,
    /** What some of its values mean, if the person wants to be told when noting them. */
    val meanings: Map<Int, String> = emptyMap(),
    /** Any number, also with decimals, instead of a value of the scale. */
    val isNumber: Boolean = false,
    /** What the number counts, such as pages or km. */
    val unit: String = "",
    /** The number that is noted if the person does not say another one. */
    val usual: Double? = null,
    /** Whether the numbers add up, as pages do. The average is what matters of a weight. */
    val addsUp: Boolean = false,
) {
    /** Its name in one short line, whoever wrote it. */
    val title: String get() = shortName(name)
    val scale: IntRange get() = from..to
    val usualValue: Double? get() = usual.takeIf { isNumber }
}

/** Writes 4 and not 4.0, which is what a version that only knew whole numbers can read. */
object NumberSerializer : KSerializer<Double> {
    override val descriptor = PrimitiveSerialDescriptor("gtd.core.Number", PrimitiveKind.DOUBLE)
    override fun serialize(encoder: Encoder, value: Double) = if (value % 1.0 == 0.0) encoder.encodeLong(value.toLong()) else encoder.encodeDouble(value)
    override fun deserialize(decoder: Decoder) = decoder.decodeDouble()
}

const val LONGEST_MEASURE = 40

/** Where a name ends and its explanation begins, as in "Energy: from 1, worn out, to 5" or "Energy 1 = worn out". */
private val EXPLAINS = Regex("""\s*[:;,.(\[=\u2013\u2014]|\s+[-/]\s|\s+\d+\s*[=:-]""")

/** The [text] itself if it is short, and otherwise the name that it begins with. */
fun shortName(text: String): String {
    val whole = text.trim()
    if (whole.length <= LONGEST_MEASURE && whole.none { it == '\n' || it == '\r' }) return whole
    val line = whole.lineSequence().map { line -> line.trim().trimStart { !it.isLetterOrDigit() } }.firstOrNull { it.isNotEmpty() } ?: return whole.take(LONGEST_MEASURE)
    val name = EXPLAINS.find(line)?.let { line.take(it.range.first) }?.trim()?.trimEnd('*', '_') ?: line
    if (name.length <= LONGEST_MEASURE) return name
    val cut = name.take(LONGEST_MEASURE + 1)
    return cut.substringBeforeLast(' ', cut.take(LONGEST_MEASURE)).trim()
}

private val RANGE = Regex("""(?:\b(?:de|del|from)\s+)?(-?\d+)\s*(?:[-\u2013\u2014]|\ba\b|\bto\b)\s*(-?\d+)""")
private val VALUE = Regex("""(?:[-*\u2022]\s+)?(-?\d+)(?:\s*[=:)]\s*|\s+[-\u2013\u2014]\s+|\.\s+)(\S.*)""")

/**
 * A text such as "Energy (1-5)", followed by lines such as "- 1 = Worn out: hardly any", read as a name and what
 * each value means.
 */
class Explained(text: String) {
    /** Without values if there are none, or if one is twice. */
    val meanings: Map<Int, String>
    /** The one that the text says or, if it does not, from the first of its values to the last. */
    val scale: IntRange?
    /** What is neither the name nor what a value means. */
    val rest: String

    init {
        val lines = text.replace("**", "").trim().lines().map { it.trim() }
        val found = LinkedHashMap<Int, String>()
        val left = ArrayList<String>()
        var last: Int? = null
        var isRepeated = false
        for (line in lines.drop(1)) {
            val match = VALUE.matchEntire(line)
            val value = match?.groupValues?.get(1)?.toIntOrNull()
            when {
                value != null -> {
                    if (found.put(value, match.groupValues[2]) != null) isRepeated = true
                    last = value
                }
                line.isEmpty() -> last = null
                // A meaning that goes on in the next line.
                last != null -> found[last] = "${found[last]} $line"
                else -> left += line
            }
        }
        meanings = if (isRepeated) emptyMap() else found
        val said = RANGE.find(lines.first())
        val range = said?.let { (it.groupValues[1].toIntOrNull() ?: return@let null)..(it.groupValues[2].toIntOrNull() ?: return@let null) }
        scale = if (meanings.isEmpty()) null else range?.takeIf { it.first < it.last } ?: (meanings.keys.min()..meanings.keys.max()).takeIf { it.first < it.last }
        val head = (if (said == null) lines.first() else lines.first().removeRange(said.range)).replace(Regex("""\(\s*\)"""), "").trim(' ', ':', '.', ',')
        rest = (listOf(head).filter { it != shortName(text) && it.any(Char::isLetterOrDigit) } + left).joinToString("\n")
    }

    /** Only if it is about the same values: 2 of 0 to 4 is not 2 of 1 to 5. */
    fun fits(other: IntRange): Boolean = meanings.isNotEmpty() && scale == other && meanings.keys.all { it in other }
}

/** The first words of a meaning, for where there is little room, or null if it has none that stand on their own. */
fun shortMeaning(meaning: String): String? = meaning.split(':', ';', ',', '.', '(').first().trim().takeIf { it.length in 1..24 }

/** What to note, from what the person writes or pastes, with the scale that the text explains. */
fun measureOf(text: String, order: Double): Measure {
    val scale = Explained(text).scale ?: return Measure(text, order = order)
    return Measure(text, scale.first, scale.last, order)
}

/**
 * Adds or changes a measure. Of an explanation written as its name, what each value means goes with the value, and
 * the rest to the note of the action, so that nothing is lost.
 */
fun Action.withMeasure(key: String, measure: Measure): Action {
    val text = measure.name.trim()
    if (shortName(text) == text) return copy(measures = measures + (key to measure.copy(name = text)))
    val explained = Explained(text)
    val fits = explained.fits(measure.scale)
    val meanings = if (fits && measure.meanings.isEmpty()) explained.meanings else measure.meanings
    val isPlaced = fits || explained.meanings.isNotEmpty() && meanings.values.containsAll(explained.meanings.values)
    val left = if (isPlaced) explained.rest else text
    return copy(
        measures = measures + (key to measure.copy(name = measure.title, meanings = meanings)),
        note = if (left in note) note else if (note.isBlank()) left else note.trimEnd() + "\n\n" + left,
    )
}
