// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import java.io.ByteArrayInputStream
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2

/** Reads the answers of a WebDAV server. */
object WebDavXml {
    data class Entry(
        val href: String,
        val isFolder: Boolean,
        val size: Long,
        val modified: String?,
        /** Address of the user the server has recognised, if it was asked for. */
        val principal: String?,
        /** Changes with each version of the file, if it was asked for. */
        val etag: String? = null,
        /** Changes when anything in the calendar does, if it was asked for. */
        val calendarTag: String? = null,
        /** What a calendar file contains, if it was asked for. */
        val calendarData: String? = null,
        /** Whether it is only in the trash of a Nextcloud, if it was asked for. */
        val isTrashed: Boolean = false,
        /** The name that people see, if it was asked for. */
        val name: String = "",
        val isCalendar: Boolean = false,
        /** What a calendar can hold, such as VEVENT, if it was asked for. */
        val components: Set<String> = emptySet(),
        /** Whether the person has hidden it in the calendar of Nextcloud, if it was asked for. */
        val isHidden: Boolean = false,
        /** The addresses with which the person is invited, if they were asked for. */
        val addresses: Set<String> = emptySet(),
    )

    fun parse(bytes: ByteArray): List<Entry> {
        val handler = Handler()
        try {
            val parser = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser()
            // Not every parser has this, but where it exists it cuts off any DTD at its start.
            try {
                parser.xmlReader.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
            } catch (_: SAXException) {
                // The entity resolver below is enough on its own.
            }
            parser.xmlReader.apply {
                contentHandler = handler
                entityResolver = handler
                errorHandler = handler
            }.parse(InputSource(ByteArrayInputStream(bytes)))
        } catch (e: SAXException) {
            throw SyncException(Problem.NotWebDav, e)
        }
        return handler.entries
    }

    private class Handler : DefaultHandler2() {
        val entries = ArrayList<Entry>()
        private val path = ArrayDeque<String>()
        private val text = StringBuilder()
        private var href = ""
        private var isFolder = false
        private var size = 0L
        private var modified: String? = null
        private var principal: String? = null
        private var etag: String? = null
        private var calendarTag: String? = null
        private var calendarData: String? = null
        private var isTrashed = false
        private var name = ""
        private var isCalendar = false
        private val components = HashSet<String>()
        private var isHidden = false
        private val addresses = HashSet<String>()

        override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
            text.setLength(0)
            path.addLast(if (uri == "DAV:") localName else if (uri in CALENDARS) "calendar:$localName" else "")
            when (path.last()) {
                "response" -> {
                    href = ""
                    isFolder = false
                    size = 0
                    modified = null
                    principal = null
                    etag = null
                    calendarTag = null
                    calendarData = null
                    isTrashed = false
                    name = ""
                    isCalendar = false
                    components.clear()
                    isHidden = false
                    addresses.clear()
                }
                "collection" -> isFolder = true
                "calendar:calendar" -> isCalendar = true
                "calendar:comp" -> attributes.getValue("name")?.let { components += it.uppercase() }
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            text.appendRange(ch, start, start + length)
        }

        override fun endElement(uri: String, localName: String, qName: String) {
            val element = path.removeLast()
            val value = text.trim().toString()
            when (element) {
                "href" -> if (path.lastOrNull() == "response") href = value
                    else if (path.lastOrNull() == "current-user-principal") principal = value
                    else if (path.lastOrNull() == "calendar:calendar-user-address-set") addresses += value.lowercase()
                "displayname" -> name = value
                "getcontentlength" -> size = value.toLongOrNull() ?: 0
                "getlastmodified" -> modified = value
                "getetag" -> etag = value
                "calendar:getctag" -> calendarTag = value
                "calendar:calendar-data" -> calendarData = value
                "calendar:deleted-at" -> isTrashed = value.isNotEmpty()
                "calendar:calendar-enabled" -> isHidden = value == "0"
                "response" -> entries += Entry(
                    href, isFolder, size, modified, principal, etag, calendarTag, calendarData, isTrashed,
                    name, isCalendar, components.toSet(), isHidden, addresses.toSet(),
                )
            }
            text.setLength(0)
        }

        // Nothing from outside is ever read, and a DTD has no place in these answers.
        override fun startDTD(name: String?, publicId: String?, systemId: String?) = throw SAXException("DTD")
        override fun resolveEntity(publicId: String?, systemId: String) = InputSource(StringReader(""))
        override fun resolveEntity(name: String?, publicId: String?, baseURI: String?, systemId: String) =
            InputSource(StringReader(""))
    }

    private val CALENDARS = setOf("urn:ietf:params:xml:ns:caldav", "http://calendarserver.org/ns/", "http://nextcloud.com/ns", "http://owncloud.org/ns")
}
