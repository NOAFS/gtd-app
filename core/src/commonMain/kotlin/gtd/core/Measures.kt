// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import kotlinx.serialization.Serializable

/**
 * Something to note with a number each time an action is done, such as energy from 1 to 5. Actions
 * with the same measure under the same key can be compared.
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
) {
    /** Its name in one short line. Until 0.3.11, a whole explanation could be written as the name. */
    val title: String get() = shortName(name)
    val scale: IntRange get() = from..to

    /** What a [value] means. It may still be in a long name of before. */
    fun meaning(value: Int): String? = meanings.ifEmpty { Explained(name).takeIf { it.fits(scale) }?.meanings.orEmpty() }[value]

    /** The scale of an explanation that is not the one of the measure. Then nobody knows which value each part is about. */
    val otherScale: IntRange? get() = if (meanings.isNotEmpty()) null else Explained(name).let { if (it.fits(scale)) null else it.scale }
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
    var meanings = measure.meanings
    val left = ArrayList<String>()
    // The new text first: it is the one that counts.
    for (text in listOfNotNull(measure.name, measures[key]?.name).map { it.trim() }.distinct()) {
        if (shortName(text) == text) continue
        val explained = Explained(text)
        val fits = explained.fits(measure.scale)
        if (fits && meanings.isEmpty()) meanings = explained.meanings
        val isPlaced = fits || explained.meanings.isNotEmpty() && meanings.values.containsAll(explained.meanings.values)
        left += if (isPlaced) explained.rest else text
    }
    return copy(
        measures = measures + (key to measure.copy(name = measure.title, meanings = meanings)),
        note = left.filter { it.isNotBlank() }.fold(note) { all, text -> if (text in all) all else if (all.isBlank()) text else all.trimEnd() + "\n\n" + text },
    )
}
