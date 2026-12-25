// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.tasks

import gtd.core.effectiveDay
import gtd.data.Database
import gtd.sync.Account
import gtd.sync.Problem
import gtd.sync.SyncException
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toKotlinLocalDateTime
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

// What the list of tasks and the files of the days have in common.

private val json = Json { ignoreUnknownKeys = true }

/** What tells the account for which the person accepted to share, without its password. */
internal fun placeOf(account: Account) = "${account.user} ${account.url}"

/** What went wrong with [work], or null if nothing. */
internal fun trying(work: () -> Unit): Problem? = try {
    work()
    null
} catch (e: SyncException) {
    e.problem
}

internal fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray())
    .take(12).joinToString("") { "%02x".format(it) }

/** The day of the person in which [moment] is. */
internal fun Database.dayOf(moment: Instant, zone: ZoneId): LocalDate =
    effectiveDay(moment.atZone(zone).toLocalDateTime().toKotlinLocalDateTime(), snapshot.settings.changeHour)

internal fun Database.today(zone: ZoneId): LocalDate = dayOf(Instant.ofEpochMilli(now()), zone)

/** What this phone remembers under [key]. What cannot be understood is as good as nothing. */
internal inline fun <reified T> Database.remembered(key: String): T? = local(key)?.let {
    try {
        json.decodeFromString<T>(it)
    } catch (_: SerializationException) {
        null
    }
}

internal inline fun <reified T> Database.remember(key: String, state: T?) {
    setLocal(key, state?.let { json.encodeToString(it) })
}
