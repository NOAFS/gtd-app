// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Cadence
import gtd.core.Horizon
import gtd.core.Period
import gtd.core.Plan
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
    @Test fun version01() {
        val folder = createTempDirectory().toFile()
        val file = File(folder, "gtd.db")
        javaClass.getResourceAsStream("/version-0.1.db")!!.use { from -> file.outputStream().use(from::copyTo) }
        val db = Database(BundledSQLiteDriver(), file.path) { 2000L }
        val now = db.snapshot
        val day = LocalDate(2026, 3, 9)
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
        db.close()
        folder.deleteRecursively()
    }
}
