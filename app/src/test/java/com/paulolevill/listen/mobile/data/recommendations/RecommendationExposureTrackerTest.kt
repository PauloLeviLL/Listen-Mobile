package com.paulolevill.listen.mobile.data.recommendations

import com.paulolevill.listen.mobile.data.remote.dto.RecommendationExposureItemRequest
import com.paulolevill.listen.mobile.data.remote.dto.RecordRecommendationExposuresRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class RecommendationExposureTrackerTest {

    private class InMemoryStore : RecommendationExposureKeyValueStore {
        private val map = ConcurrentHashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
    }

    private fun errorResponse(code: Int, headers: Headers = Headers.headersOf()): Response<Unit> =
        Response.error(
            "{}".toResponseBody("application/json".toMediaType()),
            okhttp3.Response.Builder()
                .code(code)
                .message("err-$code")
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .request(okhttp3.Request.Builder().url("https://api.example.com/api/recommendations/exposures").build())
                .headers(headers)
                .build()
        )

    private fun sampleItem(id: String = "track-1", eventType: String = "shown") =
        RecommendationExposureItemRequest("youtube", id, eventType)

    @Test
    fun http204RemovesPendingBatch() = runTest {
        val store = RecommendationExposureStore(InMemoryStore())
        val sent = mutableListOf<RecordRecommendationExposuresRequest>()
        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = { req ->
                sent.add(req)
                Response.success(204, Unit)
            },
            currentUserIdProvider = { "user-1" },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        val saved = tracker.enqueue("daily-mix", listOf(sampleItem()))
        assertEquals(1, saved.size)

        val summary = tracker.flushPending()
        assertEquals(1, summary.sentSucceeded)
        assertEquals(0, summary.quarantined)
        assertTrue(store.loadPending("user-1").isEmpty())
        assertEquals(saved.single().batchId, sent.single().batchId)
    }

    @Test
    fun http409And400QuarantineWithoutInfiniteRetry() = runTest {
        val store = RecommendationExposureStore(InMemoryStore())
        val attempts = mutableMapOf<String, Int>()
        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = { req ->
                attempts[req.batchId!!] = (attempts[req.batchId] ?: 0) + 1
                if (req.shelfId == "daily-mix") errorResponse(409) else errorResponse(400)
            },
            currentUserIdProvider = { "user-1" },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        val b1 = tracker.enqueue("daily-mix", listOf(sampleItem("a"))).single()
        val b2 = tracker.enqueue("discovery-weekly", listOf(sampleItem("b"))).single()

        val first = tracker.flushPending()
        assertEquals(2, first.quarantined)
        assertTrue(store.loadPending("user-1").isEmpty())
        assertEquals(setOf(409, 400), store.loadQuarantined("user-1").map { it.httpStatus }.toSet())

        // Second flush must not retry quarantined batches.
        val second = tracker.flushPending()
        assertEquals(0, second.sentSucceeded)
        assertEquals(0, second.quarantined)
        assertEquals(1, attempts[b1.batchId])
        assertEquals(1, attempts[b2.batchId])
    }

    @Test
    fun http401And403PreserveBatchAndStopSending() = runTest {
        val store = RecommendationExposureStore(InMemoryStore())
        val calls = AtomicInteger(0)
        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = {
                calls.incrementAndGet()
                errorResponse(401)
            },
            currentUserIdProvider = { "user-1" },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        tracker.enqueue("daily-mix", listOf(sampleItem("a")))
        tracker.enqueue("discovery-weekly", listOf(sampleItem("b")))

        val summary = tracker.flushPending()
        assertTrue(summary.stoppedForAuth)
        assertEquals(1, calls.get())
        assertEquals(2, store.loadPending("user-1").size)
    }

    @Test
    fun http429PreservesBatchAndRespectsRetryAfter() = runTest {
        val store = RecommendationExposureStore(InMemoryStore())
        val now = 10_000L
        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = {
                errorResponse(429, Headers.headersOf("Retry-After", "12"))
            },
            currentUserIdProvider = { "user-1" },
            ioDispatcher = StandardTestDispatcher(testScheduler),
            clockMillis = { now }
        )

        tracker.enqueue("daily-mix", listOf(sampleItem()))
        val summary = tracker.flushPending()

        assertTrue(summary.stoppedForRetry)
        assertEquals(12_000L, summary.nextRetryDelayMs)
        assertEquals(1, store.loadPending("user-1").size)

        val skipped = tracker.flushPending()
        assertTrue(skipped.skippedBackoff)
    }

    @Test
    fun http5xxAndNetworkFailurePreserveExactBatchIdAndPayload() = runTest {
        val store = RecommendationExposureStore(InMemoryStore())
        val received = mutableListOf<RecordRecommendationExposuresRequest>()
        var mode = "network"
        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = { req ->
                received.add(req)
                when (mode) {
                    "network" -> throw IOException("offline")
                    "500" -> errorResponse(500)
                    else -> Response.success(204, Unit)
                }
            },
            currentUserIdProvider = { "user-1" },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        val saved = tracker.enqueue("daily-mix", listOf(sampleItem("keep-me", "played"))).single()

        val r1 = tracker.flushPending(ignoreBackoff = true)
        assertTrue(r1.stoppedForRetry)
        assertEquals(1, store.loadPending("user-1").size)

        mode = "500"
        val r2 = tracker.flushPending(ignoreBackoff = true)
        assertTrue(r2.stoppedForRetry)
        assertEquals(1, store.loadPending("user-1").size)

        mode = "ok"
        val r3 = tracker.flushPending(ignoreBackoff = true)
        assertEquals(1, r3.sentSucceeded)
        assertTrue(store.loadPending("user-1").isEmpty())

        assertEquals(3, received.size)
        received.forEach { req ->
            assertEquals(saved.batchId, req.batchId)
            assertEquals(saved.shelfId, req.shelfId)
            assertEquals(saved.items, req.items)
        }
    }

    @Test
    fun concurrentFlushesDoNotDuplicateSend() = runTest {
        val store = RecommendationExposureStore(InMemoryStore())
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val calls = AtomicInteger(0)

        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = {
                calls.incrementAndGet()
                started.complete(Unit)
                release.await()
                Response.success(204, Unit)
            },
            currentUserIdProvider = { "user-1" },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        tracker.enqueue("daily-mix", listOf(sampleItem()))

        val firstJob = async { tracker.flushPending() }
        started.await()

        val secondSummary = tracker.flushPending()
        assertTrue(secondSummary.skippedAlreadyRunning)

        release.complete(Unit)
        advanceUntilIdle()

        assertEquals(1, firstJob.await().sentSucceeded)
        assertEquals(1, calls.get())
    }

    @Test
    fun userChangeDuringFlushStopsAndPreservesPreviousUsersBatch() = runTest {
        val store = RecommendationExposureStore(InMemoryStore())
        var activeUser: String? = "user-a"
        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = {
                // Troca de conta durante o envio da primeira requisição.
                activeUser = "user-b"
                Response.success(204, Unit)
            },
            currentUserIdProvider = { activeUser },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        tracker.enqueue("daily-mix", listOf(sampleItem("a1")))
        tracker.enqueue("discovery-weekly", listOf(sampleItem("a2")))

        val summary = tracker.flushPending()
        assertTrue(summary.stoppedForUserChange)
        assertEquals(0, summary.sentSucceeded)
        // Nenhum lote do usuário anterior foi apagado sob sessão de outro usuário.
        assertEquals(2, store.loadPending("user-a").size)
        assertTrue(store.loadPending("user-b").isEmpty())
    }

    @Test
    fun splitsItemsLargerThan50IntoIndependentBatchesWithUniqueUuids() = runTest {
        val store = RecommendationExposureStore(InMemoryStore())
        var counter = 0
        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = { Response.success(204, Unit) },
            currentUserIdProvider = { "user-1" },
            ioDispatcher = StandardTestDispatcher(testScheduler),
            uuidProvider = { "uuid-${++counter}" }
        )

        val items = (1..120).map { sampleItem("track-$it") }
        val saved = tracker.enqueue("daily-mix", items)

        assertEquals(3, saved.size)
        assertEquals(listOf(50, 50, 20), saved.map { it.items.size })
        assertEquals(listOf("uuid-1", "uuid-2", "uuid-3"), saved.map { it.batchId })
        assertFalse(store.loadPending("user-1").isEmpty())
        assertEquals(3, store.loadPending("user-1").size)
    }
}
