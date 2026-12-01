package org.avitrack.app.domain.time

import kotlin.time.Clock
import kotlin.time.Instant

private const val MILLIS_PER_DAY = 86_400_000L

internal fun formatEpochDay(day: Int): String =
    Instant.fromEpochMilliseconds(day * MILLIS_PER_DAY).toString().substringBefore('T')

internal fun currentEpochDay(): Int = Clock.System.now().toEpochMilliseconds().floorDiv(MILLIS_PER_DAY).toInt()

internal fun parseEpochDay(date: String): Int? {
    val instant = try {
        Instant.parse("${date}T00:00:00Z")
    } catch (_: IllegalArgumentException) {
        return null
    }
    val day = instant.toEpochMilliseconds().floorDiv(MILLIS_PER_DAY).toInt()
    return day.takeIf { formatEpochDay(it) == date }
}
