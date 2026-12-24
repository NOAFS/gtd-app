// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

internal const val KEY_FILE = "key.age"

/** Says where the data went. Whoever finds it goes on in the other folder. */
internal const val MOVED_FILE = "moved.age"

private const val DIGITS = 10
private val CHANGES = Regex("""c-([A-Za-z0-9-]+)-(\d{10})-(\d{10})-[a-z0-9]{6}\.age""")
private val FULL = Regex("""([fr])-([A-Za-z0-9-]+)-(\d{10})-[a-z0-9]{6}\.age""")
private val EPOCH = Regex("""(\d{4})-[a-z0-9]{6}""")

/**
 * A data file. Its name says whose it is and which changes it brings, so that one listing of the
 * folder is enough to know what is missing.
 */
internal sealed interface DataFile {
    val name: String
    val device: String
    val to: Long
    val size: Long
    val modified: Long?

    /** Changes [from]..[to] of [device]. */
    data class Changes(
        override val name: String,
        override val device: String,
        val from: Long,
        override val to: Long,
        override val size: Long = 0,
        override val modified: Long? = null,
    ) : DataFile

    /**
     * Everything [device] knew, from every device, when its own last change was [to]. It is a
     * [rescue] when it brings something that no other file announces, so everybody has to read it.
     */
    data class Full(
        override val name: String,
        override val device: String,
        override val to: Long,
        val rescue: Boolean,
        override val size: Long = 0,
        override val modified: Long? = null,
    ) : DataFile

    companion object {
        /** Null if it is not one of ours. */
        fun of(file: RemoteFile): DataFile? {
            if (file.isFolder) return null
            CHANGES.matchEntire(file.name)?.destructured?.let { (device, from, to) ->
                if (from.toLong() !in 1..to.toLong()) return null
                return Changes(file.name, device, from.toLong(), to.toLong(), file.size, file.modified)
            }
            FULL.matchEntire(file.name)?.destructured?.let { (kind, device, to) ->
                return Full(file.name, device, to.toLong(), kind == "r", file.size, file.modified)
            }
            return null
        }

        fun changesName(device: String, from: Long, to: Long, suffix: String) =
            "c-$device-${pad(from)}-${pad(to)}-$suffix.age"

        fun fullName(device: String, to: Long, rescue: Boolean, suffix: String) =
            "${if (rescue) "r" else "f"}-$device-${pad(to)}-$suffix.age"

        private fun pad(n: Long) = n.toString().padStart(DIGITS, '0')
    }
}

/**
 * Each password has its own folder, called an epoch, with its own key. The newest one, by name,
 * is the good one.
 */
internal object Epoch {
    fun isName(name: String) = EPOCH.matches(name)

    fun after(previous: String?, suffix: String): String {
        val number = previous?.let { EPOCH.matchEntire(it)!!.groupValues[1].toInt() + 1 } ?: 1
        check(number <= 9999) { "Too many password changes" }
        return "${number.toString().padStart(4, '0')}-$suffix"
    }
}
