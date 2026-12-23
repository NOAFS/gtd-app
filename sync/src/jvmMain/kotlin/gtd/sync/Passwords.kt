// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import java.security.SecureRandom

/**
 * Whoever manages the server can try passwords for as long as they like, so a short one does not
 * protect. The app suggests one made of words, easy to copy onto paper.
 */
object Passwords {
    const val MIN_LENGTH = 12
    private const val WORDS = 6

    /** Six words out of 2048: 66 bits, on top of the cost of testing each one. */
    fun suggest(language: String = "es"): String {
        val words = words(if (language == "es") "es" else "en")
        val random = SecureRandom()
        return List(WORDS) { words[random.nextInt(words.size)] }.joinToString(" ")
    }

    fun isAcceptable(password: String): Boolean {
        val clean = password.trim()
        return clean.length >= MIN_LENGTH && clean.toSet().size >= 6
    }

    private fun words(language: String): List<String> =
        Passwords::class.java.getResourceAsStream("/gtd/sync/words-$language.txt")!!
            .bufferedReader().use { it.readLines() }
}
