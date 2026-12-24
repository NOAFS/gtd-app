// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.sync

import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A folder that is being connected: from opening the browser until the password that encrypts is
 * entered. Meanwhile the person goes to other apps and the system may close this one, so every
 * step is kept in [secrets] and one goes on where it was. Calls block, except [isWaiting] and [account].
 */
class Connection(private val secrets: SecretStore, private val now: () -> Long = System::currentTimeMillis) {
    @Serializable
    private data class Kept(val since: Long, val login: NextcloudLogin.State? = null, val account: Account? = null)

    @Volatile
    private var kept: Kept? = null
        set(value) {
            field = value
            try {
                secrets.save(value?.let(json::encodeToString))
            } catch (_: Exception) {
                // It only matters if the app is closed before finishing. Then one begins again.
            }
        }

    init {
        kept = try {
            secrets.load()?.let { json.decodeFromString<Kept>(it) }?.takeIf { it.account != null || it.login?.granted != null || !isOld(it) }
        } catch (_: UnreadableSecrets) {
            null
        } catch (_: SerializationException) {
            null
        }
    }

    private fun isOld(kept: Kept) = now() - kept.since !in 0..LOGIN_LASTS

    /** Whether it depends on what the person does in the browser. */
    val isWaiting: Boolean get() = kept.let { it != null && it.account == null }

    /** Where the data will be, once the server has accepted. */
    val account: Account? get() = kept?.account

    val browserUrl: String? get() = kept?.takeIf { it.account == null }?.login?.browserUrl

    /** Begins with Nextcloud's page, whose address is then in [browserUrl]. */
    fun begin(login: NextcloudLogin) {
        kept = Kept(now(), login = login.state)
    }

    /** With the user and the password of the server, without a browser. */
    fun begin(account: Account) {
        kept = Kept(now(), account = account)
    }

    /**
     * Asks once whether the person has accepted. Returns the account, or null if not yet. If they
     * take too long the server forgets it, and [isWaiting] is no longer true.
     */
    fun ask(folder: String): Account? {
        val before = kept ?: return null
        before.account?.let { return it }
        val login = NextcloudLogin(before.login ?: return null)
        val isAccepted = login.poll()
        // It was cancelled while the server answered.
        if (kept !== before) return null
        if (!isAccepted) {
            if (isOld(before)) kept = null
            return null
        }
        // First of all, because the server does not give it twice.
        val granted = before.copy(login = login.state)
        if (before.login.granted == null) kept = granted
        val account = login.finish(folder) ?: return null
        if (kept != granted) return null
        kept = granted.copy(login = null, account = account)
        return account
    }

    /** Another folder of the same account. */
    fun choose(folder: String) {
        val before = kept ?: return
        kept = before.copy(account = before.account?.copy(folder = segments(folder).joinToString("/")))
    }

    /** It is connected, or the person does not want to. */
    fun end() {
        kept = null
    }

    private companion object {
        /** What Nextcloud waits for. */
        const val LOGIN_LASTS = 20 * 60 * 1000L
        val json = Json { ignoreUnknownKeys = true }
    }
}
