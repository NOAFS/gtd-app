// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class TombstoneTest {
    private class Writer {
        val out = ByteArrayOutputStream()

        fun number(value: Long) {
            var left = value
            while (left and 0x7fL.inv() != 0L) {
                out.write((left and 0x7f or 0x80).toInt())
                left = left ushr 7
            }
            out.write(left.toInt())
        }

        fun put(field: Int, value: Long) { number(field * 8L); number(value) }
        fun put(field: Int, value: ByteArray) { number(field * 8L + 2); number(value.size.toLong()); out.write(value) }
        fun put(field: Int, value: String) = put(field, value.toByteArray())
        fun put(field: Int, block: Writer.() -> Unit) = put(field, message(block))
    }

    private companion object {
        fun message(block: Writer.() -> Unit) = Writer().apply(block).out.toByteArray()
    }

    private val whole = message {
        put(5, 100)
        put(6, 107)
        put(10) { put(1, 11); put(2, "SIGSEGV"); put(4, "SEGV_MAPERR"); put(8, 1); put(9, -0x10) }
        put(14, "secret message")
        put(16) { put(1, 100); put(2) { put(1, 100); put(2, "main") } }
        put(16) {
            put(1, 107)
            put(2) {
                put(2, "DefaultDispatch")
                put(4) { put(1, 0x1a2b); put(4, "sqlite3_step"); put(5, 44); put(6, "/data/app/~~x==/base.apk!libsqliteJni.so"); put(8, "abcd") }
                put(4) { put(1, 0x10); put(6, "/system/lib64/libart.so") }
                put(5) { put(4, "secret memory") }
            }
        }
        put(18) { put(1, "main"); put(2) { put(6, "secret log") } }
        put(20, 95)
    }

    @Test
    fun `it says where it failed and nothing else`() = assertEquals(
        """
        SIGSEGV SEGV_MAPERR 0xfffffffffffffff0
        95 s
        DefaultDispatch
          base.apk!libsqliteJni.so 1a2b sqlite3_step+44 (abcd)
          libart.so 10
        """.trimIndent(),
        describeTombstone(whole),
    )

    @Test
    fun `cut at any place it does not fail`() {
        for (size in 0..whole.size) assertFalse("secret" in describeTombstone(whole.copyOf(size)))
    }
}
