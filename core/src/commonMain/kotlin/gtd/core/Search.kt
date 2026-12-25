// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Snapshot
import kotlinx.datetime.LocalDate

/** What the person sees it as. Null for what is not seen by itself, such as a plan. */
val Entity.title: String?
    get() = when (this) {
        is Action -> name
        is Lasting -> name
        is Capture -> text
        is Tag -> name
        is Attribute -> name
        is Prize -> name
        else -> null
    }

/** Letters without accents or capitals, to find «música» by writing «musica». */
private fun plain(text: String) = text.lowercase().map { c ->
    when (c) {
        'á', 'à', 'ä', 'â' -> 'a'
        'é', 'è', 'ë', 'ê' -> 'e'
        'í', 'ì', 'ï', 'î' -> 'i'
        'ó', 'ò', 'ö', 'ô' -> 'o'
        'ú', 'ù', 'ü', 'û' -> 'u'
        else -> c
    }
}.joinToString("")

/** What has all the words of [text] in its name or its note, first what has more of them in the name. What is done goes after the rest. */
fun Snapshot.search(text: String): List<Entity> {
    val words = plain(text).split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return emptyList()
    val everything = areas.values + goals.values + projects.values + actions.values + captures.values
    return everything.mapNotNull { entity ->
        val name = plain(entity.title.orEmpty())
        val rest = plain((entity as? Action)?.note ?: (entity as? Project)?.note.orEmpty())
        if (words.all { it in name || it in rest }) entity to words.count { it in name } else null
    }.sortedWith(compareByDescending<Pair<Entity, Int>> { it.second }.thenBy { isOver(it.first) }).take(MOST_FOUND).map { it.first }
}

/** Whether [entity] is a one-off action with nothing left to do. */
fun Snapshot.isOver(entity: Entity) = entity is Action && !entity.isRoutine && !Agenda.isOpen(entity, records)

/** How [entity] is on [day], also because of the place where it is or of a rest. Null for what is neither done nor paused, such as a note. */
fun Snapshot.statusOf(entity: Entity, day: LocalDate): Status? = when (entity) {
    is Action -> actionsInPlace.firstOrNull { it.id == entity.id }?.statusAt(day)
    is Goal -> firstNotActive(entity.statusAt(day), entity.place, day)
    is Project -> firstNotActive(entity.statusAt(day), entity.place, day)
    is Area -> firstNotActive(entity.statusAt(day), entity.parent, day)
    else -> null
}

private fun Snapshot.firstNotActive(own: Status, place: String?, day: LocalDate) =
    (listOf(own) + placesAbove(place).map { it.statusAt(day) }).firstOrNull { it != Status.ACTIVE } ?: Status.ACTIVE

/**
 * What could be the same as [text], which is about to be noted, the most alike first. Unlike in
 * [search], not every word has to be there: the same thing is seldom written twice in the same way.
 */
fun Snapshot.similar(text: String): List<Entity> {
    val words = meaningful(text)
    if (words.isEmpty()) return emptyList()
    return (captures.values + actions.values + projects.values + goals.values).mapNotNull { entity ->
        val name = meaningful(entity.title.orEmpty())
        val shared = words.filter { word -> name.any { isAlike(word, it) } }
        // Tasks begin with a verb, and buying bread is not like buying milk.
        val isOnlyTheVerb = shared.size == 1 && words.size > 1 && name.size > 1 && shared[0] == words[0] && isAlike(words[0], name[0])
        val isEnough = shared.isNotEmpty() && shared.size * 2 >= minOf(words.size, name.size)
        if (isEnough && !isOnlyTheVerb) Triple(entity, shared.size, name.size) else null
    }.sortedWith(compareByDescending<Triple<Entity, Int, Int>> { it.second }.thenBy { isOver(it.first) }.thenBy { it.third })
        .take(MOST_SIMILAR).map { it.first }
}

/** The words of the first line that say something. */
private fun meaningful(text: String): List<String> =
    plain(text.lineSequence().first().take(LONGEST_NAME)).split(NOT_IN_WORDS).filter { it.length > 2 && it !in EMPTY_WORDS }.distinct()

/** «Planta» and «plantas», or a word that is still being written. */
private fun isAlike(one: String, other: String) =
    one == other || minOf(one.length, other.length) > 3 && (one.startsWith(other) || other.startsWith(one))

private val NOT_IN_WORDS = Regex("[^\\p{L}\\p{N}]+")
private val EMPTY_WORDS = setOf(
    "los", "las", "una", "uno", "unos", "unas", "del", "con", "por", "para", "que", "sin", "mis", "sus",
    "the", "and", "for", "with", "from", "http", "https", "www", "com",
)
private const val LONGEST_NAME = 300
private const val MOST_FOUND = 100
private const val MOST_SIMILAR = 4
