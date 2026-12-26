// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core.log

import gtd.core.Action
import gtd.core.Area
import gtd.core.Attribute
import gtd.core.Capture
import gtd.core.DayChoice
import gtd.core.Entity
import gtd.core.Goal
import gtd.core.Kept
import gtd.core.Plan
import gtd.core.Prize
import gtd.core.Project
import gtd.core.Proposal
import gtd.core.Purchase
import gtd.core.Settings
import gtd.core.Tag
import kotlinx.serialization.KSerializer
import kotlin.reflect.KClass

/** A kind of entity, with the name it has in the log. The names must never change. */
class Kind<T : Entity>(val name: String, val type: KClass<T>, val serializer: KSerializer<T>) {
    val fields = Fields(serializer)

    /** All the fields of [entity], which has to be of this kind. */
    @Suppress("UNCHECKED_CAST")
    fun valuesOf(entity: Entity) = fields.of(entity as T)
}

object Kinds {
    val ACTION = Kind("action", Action::class, Action.serializer())
    val PROJECT = Kind("project", Project::class, Project.serializer())
    val AREA = Kind("area", Area::class, Area.serializer())
    val TAG = Kind("tag", Tag::class, Tag.serializer())
    val CAPTURE = Kind("capture", Capture::class, Capture.serializer())
    val DAY = Kind("day", DayChoice::class, DayChoice.serializer())
    val PLAN = Kind("plan", Plan::class, Plan.serializer())
    val SETTINGS = Kind("settings", Settings::class, Settings.serializer())

    val GOAL = Kind("goal", Goal::class, Goal.serializer())
    val ATTRIBUTE = Kind("attribute", Attribute::class, Attribute.serializer())
    val PRIZE = Kind("prize", Prize::class, Prize.serializer())
    val PURCHASE = Kind("purchase", Purchase::class, Purchase.serializer())
    val KEPT = Kind("kept", Kept::class, Kept.serializer())
    val PROPOSAL = Kind("proposal", Proposal::class, Proposal.serializer())

    val all: List<Kind<*>> = listOf(
        ACTION, PROJECT, AREA, TAG, CAPTURE, DAY, PLAN, SETTINGS, GOAL, ATTRIBUTE, PRIZE, PURCHASE, KEPT, PROPOSAL,
    )
    private val byName = all.associateBy { it.name }

    /** Null for a kind created by a newer version, which is kept but not shown. */
    fun named(name: String): Kind<*>? = byName[name]

    @Suppress("UNCHECKED_CAST")
    fun <T : Entity> of(entity: T): Kind<T> = all.first { it.type == entity::class } as Kind<T>
}
