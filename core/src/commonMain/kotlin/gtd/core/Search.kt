// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Snapshot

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

/** What has all the words of [text] in its name or its note, first what has more of them in the name. */
fun Snapshot.search(text: String): List<Entity> {
    val words = plain(text).split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return emptyList()
    val everything = areas.values + goals.values + projects.values + actions.values + captures.values
    return everything.mapNotNull { entity ->
        val name = plain(entity.title.orEmpty())
        val rest = plain((entity as? Action)?.note ?: (entity as? Project)?.note.orEmpty())
        if (words.all { it in name || it in rest }) entity to words.count { it in name } else null
    }.sortedByDescending { it.second }.take(MOST_FOUND).map { it.first }
}

private const val MOST_FOUND = 100
