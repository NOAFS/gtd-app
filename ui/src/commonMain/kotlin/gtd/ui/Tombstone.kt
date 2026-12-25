// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

private const val MAX_FRAMES = 40

/**
 * What Android keeps when a part that is not Kotlin fails: a tombstone, whose format is in
 * system/core/debuggerd/proto/tombstone.proto. Only where it failed is taken out of it. The rest,
 * such as the memory, the log and the message, could have something of the person.
 */
fun describeTombstone(bytes: ByteArray): String {
    val root = Message(bytes)
    val signal = root.message(10)
    val failed = root.long(6)
    val thread = root.messages(16).firstOrNull { it.long(1) == failed }?.message(2)
    return buildList {
        add("${signal?.text(2)} ${signal?.text(4)}" + if (signal?.long(8) == 1L) " 0x${(signal.long(9) ?: 0).toULong().toString(16)}" else "")
        root.long(20)?.let { add("${it} s") }
        add(thread?.text(2) ?: "?")
        for (frame in thread?.messages(4).orEmpty().take(MAX_FRAMES)) {
            // Without the folder, which only says where this phone has installed the app.
            val file = frame.text(6).orEmpty().substringAfterLast('/')
            val name = frame.text(4)?.let { " $it+${frame.long(5) ?: 0}" }.orEmpty()
            val build = frame.text(8)?.let { " ($it)" }.orEmpty()
            add("  $file ${(frame.long(1) ?: 0).toULong().toString(16)}$name$build")
        }
    }.joinToString("\n")
}

/** The fields of a message of Protocol Buffers, by number. It stops at the first thing it does not understand. */
private class Message(private val bytes: ByteArray) {
    private val fields = HashMap<Int, MutableList<Any>>()
    private var at = 0

    init {
        while (at < bytes.size) {
            val key = number() ?: break
            val value: Any = when ((key and 7).toInt()) {
                0 -> number()
                1 -> skip(8)
                2 -> number()?.let { if (it in 0..bytes.size - at) part(it.toInt()) else null }
                5 -> skip(4)
                else -> null
            } ?: break
            fields.getOrPut((key ushr 3).toInt()) { ArrayList() } += value
        }
    }

    private fun number(): Long? {
        var result = 0L
        for (shift in 0..63 step 7) {
            if (at >= bytes.size) return null
            val byte = bytes[at++].toLong()
            result = result or ((byte and 0x7f) shl shift)
            if (byte >= 0) return result
        }
        return null
    }

    private fun part(size: Int) = bytes.copyOfRange(at, at + size).also { at += size }

    private fun skip(size: Int): Any? = if (size > bytes.size - at) null else part(size)

    fun long(field: Int) = fields[field]?.lastOrNull() as? Long
    fun text(field: Int) = (fields[field]?.lastOrNull() as? ByteArray)?.decodeToString()
    fun messages(field: Int) = fields[field].orEmpty().filterIsInstance<ByteArray>().map(::Message)
    fun message(field: Int) = messages(field).lastOrNull()
}
