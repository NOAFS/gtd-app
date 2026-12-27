// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

/**
 * Something that an assistant suggests. By itself it changes nothing: it waits in the inbox until
 * the person accepts it or throws it away. A null means that the assistant says nothing about it.
 */
@Serializable
data class Proposal(
    override val id: String,
    val created: LocalDate,
    val kind: ProposalKind = ProposalKind.NEW_ACTION,
    /** The program that suggests it, as it calls itself. */
    val by: String = "",
    val reason: String = "",
    /** The action it is about, unless it is a new one. */
    val action: String? = null,
    val name: String? = null,
    val note: String? = null,
    val due: LocalDate? = null,
    val visibleFrom: LocalDate? = null,
    val minutes: Int? = null,
    val importance: Importance? = null,
    /** The project or area to put it in. */
    val place: String? = null,
    /** Steps to add to an action, or the actions of a new project. */
    val steps: List<String> = emptyList(),
    /** Milliseconds since 1970, to keep them in the order they were made. */
    val time: Long = 0,
) : Entity

/** A version that does not know one of them reads [NEW_ACTION], which without a name cannot be accepted. */
@Serializable
enum class ProposalKind { NEW_ACTION, NEW_PROJECT, CHANGE, DONE, SOMEDAY, DELETE }
