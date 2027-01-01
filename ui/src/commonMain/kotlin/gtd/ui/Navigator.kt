// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.core.Horizon
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class Tab { TODAY, CALENDAR, NEXT, REVIEW }

@Serializable
enum class SettingsPart { PLANNING, LOOK, FEATURES, DATA, ABOUT }

/** Where one can be, on top of a tab. */
@Serializable
sealed interface Route {
    @Serializable data class Capture(val fromOutside: Boolean = false) : Route
    @Serializable data object Inbox : Route
    @Serializable data object Areas : Route
    /** The same with everything that is in them, down to each action. */
    @Serializable data object AreaTree : Route
    /** The note with this [id], or all of them one after another. */
    @Serializable data class Clarify(val id: String? = null) : Route
    @Serializable data class EditAction(val id: String) : Route
    @Serializable data class EditRoutine(val id: String) : Route
    @Serializable data class ShowPlace(val id: String) : Route
    @Serializable data class License(val file: String) : Route
    /** What is expected on one day to come. */
    @Serializable data class ComingDay(val day: LocalDate) : Route
    /** What ended the days before without being marked. */
    @Serializable data object Unmarked : Route
    @Serializable data object Loose : Route
    @Serializable data class MoveSeveral(val from: String?) : Route
    @Serializable data class Arrange(val place: String?) : Route
    @Serializable data object Stats : Route
    /** What was done from [start] to [end], which is all or the beginning of a period. */
    @Serializable data class PeriodStats(val horizon: Horizon, val start: LocalDate, val end: LocalDate) : Route
    /** The same only in the main area with this [id], or in none. */
    @Serializable data class AreaStats(val id: String?, val horizon: Horizon, val start: LocalDate, val end: LocalDate = horizon.end(start)) : Route
    @Serializable data class History(val id: String) : Route
    @Serializable data object WeeklyReview : Route
    @Serializable data class WideReview(val horizon: Horizon) : Route
    @Serializable data class ShowGoal(val id: String) : Route
    @Serializable data class Concretize(val id: String) : Route
    @Serializable data object Attributes : Route
    @Serializable data object Prizes : Route
    @Serializable data object Search : Route
    @Serializable data object Settings : Route
    @Serializable data class SettingsOf(val part: SettingsPart) : Route
    @Serializable data object Tags : Route
    @Serializable data object Trash : Route
    @Serializable data object Import : Route
    @Serializable data object Sync : Route
    @Serializable data object Copies : Route
    @Serializable data object Tasks : Route
    @Serializable data object Days : Route
    @Serializable data object Game : Route
    @Serializable data object StartLock : Route
    @Serializable data object TaskOrder : Route
    @Serializable data object Closings : Route
    @Serializable data object ExampleAreas : Route
    @Serializable data class LookOfWidget(val id: Int, val fromOutside: Boolean = false) : Route
}

/**
 * Whether this one has others inside, and so stays at the left in a wide window while they are looked at.
 * What is opened from it goes to its right.
 */
internal val Route.isList: Boolean get() = when (this) {
    Route.Areas, Route.AreaTree, is Route.ShowPlace, Route.Loose, Route.Search, Route.Settings, is Route.ComingDay -> true
    // A review goes through several questions, from which other things are opened.
    Route.WeeklyReview, is Route.WideReview, Route.Unmarked -> true
    else -> false
}

/**
 * Remembers where one is and how one got there. In a wide window two screens are seen at once, and the one at the left
 * uses [list], where opening something puts it at the right in the place of what was there.
 */
class Navigator private constructor(private val shared: Shared, private val isList: Boolean) {
    constructor() : this(Shared(), isList = false)

    @Serializable
    private data class Place(val tab: Tab = Tab.TODAY, val stack: List<Route> = emptyList(), val calendarDay: LocalDate? = null)

    private class Shared {
        var place by mutableStateOf(Place())
        var isMenuOpen by mutableStateOf(false)
        var backToPresent by mutableStateOf<(() -> Unit)?>(null)
        var asked by mutableStateOf<AskedByLink?>(null)
        var onLeave: () -> Unit = {}
        var askBeforeLeaving: (() -> Unit)? = null
        /** Where to go once the person agrees to leave, if it is not back. */
        var whenLeft: (() -> Unit)? = null
    }

    private var place by shared::place

    /** The same, for the screen at the left. */
    val list: Navigator by lazy { if (isList) this else Navigator(shared, isList = true) }

    private val lastList: Int get() = place.stack.indexOfLast { it.isList }

    val tab: Tab get() = place.tab
    val route: Route? get() = if (isList) listRoute else place.stack.lastOrNull()
    /** What a wide window has at the left, or null for the tab. */
    val listRoute: Route? get() = place.stack.getOrNull(lastList)
    /** What a wide window has at the right, if something is open there. */
    val detail: Route? get() = place.stack.lastOrNull().takeIf { place.stack.lastIndex > lastList }
    /** Whether going back from what is at the right closes it, instead of showing what was there before. */
    val isDetailFirst: Boolean get() = place.stack.lastIndex == lastList + 1
    /** Whether [route] is open at the right, maybe below something that was opened from it. */
    fun hasBeside(route: Route) = place.stack.drop(lastList + 1).contains(route)
    /** The day chosen in the calendar, or null for the present one, which is where it always begins. */
    val calendarDay: LocalDate? get() = place.calendarDay
    val canGoBack: Boolean get() = isMenuOpen || place.stack.isNotEmpty() || place.tab != Tab.TODAY || backToPresent != null

    /** Whether the menu covers a part of the tab. Going anywhere closes it. */
    var isMenuOpen by shared::isMenuOpen

    /** Set by Today while it shows an earlier day: from there one goes back to the present one before leaving the app. */
    var backToPresent by shared::backToPresent

    /** What a link asks to do, until the person answers. */
    var asked by shared::asked

    /** Set by the platform, to leave the app when something opened from outside is finished. */
    var onLeave by shared::onLeave

    /** Set by a screen with changes that would be lost, to ask instead of going back. */
    var askBeforeLeaving by shared::askBeforeLeaving

    /** Whether going elsewhere from here takes away what is open at the right. */
    private val hasBeside: Boolean get() = isList && detail != null

    /** Goes elsewhere, once the person agrees to lose what is not saved. */
    private fun go(there: () -> Unit) {
        val ask = askBeforeLeaving ?: return there()
        shared.whenLeft = there
        ask()
    }

    /** The person has preferred not to leave. */
    fun stay() {
        shared.whenLeft = null
    }

    fun open(route: Route) {
        isMenuOpen = false
        if (route == place.stack.lastOrNull()) return
        if (hasBeside) go { place = place.copy(stack = place.stack.take(lastList + 1) + route) }
        else place = place.copy(stack = place.stack + route)
    }

    /** From the menu: whatever was open is left behind. */
    fun openAnew(route: Route) {
        isMenuOpen = false
        if (place.stack != listOf(route)) go { place = place.copy(stack = listOf(route)) }
    }

    /** Puts [route] where the present one is, so that one does not go back through it. */
    fun replace(route: Route) {
        if (hasBeside) go { place = place.copy(stack = place.stack.take(maxOf(lastList, 0)) + route) }
        else place = place.copy(stack = place.stack.dropLast(1) + route)
    }

    fun showInCalendar(day: LocalDate?) {
        place = place.copy(calendarDay = day)
    }

    /** Leaves what is open at the right. */
    fun closeDetail() = go { place = place.copy(stack = place.stack.take(lastList + 1)) }

    fun open(tab: Tab) {
        isMenuOpen = false
        go { place = Place(tab) }
    }

    /**
     * Opens [route] from outside, with only Today behind it, so that what was opened before in the same
     * way does not pile up. What is being changed and has not been saved stays in front.
     */
    fun openOverToday(route: Route) {
        isMenuOpen = false
        if (askBeforeLeaving == null) place = Place(stack = listOf(route))
    }

    fun back() {
        if (isMenuOpen) isMenuOpen = false
        else if (hasBeside) go { closeList() }
        else {
            shared.whenLeft = null
            askBeforeLeaving?.invoke() ?: leave()
        }
    }

    /** Goes back without asking, when the changes are saved or the person gives them up. */
    fun leave() {
        askBeforeLeaving = null
        shared.whenLeft?.let {
            shared.whenLeft = null
            return it()
        }
        if (hasBeside) return closeList()
        val leaving = place.stack.lastOrNull()
        if (leaving == null && place.tab == Tab.TODAY) backToPresent?.invoke()
        place = if (place.stack.isNotEmpty()) place.copy(stack = place.stack.dropLast(1)) else Place()
        if (leaving is Route.Capture && leaving.fromOutside || leaving is Route.LookOfWidget && leaving.fromOutside) onLeave()
    }

    /** Leaves the screen at the left, and with it what is at its right. */
    private fun closeList() {
        place = if (lastList < 0) Place() else place.copy(stack = place.stack.take(lastList))
    }

    fun save(): String = Json.encodeToString(place)

    fun restore(saved: String) {
        place = runCatching { Json.decodeFromString<Place>(saved) }.getOrDefault(Place())
    }
}
