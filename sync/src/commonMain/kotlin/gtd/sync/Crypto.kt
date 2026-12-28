// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

/** The file cannot be opened: it is cut short, altered or encrypted with another key. */
class DamagedFileException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** What the protocol needs from cryptography. The only implementation uses the age format. */
interface Crypto {
    /** A new secret key, in text. */
    fun newKey(): String

    /** Encrypts [key] with a password. Slow on purpose. */
    fun lockKey(key: String, password: String): ByteArray

    /** The key, or null if the password is not the right one. Throws [DamagedFileException]. */
    fun unlockKey(locked: ByteArray, password: String): String?

    /** Compresses and encrypts lines of text. */
    fun seal(key: String, lines: Sequence<String>): ByteArray

    /** Opens what [seal] made. Everything is authenticated before the first line is returned. */
    fun open(key: String, sealed: ByteArray): Sequence<String>

    /** What is enough to encrypt for whoever has [key], and opens nothing. */
    fun publicHalf(key: String): String

    /** The same as [seal], for whoever has the key of [publicHalf]. */
    fun sealFor(publicHalf: String, lines: Sequence<String>): ByteArray

    /** The same as [seal] and [open], but with a password instead of a key. */
    fun sealWithPassword(password: String, lines: Sequence<String>): ByteArray

    /** Null if the password is not the right one. */
    fun openWithPassword(password: String, sealed: ByteArray): Sequence<String>?

    fun sha256(bytes: ByteArray): String

    /** Six random lowercase letters or digits, to tell files apart. */
    fun randomSuffix(): String
}
