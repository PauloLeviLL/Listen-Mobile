package com.paulolevill.listen.mobile.data.recommendations

import com.paulolevill.listen.mobile.data.auth.AuthSessionSnapshot
import com.paulolevill.listen.mobile.data.remote.HomeApi
import com.paulolevill.listen.mobile.data.remote.HomeFeedRepository
import com.paulolevill.listen.mobile.data.remote.dto.AlbumLikeToggleResponse
import com.paulolevill.listen.mobile.data.remote.dto.LikeToggleResponse
import com.paulolevill.listen.mobile.data.remote.dto.PlayedPlaylistResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationShelfResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationsResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecordListeningEventRequest
import com.paulolevill.listen.mobile.data.remote.dto.RecordRecommendationExposuresRequest
import com.paulolevill.listen.mobile.data.remote.dto.SearchQueryLogRequest
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.ui.home.HomeFeedController
import com.paulolevill.listen.mobile.ui.home.HomeFeedFilter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class RecommendationExposureIdentityAndLoadIdTest {

    private class SwitchingKeyValueStore : RecommendationExposureKeyValueStore {
        private val map = ConcurrentHashMap<String, String>()
        var onPut: ((String) -> Unit)? = null

        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
            onPut?.invoke(key)
        }
        override fun remove(key: String) {
            map.remove(key)
        }
    }

    private fun snapshotFor(userId: String, token: String): AuthSessionSnapshot =
        AuthSessionSnapshot(
            userId = userId,
            sessionGeneration = 1L,
            configEpoch = 1L,
            capturedAtUtc = 1_000L,
            expiresAtUtc = 999_999L,
            token = token
        )

    private class FakeHomeApi(
        var recommendationsResponse: RecommendationsResponse = RecommendationsResponse()
    ) : HomeApi {
        override suspend fun getHomeRecommendations(): RecommendationsResponse = recommendationsResponse
        override suspend fun getLikedTracks(): List<YouTubeCatalogTrack> = emptyList()
        override suspend fun getListeningHistory(): List<YouTubeCatalogTrack> = emptyList()
        override suspend fun recordListeningEvent(request: RecordListeningEventRequest) = Unit
        override suspend fun recordRecommendationExposures(
            request: RecordRecommendationExposuresRequest,
            authorization: String?
        ): Response<Unit> = Response.success(204, Unit)
        override suspend fun recordListeningHistory(track: YouTubeCatalogTrack) = Unit
        override suspend fun getPlayedPlaylists(): List<PlayedPlaylistResponse> = emptyList()
        override suspend fun recordPlaylistPlay(playlistId: String) = Unit
        override suspend fun toggleLike(track: YouTubeCatalogTrack): LikeToggleResponse = error("unused")
        override suspend fun getLikedAlbums(): List<RecommendedAlbumResponse> = emptyList()
        override suspend fun toggleLikedAlbum(album: RecommendedAlbumResponse): AlbumLikeToggleResponse = error("unused")
        override suspend fun recordSearch(request: SearchQueryLogRequest) = Unit
    }

    private fun sampleRecommendations(trackIds: List<String>) = RecommendationsResponse(
        shelves = listOf(
            RecommendationShelfResponse(
                id = "daily-mix",
                title = "Mixes de músicas",
                subtitle = "",
                tracks = trackIds.map { id ->
                    YouTubeCatalogTrack(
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
            )
        )
    )

    // --- P4: Corrida entre recordAttempt() e captura de AuthSessionSnapshot ---

    @Test
    fun accountSwitchBetweenRecordAttemptAndSnapshotAbortsWithoutSending() = runTest {
        val kv = SwitchingKeyValueStore()
        var currentSnapshot = snapshotFor("user-a", "token-a")
        val httpCalls = AtomicInteger(0)

        val store = RecommendationExposureStore(kv)
        val tracker = RecommendationExposureTracker(
            store = store,
            sendAuthorizedRequest = { _, _ ->
                httpCalls.incrementAndGet()
                Response.success(204, Unit)
            },
            authSnapshotProvider = { currentSnapshot },
            currentUserIdProvider = { currentSnapshot.userId },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        assertTrue(tracker.recordShown("daily-mix", "youtube", "vid-a"))
        tracker.persistBufferedEvents()
        val originalBatchId = store.loadPending("user-a").single().batchId

        // Troca conta para user-b exatamente quando recordAttempt grava em storage.
        kv.onPut = { currentSnapshot = snapshotFor("user-b", "token-b") }

        val summary = tracker.flushPending()
        assertTrue(summary.stoppedForUserChange)
        assertEquals(0, httpCalls.get())
        assertEquals(0, summary.sentSucceeded)
        assertEquals(0, summary.quarantined)

        // Lote de user-a continua pendente e intacto com o mesmo batchId.
        val pendingA = store.loadPending("user-a")
        assertEquals(1, pendingA.size)
        assertEquals(originalBatchId, pendingA.single().batchId)
        assertTrue(store.loadQuarantined("user-a").isEmpty())
    }

    // --- P4: Após captura do snapshot de A, troca para B mantém header de A naquela requisição ---

    @Test
    fun capturedSnapshotOfUserAStaysPinnedEvenIfAccountChangesAfterCapture() = runTest {
        val kv = SwitchingKeyValueStore()
        var currentSnapshot = snapshotFor("user-a", "token-a")
        val observedHeaders = mutableListOf<String>()

        val store = RecommendationExposureStore(kv)
        val tracker = RecommendationExposureTracker(
            store = store,
            sendAuthorizedRequest = { _, authorization ->
                observedHeaders.add(authorization)
                // Conta muda imediatamente após o envio ser iniciado.
                currentSnapshot = snapshotFor("user-b", "token-b")
                Response.success(204, Unit)
            },
            authSnapshotProvider = { currentSnapshot },
            currentUserIdProvider = { currentSnapshot.userId },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        assertTrue(tracker.recordClicked("daily-mix", "youtube", "vid-a"))
        val summary = tracker.flushPending()

        assertEquals(listOf("Bearer token-a"), observedHeaders)
        assertTrue(summary.stoppedForUserChange)
        // Como a conta mudou antes da resposta ser confirmada, o lote de A continua pendente.
        assertEquals(1, store.loadPending("user-a").size)
        assertTrue(store.loadPending("user-b").isEmpty())
    }

    // --- Retry: A falha -> B não envia lote de A -> A volta e envia mesmo batchId e payload ---

    @Test
    fun retryAfterAccountSwitchPreservesBatchIdAndPayloadAndIsolatesUserB() = runTest {
        val kv = SwitchingKeyValueStore()
        var currentSnapshot = snapshotFor("user-a", "token-a")
        var failNetwork = true
        val sent = mutableListOf<Triple<String, String?, String>>()

        val store = RecommendationExposureStore(kv)
        val tracker = RecommendationExposureTracker(
            store = store,
            sendAuthorizedRequest = { req, authorization ->
                sent.add(Triple(authorization, req.batchId, req.items.single().externalId))
                if (failNetwork) throw IOException("offline")
                Response.success(204, Unit)
            },
            authSnapshotProvider = { currentSnapshot },
            currentUserIdProvider = { currentSnapshot.userId },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        assertTrue(tracker.recordPlayed("discovery-weekly", "youtube", "vid-retry"))
        val first = tracker.flushPending(ignoreBackoff = true)
        assertTrue(first.stoppedForRetry)
        val savedBatch = store.loadPending("user-a").single()

        // Usuário troca para B; B não pode enviar o lote de A.
        currentSnapshot = snapshotFor("user-b", "token-b")
        val flushB = tracker.flushPending(ignoreBackoff = true)
        assertEquals(0, flushB.sentSucceeded)
        assertEquals(1, sent.size) // nenhuma nova requisição disparada por B.

        // Usuário A retorna e conclui com exatamente o mesmo batchId e payload.
        failNetwork = false
        currentSnapshot = snapshotFor("user-a", "token-a")
        val flushA2 = tracker.flushPending(ignoreBackoff = true)
        assertEquals(1, flushA2.sentSucceeded)
        assertTrue(store.loadPending("user-a").isEmpty())
        assertEquals(2, sent.size)
        assertEquals(Triple("Bearer token-a", savedBatch.batchId, "vid-retry"), sent[0])
        assertEquals(Triple("Bearer token-a", savedBatch.batchId, "vid-retry"), sent[1])
    }

    // --- P3: Fluxo real com HomeFeedController + recommendationsLoadId ---

    @Test
    fun recommendationsLoadIdHandlesIdenticalRefreshReentryAndUserSwitch() = runTest {
        val api = FakeHomeApi(sampleRecommendations(listOf("vid-1", "vid-2")))
        val repo = HomeFeedRepository(api = api)
        val controller = HomeFeedController(repo, TestScope(StandardTestDispatcher(testScheduler)))
        val tracker = RecommendationExposureTracker(
            store = RecommendationExposureStore(SwitchingKeyValueStore()),
            sendRequest = { Response.success(204, Unit) },
            currentUserIdProvider = { "user-a" },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        // 1. Primeiro carregamento real para user-a.
        controller.setAuthenticated("user-a")
        advanceUntilIdle()
        val loadId1 = controller.state.value.recommendationsLoadId
        assertTrue(loadId1 > 0L)

        tracker.ensureExposureSession("user-a", "load:$loadId1")
        assertTrue(tracker.recordShown("daily-mix", "youtube", "vid-1"))

        // 2. Reentrada na Home / troca de filtro sem novo carregamento mantém o mesmo loadId e dedup.
        controller.selectFilter(HomeFeedFilter.RECOMMENDED)
        advanceUntilIdle()
        assertEquals(loadId1, controller.state.value.recommendationsLoadId)
        tracker.ensureExposureSession("user-a", "load:${controller.state.value.recommendationsLoadId}")
        assertFalse(tracker.recordShown("daily-mix", "youtube", "vid-1"))

        // 3. Novo refresh real com CONTEÚDO IDÊNTICO incrementa loadId e permite nova exposição.
        controller.refresh()
        advanceUntilIdle()
        val loadId2 = controller.state.value.recommendationsLoadId
        assertTrue(loadId2 > loadId1)
        tracker.ensureExposureSession("user-a", "load:$loadId2")
        assertTrue(tracker.recordShown("daily-mix", "youtube", "vid-1"))

        // 4. Novo refresh real com conteúdo diferente incrementa loadId novamente.
        api.recommendationsResponse = sampleRecommendations(listOf("vid-3"))
        controller.refresh()
        advanceUntilIdle()
        val loadId3 = controller.state.value.recommendationsLoadId
        assertTrue(loadId3 > loadId2)
        tracker.ensureExposureSession("user-a", "load:$loadId3")
        assertTrue(tracker.recordShown("daily-mix", "youtube", "vid-3"))

        // 5. Troca de usuário isola a sessão e continua incrementando loadId.
        controller.setAuthenticated("user-b")
        advanceUntilIdle()
        val loadIdB = controller.state.value.recommendationsLoadId
        assertTrue(loadIdB > loadId3)
        tracker.ensureExposureSession("user-b", "load:$loadIdB")
        assertTrue(tracker.recordShown("daily-mix", "youtube", "vid-3"))
    }
}
