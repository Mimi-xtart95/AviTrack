package org.avitrack.app.domain

import org.avitrack.app.domain.time.epochDayToUtcMillis
import org.avitrack.app.domain.time.formatEpochDay
import org.avitrack.app.domain.time.utcMillisToEpochDay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class EpochDayTest {
    @Test
    fun calendarSelectionRoundTripsThroughUtcMidnight() {
        val dates = listOf("1969-12-31", "1970-01-01", "2024-02-29", "2026-03-29", "2026-10-25")
        for (date in dates) {
            val utcMidnight = Instant.parse("${date}T00:00:00Z").toEpochMilliseconds()
            val day = utcMillisToEpochDay(utcMidnight)
            assertEquals(date, formatEpochDay(day))
            assertEquals(utcMidnight, epochDayToUtcMillis(day))
        }
    }
}
