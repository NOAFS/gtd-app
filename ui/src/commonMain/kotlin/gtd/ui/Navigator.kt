// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gtd.core.Horizon
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class Tab { TODAY, NEXT, AREAS, REVIEW }

@Serializable
enum class SettingsPart { PLANNING, LOOK, FEATURES, DATA, ABOUT }

/** Where one can be, on top of a tab. */
@Serializable
sealed interface Route {
    @Serializable data class Capture(val fromOutside: Boolean = false) : Route
    @Serializable data object Inbox : Route
    /** The note with this [id], or all of them one after another. */
    @Serializable data class Clarify(val id: String? = null) : Route
    @Serializable data class EditAction(val id: String) : Route
    @Serializable data class EditRoutine(val id: String) : Route
    @Serializable data class ShowPlace(val id: String) : Route
    @Serializable data class License(val file: String) : Route
    @Serializable data object Upcoming : Route
    @Serializable data object Loose : Route
    @Serializable data class MoveSeveral(val from: String?) : Route
    @Serializable data class Arrange(val place: String?) : Route
    @Serializable data object Stats : Route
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
    @Serializable data object Tasks : Route
    @Serializable data object Days : Route
    @Serializable data object TaskOrder : Route
    @Serializable data object Closings : Route
    @Serializable data object ExampleAreas : Route
    @Serializable data class LookOfWidget(val id: Int, val fromOutside: Boolean = false) : Route
}

/** Remembers where one is and how one got there. */
class Navigator {
    @Serializable
    private data class Place(val tab: Tab = Tab.TODAY, val stack: List<Route> = emptyList())

    private var place by mutableStateOf(Place())

    val tab: Tab get() = place.tab
    val route: Route? get() = place.stack.lastOrNull()
    val canGoBack: Boolean get() = place.stack.isNotEmpty() || place.tab != Tab.TODAY

    /** Set by the platform, to leave the app when something opened from outside is finished. */
    var onLeave: () -> Unit = {}

    /** Set by a screen with changes that would be lost, to ask instead of going back. */
    var askBeforeLeaving: (() -> Unit)? = null

    fun open(route: Route) {
        if (route != this.route) place = place.copy(stack = place.stack + route)
    }

    fun open(tab: Tab) {
        place = Place(tab)
    }

    fun back() = askBeforeLeaving?.invoke() ?: leave()

    /** Goes back without asking, when the changes are saved or the person gives them up. */
    fun leave() {
        askBeforeLeaving = null
        val leaving = route
        place = if (place.stack.isNotEmpty()) place.copy(stack = place.stack.dropLast(1)) else Place()
        if (leaving is Route.Capture && leaving.fromOutside || leaving is Route.LookOfWidget && leaving.fromOutside) onLeave()
    }

    fun save(): String = Json.encodeToString(place)

    fun restore(saved: String) {
        place = runCatching { Json.decodeFromString<Place>(saved) }.getOrDefault(Place())
    }
}
