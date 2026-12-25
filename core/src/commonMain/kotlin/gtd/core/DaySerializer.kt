// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.core

import kotlinx.datetime.LocalDate
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** Dates written as always, such as 2026-03-02, but read faster: there are two in each record of years. */
internal object DaySerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("gtd.core.Day", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString("$value")

    override fun deserialize(decoder: Decoder): LocalDate = parse(decoder.decodeString())

    fun parse(text: String): LocalDate {
        val isUsual = text.length == 10 && text.indices.all { if (it == 4 || it == 7) text[it] == '-' else text[it] in '0'..'9' }
        if (!isUsual) return LocalDate.parse(text)
        fun number(from: Int, to: Int): Int {
            var n = 0
            for (i in from until to) n = n * 10 + (text[i] - '0')
            return n
        }
        return LocalDate(number(0, 4), number(5, 7), number(8, 10))
    }
}
