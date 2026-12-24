// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.tasks

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import gtd.core.Action
import gtd.data.Database
import gtd.sync.Account
import gtd.sync.Problem
import gtd.sync.SyncException
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

/** Against a Nextcloud made for testing, never anybody's: -Pnextcloud=http://localhost:8088,user,password */
class RealNextcloudTest {
    @Test
    fun `everything works in a real Nextcloud`() {
        val (url, user, password) = System.getProperty("nextcloud")?.split(',') ?: return
        val account = Account("$url/remote.php/dav/files/$user/", user, password, "GTD")
        val list = CalDavList(account, requireHttps = false)
        list.deleteAll()
        val db = Database(BundledSQLiteDriver(), ":memory:", System::currentTimeMillis)
        val today = LocalDate.parse(java.time.LocalDate.now().minusDays(1).toString())
        val name = "Reseña de «Ñandú», 100 % & <b>; \\ 🙂 " + "larga ".repeat(30).trim()
        db.write {
            put(Action("a", name, today, note = "uno\ndos", due = LocalDate(2030, 1, 3)))
            put(Action("b", "Otra", today))
        }
        val shared = SharedTasks(db, { account }) { list }
        assertNull(shared.share(Sharing(withNotes = true), "GTD & más"))
        fun tasks() = list.all().map { it to ICalendar.read(it.text, ZoneId.systemDefault())!! }.associateBy { it.second.uid }
        assertEquals(name, tasks().getValue("a@urdimbre").second.name)
        assertEquals("uno\ndos", tasks().getValue("a@urdimbre").second.note)
        assertEquals(java.time.LocalDate.of(2030, 1, 3), tasks().getValue("a@urdimbre").second.due)

        assertNull(shared.update())
        val quiet = list.tag()
        assertNull(shared.update())
        assertEquals(quiet, list.tag(), "With nothing new, nothing is written")

        // Someone ticks one there and adds another.
        val (file, task) = tasks().getValue("b@urdimbre")
        assertFalse(list.put(file.name, file.text, null), "It does not write over what it has not seen")
        assertFalse(list.put(file.name, file.text, "\"old\""))
        assertTrue(list.put(file.name, ICalendar.write(task.copy(isDone = true), Instant.now()), file.etag))
        assertTrue(list.put("new.ics", ICalendar.write(VTodo("new", "Desde Nextcloud"), Instant.now().minusSeconds(600)), null))
        assertNull(shared.update())
        assertEquals(1, db.snapshot.records.of("b").size)
        assertEquals("Desde Nextcloud", db.snapshot.captures.values.single().text)
        assertEquals(setOf("a@urdimbre", "b@urdimbre"), tasks().keys)

        // Turning it off and on again works, although Nextcloud keeps what is deleted for a while.
        assertNull(shared.stop())
        assertNull(list.tag())
        assertNull(shared.share(Sharing(), "GTD"))
        assertNotNull(list.tag())
        assertEquals(setOf("a@urdimbre"), tasks().keys)

        // Someone deletes the list from Nextcloud, which leaves it in the trash.
        val root = account.url.replace("files/$user/", "calendars/$user/urdimbre-tasks/")
        val delete = okhttp3.Request.Builder().url(root).delete().header("Authorization", okhttp3.Credentials.basic(user, password)).build()
        assertEquals(204, gtd.sync.httpClient.newCall(delete).execute().use { it.code })
        assertNull(shared.update())
        assertNull(shared.sharing)
        assertNull(list.tag())
        assertNull(shared.share(Sharing(), "GTD"))
        assertEquals(setOf("a@urdimbre"), tasks().keys)

        // Something that goes and comes back, with its old version in the trash.
        val action = db.snapshot.actions.getValue("a")
        db.write { delete(action) }
        assertNull(shared.update())
        assertTrue(tasks().isEmpty())
        db.write { put(action) }
        assertNull(shared.update())
        assertEquals(setOf("a@urdimbre"), tasks().keys)

        val wrong = CalDavList(account.copy(password = "no"), requireHttps = false)
        assertEquals(Problem.AccessDenied, assertFailsWith<SyncException> { wrong.tag() }.problem)
        shared.stop()
    }
}
