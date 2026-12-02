package org.avitrack.app.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.avitrack.app.data.remote.SupabaseConfig
import org.avitrack.app.domain.engine.ZootechnicalEngine
import org.avitrack.app.domain.model.AlertSeverity
import org.avitrack.app.domain.model.AlertType
import org.avitrack.app.domain.model.Barn
import org.avitrack.app.domain.model.DailyLog
import org.avitrack.app.domain.model.DailyMetrics
import org.avitrack.app.domain.model.EarlyAlert
import org.avitrack.app.domain.model.SyncStatus
import org.avitrack.app.i18n.LocalStrings
import org.avitrack.app.ui.theme.AviTrackCard
import org.avitrack.app.ui.theme.AviTrackPrimaryButton
import org.avitrack.app.ui.theme.AviTrackSecondaryButton
import org.avitrack.app.ui.theme.AviTrackStatusBadge
import org.avitrack.app.ui.theme.AviTrackTextField
import org.avitrack.app.ui.theme.LocalAviTrackColors
import kotlin.math.nextDown
import kotlin.math.nextUp
import kotlin.math.round
import kotlin.time.Clock
import kotlin.time.Instant

private const val MILLIS_PER_DAY = 86_400_000L
private const val MAX_LITTER_PERCENTAGE = 100
private const val LITTER_PERCENTAGE_STEP = 10
private const val WATER_METER_DECIMAL_SCALE = 100.0
private const val WATER_PREVIEW_ROUNDING_TOLERANCE = 1e-6
private const val DISPLAY_SCALE = 10.0
private const val ALERT_DISPLAY_SCALE = 1_000.0
private const val MORTALITY_DISPLAY_SCALE = 1_000_000.0
private val FORM_SPACING = 12.dp
private val FORM_PADDING = 20.dp
private val FORM_MAX_WIDTH = 800.dp
private val TWO_FIELD_COLUMNS_WIDTH = 540.dp
private val WarningDialogShape = RoundedCornerShape(16.dp)
private val WARNING_BORDER_WIDTH = 1.dp
private val WARNING_CONTENT_MAX_HEIGHT = 360.dp

private enum class Reading {
    ANALOG_MIN, ANALOG_MAX, DIGITAL_MIN, DIGITAL_MAX, HUMIDITY, MORTALITY, FEED, WATER,
}

@Composable
fun BarnModeScreen(
    barn: Barn,
    logs: List<DailyLog>,
    onBack: () -> Unit,
    onSubmit: suspend (DailyLog) -> Boolean,
    readSavedLogs: (() -> List<DailyLog>)? = null,
) {
    val strings = LocalStrings.current
    val colors = LocalAviTrackColors.current
    val scope = rememberCoroutineScope()
    val latestLogs by rememberUpdatedState(logs)
    var selectedDay by remember(barn.id) {
        // Start with today's UTC date. The operator can select the farm's local date.
        mutableIntStateOf(currentEpochDay())
    }
    var showDatePicker by remember { mutableStateOf(false) }
    var lastSubmissionDay by remember(barn.id) { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }
    var postSaveAlerts by remember(barn.id) { mutableStateOf<PostSaveAlerts?>(null) }
    var confirmedReport by remember(barn.id) { mutableStateOf<DailyLog?>(null) }
    val existingLog = logs.find { it.barnId == barn.id && it.epochDay == selectedDay }
    var originalWaterReading by remember(barn.id, selectedDay) { mutableStateOf(existingLog?.waterM3) }
    var readings by remember(barn.id, selectedDay) { mutableStateOf(existingLog.toReadings()) }
    var litter by remember(barn.id, selectedDay) { mutableIntStateOf(existingLog?.litterPercentage ?: 0) }
    var notes by remember(barn.id, selectedDay) { mutableStateOf(existingLog?.notes.orEmpty()) }
    var invalidReadings by remember(barn.id, selectedDay) { mutableStateOf(false) }
    var saveRejected by remember(barn.id, selectedDay) { mutableStateOf(false) }
    val lastSubmission = logs.find { it.barnId == barn.id && it.epochDay == lastSubmissionDay }
        ?: logs.filter { it.barnId == barn.id }.maxByOrNull { it.epochDay }
    val currentAliveBirds = remember(barn, logs, selectedDay) {
        ZootechnicalEngine.calculateAliveBirds(barn, logs.filter { it.epochDay < selectedDay })
    }
    val ageWeeks = ZootechnicalEngine.flockAgeWeeksAt(barn, selectedDay)
    val targets = ZootechnicalEngine.standardIntakeTargetsForWeek(ageWeeks)
    val previousWaterReading = remember(barn.id, logs, selectedDay) {
        logs.asSequence()
            .filter { it.barnId == barn.id && it.epochDay < selectedDay }
            .maxByOrNull { it.epochDay }?.waterM3
    }
    // Preserve the stored precision when the prefilled reading is submitted unchanged.
    val waterReading = originalWaterReading ?: readings.reading(Reading.WATER)
    val waterReadingDecreased = previousWaterReading != null &&
        waterReading != null && waterReading < previousWaterReading
    val intakePreview = remember(barn, logs, selectedDay, readings, waterReading, currentAliveBirds) {
        // Daily metrics can estimate either intake while the rest of the form is incomplete.
        val draft = readings.toLog(
            barn.id, selectedDay, litter = 0, notes = "", waterReading = waterReading, allowIncomplete = true,
        )
        if (draft != null && currentAliveBirds - draft.mortalityCount > 0) {
            ZootechnicalEngine.calculateDailyMetrics(barn, draft, logs)
        } else {
            null
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(FORM_PADDING),
        verticalArrangement = Arrangement.spacedBy(FORM_SPACING),
    ) {
        AviTrackSecondaryButton(strings.backToBarns, onClick = onBack, enabled = !saving)
        Text(strings.dailyReport, style = MaterialTheme.typography.headlineMedium)
        Text(barn.name, style = MaterialTheme.typography.titleMedium)
        Text(strings.flockAge.replace("{week}", ageWeeks.toString()))
        AviTrackSecondaryButton(
            text = "${strings.date} · ${formatEpochDay(selectedDay)}",
            onClick = { showDatePicker = true },
            enabled = !saving,
        )
        lastSubmission?.let { log ->
            AviTrackStatusBadge(
                text = "${strings.lastSubmission} · ${strings.syncStatusText(log.syncStatus)}",
                color = when (log.syncStatus) {
                    SyncStatus.SYNCED -> colors.dsmTechBlue
                    SyncStatus.PENDING -> colors.ochreAccent
                    SyncStatus.FAILED -> colors.combCrimson
                },
            )
        }
        Column(Modifier.widthIn(max = FORM_MAX_WIDTH).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FORM_SPACING)) {
            ReadingCard(
                title = strings.environment,
                fields = listOf(
                    Reading.ANALOG_MIN to "${strings.analogTempMin} (${strings.celsiusUnit})",
                    Reading.ANALOG_MAX to "${strings.analogTempMax} (${strings.celsiusUnit})",
                    Reading.DIGITAL_MIN to "${strings.digitalTempMin} (${strings.celsiusUnit})",
                    Reading.DIGITAL_MAX to "${strings.digitalTempMax} (${strings.celsiusUnit})",
                    Reading.HUMIDITY to "${strings.relativeHumidityAvg} (${strings.percentUnit})",
                ),
                values = readings,
                enabled = !saving,
                onChange = { field, value -> readings = readings + (field to value) },
            )
            ReadingCard(
                title = strings.dailyInputs,
                fields = listOf(
                    Reading.MORTALITY to "${strings.mortalityCount} (${strings.birdsPerDayUnit})",
                    Reading.FEED to "${strings.feedKg} (${strings.kilogramsPerDayUnit})",
                    Reading.WATER to "${strings.waterM3} (${strings.cubicMetersUnit})",
                ),
                values = readings,
                enabled = !saving,
                onChange = { field, value ->
                    if (field == Reading.WATER) originalWaterReading = null
                    readings = readings + (field to value)
                },
                errorField = Reading.WATER.takeIf { waterReadingDecreased },
            ) { field ->
                when (field) {
                    Reading.FEED -> {
                        val hint = strings.feedIntakeTarget.replace("{target}", targets.targetFeedGramsPerBird.toInt().toString())
                        IntakeEstimate(intakePreview?.feedGramsPerBird, strings.gramsPerBirdUnit, hint) { intake ->
                            outsideIntakeRange(intake, targets.minFeedGramsPerBird, targets.maxFeedGramsPerBird)
                        }
                    }
                    Reading.WATER -> {
                        previousWaterReading?.let { previousReading ->
                            val reading = formatWaterMeterReading(previousReading, strings.decimalSeparator)
                            val readingWithUnit = "$reading ${strings.cubicMetersUnit}"
                            val message = if (waterReadingDecreased) {
                                strings.waterReadingBelowPrevious
                            } else {
                                strings.previousWaterReading
                            }
                            Text(
                                message.replace("{reading}", readingWithUnit),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (waterReadingDecreased) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        IntakeEstimate(
                            intakePreview?.waterCubicCentimetersPerBird,
                            strings.cubicCentimetersPerBirdUnit,
                            strings.waterIntakeTarget.replace(
                                "{range}",
                                "${formatReading(targets.minWaterCm3PerBird, strings.decimalSeparator)}–" +
                                    formatReading(targets.maxWaterCm3PerBird, strings.decimalSeparator),
                            ),
                            showZero = true,
                        ) { intake ->
                            intake < targets.minWaterCm3PerBird - WATER_PREVIEW_ROUNDING_TOLERANCE ||
                                intake > targets.maxWaterCm3PerBird + WATER_PREVIEW_ROUNDING_TOLERANCE
                        }
                    }
                    else -> Unit
                }
            }
            AviTrackCard(Modifier.fillMaxWidth()) {
                Text(strings.litterPercentage, style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(FORM_SPACING)) {
                    for (percentage in 0..MAX_LITTER_PERCENTAGE step LITTER_PERCENTAGE_STEP) {
                        FilterChip(
                            selected = litter == percentage,
                            onClick = { litter = percentage },
                            label = { Text("$percentage${strings.percentUnit}") },
                            enabled = !saving,
                        )
                    }
                }
                AviTrackTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = strings.optionalNotes,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving,
                    singleLine = false,
                )
            }
            if (invalidReadings || saveRejected) {
                Text(
                    if (invalidReadings) strings.requiredReadings else strings.invalidLog,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            AviTrackPrimaryButton(
                text = strings.save,
                modifier = Modifier.fillMaxWidth(),
                enabled = !saving && !waterReadingDecreased,
                onClick = {
                    val log = readings.toLog(barn.id, selectedDay, litter, notes, waterReading, previousWaterReading)
                    invalidReadings = log == null
                    saveRejected = false
                    if (log != null) {
                        saving = true
                        scope.launch {
                            try {
                                if (onSubmit(log)) {
                                    lastSubmissionDay = log.epochDay
                                    readings = emptyMap()
                                    originalWaterReading = null
                                    litter = 0
                                    notes = ""
                                    invalidReadings = false
                                    saveRejected = false

                                    val savedLogs = readSavedLogs?.invoke() ?: latestLogs
                                    postSaveAlerts = findPostSaveAlerts(barn, log, savedLogs)
                                    confirmedReport = log.takeIf { postSaveAlerts == null }
                                } else {
                                    saveRejected = true
                                }
                            } finally {
                                saving = false
                            }
                        }
                    }
                },
            )
        }
    }
    postSaveAlerts?.let { EarlyWarningDialog(barn, it, onDismiss = { postSaveAlerts = null }) }
    confirmedReport?.let { report ->
        val savedLog = (readSavedLogs?.invoke() ?: logs).find { log ->
            log.barnId == report.barnId && log.epochDay == report.epochDay
        }
        ReportSubmittedDialog(barn, savedLog ?: report, onDismiss = { confirmedReport = null })
    }
    if (showDatePicker) {
        var dateInput by remember { mutableStateOf(formatEpochDay(selectedDay)) }
        var invalidDate by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showDatePicker = false },
            title = { Text(strings.date) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(FORM_SPACING)) {
                    AviTrackTextField(
                        value = dateInput,
                        onValueChange = {
                            dateInput = it
                            invalidDate = false
                        },
                        label = strings.dateFormat,
                        modifier = Modifier.fillMaxWidth(),
                        isError = invalidDate,
                    )
                    if (invalidDate) Text(strings.invalidDate, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val parsedDay = parseEpochDay(dateInput.trim())
                    if (parsedDay == null) {
                        invalidDate = true
                    } else {
                        selectedDay = parsedDay
                        showDatePicker = false
                    }
                }) { Text(strings.confirmDate) }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text(strings.cancel) } },
        )
    }
}

@Composable
private fun ReadingCard(
    title: String,
    fields: List<Pair<Reading, String>>,
    values: Map<Reading, String>,
    enabled: Boolean,
    onChange: (Reading, String) -> Unit,
    errorField: Reading? = null,
    supportingContent: (@Composable (Reading) -> Unit)? = null,
) {
    AviTrackCard(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = FORM_SPACING)) {
            val fieldWidth = if (maxWidth >= TWO_FIELD_COLUMNS_WIDTH) (maxWidth - FORM_SPACING) / 2 else maxWidth
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(FORM_SPACING),
                verticalArrangement = Arrangement.spacedBy(FORM_SPACING),
            ) {
                fields.forEach { (field, label) ->
                    val type = if (field == Reading.MORTALITY) KeyboardType.Number else KeyboardType.Decimal
                    Column(Modifier.width(fieldWidth)) {
                        AviTrackTextField(
                            value = values[field].orEmpty(),
                            onValueChange = { input -> onChange(field, input) },
                            label = label,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = enabled,
                            isError = field == errorField,
                            keyboardOptions = KeyboardOptions(keyboardType = type),
                        )
                        supportingContent?.invoke(field)
                    }
                }
            }
        }
    }
}

@Composable
private fun IntakeEstimate(
    value: Double?,
    unit: String,
    target: String,
    showZero: Boolean = false,
    isOutsideTarget: (Double) -> Boolean,
) {
    if (value == null || !value.isFinite() || value < 0.0 || (value == 0.0 && !showZero)) return
    val strings = LocalStrings.current
    val colors = LocalAviTrackColors.current
    val scheme = MaterialTheme.colorScheme
    val warningColor = if (scheme.surface == colors.mahoganySurface) colors.yolkAmber else colors.combCrimson

    Text(
        text = "${strings.estimatedIntake}: ${formatReading(value, strings.decimalSeparator)} $unit\n$target",
        style = MaterialTheme.typography.bodySmall,
        fontFamily = FontFamily.Monospace,
        color = if (isOutsideTarget(value)) warningColor else scheme.onSurfaceVariant,
    )
}

private fun outsideIntakeRange(value: Double, minimum: Double, maximum: Double): Boolean =
    value.nextUp() < minimum || value.nextDown() > maximum

@Composable
private fun ReportSubmittedDialog(barn: Barn, log: DailyLog, onDismiss: () -> Unit) {
    val strings = LocalStrings.current
    val colors = LocalAviTrackColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = WarningDialogShape,
        icon = { Icon(ConfirmationCheckIcon, contentDescription = null, tint = colors.dsmTechBlue) },
        title = { Text(strings.reportSavedTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(FORM_SPACING)) {
                Text("${strings.barn}: ${barn.name}")
                Text("${strings.date}: ${formatEpochDay(log.epochDay)}")
                Text(
                    when (log.syncStatus) {
                        SyncStatus.SYNCED -> if (SupabaseConfig.isConfigured) {
                            strings.reportSavedSyncedBody
                        } else {
                            strings.reportSavedDemoBody
                        }
                        SyncStatus.PENDING -> strings.reportSavedPendingBody
                        SyncStatus.FAILED -> strings.syncFailed
                    },
                )
            }
        },
        confirmButton = { AviTrackPrimaryButton(strings.ok, onClick = onDismiss) },
    )
}

internal val ConfirmationCheckIcon = ImageVector.Builder(
    name = "ConfirmationCheck",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(fill = SolidColor(Color.Black)) {
        moveTo(9f, 16.2f)
        lineTo(4.8f, 12f)
        lineTo(3.4f, 13.4f)
        lineTo(9f, 19f)
        lineTo(21f, 7f)
        lineTo(19.6f, 5.6f)
        close()
    }
}.build()

private data class PostSaveAlerts(val log: DailyLog, val metrics: DailyMetrics, val alerts: List<EarlyAlert>)

private fun findPostSaveAlerts(barn: Barn, submitted: DailyLog, history: List<DailyLog>): PostSaveAlerts? {
    // Mirror the repository's latest-record rule, including the just-saved log before UI state refreshes.
    val barnLogs = history.filter { it.barnId == barn.id && it.epochDay != submitted.epochDay } + submitted
    val latest = barnLogs.maxBy { it.epochDay }
    val alerts = ZootechnicalEngine.evaluateAlerts(barn, latest, barnLogs)
    if (alerts.isEmpty()) return null
    return PostSaveAlerts(
        log = latest,
        metrics = ZootechnicalEngine.calculateDailyMetrics(barn, latest, barnLogs),
        alerts = alerts.sortedByDescending { it.severity == AlertSeverity.CRITICAL },
    )
}

@Composable
private fun EarlyWarningDialog(barn: Barn, result: PostSaveAlerts, onDismiss: () -> Unit) {
    val strings = LocalStrings.current
    val colors = LocalAviTrackColors.current
    val borderColor = if (result.alerts.any { it.severity == AlertSeverity.CRITICAL }) {
        colors.combCrimson
    } else {
        colors.yolkAmber
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.border(WARNING_BORDER_WIDTH, borderColor, WarningDialogShape),
        shape = WarningDialogShape,
        icon = { Icon(EarlyWarningIcon, contentDescription = null, tint = borderColor) },
        title = { Text(strings.earlyWarningDetected) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = WARNING_CONTENT_MAX_HEIGHT).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(FORM_SPACING),
            ) {
                Text(strings.verifyBarnConditions)
                Text(
                    "${strings.date}: ${formatEpochDay(result.log.epochDay)}",
                    style = MaterialTheme.typography.bodySmall,
                )
                result.alerts.forEach { alert ->
                    val copy = strings.alertText(alert.type)
                    val reading = alertReading(barn, alert.type, result)
                    Column {
                        Text(copy.title, style = MaterialTheme.typography.titleSmall)
                        Text(copy.description, style = MaterialTheme.typography.bodyMedium)
                        Text("${strings.detectedValue}: ${reading.detected}")
                        Text("${strings.expectedRange}: ${reading.expected}")
                    }
                }
            }
        },
        confirmButton = { AviTrackPrimaryButton(strings.understood, onClick = onDismiss) },
    )
}

private data class AlertReading(val detected: String, val expected: String)

@Composable
private fun alertReading(barn: Barn, type: AlertType, result: PostSaveAlerts): AlertReading {
    val strings = LocalStrings.current
    val log = result.log
    val metrics = result.metrics
    val targets = metrics.intakeTargets
    fun range(min: Double, max: Double, unit: String): String =
        "${formatReading(min, strings.decimalSeparator, ALERT_DISPLAY_SCALE)}–" +
            formatReading(max, strings.decimalSeparator, ALERT_DISPLAY_SCALE) + " $unit"
    fun reading(value: Double?, unit: String): String {
        if (value == null) return "—"
        return "${formatReading(value, strings.decimalSeparator, ALERT_DISPLAY_SCALE)} $unit"
    }

    return when (type) {
        AlertType.LOW_TEMPERATURE, AlertType.HIGH_TEMPERATURE -> {
            val value = if (type == AlertType.LOW_TEMPERATURE) {
                minOf(log.analogTempMin, log.digitalTempMin)
            } else {
                maxOf(log.analogTempMax, log.digitalTempMax)
            }
            AlertReading(reading(value, strings.celsiusUnit), range(barn.comfortTempMin, barn.comfortTempMax, strings.celsiusUnit))
        }
        AlertType.SENSOR_DRIFT -> AlertReading(
            reading(metrics.sensorDriftCelsius, strings.celsiusUnit),
            "≤ ${reading(barn.sensorDeviationMax, strings.celsiusUnit)}",
        )
        AlertType.SUSTAINED_MORTALITY -> {
            val count = "${log.mortalityCount} ${strings.birdsUnit}"
            val percentage = metrics.mortalityPercentage
            val detected = if (percentage == null) {
                "$count · ${strings.aliveBirds}: ${metrics.aliveBirds}"
            } else {
                val formatted = formatReading(percentage, strings.decimalSeparator, MORTALITY_DISPLAY_SCALE)
                "$formatted ${strings.percentUnit} ($count)"
            }
            AlertReading(detected, strings.mortalityExpectedRange)
        }
        AlertType.LOW_FEED_INTAKE, AlertType.HIGH_FEED_INTAKE -> AlertReading(
            reading(metrics.feedGramsPerBird, strings.gramsPerBirdUnit),
            range(targets.minFeedGramsPerBird, targets.maxFeedGramsPerBird, strings.gramsPerBirdUnit),
        )
        AlertType.LOW_WATER_INTAKE, AlertType.HIGH_WATER_INTAKE -> AlertReading(
            reading(metrics.waterCubicCentimetersPerBird, strings.cubicCentimetersPerBirdUnit),
            range(targets.minWaterCm3PerBird, targets.maxWaterCm3PerBird, strings.cubicCentimetersPerBirdUnit),
        )
        AlertType.LOW_HUMIDITY, AlertType.HIGH_HUMIDITY -> AlertReading(
            reading(log.relativeHumidityAvg, strings.percentUnit),
            "50–75 ${strings.percentUnit}",
        )
    }
}

internal fun formatReading(value: Double, decimalSeparator: String, scale: Double = DISPLAY_SCALE): String =
    (round(value * scale) / scale).toString().removeSuffix(".0").replace(".", decimalSeparator)

internal fun formatWaterMeterReading(value: Double, decimalSeparator: String): String =
    formatReading(value, decimalSeparator, WATER_METER_DECIMAL_SCALE)

private val EarlyWarningIcon = ImageVector.Builder(
    name = "EarlyWarning",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
        moveTo(12f, 2f)
        lineTo(23f, 21f)
        lineTo(1f, 21f)
        close()
        moveTo(11f, 9f)
        lineTo(13f, 9f)
        lineTo(13f, 15f)
        lineTo(11f, 15f)
        close()
        moveTo(11f, 17f)
        lineTo(13f, 17f)
        lineTo(13f, 19f)
        lineTo(11f, 19f)
        close()
    }
}.build()

private fun DailyLog?.toReadings(): Map<Reading, String> {
    if (this == null) return emptyMap()
    return mapOf(
        Reading.ANALOG_MIN to analogTempMin.toString(),
        Reading.ANALOG_MAX to analogTempMax.toString(),
        Reading.DIGITAL_MIN to digitalTempMin.toString(),
        Reading.DIGITAL_MAX to digitalTempMax.toString(),
        Reading.HUMIDITY to relativeHumidityAvg.toString(),
        Reading.MORTALITY to mortalityCount.toString(),
        Reading.FEED to feedKg.toString(),
        Reading.WATER to formatWaterMeterReading(waterM3, "."),
    )
}

private fun Map<Reading, String>.reading(field: Reading): Double? =
    this[field]?.trim()?.replace(',', '.')?.toDoubleOrNull()

private fun Map<Reading, String>.toLog(
    barnId: String,
    day: Int,
    litter: Int,
    notes: String,
    waterReading: Double?,
    previousWaterReading: Double? = null,
    allowIncomplete: Boolean = false,
): DailyLog? {
    fun optionalReading(field: Reading): Double? = reading(field) ?: Double.NaN.takeIf { allowIncomplete }

    val water = waterReading ?: Double.NaN.takeIf { allowIncomplete } ?: return null
    if (water < 0.0 || (previousWaterReading != null && water < previousWaterReading)) return null
    val mortality = (this[Reading.MORTALITY]?.trim()?.toIntOrNull() ?: 0.takeIf { allowIncomplete })
        ?.takeIf { it >= 0 } ?: return null
    return DailyLog(
        barnId = barnId,
        epochDay = day,
        analogTempMin = optionalReading(Reading.ANALOG_MIN) ?: return null,
        analogTempMax = optionalReading(Reading.ANALOG_MAX) ?: return null,
        digitalTempMin = optionalReading(Reading.DIGITAL_MIN) ?: return null,
        digitalTempMax = optionalReading(Reading.DIGITAL_MAX) ?: return null,
        relativeHumidityAvg = optionalReading(Reading.HUMIDITY) ?: return null,
        mortalityCount = mortality,
        feedKg = optionalReading(Reading.FEED) ?: return null,
        waterM3 = water,
        litterPercentage = litter,
        notes = notes.trim(),
    )
}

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
