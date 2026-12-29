// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.tasks

import gtd.sync.Account
import gtd.sync.Problem
import gtd.sync.SyncException
import gtd.sync.WebDavXml
import gtd.sync.bytes
import gtd.sync.exchange
import gtd.sync.expect
import gtd.sync.httpClient
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * The calendars of the Nextcloud where the data are, also those that others share with the person and
 * those to which they are subscribed. They are only read, with the access that there already is, and
 * kept in memory and nowhere else. Calls block.
 */
class ServerCalendars(
    private val account: () -> Account?,
    private val requireHttps: Boolean = true,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val now: () -> Long = System::currentTimeMillis,
) {
    data class Calendar(
        val id: String,
        val name: String,
        /** Changes when anything in it does. Null if the server does not say. */
        val tag: String?,
    )

    private class Part(val tag: String?, val readAt: Long, val isGood: Boolean, val events: List<Event>)

    /** What was read of [account], to not ask for it each time that it is shown. */
    private class Known(val account: Account, val zone: ZoneId) {
        var calendars = emptyList<Calendar>()
        var addresses: Set<String>? = null
        var askedAt: Long? = null
        val parts = HashMap<Pair<String, Long>, Part>()
    }

    private var known: Known? = null

    val isPossible: Boolean get() = account()?.let(CalDavList::isPossible) == true

    /** Those that the person has not hidden in Nextcloud. Without connection, the ones of the last time. */
    @Synchronized
    fun calendars(): List<Calendar> = look()?.calendars.orEmpty()

    /** What there is on [day], except in the calendars [without]. */
    fun events(day: LocalDate, without: Set<String> = emptySet()): List<Event> = eventsByCalendar(day, without).map { it.second }

    /** The same with the name of the calendar of each one. */
    @Synchronized
    fun eventsByCalendar(day: LocalDate, without: Set<String> = emptySet()): List<Pair<String, Event>> {
        val there = look() ?: return emptyList()
        return there.calendars.filter { it.id !in without }.flatMap { calendar ->
            some(there, calendar, Math.floorDiv(day.toEpochDay(), DAYS)).events.filter { it.isOn(day) }.map { calendar.name to it }
        }
    }

    /** The page of the calendar on [day], or null if there is none. */
    fun page(day: LocalDate): String? =
        account()?.let { nextcloudUrl(it) { listOf("index.php", "apps", "calendar", "timeGridDay", "$day") } }?.toString()

    private fun look(): Known? {
        val server = account()?.takeIf(CalDavList::isPossible)
        if (server == null) {
            known = null
            return null
        }
        val there = known?.takeIf { it.account == server && it.zone == zone() } ?: Known(server, zone()).also { known = it }
        if (isFresh(there.askedAt)) return there
        there.askedAt = now()
        attempt("The calendars") {
            there.calendars = list(server)
            if (there.addresses == null) there.addresses = addresses(server)
        }
        return there
    }

    private fun some(there: Known, calendar: Calendar, number: Long): Part {
        val key = calendar.id to number
        val before = there.parts[key]
        // If it failed, or nothing says when it changes, it is asked for again after a while.
        if (before != null && if (before.isGood && calendar.tag != null) before.tag == calendar.tag else isFresh(before.readAt)) return before
        if (there.parts.size > MOST_PARTS) there.parts.clear()
        val events = attempt("A calendar") { read(there, calendar, LocalDate.ofEpochDay(number * DAYS)) }
        // What there was is better than nothing.
        return Part(calendar.tag, now(), events != null, events ?: before?.events.orEmpty()).also { there.parts[key] = it }
    }

    private fun isFresh(time: Long?) = time != null && now() - time in 0 until FRESH

    private fun <T> attempt(what: String, work: () -> T): T? = try {
        work()
    } catch (e: SyncException) {
        println("$what cannot be read: ${e.problem}")
        null
    }

    private fun list(server: Account): List<Calendar> {
        val url = urlOf(server) { user -> listOf("remote.php", "dav", "calendars", user, "") }
        return ask(server, "PROPFIND", url, CALENDARS)
            .filter { it.isCalendar && !it.isTrashed && !it.isHidden && (it.components.isEmpty() || "VEVENT" in it.components) }
            .mapNotNull { entry ->
                val id = url.resolve(entry.href)?.pathSegments?.lastOrNull { it.isNotEmpty() } ?: return@mapNotNull null
                Calendar(id, entry.name.ifEmpty { id }, entry.calendarTag)
            }
    }

    private fun addresses(server: Account): Set<String> =
        ask(server, "PROPFIND", urlOf(server) { listOf("remote.php", "dav", "principals", "users", it, "") }, ADDRESSES, depth = 0).flatMapTo(HashSet()) { it.addresses }

    private fun read(there: Known, calendar: Calendar, first: LocalDate): List<Event> {
        // Whole days have no time zone, so a day more is asked for on each side.
        val begin = STAMP.format(first.minusDays(1).atStartOfDay())
        val end = STAMP.format(first.plusDays(DAYS + 1).atStartOfDay())
        // The server works out the repetitions, with their exceptions.
        val query = """<?xml version="1.0" encoding="utf-8"?><c:calendar-query xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav">
            |<d:prop><c:calendar-data><c:expand start="$begin" end="$end"/></c:calendar-data></d:prop>
            |<c:filter><c:comp-filter name="VCALENDAR"><c:comp-filter name="VEVENT"><c:time-range start="$begin" end="$end"/>
            |</c:comp-filter></c:comp-filter></c:filter></c:calendar-query>
        """.trimMargin()
        val url = urlOf(there.account) { user -> listOf("remote.php", "dav", "calendars", user, calendar.id, "") }
        return ask(there.account, "REPORT", url, query).flatMap { entry -> entry.calendarData?.let { eventsIn(it, there.zone, there.addresses.orEmpty()) }.orEmpty() }
    }

    private fun urlOf(server: Account, path: (String) -> List<String>): HttpUrl {
        val url = nextcloudUrl(server, path) ?: throw SyncException(Problem.NotWebDav)
        if (requireHttps && !url.isHttps) throw SyncException(Problem.NotSecure)
        return url
    }

    private fun ask(server: Account, method: String, url: HttpUrl, body: String, depth: Int = 1): List<WebDavXml.Entry> {
        val request = Request.Builder().url(url).method(method, body.toRequestBody(XML)).header("Depth", "$depth")
            .header("Authorization", Credentials.basic(server.user, server.password, Charsets.UTF_8))
            // Without it, Nextcloud only gives the address of the calendars to which one is subscribed.
            .header("X-NC-CalDAV-Webcal-Caching", "On")
        return httpClient.exchange(request.build()) { response ->
            response.expect(207)
            WebDavXml.parse(response.bytes())
        }
    }

    private companion object {
        /** Until the server is asked again whether anything has changed. */
        const val FRESH = 5 * 60_000L

        /** Several weeks together, because the calendar shows more than a month. */
        const val DAYS = 28L
        const val MOST_PARTS = 200

        val XML = "application/xml; charset=utf-8".toMediaType()
        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
        val CALENDARS = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav"
            | xmlns:s="http://calendarserver.org/ns/" xmlns:n="http://nextcloud.com/ns" xmlns:o="http://owncloud.org/ns"><d:prop>
            |<d:displayname/><d:resourcetype/><c:supported-calendar-component-set/><s:getctag/><n:deleted-at/><o:calendar-enabled/></d:prop></d:propfind>
        """.trimMargin()
        val ADDRESSES = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav"><d:prop>
            |<c:calendar-user-address-set/></d:prop></d:propfind>
        """.trimMargin()
    }
}
