package hu.filctoll.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Format {
    private val hu: Locale = Locale.forLanguageTag("hu-HU")
    private val dayFormat = DateTimeFormatter.ofPattern("MMM d. (EEE)", hu)
    private val dateFormat = DateTimeFormatter.ofPattern("yyyy. MMM d.", hu)
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", hu)

    private fun zoned(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())

    fun distance(meters: Float): String =
        if (meters < 1000) "${meters.toInt()} m"
        else String.format(hu, "%.1f km", meters / 1000)

    fun megabytes(bytes: Long): String = String.format(hu, "%.1f MB", bytes / 1_048_576.0)

    fun time(millis: Long): String = timeFormat.format(zoned(millis))

    fun day(millis: Long): String = dayFormat.format(zoned(millis))

    fun date(millis: Long): String = dateFormat.format(zoned(millis))

    fun timeRange(begin: Long, end: Long): String = "${time(begin)}–${time(end)}"

    fun dayAndTime(begin: Long, end: Long): String = "${day(begin)} ${timeRange(begin, end)}"

    fun localDate(millis: Long): LocalDate = zoned(millis).toLocalDate()

    fun startOfDay(date: LocalDate): Long =
        date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
}
