// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.tasks

import com.sun.net.httpserver.HttpServer
import gtd.sync.Account
import java.net.InetAddress
import java.net.InetSocketAddress
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerCalendarsTest {
    private val madrid = ZoneId.of("Europe/Madrid")
    private val day = LocalDate.of(2026, 12, 28)

    private fun calendar(vararg events: String) =
        "BEGIN:VCALENDAR\r\n" + events.joinToString("") { "BEGIN:VEVENT\r\nUID:x\r\n" + it.trimIndent().replace("\n", "\r\n") + "\r\nEND:VEVENT\r\n" } + "END:VCALENDAR\r\n"

    private fun on(day: LocalDate, text: String, mine: Set<String> = emptySet()) =
        eventsIn(text, madrid, mine).filter { it.isOn(day) }.map { Triple(it.name, it.from(day)?.toString(), it.to(day)?.toString()) }

    @Test
    fun `appointments are understood in the time of this computer`() {
        val text = calendar(
            """
            DTSTART:20261228T090000Z
            DTEND:20261228T100000Z
            SUMMARY:Reunión\, larga\nsegunda
            BEGIN:VALARM
            SUMMARY:No soy yo
            TRIGGER:-PT10M
            END:VALARM
            """,
            "DTSTART;TZID=America/New_York:20261228T120000\nDURATION:PT1H30M\nSUMMARY:Lejos",
            "DTSTART;VALUE=DATE:20261228\nSUMMARY:Fiesta",
            "DTSTART;VALUE=DATE:20261226\nDURATION:P1W\nSUMMARY:Viaje",
            "DTSTART;VALUE=DATE:20261226\nDTEND;VALUE=DATE:20261228\nSUMMARY:Ya pasó",
            "DTSTART:20261227T220000Z\nDTEND:20261228T010000Z\nSUMMARY:Desde anoche",
            "DTSTART:20261228T220000Z\nDTEND:20261228T230000Z\nSUMMARY:Hasta medianoche",
            "DTSTART:20261228T120000Z",
        )
        assertEquals(
            listOf(
                Triple("Reunión, larga segunda", "10:00", "11:00"), Triple("Lejos", "18:00", "19:30"), Triple("Fiesta", null, null), Triple("Viaje", null, null),
                Triple("Desde anoche", null, "02:00"), Triple("Hasta medianoche", "23:00", null), Triple("", "13:00", "13:00"),
            ),
            on(day, text),
        )
        assertEquals(listOf("Viaje"), on(day.plusDays(1), text).map { it.first })
    }

    @Test
    fun `what is called off or declined is not shown`() {
        val text = calendar(
            "DTSTART:20261228T090000Z\nSTATUS:CANCELLED\nSUMMARY:a",
            "DTSTART:20261228T090000Z\nSUMMARY:b\nATTENDEE;CN=\"Ana: yo\";PARTSTAT=DECLINED:mailto:Ana@example.org",
            "DTSTART:20261228T090000Z\nSUMMARY:c\nATTENDEE;PARTSTAT=DECLINED:mailto:luis@example.org\nATTENDEE;PARTSTAT=ACCEPTED:mailto:ana@example.org",
        )
        assertEquals(listOf("c"), on(day, text, setOf("mailto:ana@example.org")).map { it.first })
    }

    @Test
    fun `what cannot be understood stops nothing`() {
        val good = "DTSTART:20261228T090000Z\nSUMMARY:bien"
        val strange = listOf(
            "SUMMARY:sin fecha", "DTSTART:mañana", "DTSTART:99999999T999999Z", "DTSTART:20261228T090000Z\nDTEND:20200101T000000Z\nSUMMARY:al revés",
            "DTSTART:20261228T090000Z\nDURATION:P99999999999999W\nSUMMARY:eterna", "DTSTART:20261228T090000Z\nDURATION:PT99999999999H\nSUMMARY:larga",
            "DTSTART:99991231T230000Z\nDURATION:P900W\nSUMMARY:fin", "DTSTART:20200101T090000Z\nRRULE:FREQ=DAILY\nSUMMARY:sin desplegar",
        )
        assertEquals(listOf("al revés", "eterna", "larga", "bien"), on(day, calendar(*strange.toTypedArray(), good)).map { it.first })
        for (cut in listOf("", "BEGIN:VEVENT", "END:VEVENT\nEND:VEVENT", "BEGIN:VEVENT\n:\n;;\nDTSTART")) assertTrue(eventsIn(cut, madrid).isEmpty())
    }

    private var isOff = false
    private var tag = "1"
    private var name = "Cita"
    private val asked = ArrayList<String>()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange ->
            val path = exchange.requestURI.path
            asked += "${exchange.requestMethod} $path"
            exchange.requestBody.readBytes()
            fun one(id: String, inside: String) = "<d:response><d:href>/remote.php/dav/calendars/ana/$id/</d:href><d:propstat><d:prop>$inside</d:prop></d:propstat></d:response>"
            fun list(id: String, more: String = "", holds: String = "VEVENT") = one(
                id, "<d:displayname>El $id</d:displayname><d:resourcetype><d:collection/><c:calendar/></d:resourcetype><s:getctag>$tag</s:getctag>" +
                    "<c:supported-calendar-component-set><c:comp name=\"$holds\"/></c:supported-calendar-component-set>$more",
            )
            val inside = when {
                exchange.requestMethod == "REPORT" -> one("x.ics", "<c:calendar-data>${calendar("DTSTART:20261228T090000Z\nSUMMARY:$name de ${path.split('/')[5]}")}</c:calendar-data>")
                path.endsWith("calendars/ana/") -> list("personal") + list("urdimbre-tasks", holds = "VTODO") + list("escondido", "<o:calendar-enabled>0</o:calendar-enabled>") +
                    list("borrado", "<n:deleted-at>2026</n:deleted-at>") + list("equipo", "<o:calendar-enabled>1</o:calendar-enabled>") + one("inbox", "<d:resourcetype><d:collection/></d:resourcetype>")
                else -> one("p", "<c:calendar-user-address-set><d:href>mailto:ana@example.org</d:href></c:calendar-user-address-set>")
            }
            val bytes = ("""<d:multistatus xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav" xmlns:s="http://calendarserver.org/ns/" """ +
                """xmlns:n="http://nextcloud.com/ns" xmlns:o="http://owncloud.org/ns">$inside</d:multistatus>""").encodeToByteArray()
            if (isOff) exchange.sendResponseHeaders(503, -1) else exchange.sendResponseHeaders(207, bytes.size.toLong())
            exchange.responseBody.use { if (!isOff) it.write(bytes) }
        }
        start()
    }
    private var account: Account? = Account("http://127.0.0.1:${server.address.port}/remote.php/dav/files/ana/", "ana", "secret", "GTD")
    private var time = 0L
    private val calendars = ServerCalendars({ account }, requireHttps = false, { madrid }) { time }

    @AfterTest fun close() = server.stop(0)

    private fun names(day: LocalDate = this.day, vararg without: String) = calendars.events(day, without.toSet()).map { it.name }

    @Test
    fun `only calendars with appointments that the person has not hidden`() {
        assertEquals(listOf("personal" to "El personal", "equipo" to "El equipo"), calendars.calendars().map { it.id to it.name })
        assertEquals(listOf("Cita de personal", "Cita de equipo"), names())
        assertEquals(listOf("Cita de equipo"), names(day, "personal"))
        assertEquals(LocalTime.of(10, 0), calendars.events(day).first().from(day))
        assertTrue(names(day.plusDays(1)).isEmpty())
        assertTrue(calendars.page(day)!!.endsWith("/index.php/apps/calendar/timeGridDay/2026-12-28"))
    }

    @Test
    fun `the server is only asked again after a while, and for what has changed`() {
        names()
        asked.clear()
        time += 4 * 60_000
        for (n in 0L..2) names(day.plusDays(n))
        assertTrue(asked.isEmpty(), "$asked")
        time += 60_000
        names()
        assertEquals(listOf("PROPFIND /remote.php/dav/calendars/ana/"), asked)
        tag = "2"
        name = "Otra"
        time += 5 * 60_000
        assertEquals(listOf("Otra de personal", "Otra de equipo"), names())
        // Without connection there is what there was, and it does not insist each minute.
        isOff = true
        tag = "3"
        time += 5 * 60_000
        assertEquals(2, names().size)
        asked.clear()
        assertEquals(2, names().size)
        assertTrue(names(day.plusDays(20)).isEmpty())
        assertTrue(names(day.plusDays(20)).isEmpty())
        assertEquals(2, asked.size)
        isOff = false
        time += 5 * 60_000
        assertEquals(2, names().size)
    }

    @Test
    fun `another account sees nothing of the one before`() {
        names()
        account = account!!.copy(user = "luis", url = account!!.url.replace("/ana/", "/luis/"))
        isOff = true
        assertTrue(names().isEmpty())
        account = null
        assertTrue(calendars.calendars().isEmpty())
        assertFalse(calendars.isPossible)
        assertNull(calendars.page(day))
        // One that is not a Nextcloud has nothing to ask.
        account = Account("https://dav.example.org/files/", "ana", "x", "GTD")
        asked.clear()
        assertTrue(names().isEmpty())
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `the password does not go without encryption`() {
        assertTrue(ServerCalendars({ account }).calendars().isEmpty())
        assertTrue(asked.isEmpty())
    }

    /** -Pnextcloud=http://localhost:8088,user,password. It adds a calendar and deletes it. */
    @Test
    fun `a real Nextcloud works out the repetitions`() {
        val (url, user, password) = System.getProperty("nextcloud")?.split(',') ?: return
        val real = Account("$url/remote.php/dav/files/$user/", user, password, "GTD")
        val root = "$url/remote.php/dav/calendars/$user/prueba-citas/"
        fun send(method: String, at: String, body: String? = null) = java.net.http.HttpClient.newHttpClient().send(
            java.net.http.HttpRequest.newBuilder(java.net.URI(at)).header("Authorization", okhttp3.Credentials.basic(user, password)).header("X-NC-CalDAV-No-Trashbin", "1")
                .header("Content-Type", if (method == "PUT") "text/calendar" else "application/xml")
                .method(method, body?.let { java.net.http.HttpRequest.BodyPublishers.ofString(it) } ?: java.net.http.HttpRequest.BodyPublishers.noBody()).build(),
            java.net.http.HttpResponse.BodyHandlers.ofString(),
        ).also { check(it.statusCode() in 200..299) { "$method ${it.statusCode()} ${it.body()}" } }
        send(
            "MKCALENDAR", root, """<c:mkcalendar xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav"><d:set><d:prop><d:displayname>Citas &amp; más</d:displayname></d:prop></d:set></c:mkcalendar>""",
        )
        try {
            val weekly = "DTSTAMP:20260101T000000Z\nDTSTART;TZID=Europe/Madrid:20260601T100000\nDTEND;TZID=Europe/Madrid:20260601T110000\nRRULE:FREQ=WEEKLY;BYDAY=MO,TU\nSUMMARY:Reunión"
            val moved = "DTSTAMP:20260101T000000Z\nRECURRENCE-ID;TZID=Europe/Madrid:20261229T100000\nDTSTART;TZID=Europe/Madrid:20261229T160000\nDTEND;TZID=Europe/Madrid:20261229T170000\nSUMMARY:Movida"
            val zone = "BEGIN:VTIMEZONE\r\nTZID:Europe/Madrid\r\nBEGIN:STANDARD\r\nDTSTART:19701025T030000\r\nRRULE:FREQ=YEARLY;BYMONTH=10;BYDAY=-1SU\r\nTZOFFSETFROM:+0200\r\nTZOFFSETTO:+0100\r\nEND:STANDARD\r\n" +
                "BEGIN:DAYLIGHT\r\nDTSTART:19700329T020000\r\nRRULE:FREQ=YEARLY;BYMONTH=3;BYDAY=-1SU\r\nTZOFFSETFROM:+0100\r\nTZOFFSETTO:+0200\r\nEND:DAYLIGHT\r\nEND:VTIMEZONE\r\n"
            val head = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:x\r\n"
            send("PUT", root + "a.ics", calendar(weekly, moved).replace("BEGIN:VCALENDAR\r\n", head + zone))
            send("PUT", root + "b.ics", calendar("DTSTAMP:20260101T000000Z\nDTSTART;VALUE=DATE:20200106\nRRULE:FREQ=WEEKLY\nSUMMARY:Los lunes").replace("UID:x", "UID:y").replace("BEGIN:VCALENDAR\r\n", head))
            val there = ServerCalendars({ real }, requireHttps = false, { madrid })
            val mine = there.calendars().single { it.id == "prueba-citas" }
            assertEquals("Citas & más", mine.name)
            val others = there.calendars().map { it.id }.toSet() - mine.id
            fun on(day: LocalDate) = there.events(day, others).map { Triple(it.name, it.from(day)?.toString(), it.to(day)?.toString()) }.sortedBy { it.first }
            assertEquals(listOf(Triple("Los lunes", null, null), Triple("Reunión", "10:00", "11:00")), on(day))
            assertEquals(listOf(Triple("Movida", "16:00", "17:00")), on(day.plusDays(1)))
            assertTrue(on(day.plusDays(2)).isEmpty())
            // In summer it is at the same time of the clock.
            assertEquals(Triple("Reunión", "10:00", "11:00"), on(LocalDate.of(2026, 7, 7)).single())
        } finally {
            send("DELETE", root)
        }
    }
}
