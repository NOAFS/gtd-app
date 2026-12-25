// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import gtd.core.Entity
import gtd.core.log.Kinds

/** How many things of the last import are still there, to be able to take it back. */
val AppStore.imported: List<Entity>
    get() {
        val ids = db.local(IMPORTED)?.split(' ')?.toSet() ?: return emptyList()
        return Kinds.all.flatMap { kind -> data.all(kind).filterKeys { it in ids }.values }
    }

fun AppStore.import(entities: List<Entity>) {
    setLocal(IMPORTED, entities.joinToString(" ") { it.id })
    save(*entities.toTypedArray())
}

fun AppStore.undoImport() {
    delete(*imported.toTypedArray())
    setLocal(IMPORTED, null)
}

private const val IMPORTED = "imported"
