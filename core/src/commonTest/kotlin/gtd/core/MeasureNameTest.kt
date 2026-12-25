// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import gtd.core.log.Fields
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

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

    @Test fun whatEachValueMeansGoesWithIt() {
        val meanings = mapOf(1 to "sin fuerzas", 5 to "con ganas de todo")
        val new = action.withMeasure("e", measureOf(long, 1.0))
        assertEquals(Measure("Energía", 1, 5, 1.0, meanings = meanings), new.measures.getValue("e"))
        assertEquals("Al levantarme", new.note)
        assertEquals("Al levantarme", action.withMeasure("e", Measure("Energía")).note)
        // The scale is that of the text, and what does not fit anywhere goes to the note.
        val other = action.withMeasure("s", measureOf("**Estrés / carga (0–2)**\nPor la noche\n- 0 = Nada: en\n calma\n- 1 - Algo\n2) Mucho\n\nSin prisa", 1.0))
        assertEquals(Measure("Estrés", 0, 2, 1.0, meanings = mapOf(0 to "Nada: en calma", 1 to "Algo", 2 to "Mucho")), other.measures.getValue("s"))
        assertEquals("Al levantarme\n\nEstrés / carga\nPor la noche\nSin prisa", other.note)
    }

    @Test fun anExplanationOfAnotherScaleIsNotGivenToAnyValue() {
        val text = "Fatiga (0–2)\n0 = Nada\n1 = Algo\n2 = Mucha"
        val old = Measure(text, 1, 3)
        assertEquals(0..2, old.otherScale)
        for (value in 0..3) assertNull(old.meaning(value))
        val new = action.withMeasure("f", old)
        assertEquals(emptyMap(), new.measures.getValue("f").meanings)
        assertEquals("Al levantarme\n\n$text", new.note)
        // Once the person has shared it out, the text is not needed.
        val shared = mapOf(1 to "Nada", 2 to "Algo", 3 to "Mucha")
        val checked = action.copy(measures = mapOf("f" to old)).withMeasure("f", old.copy(name = "Fatiga", meanings = shared))
        assertEquals(Measure("Fatiga", 1, 3, meanings = shared), checked.measures.getValue("f"))
        assertEquals("Al levantarme", checked.note)
        // Without saying the scale, it is known by its values. The same one twice says nothing.
        assertEquals(0..2, Measure("Fatiga\n0 = Nada\n2 = Mucha", 1, 3).otherScale)
        assertTrue(Explained("Fatiga\n1 = Nada\n1 = Mucha").meanings.isEmpty())
    }

    @Test fun aLongNameOfBeforeKeepsItsKeyAndItsText() {
        val old = action.copy(note = "", measures = mapOf("e" to Measure(long, order = 2.0)))
        val was = old.measures.getValue("e")
        assertEquals("Energía" to "sin fuerzas", was.title to was.meaning(1))
        assertNull(was.meaning(2))
        val new = old.withMeasure("e", was.copy(name = "Ánimo", from = 0, to = 10))
        assertEquals(mapOf("e" to Measure("Ánimo", 0, 10, 2.0)), new.measures)
        assertEquals(long, new.note)
    }

    @Test fun aMeaningBeginsWithAFewWords() {
        assertEquals("Agotado", shortMeaning("Agotado: muy poca energía"))
        assertEquals("Normal / neutro", shortMeaning("Normal / neutro"))
        assertNull(shortMeaning("no me puedo ni levantar de la cama: nada"))
    }

    @Test fun whatThisVersionDoesNotKnowOfAMeasureDoesNotHideIt() {
        val fields = Fields(Action.serializer())
        val written = fields.of(action.withMeasure("e", measureOf(long, 1.0))).toMutableMap()
        // As a version before the meanings sees them: something more in the measure.
        written["measures/e"] = JsonObject((written.getValue("measures/e") as JsonObject) + ("later" to JsonPrimitive("x")))
        assertEquals("Energía", fields.entity("a", written).measures.getValue("e").name)
        // And one written by it has none.
        written["measures/e"] = JsonObject((written.getValue("measures/e") as JsonObject) - "meanings")
        assertTrue(fields.entity("a", written).measures.getValue("e").meanings.isEmpty())
    }
}
