// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

class MeasureNameTest {
    private val long = "Energía: de 1 a 5\n1 = sin fuerzas\n5 = con ganas de todo"
    private val action = Action("a", "Mañana", LocalDate(2026, 3, 1), note = "Al levantarme")

    @Test fun aShortNameStaysAsItIs() {
        for (name in listOf("Energía", "Fatiga muscular", "Dolor (rodilla)", "Peso, en ayunas", "HRV 7-day", "Ida / vuelta")) assertEquals(name, shortName(name))
    }

    @Test fun aNameIsFoundWhereAnExplanationBegins() {
        val rest = " " + "bla ".repeat(20)
        for (text in listOf(
            long, "Energía\n1 nada", "\n**Energía** (1-5):$rest", "- Energía - cómo estás$rest", "Energía 1 = nada$rest", "Energía. Cómo estás$rest", "Energía — cómo$rest", "Energía 1-5$rest", "**Energía / ganas (1–5)**\n- 1 = nada",
        )) assertEquals("Energía", shortName(text), text)
        assertEquals("Fatiga muscular", shortName("Fatiga muscular, de 1 a 5$rest"))
    }

    @Test fun withoutAPlaceToCutItEndsInAWholeWord() {
        assertEquals("Cuánta energía tengo hoy cuando me", shortName("Cuánta energía tengo hoy cuando me levantolentamente por la mañana"))
        assertEquals("a".repeat(LONGEST_MEASURE), shortName("a".repeat(90)))
        assertTrue(shortName("=".repeat(90)).length <= LONGEST_MEASURE)
    }

    @Test fun theExplanationGoesToTheNoteOnce() {
        val new = action.withMeasure("e", Measure(long))
        assertEquals("Energía", new.measures.getValue("e").name)
        assertEquals("Al levantarme\n\n$long", new.note)
        assertEquals(new, new.withMeasure("e", Measure(long)))
        assertEquals("Al levantarme", action.withMeasure("e", Measure("Energía")).note)
    }

    @Test fun aLongNameOfBeforeKeepsItsKeyAndItsText() {
        val old = action.copy(note = "", measures = mapOf("e" to Measure(long, 0, 4, 2.0)))
        assertEquals("Energía", old.measures.getValue("e").title)
        val new = old.withMeasure("e", old.measures.getValue("e").copy(name = "Ánimo", from = 1, to = 5))
        assertEquals(mapOf("e" to Measure("Ánimo", 1, 5, 2.0)), new.measures)
        assertEquals(long, new.note)
    }
}
