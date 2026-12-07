package org.avitrack.app.domain.time

import kotlin.time.Clock
import kotlin.time.Instant

private const val MILLIS_PER_DAY = 86_400_000L

internal fun epochDayToUtcMillis(day: Int): Long = day * MILLIS_PER_DAY

internal fun utcMillisToEpochDay(millis: Long): Int = millis.floorDiv(MILLIS_PER_DAY).toInt()

internal fun formatEpochDay(day: Int): String =
    Instant.fromEpochMilliseconds(epochDayToUtcMillis(day)).toString().substringBefore('T')

internal fun currentEpochDay(): Int = utcMillisToEpochDay(Clock.System.now().toEpochMilliseconds())

internal fun parseEpochDay(date: String): Int? {
    val instant = try {
        Instant.parse("${date}T00:00:00Z")
    } catch (_: IllegalArgumentException) {
        return null
    }
    val day = utcMillisToEpochDay(instant.toEpochMilliseconds())
    return day.takeIf { formatEpochDay(it) == date }
}
