// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import android.Manifest.permission.READ_CALENDAR
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.provider.CalendarContract
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Instances
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.Composable
import gtd.ui.Appointment
import gtd.ui.CalendarName
import gtd.ui.PhoneCalendar
import gtd.ui.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalTime
import java.time.Instant
import java.time.ZoneId

/** Whatever keeps calendars on the phone, such as DAVx5 for those of Nextcloud. */
class AndroidCalendar(private val context: Context) : PhoneCalendar {
    private val isAllowed get() = context.checkSelfPermission(READ_CALENDAR) == PERMISSION_GRANTED

    @Composable
    override fun rememberPermission(onAnswer: (Boolean) -> Unit): () -> Unit {
        val launcher = rememberLauncherForActivityResult(RequestPermission(), onAnswer)
        return { if (isAllowed) onAnswer(true) else launcher.launch(READ_CALENDAR) }
    }

    override suspend fun calendars(): List<CalendarName> = reading {
        context.contentResolver.query(
            Calendars.CONTENT_URI, arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME),
            "${Calendars.VISIBLE} = 1", null, Calendars.CALENDAR_DISPLAY_NAME,
        )?.use {
            buildList { while (it.moveToNext()) add(CalendarName(it.getString(0), it.getString(1).orEmpty(), it.getString(2).orEmpty())) }
        }.orEmpty()
    }

    override suspend fun appointments(day: LocalDate, without: Set<String>): List<Appointment> = reading { read(day, without) }

    private suspend fun <T> reading(work: () -> List<T>): List<T> = withContext(Dispatchers.IO) {
        if (!isAllowed) return@withContext emptyList()
        try {
            work()
        } catch (e: RuntimeException) {
            // Some systems have no calendar at all, and others fail in their own ways.
            Log.w("gtd", "The calendar cannot be read", e)
            emptyList()
        }
    }

    private fun read(day: LocalDate, without: Set<String>): List<Appointment> {
        val zone = ZoneId.systemDefault()
        val date = day.toJavaLocalDate()
        // Those of a whole day are kept in universal time, so look a day around and compare the dates it gives.
        val begin = date.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()
        val uri = Instances.CONTENT_URI.buildUpon().let {
            ContentUris.appendId(it, begin)
            ContentUris.appendId(it, end)
            it.build()
        }
        val julian = date.toEpochDay() + JULIAN_DAY_OF_1970
        return context.contentResolver.query(
            uri, arrayOf(Instances.TITLE, Instances.ALL_DAY, Instances.BEGIN, Instances.END, Instances.CALENDAR_ID),
            "${Instances.VISIBLE} = 1 AND ${Instances.START_DAY} <= ? AND ${Instances.END_DAY} >= ? " +
                "AND ifnull(${Instances.STATUS}, 1) != ${Instances.STATUS_CANCELED} " +
                "AND ifnull(${Instances.SELF_ATTENDEE_STATUS}, 0) != ${Attendees.ATTENDEE_STATUS_DECLINED}",
            arrayOf("$julian", "$julian"), Instances.BEGIN,
        )?.use {
            buildList {
                while (it.moveToNext()) {
                    if (it.getString(4) in without) continue
                    fun time(column: Int) = Instant.ofEpochMilli(it.getLong(column)).atZone(zone)
                        .takeIf { time -> it.getInt(1) == 0 && time.toLocalDate() == date }?.toLocalTime()?.toKotlinLocalTime()
                    val name = it.getString(0)?.trim().orEmpty().ifEmpty { t("Cita sin nombre", "Appointment without a name") }
                    add(Appointment(name, time(2), time(3)))
                }
            }
        }.orEmpty()
    }

    override fun open(day: LocalDate) {
        val noon = day.toJavaLocalDate().atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val uri = ContentUris.withAppendedId(CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build(), noon)
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            // The calendars can be there without an app that shows them.
        }
    }

    private companion object {
        const val JULIAN_DAY_OF_1970 = 2_440_588
    }
}
