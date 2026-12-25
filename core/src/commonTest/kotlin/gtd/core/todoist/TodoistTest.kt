// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core.todoist

import gtd.core.Action
import gtd.core.Area
import gtd.core.Cadence
import gtd.core.Capture
import gtd.core.Direction
import gtd.core.IfMissed
import gtd.core.Importance
import gtd.core.Period
import gtd.core.Project
import gtd.core.Tag
import gtd.core.log.Kinds
import gtd.core.log.Snapshot
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.DayOfWeek.MONDAY
import kotlinx.datetime.DayOfWeek.SATURDAY
import kotlinx.datetime.DayOfWeek.SUNDAY
import kotlinx.datetime.DayOfWeek.WEDNESDAY
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TodoistTest {
    private val today = LocalDate(2026, 3, 11)
    private val due = LocalDate(2026, 3, 15)

    @Test fun repetitions() {
        val workdays = Cadence.Weekdays(DayOfWeek.entries.toSet() - setOf(SATURDAY, SUNDAY))
        for ((text, expected) in listOf(
            "every day" to Cadence.Every(1, Period.DAY, due),
            "daily" to Cadence.Every(1, Period.DAY, due),
            "cada día" to Cadence.Every(1, Period.DAY, due),
            "todos los días" to Cadence.Every(1, Period.DAY, due),
            "every day at 9am" to Cadence.Every(1, Period.DAY, due),
            "cada día a las 9:30" to Cadence.Every(1, Period.DAY, due),
            "every 3 days" to Cadence.Every(3, Period.DAY, due),
            "every other week" to Cadence.Every(2, Period.WEEK, due),
            "cada 2 semanas" to Cadence.Every(2, Period.WEEK, due),
            "every weekday" to workdays,
            "cada día laborable" to workdays,
            "every mon, wed, sat, sun" to Cadence.Weekdays(setOf(MONDAY, WEDNESDAY, SATURDAY, SUNDAY)),
            "cada lun, mié" to Cadence.Weekdays(setOf(MONDAY, WEDNESDAY)),
            "todos los lunes y miércoles" to Cadence.Weekdays(setOf(MONDAY, WEDNESDAY)),
            "every Sunday" to Cadence.Weekdays(setOf(SUNDAY)),
            "every 15th" to Cadence.Every(1, Period.MONTH, due),
            "every year" to Cadence.Every(12, Period.MONTH, due),
            "every 15 Mar" to Cadence.Every(12, Period.MONTH, due),
            "every March 15th" to Cadence.Every(12, Period.MONTH, due),
            "cada 15 de marzo" to Cadence.Every(12, Period.MONTH, due),
            "every morning" to Cadence.Every(1, Period.DAY, due),
            "cada noche" to Cadence.Every(1, Period.DAY, due),
            "every! 5 days" to Cadence.AfterLast(5, Period.DAY, due),
        )) assertEquals(expected, readRepetition(text, due), text)
        for (text in listOf("every last day", "every 3rd friday", "every day until may 5", "sometimes", "every", "every 16th", "every 16 mar", "every 15 apr")) {
            assertNull(readRepetition(text, due), text)
        }
    }

    @Test fun aFixedTimeIsReadInTheZoneOfThePhone() {
        val zone = TimeZone.of("UTC+6")
        assertEquals(LocalDate(2026, 12, 24), TodoistDue("2026-12-23T23:30:00Z").dayIn(zone))
        assertEquals(LocalDate(2026, 12, 23), TodoistDue("2026-12-23T23:30:00").dayIn(zone))
        assertEquals(LocalDate(2026, 12, 23), TodoistDue("2026-12-23").dayIn(zone))
        // The small hours belong to the day before, as in the rest of the app.
        assertEquals(LocalDate(2026, 12, 23), TodoistDue("2026-12-24T02:00:00").dayIn(zone))
    }

    @Test fun labels() {
        assertEquals(LabelAs.Minutes(15), ImportPlan.guessLabel("2-15min"))
        assertEquals(LabelAs.Minutes(5), ImportPlan.guessLabel("1-Rapidas"))
        assertEquals(LabelAs.Level(Importance.ESSENTIAL), ImportPlan.guessLabel("B1-Esencial"))
        assertEquals(LabelAs.WeekWindow, ImportPlan.guessLabel("ventana"))
        assertEquals(LabelAs.Nothing, ImportPlan.guessLabel("F1-Diaria"))
        assertEquals(LabelAs.ATag, ImportPlan.guessLabel("ejercicio"))
    }

    @Test fun labelsCanBeAreas() {
        assertEquals(listOf("Casa", "Mis-amigos", "B1-Esencial", "Tarea dia", "T"), listOf("t_casa", "t_mis-amigos", "B1-Esencial", "tarea_dia", "t_").map(ImportPlan::areaName))
        val every = """"due":{"date":"2026-03-12","string":"every day","is_recurring":true}"""
        val data = readTodoist(
            """{"projects":[
                {"id":"routines","name":"Rutinas"},{"id":"home","name":"Casa"},{"id":"empty","name":"Avisos"},
                {"id":"outer","name":"Fuera"},{"id":"inner","name":"Dentro","parent_id":"outer"}],
            "tasks":[
                {"id":"1","content":"Barrer","project_id":"routines","labels":["t_casa","rato"],$every},
                {"id":"2","content":"Actualizar","project_id":"routines","labels":["t_tecnologia"],$every},
                {"id":"3","content":"Router","project_id":"home","labels":["t_tecnologia"]},
                {"id":"4","content":"Correr","project_id":"routines","labels":["t_salud"],$every},
                {"id":"5","content":"Hondo","project_id":"inner","labels":["t_nada"]}]}""",
        )
        val guess = ImportPlan.guess(data, listOf(Area("s", "Salud")))
        assertEquals(ProjectAs.NOTHING, guess.projects["empty"])
        assertEquals(ProjectAs.AREA, guess.projects["outer"])
        // Those that are called like an area. The person chooses the others.
        assertEquals(setOf("t_casa", "t_salud"), guess.labels.filterValues { it == LabelAs.AnArea }.keys)

        var n = 0
        val made = guess.copy(labels = guess.labels + ("t_tecnologia" to LabelAs.AnArea) + ("t_nada" to LabelAs.AnArea))
            .build(today, emptyList(), listOf(Area("s", "Salud"))) { "id${n++}" }
        val areas = made.filterIsInstance<Area>().associate { it.id to it.name } + ("s" to "Salud")
        val tags = made.filterIsInstance<Tag>().associate { it.id to it.name }
        val actions = made.filterIsInstance<Action>()
        assertEquals(
            mapOf("Barrer" to "Casa", "Actualizar" to "Tecnologia", "Router" to "Casa", "Correr" to "Salud", "Hondo" to "Dentro"),
            actions.associate { it.name to areas[it.place] },
        )
        // An area that is not needed is not created, and the label stays as a tag.
        assertEquals(listOf("Casa", "Dentro", "Fuera", "Salud", "Tecnologia"), areas.values.sorted())
        assertEquals(
            mapOf("Barrer" to listOf("rato"), "Actualizar" to emptyList(), "Router" to listOf("t_tecnologia"), "Correr" to emptyList(), "Hondo" to listOf("t_nada")),
            actions.associate { a -> a.name to a.tags.keys.map { tags[it] } },
        )
    }

    @Test fun anAreaThatThereIsAlreadyIsNotRepeated() {
        val data = readTodoist("""{"projects":[{"id":"h","name":" salud"},{"id":"i","name":"Dentista","parent_id":"h"}],"tasks":[
            {"id":"1","content":"Correr","project_id":"h"},{"id":"2","content":"Pedir cita","project_id":"i"}]}""")
        var n = 0
        val areas = listOf(Area("s", "Salud"))
        val made = ImportPlan.guess(data, areas).build(today, emptyList(), areas) { "id${n++}" }
        val inner = made.filterIsInstance<Area>().single()
        assertEquals("Dentista" to "s", inner.name to inner.parent)
        assertEquals(mapOf("Correr" to "s", "Pedir cita" to inner.id), made.filterIsInstance<Action>().associate { it.name to it.place })
    }

    @Test fun whatIsBelowARepetitionNotUnderstoodIsNotRepeated() {
        fun task(id: String, parent: String?) = TodoistTask(id, id, projectId = "p", parentId = parent, order = 1)
        val data = TodoistData(
            projects = listOf(TodoistProject("p", "Casa")),
            tasks = listOf(
                task("Odd", null).copy(due = TodoistDue("2026-03-20", "every 3rd friday", isRecurring = true)),
                task("Child", "Odd"), task("Grandchild", "Child"),
            ),
        )
        var ids = 0
        val made = ImportPlan.guess(data).build(today, emptyList()) { "${ids++}" }
        assertEquals("Child", made.filterIsInstance<Action>().single().name)
        assertEquals(listOf("Grandchild"), made.filterIsInstance<Action>().single().steps.values.map { it.name })
        assertEquals(1, made.filterIsInstance<Capture>().size)
    }

    @Test fun theLabelsThatAreMissing() {
        val labels = listOf("t_casa", "Rato", "x_viaje", "B1-Esencial", "calle").map(::TodoistLabel)
        assertEquals(
            mapOf("B1-Esencial" to false, "t_casa" to false, "x_viaje" to true),
            ImportPlan.missing(labels, listOf(Tag("1", "rato"), Tag("2", "Calle")), listOf(Area("c", "Casa"))),
        )
    }

    private val answers = mapOf(
        "projects" to """{"results":[
            {"id":"inbox","name":"Inbox","inbox_project":true,"child_order":0,"color":"grey"},
            {"id":"home","name":"Home","child_order":1},
            {"id":"garden","name":"Garden","parent_id":"home","child_order":2},
            {"id":"old","name":"Old","child_order":3}],"next_cursor":null}""",
        "tasks" to """{"results":[
            {"id":"1","content":"Loose","project_id":"inbox","labels":["street","2-15min"],"priority":4,"due":null,"checked":false},
            {"id":"2","content":"Sheets","project_id":"home","labels":["ventana"],"description":"Both beds",
             "due":{"date":"2026-03-22","string":"every 2 weeks","lang":"en","is_recurring":true}}],"next_cursor":"more"}""",
        "labels" to """{"results":[
            {"id":"l1","name":"street","color":"grey","order":1,"is_favorite":false},
            {"id":"l2","name":"unused","order":2},{"id":"l3","name":"3-30min","order":3}],"next_cursor":null}""",
        "more" to """{"results":[
            {"id":"3","content":"Bag","project_id":"home","due":{"date":"2026-03-12T10:00:00","string":"12 mar 10:00","is_recurring":false}},
            {"id":"4","content":"Clothes","parent_id":"3","project_id":"home","child_order":1},
            {"id":"5","content":"Move","project_id":"garden"},
            {"id":"6","content":"Call","parent_id":"5","project_id":"garden","due":{"date":"2026-03-20","string":"20 mar"}},
            {"id":"7","content":"Odd","project_id":"home","due":{"date":"2026-03-20","string":"every 3rd friday","is_recurring":true}},
            {"id":"8","content":"Evitar dulces","project_id":"inbox","due":{"date":"2026-03-12","string":"every day","is_recurring":true}},
            {"id":"9","content":"Meditate","project_id":"inbox","due":{"date":"2026-03-09","string":"every day","is_recurring":true}},
            {"id":"10","content":"Skipped","project_id":"old"}]}""",
    )

    @Test fun theWholeImport() {
        var data = TodoistData()
        suspend {
            fetchTodoist { url -> answers.entries.first { url.endsWith("cursor=${it.key}") || "/${it.key}?limit=200" in url && "cursor" !in url }.value }
        }.startCoroutine(Continuation(EmptyCoroutineContext) { data = it.getOrThrow() })
        assertEquals(10, data.tasks.size)
        val plan = ImportPlan.guess(data).let { it.copy(projects = it.projects + ("old" to ProjectAs.NOTHING)) }
        assertEquals(ProjectAs.ONLY_TASKS, plan.projects["inbox"])
        var n = 0
        val made = plan.build(today, listOf(Tag("t", "Street"))) { "id${n++}" }
        val actions = made.filterIsInstance<Action>().associateBy { it.name }

        assertEquals(setOf("Loose", "Sheets", "Bag", "Call", "Evitar dulces", "Meditate"), actions.keys)
        val loose = actions.getValue("Loose")
        assertEquals(Importance.ESSENTIAL, loose.importance)
        assertEquals(15, loose.minutes)
        assertEquals(setOf("t"), loose.tags.keys)
        // Also the one that no task has, but not what says how long something takes.
        assertEquals(listOf("unused"), made.filterIsInstance<Tag>().map { it.name })

        val home = made.first { it is Area && it.name == "Home" }.id
        assertEquals(home, made.first { it is Area && it.name == "Garden" }.let { (it as Area).parent })
        val sheets = actions.getValue("Sheets")
        assertEquals(home, sheets.place)
        assertEquals("Both beds", sheets.note)
        assertEquals(Period.WEEK, sheets.routine.values.single().window)
        assertEquals(LocalDate(2026, 3, 12), actions.getValue("Bag").due)
        assertEquals("10:00", actions.getValue("Bag").time.toString())
        assertEquals(listOf("Clothes"), actions.getValue("Bag").steps.values.map { it.name })
        val move = made.first { it is Project && it.name == "Move" }.id
        assertEquals(move, actions.getValue("Call").place)
        assertTrue("every 3rd friday" in made.filterIsInstance<Capture>().single().text)
        assertEquals(Direction.AVOID, actions.getValue("Evitar dulces").routine.values.single().direction)
        assertEquals(IfMissed.EXPIRES, actions.getValue("Meditate").routine.values.single().ifMissed)

        val now = Snapshot().with(made.associate { (Kinds.of(it).name to it.id) to it })
        assertEquals(listOf("Meditate"), now.agenda.today(today).pending.map { it.action.name })
        // The fortnight keeps its turn: not this week, but the one with the 22nd.
        fun sheetsOn(day: Int) = now.agenda.today(LocalDate(2026, 3, day)).pending.any { it.action.name == "Sheets" }
        assertEquals(listOf(false, true, true), listOf(sheetsOn(15), sheetsOn(16), sheetsOn(22)))
    }
}
