package org.avitrack.app.data

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.HttpClientEngineBase
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.callContext
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpProtocolVersion
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.util.date.GMTDate
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.avitrack.app.data.remote.BarnRow
import org.avitrack.app.data.remote.DailyLogRow
import org.avitrack.app.data.remote.SupabaseRestClient
import org.avitrack.app.data.repository.OfflineFirstFarmRepository
import org.avitrack.app.data.seed.DemoFarmSeed
import org.avitrack.app.domain.engine.ZootechnicalEngine
import org.avitrack.app.domain.model.DailyLog
import org.avitrack.app.domain.model.SyncStatus
import org.avitrack.app.ui.state.AviTrackViewModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SupabaseSyncTest {
    @Test
    fun fetchBarnsStopsAfterSinglePageAndEmptyPage() = runBlocking {
        val barns = listOf(
            BarnRow("barn-01-north", "North", "Lohmann Brown", 18_000),
            BarnRow("barn-02+south", "South", "Hy-Line Brown", 15_000),
        )
        val backend = TestSupabase(barns = Json.encodeToString(barns))
        val client = backend.client()
        try {
            assertEquals(barns, client.fetchBarns())
            assertEquals(listOf(null, "gt.${barns.last().id}"), backend.pageFilters)
        } finally {
            client.close()
        }
    }

    @Test
    fun fetchLogsContinuesAcrossPagesSmallerThanRequestedLimit() = runBlocking {
        val logs = dailyLogRows(5)
        val backend = TestSupabase(logs = Json.encodeToString(logs), maxRows = 2)
        val client = backend.client()
        try {
            assertEquals(logs, client.fetchLogs())
            assertEquals(listOf(null, "gt.${logs[1].id}", "gt.${logs[3].id}", "gt.${logs[4].id}"), backend.pageFilters)
        } finally {
            client.close()
        }
    }

    @Test
    fun fetchLogsStopsAfterExactPageBoundary() = runBlocking {
        val logs = dailyLogRows(500)
        val backend = TestSupabase(logs = Json.encodeToString(logs))
        val client = backend.client()
        try {
            assertEquals(logs, client.fetchLogs())
            assertEquals(listOf(null, "gt.${logs.last().id}"), backend.pageFilters)
        } finally {
            client.close()
        }
    }

    @Test
    fun onlineSaveStaysPendingUntilReconnectConfirmsWrite() = runBlocking {
        val backend = TestSupabase()
        val repository = backend.repository()
        try {
            val viewModel = AviTrackViewModel(repository)
            val operator = viewModel.staffMembers.first()
            assertTrue(viewModel.loginWithPin(operator, operator.pin))
            val report = nextReport(repository)
            viewModel.selectBarn(report.barnId)

            assertTrue(viewModel.submitDailyLog(report))
            assertEquals(SyncStatus.PENDING, repository.savedReport(report).syncStatus)
            val error = repository.syncPendingLogs().exceptionOrNull()?.message.orEmpty()
            assertTrue(error.contains("HTTP 403"))
            assertTrue(error.contains("daily_logs insert denied"))
            assertEquals(SyncStatus.PENDING, repository.savedReport(report).syncStatus)

            viewModel.setOnline(false)
            val updatedReport = report.copy(mortalityCount = 3)
            val attempts = backend.logPosts
            assertTrue(viewModel.submitDailyLog(updatedReport))
            assertEquals(attempts, backend.logPosts)
            backend.allowWrites = true
            viewModel.setOnline(true)
            viewModel.logout()
            assertEquals(SyncStatus.SYNCED, repository.savedReport(report).syncStatus)
            assertEquals(attempts + 1, backend.logPosts)
            assertEquals(1, backend.barnPosts)

            val newSession = backend.repository()
            try {
                assertTrue(newSession.refreshFromRemote().isSuccess)
                assertEquals(updatedReport.copy(syncStatus = SyncStatus.SYNCED), newSession.savedReport(report))
                val barn = newSession.barns.value.first { it.id == report.barnId }
                assertEquals(
                    barn.initialBirdCount - updatedReport.mortalityCount,
                    ZootechnicalEngine.calculateAliveBirds(barn, newSession.logs.value),
                )
            } finally {
                newSession.close()
            }
        } finally {
            repository.close()
        }
    }

    @Test
    fun successfulHttpResponseWithoutMatchingRowLeavesReportPending() = runBlocking {
        val backend = TestSupabase().apply {
            allowWrites = true
            confirmWrites = false
        }
        val repository = backend.repository()
        try {
            val report = nextReport(repository)
            repository.addDailyLog(report)
            val error = repository.syncPendingLogs().exceptionOrNull()?.message.orEmpty()
            assertTrue(error.contains("HTTP 201"))
            assertEquals(SyncStatus.PENDING, repository.savedReport(report).syncStatus)
        } finally {
            repository.close()
        }
    }

    @Test
    fun missingConfigurationLeavesReportPending() = runBlocking {
        val repository = TestSupabase().repository(anonKey = "")
        try {
            val report = nextReport(repository)
            repository.addDailyLog(report)
            val error = repository.syncPendingLogs().exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("SUPABASE_ANON_KEY"))
            assertEquals(SyncStatus.PENDING, repository.savedReport(report).syncStatus)
        } finally {
            repository.close()
        }
    }

    private fun nextReport(repository: OfflineFirstFarmRepository): DailyLog {
        val latest = repository.logs.value.maxBy { it.epochDay }
        return latest.copy(epochDay = latest.epochDay + 1, mortalityCount = 1, syncStatus = SyncStatus.PENDING)
    }

    private fun dailyLogRows(count: Int): List<DailyLogRow> {
        val baseline = DemoFarmSeed.createDemoDataset().second.first()
        return List(count) { index ->
            DailyLogRow.from(baseline.copy(epochDay = baseline.epochDay + index), "2026-12-04T00:00:00Z")
        }
    }

    private fun OfflineFirstFarmRepository.savedReport(report: DailyLog): DailyLog =
        logs.value.single { it.barnId == report.barnId && it.epochDay == report.epochDay }

    private class TestSupabase(
        private var barns: String = "[]",
        private var logs: String = "[]",
        private val maxRows: Int = Int.MAX_VALUE,
    ) : HttpClientEngineFactory<HttpClientEngineConfig> {
        var allowWrites = false
        var confirmWrites = true
        var barnPosts = 0
        var logPosts = 0
        val pageFilters = mutableListOf<String?>()

        fun repository(anonKey: String = "sb_publishable_test") = OfflineFirstFarmRepository(client(anonKey))

        fun client(anonKey: String = "sb_publishable_test") =
            SupabaseRestClient("https://example.test/rest/v1/", anonKey, this)

        override fun create(block: HttpClientEngineConfig.() -> Unit): HttpClientEngine =
            object : HttpClientEngineBase("supabase-test") {
                override val config = HttpClientEngineConfig().apply(block)
                override val supportedCapabilities = setOf(HttpTimeoutCapability)

                @OptIn(InternalAPI::class)
                override suspend fun execute(data: HttpRequestData): HttpResponseData {
                    assertEquals("sb_publishable_test", data.headers["apikey"])
                    assertNull(data.headers[HttpHeaders.Authorization])
                    val (status, body) = when (data.url.encodedPath) {
                        "/rest/v1/barns" -> respondToBarns(data)
                        "/rest/v1/daily_logs" -> respondToLogs(data)
                        else -> error("Unexpected Supabase path ${data.url.encodedPath}")
                    }
                    return HttpResponseData(
                        status, GMTDate(), headersOf(HttpHeaders.ContentType, "application/json"),
                        HttpProtocolVersion.HTTP_1_1, ByteReadChannel(body), callContext(),
                    )
                }
            }

        private fun respondToBarns(data: HttpRequestData): Pair<HttpStatusCode, String> {
            if (data.method == HttpMethod.Get) return HttpStatusCode.OK to page(data, barns)
            barnPosts++
            assertEquals("resolution=ignore-duplicates,return=minimal", data.headers["Prefer"])
            barns = (data.body as TextContent).text
            return HttpStatusCode.Created to ""
        }

        private fun respondToLogs(data: HttpRequestData): Pair<HttpStatusCode, String> {
            if (data.method == HttpMethod.Get) return HttpStatusCode.OK to page(data, logs)
            logPosts++
            assertEquals("barn_id,epoch_day", data.url.parameters["on_conflict"])
            assertEquals("resolution=merge-duplicates,return=representation", data.headers["Prefer"])
            if (!allowWrites) return HttpStatusCode.Forbidden to """{"message":"daily_logs insert denied"}"""
            logs = (data.body as TextContent).text
            if (!confirmWrites) return HttpStatusCode.Created to "[]"
            val savedIds = Json.parseToJsonElement(logs).jsonArray.map { row ->
                JsonObject(mapOf("id" to row.jsonObject.getValue("id")))
            }
            return HttpStatusCode.Created to JsonArray(savedIds).toString()
        }

        private fun page(data: HttpRequestData, rows: String): String {
            assertEquals("id.asc", data.url.parameters["order"])
            val filter = data.url.parameters["id"]
            pageFilters.add(filter)
            // PostgREST compares the full value after gt. for top-level scalar filters.
            val cursor = filter?.removePrefix("gt.")
            val limit = requireNotNull(data.url.parameters["limit"]).toInt()
            val page = Json.parseToJsonElement(rows).jsonArray.filter { row ->
                cursor == null || row.jsonObject.getValue("id").jsonPrimitive.content > cursor
            }.take(minOf(limit, maxRows))
            return JsonArray(page).toString()
        }
    }
}
