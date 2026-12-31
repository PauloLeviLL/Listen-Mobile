package com.paulolevill.listen.mobile.data.recommendations

import com.paulolevill.listen.mobile.data.auth.AuthInterceptor
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationExposureItemRequest
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationShelfResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationsResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecordRecommendationExposuresRequest
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.ui.home.buildRecommendationsPresentationId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class RecommendationExposureDurabilityTest {

    private class ControllableKeyValueStore : RecommendationExposureKeyValueStore {
        private val map = ConcurrentHashMap<String, String>()
        var onPut: ((String) -> Unit)? = null

        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            onPut?.invoke(key)
            map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
    }

    // A. Duas shelves no buffer e troca de usuário durante persistência: nenhuma perdida, nenhuma vazada para B.
    @Test
    fun userSwitchDuringPersistDoesNotLoseRemainingShelfOrLeakToNewUser() = runTest {
        val kv = ControllableKeyValueStore()
        var activeUser = "user-a"
        kv.onPut = {
            // Simula troca de usuário imediatamente após gravar a primeira shelf.
            activeUser = "user-b"
        }
        val store = RecommendationExposureStore(kv)
        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = { Response.success(204, Unit) },
            currentUserIdProvider = { activeUser },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        assertTrue(tracker.recordShown("daily-mix", "youtube", "vid-a1"))
        assertTrue(tracker.recordShown("discovery-weekly", "youtube", "vid-a2"))

        val firstPersisted = tracker.persistBufferedEvents()
        assertEquals(1, firstPersisted.size)
        assertEquals("daily-mix", firstPersisted.single().shelfId)
        assertTrue(store.loadPending("user-b").isEmpty())

        // Quando user-a volta, a segunda shelf ainda está no buffer e é persistida intacta.
        kv.onPut = null
        activeUser = "user-a"
        val recovered = tracker.persistBufferedEvents()
        assertEquals(1, recovered.size)
        assertEquals("discovery-weekly", recovered.single().shelfId)
        assertEquals(2, store.loadPending("user-a").size)
        assertTrue(store.loadPending("user-b").isEmpty())
    }

    // B. Falha / rejeição de store.enqueueBatch mantém eventos recuperáveis.
    @Test
    fun rejectedEnqueueKeepsEventsRecoverableForRetry() = runTest {
        val kv = ControllableKeyValueStore()
        var failNext = true
        kv.onPut = {
            if (failNext) {
                failNext = false
                throw IllegalStateException("disk full")
            }
        }
        val store = RecommendationExposureStore(kv)
        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = { Response.success(204, Unit) },
            currentUserIdProvider = { "user-a" },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        assertTrue(tracker.recordClicked("daily-mix", "youtube", "vid-keep"))

        val failed = runCatching { tracker.persistBufferedEvents() }
        assertTrue(failed.isFailure)
        assertTrue(store.loadPending("user-a").isEmpty())

        // Nova tentativa recupera o evento sem perda.
        val recovered = tracker.persistBufferedEvents()
        assertEquals(1, recovered.size)
        assertEquals("vid-keep", recovered.single().items.single().externalId)
        assertEquals("clicked", recovered.single().items.single().eventType)
    }

    // C. Cancelamento durante persistência preserva eventos não confirmados.
    @Test
    fun cancellationDuringPersistPreservesUnconfirmedEvents() = runTest {
        val kv = ControllableKeyValueStore()
        var cancelOnce = true
        kv.onPut = {
            if (cancelOnce) {
                cancelOnce = false
                throw CancellationException("scope cancelled")
            }
        }
        val store = RecommendationExposureStore(kv)
        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = { Response.success(204, Unit) },
            currentUserIdProvider = { "user-a" },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        assertTrue(tracker.recordPlayed("discovery-weekly", "youtube", "vid-cancel"))

        val cancelled = runCatching { tracker.persistBufferedEvents() }
        assertTrue(cancelled.exceptionOrNull() is CancellationException)
        assertTrue(store.loadPending("user-a").isEmpty())

        // Evento permaneceu recuperável no buffer.
        val recovered = tracker.persistBufferedEvents()
        assertEquals(1, recovered.size)
        assertEquals("vid-cancel", recovered.single().items.single().externalId)
    }

    // D. Concorrência: novos eventos registrados durante persistBufferedEvents não desaparecem nem duplicam.
    @Test
    fun newEventsRecordedDuringPersistAreNotLostOrDuplicated() = runTest {
        val kv = ControllableKeyValueStore()
        val store = RecommendationExposureStore(kv)
        lateinit var tracker: RecommendationExposureTracker
        var injected = false
        kv.onPut = {
            if (!injected) {
                injected = true
                tracker.recordClicked("daily-mix", "youtube", "vid-during")
                tracker.recordPlayed("daily-mix", "youtube", "vid-during")
            }
        }
        tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = { Response.success(204, Unit) },
            currentUserIdProvider = { "user-a" },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        assertTrue(tracker.recordShown("daily-mix", "youtube", "vid-during"))

        // 1a persistência grava apenas o snapshot inicial (shown); clicked/played continuam no buffer.
        val first = tracker.persistBufferedEvents()
        assertEquals(listOf("shown"), first.flatMap { it.items }.map { it.eventType })

        // 2a persistência grava clicked e played exatamente uma vez cada.
        val second = tracker.persistBufferedEvents()
        assertEquals(listOf("clicked", "played"), second.flatMap { it.items }.map { it.eventType })

        // 3a persistência não encontra sobra nem duplicação.
        assertTrue(tracker.persistBufferedEvents().isEmpty())
    }

    // E. Reentrada na Home com mesmo carregamento/usuário NÃO reinicia deduplicação; novo carregamento permite.
    @Test
    fun ensureExposureSessionPreservesDedupForSameLoadAndResetsForNewLoad() {
        val store = RecommendationExposureStore(ControllableKeyValueStore())
        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = { Response.success(204, Unit) },
            currentUserIdProvider = { "user-a" }
        )

        val recsLoad1 = RecommendationsResponse(
            shelves = listOf(
                RecommendationShelfResponse(
                    id = "daily-mix",
                    title = "Mix",
                    subtitle = "",
                    tracks = listOf(track("vid-1"))
                )
            )
        )
        val recsLoad2 = RecommendationsResponse(
            shelves = listOf(
                RecommendationShelfResponse(
                    id = "daily-mix",
                    title = "Mix",
                    subtitle = "",
                    tracks = listOf(track("vid-1"), track("vid-2"))
                )
            )
        )

        val id1 = buildRecommendationsPresentationId(recsLoad1)
        val id2 = buildRecommendationsPresentationId(recsLoad2)

        tracker.ensureExposureSession("user-a", id1)
        assertTrue(tracker.recordShown("daily-mix", "youtube", "vid-1"))

        // Simula saída e reentrada na Home com exatamente o mesmo carregamento.
        tracker.ensureExposureSession("user-a", id1)
        assertFalse(tracker.recordShown("daily-mix", "youtube", "vid-1"))

        // Novo carregamento real permite nova exposição legítima.
        tracker.ensureExposureSession("user-a", id2)
        assertTrue(tracker.recordShown("daily-mix", "youtube", "vid-1"))
    }

    // F. shown e clicked são enviados sem depender de played e sem envios simultâneos duplicados.
    @Test
    fun shownAndClickedFlushWithoutPlayedAndWithoutConcurrentDuplicateSend() = runTest {
        val kv = ControllableKeyValueStore()
        val store = RecommendationExposureStore(kv)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val sent = mutableListOf<RecordRecommendationExposuresRequest>()
        val calls = AtomicInteger(0)

        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = { req ->
                calls.incrementAndGet()
                sent.add(req)
                started.complete(Unit)
                release.await()
                Response.success(204, Unit)
            },
            currentUserIdProvider = { "user-a" },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        assertTrue(tracker.recordShown("daily-mix", "youtube", "vid-1"))
        assertTrue(tracker.recordClicked("daily-mix", "youtube", "vid-1"))

        val flush1 = async { tracker.flushPending() }
        started.await()
        val flush2 = tracker.flushPending()
        assertTrue(flush2.skippedAlreadyRunning)

        release.complete(Unit)
        assertEquals(1, flush1.await().sentSucceeded)
        assertEquals(1, calls.get())
        assertEquals(listOf("shown", "clicked"), sent.single().items.map { it.eventType })
    }

    // G. AuthInterceptor preserva header Authorization explícito fixado atomicamente para o lote (P4).
    @Test
    fun authInterceptorPreservesExplicitAuthorizationHeader() {
        val interceptor = AuthInterceptor()
        val request = Request.Builder()
            .url("https://api.example.com/api/recommendations/exposures")
            .header("Authorization", "Bearer token-pinned-to-user-a")
            .build()

        var observedHeader: String? = null
        val chain = object : Interceptor.Chain {
            override fun request(): Request = request
            override fun proceed(request: Request): okhttp3.Response {
                observedHeader = request.header("Authorization")
                return okhttp3.Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(204)
                    .message("No Content")
                    .body("".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            override fun connection() = null
            override fun call() = error("unused")
            override fun connectTimeoutMillis() = 0
            override fun withConnectTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
            override fun readTimeoutMillis() = 0
            override fun withReadTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
            override fun writeTimeoutMillis() = 0
            override fun withWriteTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
        }

        interceptor.intercept(chain)
        assertEquals("Bearer token-pinned-to-user-a", observedHeader)
    }

    private fun track(id: String) = YouTubeCatalogTrack(
        provider = "youtube",
        externalId = id,
        title = "Song $id",
        artist = "Artist",
        album = "Album",
        durationSeconds = 180,
        artworkUrl = "",
        streamUrl = ""
    )
}
