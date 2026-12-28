// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Cadence
import gtd.core.Horizon
import gtd.core.Importance
import gtd.core.Period
import gtd.core.Plan
import gtd.core.ProposalKind
import gtd.core.Rest
import gtd.core.Rewards
import gtd.core.VariantRule
import gtd.core.at
import gtd.core.log.Kinds
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals

/** What each version that somebody has used left on the phone can still be read. The files never change. */
class OldVersionsTest {
    private val day = LocalDate(2026, 3, 9)

    private fun left(version: String, check: (Database) -> Unit) {
        val folder = createTempDirectory().toFile()
        val file = File(folder, "gtd.db")
        javaClass.getResourceAsStream("/version-$version.db")!!.use { from -> file.outputStream().use(from::copyTo) }
        Database(BundledSQLiteDriver(), file.path) { 2000L }.run {
            check(this)
            close()
        }
        folder.deleteRecursively()
    }

    /** The amounts that it had are not used any more, but nothing else changes. See docs/converter.md. */
    @Test fun version0324() = left("0.3.24") { db ->
        assertEquals(setOf("read", "run", "before", "never"), db.snapshot.actions.keys)
        assertEquals(listOf(mapOf("e" to 4.0)), db.snapshot.records.of("run").map { it.measures })
        assertEquals(listOf("", "Late"), db.snapshot.records.of("read").map { it.note })
    }

    @Test fun version035() = left("0.3.5") { db ->
        val today = db.snapshot.agenda.today(day)
        assertEquals(listOf("task") to listOf("daily"), today.advanced.map { it.id } to today.done.map { it.action.id })
        assertEquals("mark", db.snapshot.days.getValue("$day").mark)
        assertEquals("daily", db.snapshot.settings.taskRoutine)
    }

    @Test fun version03() = left("0.3") { db ->
        val now = db.snapshot
        assertEquals(Triple(false, false, mapOf("ESSENTIAL" to "Vital")), now.settings.run { Triple(goals, taskOfTheDay, importanceNames) })
        assertEquals(setOf("once"), now.plans.getValue(Plan.idOf(Horizon.WEEK, day)).candidates.keys)
        val proposal = now.proposals.values.single()
        assertEquals(Triple(ProposalKind.CHANGE, "once", 25), Triple(proposal.kind, proposal.action, proposal.minutes))
        assertEquals(Importance.ESSENTIAL to listOf("Pay"), proposal.importance to proposal.steps)
    }

    @Test fun version02() = left("0.2") { db ->
        val now = db.snapshot
        assertEquals(setOf("once", "routine", "quota", "after", "walk"), now.actions.keys)
        assertEquals(LocalDate(2026, 3, 9), now.actions.getValue("walk").steps.getValue("s").occasion)
        assertEquals(listOf(LocalDate(2026, 3, 12) to Rest.EVERYTHING, LocalDate(2026, 3, 15) to Rest.NONE), now.settings.rests.toList().sortedBy { it.first })
        assertEquals(true, now.plans.getValue(Plan.idOf(Horizon.WEEK, day)).early)
        // Two from the exercise and seven from something that was deleted.
        assertEquals(mapOf("strength" to 9) to 2, Rewards(now, day).run { totals() to balance })
        assertEquals(Triple(true, true, emptyMap<String, String>()), now.settings.run { Triple(goals, taskOfTheDay, importanceNames) })
    }

    @Test fun version01() = left("0.1") { db ->
        val now = db.snapshot
        assertEquals(setOf("once", "routine", "quota", "after"), now.actions.keys)
        val counts = Kinds.all.associate { it.name to now.all(it).size }.filterValues { it > 0 }
        assertEquals(
            mapOf(
                "action" to 4, "project" to 1, "area" to 1, "tag" to 1, "capture" to 1, "day" to 1, "plan" to 1, "settings" to 1,
                "goal" to 1, "attribute" to 1, "prize" to 1, "purchase" to 1,
            ),
            counts,
        )
        val once = now.actions.getValue("once")
        assertEquals(LocalTime(9, 30) to true, once.time to once.steps.getValue("s").done)
        val routine = now.actions.getValue("routine")
        assertEquals(VariantRule.EveryWeeks(6, day), routine.variants?.rule)
        assertEquals(Cadence.Quota(2, Period.WEEK), now.actions.getValue("quota").routine.at(day)?.cadence)
        assertEquals("Less is more", now.plans.getValue(Plan.idOf(Horizon.WEEK, day)).learned)
        assertEquals(mapOf("strength" to 2) to -2, Rewards(now, day).run { totals() to balance })
        assertEquals("legs", now.agenda.today(day).done.single().variant)
        assertEquals(60, now.settings.minutesPerDay[1])
        assertEquals(listOf("deleted"), db.deletedInLastDays(30).map { it.id })
    }
}
