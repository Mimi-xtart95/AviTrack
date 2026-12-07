package org.avitrack.app.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.accept
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.SerialName
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.avitrack.app.domain.model.Barn
import org.avitrack.app.domain.model.DailyLog
import org.avitrack.app.domain.model.SyncStatus
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

private const val ID_COLUMN = "id"
private const val BARNS = "barns"
private const val DAILY_LOGS = "daily_logs"
private const val DAILY_LOG_CONFLICT_COLUMNS = "barn_id,epoch_day"
private const val PAGE_SIZE = 500
private const val REQUEST_TIMEOUT_MILLIS = 10_000L
private val projectUrlPattern = Regex("https?://[^\\s/@?#]+")

internal class SupabaseRestClient(
    url: String = SupabaseConfig.SUPABASE_URL,
    anonKey: String = SupabaseConfig.SUPABASE_ANON_KEY,
    engineFactory: HttpClientEngineFactory<*>? = null,
) {
    private val projectUrl = url.trim().trimEnd('/').removeSuffix("/rest/v1")
    private val key = anonKey.trim()
    private val client = engineFactory?.let { HttpClient(it, ::configureClient) } ?: HttpClient(::configureClient)

    suspend fun fetchBarns(): List<BarnRow> = fetchRows(BARNS)

    suspend fun fetchLogs(): List<DailyLogRow> = fetchRows(DAILY_LOGS)

    suspend fun insertMissingBarns(rows: List<BarnRow>) {
        for (batch in rows.chunked(PAGE_SIZE)) {
            request("POST", BARNS) { url ->
                client.post(url) {
                    supabaseHeaders()
                    header("Prefer", "resolution=ignore-duplicates,return=minimal")
                    parameter("on_conflict", ID_COLUMN)
                    contentType(ContentType.Application.Json)
                    setBody(batch)
                }.requireSuccess()
            }
        }
    }

    suspend fun upsertBarns(rows: List<BarnRow>) = upsert(BARNS, ID_COLUMN, rows)

    suspend fun upsertLogs(logs: List<DailyLog>) {
        val updatedAt = Clock.System.now().toString()
        upsert(DAILY_LOGS, DAILY_LOG_CONFLICT_COLUMNS, logs.map { DailyLogRow.from(it, updatedAt) })
    }

    fun close() = client.close()

    private suspend inline fun <reified T : RemoteRow> fetchRows(table: String): List<T> {
        val rows = mutableListOf<T>()
        var lastId: String? = null
        while (true) {
            val page = request("GET", table) { url ->
                client.get(url) {
                    supabaseHeaders()
                    accept(ContentType.Application.Json)
                    parameter("order", "id.asc")
                    parameter("limit", PAGE_SIZE)
                    lastId?.let { id ->
                        // PostgREST treats quotes as part of a top-level comparison value.
                        parameter(ID_COLUMN, "gt.$id")
                    }
                }.requireSuccess().readBody<List<T>>()
            }
            if (page.isEmpty()) return rows
            rows.addAll(page)
            val nextId = page.last().id
            check(nextId != lastId) { "Supabase pagination did not advance." }
            lastId = nextId
        }
    }

    private suspend inline fun <reified T : RemoteRow> upsert(table: String, conflictColumns: String, rows: List<T>) {
        for (batch in rows.chunked(PAGE_SIZE)) {
            request("POST", table) { url ->
                val response = client.post(url) {
                    supabaseHeaders()
                    accept(ContentType.Application.Json)
                    header("Prefer", "resolution=merge-duplicates,return=representation")
                    parameter("on_conflict", conflictColumns)
                    parameter("select", ID_COLUMN)
                    contentType(ContentType.Application.Json)
                    setBody(batch)
                }.requireSuccess()
                val savedIds = response.readBody<List<SavedRow>>().map { it.id }
                check(savedIds.size == batch.size && savedIds.toSet() == batch.map { it.id }.toSet()) {
                    "HTTP ${response.status.value}: expected ${batch.size} submitted rows to be returned, " +
                        "but the returned rows did not match."
                }
            }
        }
    }

    @Serializable
    private data class SavedRow(val id: String)

    private fun HttpRequestBuilder.supabaseHeaders() {
        header("apikey", key)
        if (key.startsWith("eyJ")) bearerAuth(key)
    }

    private suspend inline fun <T> request(method: String, table: String, send: (String) -> T): T = try {
        check(projectUrlPattern.matches(projectUrl)) { "Set SUPABASE_URL to the Supabase project URL." }
        check(key.isNotBlank()) { "Set SUPABASE_ANON_KEY to the project's publishable or legacy anon key." }
        send("$projectUrl/rest/v1/$table")
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        val message = failure.message ?: failure.toString()
        val diagnostic = if (key.isEmpty()) message else message.replace(key, "[redacted]")
        throw IllegalStateException("Supabase $method /rest/v1/$table: $diagnostic", failure)
    }

    private suspend fun HttpResponse.requireSuccess(): HttpResponse {
        if (status.isSuccess()) return this
        val errorBody = try {
            bodyAsText()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            "Could not read the error response: ${failure.message ?: failure}"
        }
        error("HTTP ${status.value} ${status.description}: $errorBody")
    }

    private suspend inline fun <reified T> HttpResponse.readBody(): T = try {
        body<T>()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        throw IllegalStateException("HTTP ${status.value}: ${failure.message ?: failure}", failure)
    }

    private fun configureClient(config: HttpClientConfig<*>) = with(config) {
        expectSuccess = false
        followRedirects = false
        install(HttpTimeout) { requestTimeoutMillis = REQUEST_TIMEOUT_MILLIS }
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
    }
}

internal interface RemoteRow {
    val id: String
}

@Serializable
@OptIn(ExperimentalSerializationApi::class)
internal data class BarnRow(
    @SerialName("id") override val id: String,
    @SerialName("name") val name: String,
    @SerialName("breed") val breed: String,
    @SerialName("initial_bird_count") val initialBirdCount: Int,
    @SerialName("created_at") val createdAt: String? = null,
    @EncodeDefault @SerialName("placement_epoch_day")
    val placementEpochDay: Int = Barn.UNKNOWN_PLACEMENT_EPOCH_DAY,
    @EncodeDefault @SerialName("placement_age_weeks") val placementAgeWeeks: Int = 18,
    @EncodeDefault @SerialName("comfort_temp_min") val comfortTempMin: Double = 18.0,
    @EncodeDefault @SerialName("comfort_temp_max") val comfortTempMax: Double = 28.0,
    @EncodeDefault @SerialName("sensor_deviation_max") val sensorDeviationMax: Double = 2.0,
) : RemoteRow {
    fun toBarn(): Barn = Barn(
        id, name, initialBirdCount, placementEpochDay, placementAgeWeeks, comfortTempMin, comfortTempMax,
        sensorDeviationMax,
    )

    companion object {
        fun from(barn: Barn, breed: String): BarnRow = BarnRow(
            id = barn.id,
            name = barn.name,
            breed = breed,
            initialBirdCount = barn.initialBirdCount,
            placementEpochDay = barn.placementEpochDay,
            placementAgeWeeks = barn.placementAgeWeeks,
            comfortTempMin = barn.comfortTempMin,
            comfortTempMax = barn.comfortTempMax,
            sensorDeviationMax = barn.sensorDeviationMax,
        )
    }
}

@Serializable
internal data class DailyLogRow(
    @SerialName("id") override val id: String,
    @SerialName("barn_id") val barnId: String,
    @SerialName("epoch_day") val epochDay: Int,
    @SerialName("analog_temp_min") val analogTempMin: Double,
    @SerialName("analog_temp_max") val analogTempMax: Double,
    @SerialName("digital_temp_min") val digitalTempMin: Double,
    @SerialName("digital_temp_max") val digitalTempMax: Double,
    @SerialName("relative_humidity_avg") val relativeHumidityAvg: Double,
    @SerialName("mortality_count") val mortalityCount: Int,
    @SerialName("feed_kg") val feedKg: Double,
    @SerialName("water_m3") val waterM3: Double,
    @SerialName("litter_percentage") val litterPercentage: Int,
    @SerialName("notes") val notes: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
) : RemoteRow {
    fun toLog(): DailyLog = DailyLog(
        barnId, epochDay, analogTempMin, analogTempMax, digitalTempMin, digitalTempMax,
        relativeHumidityAvg, mortalityCount, feedKg, waterM3, litterPercentage, notes.orEmpty(),
        SyncStatus.SYNCED,
    )

    companion object {
        fun from(log: DailyLog, updatedAt: String): DailyLogRow = DailyLogRow(
            "${log.barnId}_${log.epochDay}", log.barnId, log.epochDay, log.analogTempMin, log.analogTempMax,
            log.digitalTempMin, log.digitalTempMax, log.relativeHumidityAvg, log.mortalityCount,
            log.feedKg, log.waterM3, log.litterPercentage, log.notes, updatedAt,
        )
    }
}
