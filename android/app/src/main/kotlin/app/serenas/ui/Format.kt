package app.serenas.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import app.serenas.R
import app.serenas.core.Kind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun formatDuration(context: Context, ms: Long): String {
    if (ms in 1 until 60_000) return context.getString(R.string.duration_s, (ms / 1000).toInt())
    val minutes = (ms / 60_000).toInt()
    return if (minutes < 60) context.getString(R.string.duration_m, minutes)
    else context.getString(R.string.duration_hm, minutes / 60, minutes % 60)
}

@Composable
fun duration(ms: Long): String = formatDuration(LocalContext.current, ms)

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
private val dateTimeFormat = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.forLanguageTag("uk"))
private val dayMonthFormat = DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("uk"))
private val monthFormat = DateTimeFormatter.ofPattern("LLLL", Locale.forLanguageTag("uk"))
private val weekdayFormat = DateTimeFormatter.ofPattern("EEEE", Locale.forLanguageTag("uk"))
private val longDateFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.forLanguageTag("uk"))

fun formatTime(ms: Long): String = timeFormat.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
fun formatDateTime(ms: Long): String = dateTimeFormat.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
fun formatDayMonth(date: LocalDate): String = dayMonthFormat.format(date)
fun formatMonth(month: java.time.YearMonth): String = monthFormat.format(month).replaceFirstChar { it.titlecase() }
private val shortDayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("uk"))
fun formatWeekRange(monday: LocalDate): String = shortDayMonth.format(monday) + " – " + shortDayMonth.format(monday.plusDays(6))
fun formatWeekday(date: LocalDate): String = weekdayFormat.format(date)
fun formatLongDate(date: LocalDate): String = longDateFormat.format(date).replaceFirstChar { it.titlecase() }

fun kindLabel(kind: Kind): Int = when (kind) {
    Kind.SLEEP -> R.string.kind_sleep
    Kind.PHONE -> R.string.kind_phone
    Kind.CALL -> R.string.kind_call
    Kind.WORKOUT -> R.string.kind_workout
    Kind.AUDIO -> R.string.kind_audio
    Kind.DEVICE_OFF -> R.string.kind_just_lived // D72: shown as "no screen"
    Kind.JUST_LIVED -> R.string.kind_just_lived
    Kind.UNKNOWN -> R.string.kind_unknown
}

/** Lived categories in display order (D42). */
val LIVED_KINDS = listOf(Kind.JUST_LIVED, Kind.CALL, Kind.WORKOUT, Kind.AUDIO)

/**
 * D72: the app shows "phone off" as "no screen": to a person both are time without a screen.
 * Core keeps them apart (data, debugging); the UI folds them together here.
 */
fun shownKind(kind: Kind): Kind = if (kind == Kind.DEVICE_OFF) Kind.JUST_LIVED else kind

/** Time per kind as the UI shows it (see [shownKind]). */
fun Map<Kind, Long>.shownMs(kind: Kind): Long = entries.filter { shownKind(it.key) == kind }.sumOf { it.value }
