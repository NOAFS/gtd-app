// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.core.Horizon
import gtd.core.Settings
import gtd.data.Database
import gtd.sync.PostQuantum

/** What each phone remembers for itself, because each one is used in its own way. It does not go to the others. */
open class PhoneSettings(val db: Database) {
    /** Whether the last change could not be saved, normally because the phone is full. */
    var hasFailed by mutableStateOf(false)
        private set

    fun forgetFailure() {
        hasFailed = false
    }

    internal fun setLocal(key: String, value: String?): Boolean = trying { db.setLocal(key, value) }

    /** A failed write leaves everything as it was, so the app can go on once the person knows. */
    internal fun trying(work: () -> Unit): Boolean {
        try {
            work()
            return true
        } catch (e: Exception) {
            println("Could not be saved: $e")
            hasFailed = true
            return false
        }
    }

    private var reviewSteps by mutableStateOf(Horizon.entries.associateWith { db.local(stepKey(it))?.toIntOrNull() ?: 0 })

    private fun stepKey(horizon: Horizon) = "reviewStep.${horizon.name.lowercase()}"

    /** Where a review was left halfway. */
    fun reviewStep(horizon: Horizon): Int = reviewSteps.getValue(horizon)

    fun goToReviewStep(horizon: Horizon, step: Int) {
        setLocal(stepKey(horizon), "$step")
        reviewSteps = reviewSteps + (horizon to step)
    }

    /** Read here, before anything is asked of a server. */
    var requiresPostQuantum by mutableStateOf(db.local(POST_QUANTUM) != null)
        private set

    init {
        PostQuantum.isRequired = requiresPostQuantum
    }

    /** If it cannot be kept, it is not said to be on: the next time it would not be. */
    fun requirePostQuantum(on: Boolean) {
        if (!setLocal(POST_QUANTUM, "yes".takeIf { on })) return
        requiresPostQuantum = on
        PostQuantum.isRequired = on
    }

    var draft: String
        get() = db.local(DRAFT).orEmpty()
        set(value) {
            setLocal(DRAFT, value.ifEmpty { null })
        }

    /** Changes when a text comes from outside, so that a box that is already open shows it. */
    var arrivals by mutableStateOf(0)
        private set

    /** What was being written stays, and [text] goes below it, as far as it fits: any app or page can send it, many times. */
    fun addToDraft(text: String) {
        val before = draft
        draft = listOf(before, text.take((MAX_DRAFT - before.length).coerceAtLeast(0))).filter { it.isNotBlank() }.joinToString("\n")
        arrivals++
    }

    /** The groups of Today that are open. They stay so, to not have to open them every time. */
    var openGroups by mutableStateOf(db.local(OPEN_GROUPS)?.split(' ')?.toSet().orEmpty())
        private set

    fun toggleGroup(group: String) {
        openGroups = if (group in openGroups) openGroups - group else openGroups + group
        setLocal(OPEN_GROUPS, openGroups.joinToString(" ").ifEmpty { null })
    }

    /** Of those that begin with [prefix], only [these] stay written down. */
    fun changeGroups(prefix: String, these: Collection<String>) {
        openGroups = openGroups.filterNot { it.startsWith(prefix) }.toSet() + these
        setLocal(OPEN_GROUPS, openGroups.joinToString(" ").ifEmpty { null })
    }

    /** How the actions of Next are put together. Each phone has its own. */
    var grouping by mutableStateOf(Grouping.entries.firstOrNull { it.name == db.local(GROUPING) } ?: Grouping.NONE)
        private set

    fun groupBy(new: Grouping) {
        setLocal(GROUPING, new.name)
        grouping = new
    }

    /** Each phone decides, because each has its own calendars. */
    var showsAppointments by mutableStateOf(db.local(APPOINTMENTS) == "yes")
        private set

    fun showAppointments(on: Boolean) {
        setLocal(APPOINTMENTS, if (on) "yes" else "no")
        showsAppointments = on
        if (offersAppointments) answerAppointments()
        if (!Language.isOnComputer) share { copy(appointments = on) }
    }

    /** In the calendar they can be shown or not apart from Today. Until the person says, it is as there. */
    private var inCalendar by mutableStateOf(db.local(APPOINTMENTS_IN_CALENDAR)?.let { it == "yes" })
    val showsAppointmentsInCalendar: Boolean get() = inCalendar ?: showsAppointments

    fun showAppointmentsInCalendar(on: Boolean) {
        setLocal(APPOINTMENTS_IN_CALENDAR, if (on) "yes" else "no")
        inCalendar = on
    }

    /** Without them, the calendar shows only the appointments. */
    var showsTasksInCalendar by mutableStateOf(db.local(TASKS_IN_CALENDAR) != "no")
        private set

    fun showTasksInCalendar(on: Boolean) {
        setLocal(TASKS_IN_CALENDAR, if (on) null else "no")
        showsTasksInCalendar = on
    }

    /** The calendars whose appointments are not wanted on this phone. */
    var hiddenCalendars by mutableStateOf(db.local(HIDDEN_CALENDARS)?.split('\n')?.toSet().orEmpty())
        private set

    /** [all] are those of this phone, to be able to say to another one which are hidden. */
    fun showCalendar(id: String, on: Boolean, all: List<CalendarName>) {
        hide(if (on) hiddenCalendars - id else hiddenCalendars + id)
        shareCalendars(all)
    }

    private fun hide(ids: Set<String>) {
        hiddenCalendars = ids
        setLocal(HIDDEN_CALENDARS, ids.joinToString("\n").ifEmpty { null })
    }

    /** A computer has those of the server, which are not all that a phone can have, so it does not speak for the others. */
    private fun shareCalendars(all: List<CalendarName>) {
        if (Language.isOnComputer) return
        share { copy(hiddenCalendars = all.filter { it.id in this@PhoneSettings.hiddenCalendars }.mapTo(LinkedHashSet()) { it.shared }) }
    }

    /** The first time that the calendars of this device are shown. A phone says which it hides, and a computer hides the same. */
    suspend fun meetCalendars(read: suspend () -> List<CalendarName>) {
        val others = db.snapshot.settings.hiddenCalendars
        if (!Language.isOnComputer) {
            if (others == null) shareCalendars(read())
            return
        }
        if (others == null || db.local(HAS_MET_CALENDARS) != null) return
        val all = read()
        // Without connection it is left for another time.
        if (all.isEmpty()) return
        hideAsOthers(all)
        setLocal(HAS_MET_CALENDARS, "yes")
    }

    /** Hides here the calendars that are hidden on the other devices, if nothing has been chosen on this one. */
    internal fun hideAsOthers(all: List<CalendarName>) {
        val names = db.snapshot.settings.hiddenCalendars
        if (hiddenCalendars.isNotEmpty() || names == null) return
        // The account has another name on a computer.
        val bare = names.map { it.substringBefore('\n') }.takeIf { Language.isOnComputer }.orEmpty()
        hide(all.filter { it.shared in names || it.name in bare }.mapTo(LinkedHashSet()) { it.id })
    }

    private val CalendarName.shared get() = "$name\n$account"

    // What a new device takes from the others, once

    /** Says to the devices to come what has been chosen here. */
    private fun share(change: Settings.() -> Settings) {
        val before = db.snapshot.settings
        val after = before.change()
        if (after != before) trying { db.write { put(after) } }
    }

    /** Whether the others show the appointments of the day, and this device has not been asked about it yet. */
    var offersAppointments by mutableStateOf(db.local(OFFERS_APPOINTMENTS) != null)
        private set

    fun answerAppointments() {
        setLocal(OFFERS_APPOINTMENTS, null)
        offersAppointments = false
    }

    /**
     * This device has joined the others. The first time, it takes the look and the calendars that they have,
     * unless something else has already been chosen here. From then on each one has its own.
     */
    fun beginLikeOthers() {
        if (db.local(IS_KNOWN) != null) return
        val others = db.snapshot.settings
        if (db.local(LOOK) == null) Look.entries.firstOrNull { it.name == others.look }?.let {
            setLocal(LOOK, it.name)
            look = it
        }
        if (db.local(ACCENT) == null) Accent.read(others.accent)?.let {
            setLocal(ACCENT, "$it")
            accent = it
            onAccentChanged()
        }
        if (others.appointments == true && !showsAppointments) {
            setLocal(OFFERS_APPOINTMENTS, "yes")
            offersAppointments = true
        }
        setLocal(IS_KNOWN, "yes")
    }

    /** This device was already one of them: it keeps what it has, and says it if no other has. */
    fun keepOwn() {
        if (db.local(IS_KNOWN) != null) return
        setLocal(IS_KNOWN, "yes")
        share {
            copy(
                look = look ?: db.local(LOOK), accent = accent ?: db.local(ACCENT),
                appointments = appointments ?: true.takeIf { showsAppointments && !Language.isOnComputer },
            )
        }
    }

    /** Whether this phone gives reminders. Null if the person has not said. */
    var remindsHere by mutableStateOf(db.local(REMINDERS)?.let { it == "yes" })
        private set

    /** What the system needs to do when [remindsHere] changes. */
    var onRemindersChanged: () -> Unit = {}

    fun remindHere(on: Boolean) {
        setLocal(REMINDERS, if (on) "yes" else "no")
        remindsHere = on
        onRemindersChanged()
    }

    /** Where no permission is needed they are on, unless the person has turned them off. */
    fun remindAndShowAppointmentsByDefault() {
        if (remindsHere == null) remindHere(true)
        if (db.local(APPOINTMENTS) == null) showAppointments(true)
    }

    /** Whether the list of recent apps shows an empty screen instead of the last one. */
    var hidesInRecents by mutableStateOf(db.local(HIDDEN_IN_RECENTS) != null)
        private set

    fun hideInRecents(on: Boolean) {
        setLocal(HIDDEN_IN_RECENTS, "yes".takeIf { on })
        hidesInRecents = on
    }

    /** Each phone has its own, because each screen is different. */
    var look by mutableStateOf(Look.entries.firstOrNull { it.name == db.local(LOOK) } ?: Look.SYSTEM)
        private set

    fun changeLook(new: Look) {
        setLocal(LOOK, new.name)
        look = new
        share { copy(look = new.name) }
    }

    var accent by mutableStateOf(Accent.read(db.local(ACCENT)) ?: Accent.TERRACOTTA)
        private set

    /** What the widgets need to do when [accent] changes. */
    var onAccentChanged: () -> Unit = {}

    fun changeAccent(new: Accent, isFinal: Boolean = true) {
        accent = new
        if (!isFinal) return
        setLocal(ACCENT, "$new")
        onAccentChanged()
        share { copy(accent = "$new") }
    }

    var treeStyle by mutableStateOf(TreeStyle.entries.firstOrNull { it.name == db.local(TREE_STYLE) } ?: TreeStyle.EARTH)
        private set

    fun changeTreeStyle(new: TreeStyle) {
        setLocal(TREE_STYLE, new.name)
        treeStyle = new
    }

    private companion object {
        const val TREE_STYLE = "treeStyle"
        const val MAX_DRAFT = 100_000
        const val LOOK = "look"
        const val ACCENT = "accent"
        const val OPEN_GROUPS = "openGroups"
        const val GROUPING = "nextGrouping"
        const val APPOINTMENTS = "appointments"
        const val APPOINTMENTS_IN_CALENDAR = "appointmentsInCalendar"
        const val TASKS_IN_CALENDAR = "tasksInCalendar"
        const val HIDDEN_CALENDARS = "hiddenCalendars"
        const val OFFERS_APPOINTMENTS = "offersAppointments"
        const val IS_KNOWN = "isKnown"
        const val HAS_MET_CALENDARS = "hasMetCalendars"
        const val REMINDERS = "reminders"
        const val HIDDEN_IN_RECENTS = "hiddenInRecents"
        const val DRAFT = "draft"
        const val POST_QUANTUM = "postQuantum"
    }
}
