package org.avitrack.app.domain.engine

import org.avitrack.app.domain.model.AlertSeverity
import org.avitrack.app.domain.model.AlertType
import org.avitrack.app.domain.model.Barn
import org.avitrack.app.domain.model.DailyLog
import org.avitrack.app.domain.model.DailyMetrics
import org.avitrack.app.domain.model.EarlyAlert
import org.avitrack.app.domain.model.IntakeTargets
import kotlin.math.abs
import kotlin.math.round

object ZootechnicalEngine {
    private const val DAYS_PER_WEEK = 7
    private const val MAX_MORTALITY_PERCENTAGE = 0.02
    private const val SUSTAINED_MORTALITY_DAYS = 3
    private const val GRAMS_PER_KILOGRAM = 1_000.0
    private const val CUBIC_CENTIMETERS_PER_CUBIC_METER = 1_000_000.0
    private const val PERCENT_MULTIPLIER = 100.0
    private const val FIRST_INTAKE_WEEK = 1
    private const val LAST_INTAKE_WEEK = 99
    private const val LAST_PEAK_INTAKE_WEEK = 51
    private const val PEAK_FEED_TARGET = 118.0
    private const val LATE_FEED_TARGET = 119.0
    private const val MIN_FEED_FACTOR = 0.90
    private const val MAX_FEED_FACTOR = 1.10
    private const val MIN_WATER_FACTOR = 1.80
    private const val MAX_WATER_FACTOR = 2.20
    private const val TENTHS_SCALE = 10.0

    private val feedTargetsByWeek = intArrayOf(
        11, 17, 22, 28, 35, 41, 47, 51, 55, 58,
        60, 64, 65, 68, 70, 71, 72, 75, 81, 93,
        95, 98, 100, 103, 105, 108, 110, 113, 116, 118,
    )

    fun flockAgeWeeksAt(barn: Barn, epochDay: Int): Int {
        val daysSincePlacement = (epochDay.toLong() - barn.placementEpochDay).coerceAtLeast(0)
        val ageWeeks = barn.placementAgeWeeks + daysSincePlacement / DAYS_PER_WEEK
        return ageWeeks.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun standardIntakeTargetsForWeek(ageWeeks: Int): IntakeTargets {
        val week = ageWeeks.coerceIn(FIRST_INTAKE_WEEK, LAST_INTAKE_WEEK)
        val target = when {
            week <= feedTargetsByWeek.size -> feedTargetsByWeek[week - FIRST_INTAKE_WEEK].toDouble()
            week <= LAST_PEAK_INTAKE_WEEK -> PEAK_FEED_TARGET
            else -> LATE_FEED_TARGET
        }
        return IntakeTargets(
            targetFeedGramsPerBird = target,
            minFeedGramsPerBird = roundToTenths(target * MIN_FEED_FACTOR),
            maxFeedGramsPerBird = roundToTenths(target * MAX_FEED_FACTOR),
            minWaterCm3PerBird = roundToTenths(target * MIN_WATER_FACTOR),
            maxWaterCm3PerBird = roundToTenths(target * MAX_WATER_FACTOR),
        )
    }

    private fun roundToTenths(value: Double): Double = round(value * TENTHS_SCALE) / TENTHS_SCALE

    /** Uses one log per farm-local date for the barn, through the desired cutoff date. */
    fun calculateAliveBirds(barn: Barn, logs: Iterable<DailyLog>): Int {
        val loggedDays = mutableSetOf<Int>()
        var aliveBirds = barn.initialBirdCount
        for (log in logs) {
            if (log.barnId != barn.id) continue
            require(loggedDays.add(log.epochDay)) { "Duplicate daily log for the barn." }
            require(log.mortalityCount <= aliveBirds) { "Cumulative mortality exceeds the initial flock." }
            aliveBirds -= log.mortalityCount
        }
        return aliveBirds
    }

    /** Uses the barn's earlier records from [history] and [log] as the entry for its date. */
    fun calculateDailyMetrics(
        barn: Barn,
        log: DailyLog,
        history: Iterable<DailyLog> = emptyList(),
    ): DailyMetrics {
        require(log.barnId == barn.id)
        val previousLogs = previousLogsFor(log, history)
        val previousLog = previousLogs.maxByOrNull { it.epochDay }
        return calculateMetrics(barn, log, calculateAliveBirds(barn, previousLogs + log), previousLog)
    }

    /**
     * Uses the barn's history from the start of the flock.
     * Sustained mortality is critical. All other alerts are warnings.
     */
    fun evaluateAlerts(
        barn: Barn,
        log: DailyLog,
        history: Iterable<DailyLog> = emptyList(),
    ): List<EarlyAlert> {
        require(log.barnId == barn.id)
        val previousLogs = previousLogsFor(log, history)
        val previousLog = previousLogs.maxByOrNull { it.epochDay }
        val aliveBirds = calculateAliveBirds(barn, previousLogs + log)
        val targets = standardIntakeTargetsForWeek(flockAgeWeeksAt(barn, log.epochDay))
        return buildList {
            fun addAlert(type: AlertType, severity: AlertSeverity = AlertSeverity.WARNING) {
                add(EarlyAlert(log.barnId, log.epochDay, type, severity))
            }

            if (minOf(log.analogTempMin, log.digitalTempMin) < barn.comfortTempMin) {
                addAlert(AlertType.LOW_TEMPERATURE)
            }
            if (maxOf(log.analogTempMax, log.digitalTempMax) > barn.comfortTempMax) {
                addAlert(AlertType.HIGH_TEMPERATURE)
            }
            if (exceedsSensorDrift(log.analogTempMin, log.digitalTempMin, barn.sensorDeviationMax) ||
                exceedsSensorDrift(log.analogTempMax, log.digitalTempMax, barn.sensorDeviationMax)
            ) {
                addAlert(AlertType.SENSOR_DRIFT)
            }
            if (hasSustainedMortality(log, aliveBirds, previousLogs)) {
                addAlert(AlertType.SUSTAINED_MORTALITY, AlertSeverity.CRITICAL)
            }
            if (aliveBirds > 0) {
                // Compare in input units so conversion roundoff does not trigger alerts at the limits.
                val minFeedKg = targets.minFeedGramsPerBird * aliveBirds / GRAMS_PER_KILOGRAM
                val maxFeedKg = targets.maxFeedGramsPerBird * aliveBirds / GRAMS_PER_KILOGRAM
                when {
                    log.feedKg < minFeedKg -> addAlert(AlertType.LOW_FEED_INTAKE)
                    log.feedKg > maxFeedKg -> addAlert(AlertType.HIGH_FEED_INTAKE)
                }
                if (previousLog != null && dailyWaterM3(log, previousLog) != null) {
                    val daysElapsed = daysBetween(log, previousLog)
                    val volumeFactor = aliveBirds * daysElapsed / CUBIC_CENTIMETERS_PER_CUBIC_METER
                    val minReading = previousLog.waterM3 + targets.minWaterCm3PerBird * volumeFactor
                    val maxReading = previousLog.waterM3 + targets.maxWaterCm3PerBird * volumeFactor
                    when {
                        log.waterM3 < minReading -> addAlert(AlertType.LOW_WATER_INTAKE)
                        log.waterM3 > maxReading -> addAlert(AlertType.HIGH_WATER_INTAKE)
                    }
                }
            }
        }
    }

    private fun previousLogsFor(log: DailyLog, history: Iterable<DailyLog>): List<DailyLog> =
        history.filter { it.barnId == log.barnId && it.epochDay < log.epochDay }

    private fun exceedsSensorDrift(analog: Double, digital: Double, limit: Double): Boolean =
        maxOf(analog, digital) > minOf(analog, digital) + limit

    private fun daysBetween(log: DailyLog, previousLog: DailyLog): Double =
        (log.epochDay.toLong() - previousLog.epochDay).coerceAtLeast(1).toDouble()

    private fun dailyWaterM3(log: DailyLog, previousLog: DailyLog): Double? {
        val volume = log.waterM3 - previousLog.waterM3
        return volume.takeIf { it.isFinite() && it >= 0.0 }?.div(daysBetween(log, previousLog))
    }

    private fun calculateMetrics(barn: Barn, log: DailyLog, aliveBirds: Int, previousLog: DailyLog?): DailyMetrics {
        val denominator = aliveBirds.takeIf { it > 0 }
        val ageWeeks = flockAgeWeeksAt(barn, log.epochDay)
        return DailyMetrics(
            aliveBirds = aliveBirds,
            mortalityPercentage = denominator?.let { log.mortalityCount * PERCENT_MULTIPLIER / it },
            feedGramsPerBird = denominator?.let { log.feedKg * GRAMS_PER_KILOGRAM / it },
            waterCubicCentimetersPerBird = denominator?.let {
                previousLog?.let { previous -> dailyWaterM3(log, previous) }
                    ?.times(CUBIC_CENTIMETERS_PER_CUBIC_METER)?.div(it)
            },
            sensorDriftCelsius = maxOf(
                abs(log.digitalTempMin - log.analogTempMin),
                abs(log.digitalTempMax - log.analogTempMax),
            ),
            flockAgeWeeks = ageWeeks,
            intakeTargets = standardIntakeTargetsForWeek(ageWeeks),
        )
    }

    private fun hasSustainedMortality(
        log: DailyLog,
        aliveBirds: Int,
        previousLogs: List<DailyLog>,
    ): Boolean {
        val previousLogsByDay = previousLogs.associateBy { it.epochDay.toLong() }
        var closingBirdCount = aliveBirds
        for (daysAgo in 0 until SUSTAINED_MORTALITY_DAYS) {
            val dayLog = if (daysAgo == 0) {
                log
            } else {
                previousLogsByDay[log.epochDay.toLong() - daysAgo] ?: return false
            }
            // Notes are free text, so any nonblank entry is treated as an explanation.
            if (dayLog.notes.isNotBlank()) return false
            if (dayLog.mortalityCount * PERCENT_MULTIPLIER <= closingBirdCount * MAX_MORTALITY_PERCENTAGE) {
                return false
            }
            closingBirdCount += dayLog.mortalityCount
        }
        return true
    }
}
