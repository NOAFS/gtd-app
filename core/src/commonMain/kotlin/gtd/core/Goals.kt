// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

/**
 * Something the person wants to achieve and could also give up. It can stay vague: what can be
 * checked are its milestones, one after another.
 */
@Serializable
data class Goal(
    override val id: String,
    override val name: String,
    val created: LocalDate,
    /** The area it lives in. */
    val place: String? = null,
    override val status: Timeline<Status> = emptyMap(),
    /** Why it was closed, in the person's words. */
    val closing: String = "",
    /** How it is going, as the person sees it. */
    val note: String = "",
    val noteDate: LocalDate? = null,
    val milestones: Map<String, Milestone> = emptyMap(),
    /** Answers of a «Concretar» left halfway, by the name of the [Question]. */
    val answers: Map<String, String> = emptyMap(),
    override val order: Double = 0.0,
) : Lasting {
    /** The one being worked on, if there is one. */
    val current: Map.Entry<String, Milestone>?
        get() = milestones.entries.filter { it.value.result == null }.minWithOrNull(compareBy({ it.value.created }, { it.key }))

    val past: List<Milestone> get() = milestones.values.filter { it.result != null }.sortedBy { it.resultDay }
}

/** The questions that make a goal concrete, in order. The last one gives the first action. */
@Serializable
enum class Question { SPECIFIC, MEASURABLE, ACHIEVABLE, RELEVANT, TIME, FIRST_ACTION }

@Serializable
data class Milestone(
    val text: String,
    val created: LocalDate,
    val measure: String = "",
    /** How much time a week it gets. */
    val minutesPerWeek: Int? = null,
    val why: String = "",
    /** When to check it. */
    val checkOn: LocalDate? = null,
    val result: MilestoneResult? = null,
    val resultDay: LocalDate? = null,
)

@Serializable
enum class MilestoneResult { MET, CHANGED, DROPPED }
