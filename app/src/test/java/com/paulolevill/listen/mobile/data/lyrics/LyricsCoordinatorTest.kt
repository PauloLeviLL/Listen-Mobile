package com.paulolevill.listen.mobile.data.lyrics

import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ListenApi
import com.paulolevill.listen.mobile.data.remote.TrackLyricsRepository
import com.paulolevill.listen.mobile.data.remote.dto.LyricLineDto
import com.paulolevill.listen.mobile.data.remote.dto.TrackLyricsResponse
import com.paulolevill.listen.mobile.playback.PlaybackModality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.net.SocketTimeoutException
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@OptIn(ExperimentalCoroutinesApi::class)
class LyricsCoordinatorTest {

    private data class Call(
        val title: String,
        val artist: String,
        val durationSeconds: Int?
    )

    private class FakeListenApi(
        private val base: ListenApi,
        private val handler: suspend (Call) -> TrackLyricsResponse
    ) : ListenApi by base {

        val calls = mutableListOf<Call>()

        override suspend fun getLyrics(
            title: String,
            artist: String,
            durationSeconds: Int?
        ): TrackLyricsResponse {
            val call = Call(title, artist, durationSeconds)
            calls += call
            return handler(call)
        }
    }

    private class PendingCall(
        val call: Call,
        val continuation: Continuation<TrackLyricsResponse>
    )

    private class ManualListenApi(
        private val base: ListenApi
    ) : ListenApi by base {

        val calls = mutableListOf<Call>()
        val pending = mutableListOf<PendingCall>()

        override suspend fun getLyrics(
            title: String,
            artist: String,
            durationSeconds: Int?
        ): TrackLyricsResponse = suspendCoroutine { continuation ->
            val call = Call(title, artist, durationSeconds)
            calls += call
            pending += PendingCall(call, continuation)
        }

        fun complete(index: Int, response: TrackLyricsResponse) {
            pending.removeAt(index).continuation.resume(response)
        }
    }

    private fun fakeApi(
        handler: suspend (Call) -> TrackLyricsResponse
    ): FakeListenApi = FakeListenApi(
        base = ApiClient.createApi("http://127.0.0.1:1/"),
        handler = handler
    )

    private fun manualApi(): ManualListenApi = ManualListenApi(
        ApiClient.createApi("http://127.0.0.1:1/")
    )

    private fun request(
        mediaId: String,
        title: String = "Song",
        artist: String = "Artist",
        durationMs: Long? = 200_000L,
        modality: PlaybackModality = PlaybackModality.YOUTUBE_EMBED
    ) = LyricsRequest(
        mediaId = mediaId,
        modality = modality,
        title = title,
        artist = artist,
        durationMs = durationMs
    )

    private fun syncedResponse(vararg lines: Pair<Double, String>) = TrackLyricsResponse(
        found = true,
        synced = true,
        lines = lines.map { (time, text) -> LyricLineDto(timeSeconds = time, text = text) }
    )

    private fun httpException(code: Int, message: String? = null): HttpException {
        val body = (message?.let { """{"message":"$it"}""" } ?: "{}")
            .toResponseBody("application/json".toMediaType())
        return HttpException(Response.error<Any>(code, body))
    }

    @Test
    fun initialStateIsIdle() = runTest {
        val api = fakeApi { TrackLyricsResponse() }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        assertEquals(LyricsUiState.Idle, coordinator.state.value)
        assertEquals(0, api.calls.size)
    }

    @Test
    fun transitionsFromIdleToLoadingToLoaded() = runTest {
        val response = syncedResponse(
            12.34 to "Primeira linha",
            70.5 to "Segunda linha"
        )
        val gate = CompletableDeferred<TrackLyricsResponse>()
        val api = fakeApi { gate.await() }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(
            request(
                mediaId = "v1",
                title = "Song",
                artist = "Artist",
                durationMs = 200_600L
            )
        )

        assertEquals(LyricsUiState.Loading, coordinator.state.value)
        assertTrue(api.calls.isEmpty())

        runCurrent()
        assertEquals(listOf(Call("Song", "Artist", 201)), api.calls)
        assertEquals(LyricsUiState.Loading, coordinator.state.value)

        gate.complete(response)
        runCurrent()

        val loaded = coordinator.state.value as LyricsUiState.Loaded
        assertTrue(loaded.found)
        assertTrue(loaded.synced)
        assertEquals(response.lines, loaded.lines)
    }

    @Test
    fun foundFalseResultsInUnavailable() = runTest {
        val api = fakeApi {
            TrackLyricsResponse(found = false, synced = false, lines = emptyList())
        }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1"))
        runCurrent()

        assertEquals(LyricsUiState.Unavailable, coordinator.state.value)
    }

    @Test
    fun emptyLinesResultsInUnavailable() = runTest {
        val api = fakeApi {
            TrackLyricsResponse(found = true, synced = false, lines = emptyList())
        }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1"))
        runCurrent()

        assertEquals(LyricsUiState.Unavailable, coordinator.state.value)
    }

    @Test
    fun httpErrorResultsInError() = runTest {
        val api = fakeApi { throw httpException(500, "Falha no provedor") }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1"))
        runCurrent()

        val state = coordinator.state.value as LyricsUiState.Error
        assertEquals("Falha no provedor", state.message)
    }

    @Test
    fun timeoutResultsInError() = runTest {
        val api = fakeApi { throw SocketTimeoutException("timeout") }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1"))
        runCurrent()

        assertTrue(coordinator.state.value is LyricsUiState.Error)
    }

    @Test
    fun networkErrorResultsInError() = runTest {
        val api = fakeApi { throw IOException("sem rede") }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1"))
        runCurrent()

        assertTrue(coordinator.state.value is LyricsUiState.Error)
    }

    @Test
    fun invalidResponseResultsInError() = runTest {
        val api = fakeApi { throw SerializationException("json inválido") }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1"))
        runCurrent()

        assertTrue(coordinator.state.value is LyricsUiState.Error)
    }

    @Test
    fun localAndUnavailableTracksAreNotRequested() = runTest {
        val api = fakeApi { TrackLyricsResponse() }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(
            request("local-1", modality = PlaybackModality.LOCAL)
        )
        runCurrent()
        coordinator.requestLyrics(
            request("unavailable-1", modality = PlaybackModality.UNAVAILABLE)
        )
        runCurrent()

        assertTrue(api.calls.isEmpty())
        assertEquals(LyricsUiState.Idle, coordinator.state.value)
    }

    @Test
    fun youtubeEmbedAndLicensedStreamAreRequested() = runTest {
        val api = fakeApi {
            TrackLyricsResponse(found = false, synced = false, lines = emptyList())
        }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(
            request("v1", modality = PlaybackModality.YOUTUBE_EMBED)
        )
        runCurrent()
        coordinator.requestLyrics(
            request("stream-1", modality = PlaybackModality.LICENSED_STREAM)
        )
        runCurrent()

        assertEquals(2, api.calls.size)
    }

    @Test
    fun deduplicatesRequestsWhileLoading() = runTest {
        val response = syncedResponse(10.0 to "Linha")
        val gate = CompletableDeferred<TrackLyricsResponse>()
        val api = fakeApi { gate.await() }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)
        val track = request(
            mediaId = "v1",
            title = "Song",
            artist = "Artist",
            durationMs = 200_000L
        )

        coordinator.requestLyrics(track)
        runCurrent()
        assertEquals(1, api.calls.size)
        assertEquals(LyricsUiState.Loading, coordinator.state.value)

        coordinator.requestLyrics(track.copy())
        runCurrent()

        assertEquals(1, api.calls.size)
        assertEquals(LyricsUiState.Loading, coordinator.state.value)

        gate.complete(response)
        runCurrent()
        assertTrue(coordinator.state.value is LyricsUiState.Loaded)
    }

    @Test
    fun deduplicatesRequestsAfterLoaded() = runTest {
        val response = syncedResponse(10.0 to "Linha")
        val api = fakeApi { response }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)
        val track = request("v1")

        coordinator.requestLyrics(track)
        runCurrent()
        assertTrue(coordinator.state.value is LyricsUiState.Loaded)

        coordinator.requestLyrics(track.copy())
        runCurrent()

        assertEquals(1, api.calls.size)
        assertEquals(
            response.lines,
            (coordinator.state.value as LyricsUiState.Loaded).lines
        )
    }

    @Test
    fun deduplicatesRequestsAfterUnavailable() = runTest {
        val api = fakeApi {
            TrackLyricsResponse(found = false, synced = false, lines = emptyList())
        }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)
        val track = request("v1")

        coordinator.requestLyrics(track)
        runCurrent()
        assertEquals(LyricsUiState.Unavailable, coordinator.state.value)

        coordinator.requestLyrics(track.copy())
        runCurrent()

        assertEquals(1, api.calls.size)
        assertEquals(LyricsUiState.Unavailable, coordinator.state.value)
    }

    @Test
    fun deduplicatesRequestsAfterError() = runTest {
        val api = fakeApi { throw IOException("sem rede") }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)
        val track = request("v1")

        coordinator.requestLyrics(track)
        runCurrent()
        assertTrue(coordinator.state.value is LyricsUiState.Error)

        coordinator.requestLyrics(track.copy())
        runCurrent()

        assertEquals(1, api.calls.size)
        assertTrue(coordinator.state.value is LyricsUiState.Error)
    }

    @Test
    fun lateDurationWhileLoadingDoesNotStartSecondRequest() = runTest {
        val response = syncedResponse(10.0 to "Linha")
        val gate = CompletableDeferred<TrackLyricsResponse>()
        var cancelled = false
        val api = fakeApi {
            try {
                gate.await()
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1", durationMs = null))
        runCurrent()
        assertEquals(listOf(Call("Song", "Artist", null)), api.calls)
        assertEquals(LyricsUiState.Loading, coordinator.state.value)

        coordinator.requestLyrics(request("v1", durationMs = 200_000L))
        runCurrent()

        assertEquals(1, api.calls.size)
        assertFalse(cancelled)
        assertEquals(LyricsUiState.Loading, coordinator.state.value)

        gate.complete(response)
        runCurrent()
        assertEquals(
            response.lines,
            (coordinator.state.value as LyricsUiState.Loaded).lines
        )
    }

    @Test
    fun lateDurationAfterLoadedDoesNotStartSecondRequest() = runTest {
        val response = syncedResponse(10.0 to "Linha")
        val api = fakeApi { response }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1", durationMs = null))
        runCurrent()
        assertTrue(coordinator.state.value is LyricsUiState.Loaded)

        coordinator.requestLyrics(request("v1", durationMs = 200_000L))
        runCurrent()

        assertEquals(1, api.calls.size)
        assertEquals(
            response.lines,
            (coordinator.state.value as LyricsUiState.Loaded).lines
        )
    }

    @Test
    fun lateDurationAfterUnavailableDoesNotStartSecondRequest() = runTest {
        val api = fakeApi {
            TrackLyricsResponse(found = false, synced = false, lines = emptyList())
        }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1", durationMs = null))
        runCurrent()
        assertEquals(LyricsUiState.Unavailable, coordinator.state.value)

        coordinator.requestLyrics(request("v1", durationMs = 200_000L))
        runCurrent()

        assertEquals(1, api.calls.size)
        assertEquals(LyricsUiState.Unavailable, coordinator.state.value)
    }

    @Test
    fun lateDurationAfterErrorDoesNotStartSecondRequest() = runTest {
        val api = fakeApi { throw IOException("sem rede") }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1", durationMs = null))
        runCurrent()
        assertTrue(coordinator.state.value is LyricsUiState.Error)

        coordinator.requestLyrics(request("v1", durationMs = 200_000L))
        runCurrent()

        assertEquals(1, api.calls.size)
        assertTrue(coordinator.state.value is LyricsUiState.Error)
    }

    @Test
    fun changedIdentityStartsNewRequest() = runTest {
        val api = fakeApi { call ->
            syncedResponse(10.0 to call.title)
        }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1", title = "Song A"))
        runCurrent()
        coordinator.requestLyrics(request("v2", title = "Song B"))
        runCurrent()

        assertEquals(
            listOf(
                Call("Song A", "Artist", 200),
                Call("Song B", "Artist", 200)
            ),
            api.calls
        )
        val loaded = coordinator.state.value as LyricsUiState.Loaded
        assertEquals("Song B", loaded.lines.single().text)
    }

    @Test
    fun sameMediaIdWithDifferentTitleOrArtistStartsNewRequest() = runTest {
        val api = fakeApi { TrackLyricsResponse() }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(
            request("v1", title = "Song", artist = "Artist", durationMs = 200_000L)
        )
        runCurrent()
        coordinator.requestLyrics(
            request("v1", title = "Song (Live)", artist = "Artist", durationMs = 200_000L)
        )
        runCurrent()
        coordinator.requestLyrics(
            request("v1", title = "Song", artist = "Other Artist", durationMs = 200_000L)
        )
        runCurrent()

        assertEquals(3, api.calls.size)
    }

    @Test
    fun durationIsRoundedAndUnknownOrInvalidBecomesNull() = runTest {
        val api = fakeApi { TrackLyricsResponse() }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1", durationMs = 199_500L))
        runCurrent()
        coordinator.requestLyrics(request("v2", durationMs = 200_600L))
        runCurrent()
        coordinator.requestLyrics(request("v3", durationMs = null))
        runCurrent()
        coordinator.requestLyrics(request("v4", durationMs = 0L))
        runCurrent()
        coordinator.requestLyrics(request("v5", durationMs = -1_000L))
        runCurrent()
        coordinator.requestLyrics(request("v6", durationMs = 400L))
        runCurrent()

        assertEquals(
            listOf(200, 201, null, null, null, null),
            api.calls.map { it.durationSeconds }
        )
    }

    @Test
    fun retryAfterErrorStartsExactlyOneNewRequest() = runTest {
        var invocations = 0
        val api = fakeApi {
            invocations++
            if (invocations == 1) {
                throw IOException("sem rede")
            }
            syncedResponse(1.0 to "Retry")
        }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1"))
        runCurrent()
        assertTrue(coordinator.state.value is LyricsUiState.Error)
        assertEquals(1, api.calls.size)

        coordinator.retry()
        assertEquals(LyricsUiState.Loading, coordinator.state.value)
        runCurrent()

        assertEquals(2, api.calls.size)
        val loaded = coordinator.state.value as LyricsUiState.Loaded
        assertEquals(listOf("Retry"), loaded.lines.map { it.text })
    }

    @Test
    fun retryAfterUnavailableStartsExactlyOneNewRequest() = runTest {
        var invocations = 0
        val api = fakeApi {
            invocations++
            if (invocations == 1) {
                TrackLyricsResponse(found = false, synced = false, lines = emptyList())
            } else {
                syncedResponse(1.0 to "Retry")
            }
        }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1"))
        runCurrent()
        assertEquals(LyricsUiState.Unavailable, coordinator.state.value)
        assertEquals(1, api.calls.size)

        coordinator.retry()
        assertEquals(LyricsUiState.Loading, coordinator.state.value)
        runCurrent()

        assertEquals(2, api.calls.size)
        val loaded = coordinator.state.value as LyricsUiState.Loaded
        assertEquals(listOf("Retry"), loaded.lines.map { it.text })
    }

    @Test
    fun retryDuringLoadingDoesNotDuplicateRequest() = runTest {
        val response = syncedResponse(1.0 to "Linha")
        val gate = CompletableDeferred<TrackLyricsResponse>()
        val api = fakeApi { gate.await() }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1"))
        runCurrent()
        assertEquals(LyricsUiState.Loading, coordinator.state.value)
        assertEquals(1, api.calls.size)

        coordinator.retry()
        runCurrent()

        assertEquals(1, api.calls.size)
        assertEquals(LyricsUiState.Loading, coordinator.state.value)

        gate.complete(response)
        runCurrent()
        assertEquals(
            response.lines,
            (coordinator.state.value as LyricsUiState.Loaded).lines
        )
    }

    @Test
    fun retryAfterLoadedDoesNotDuplicateRequest() = runTest {
        val response = syncedResponse(1.0 to "Linha")
        val api = fakeApi { response }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1"))
        runCurrent()
        assertTrue(coordinator.state.value is LyricsUiState.Loaded)
        assertEquals(1, api.calls.size)

        coordinator.retry()
        runCurrent()

        assertEquals(1, api.calls.size)
        assertEquals(
            response.lines,
            (coordinator.state.value as LyricsUiState.Loaded).lines
        )
    }

    @Test
    fun retryDoesNothingWithoutEligibleRequest() = runTest {
        val gate = CompletableDeferred<TrackLyricsResponse>()
        val api = fakeApi { gate.await() }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.retry()
        runCurrent()
        assertEquals(LyricsUiState.Idle, coordinator.state.value)
        assertEquals(0, api.calls.size)

        coordinator.requestLyrics(request("v1"))
        runCurrent()
        assertEquals(LyricsUiState.Loading, coordinator.state.value)
        assertEquals(1, api.calls.size)

        coordinator.clear()
        coordinator.retry()
        runCurrent()

        assertEquals(LyricsUiState.Idle, coordinator.state.value)
        assertEquals(1, api.calls.size)
    }

    @Test
    fun retryPreservesOriginalQueryParameters() = runTest {
        var invocations = 0
        val api = fakeApi {
            invocations++
            if (invocations == 1) {
                throw IOException("sem rede")
            }
            syncedResponse(1.0 to "Retry")
        }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(
            request(
                mediaId = "v1",
                title = "Coração de Aço",
                artist = "João Pedro",
                durationMs = 200_600L
            )
        )
        runCurrent()
        assertTrue(coordinator.state.value is LyricsUiState.Error)

        // Duração tardia não altera a identidade nem os parâmetros originais.
        coordinator.requestLyrics(
            request(
                mediaId = "v1",
                title = "Coração de Aço",
                artist = "João Pedro",
                durationMs = 350_000L
            )
        )
        runCurrent()
        assertEquals(1, api.calls.size)

        coordinator.retry()
        runCurrent()

        assertEquals(
            listOf(
                Call("Coração de Aço", "João Pedro", 201),
                Call("Coração de Aço", "João Pedro", 201)
            ),
            api.calls
        )
        assertTrue(coordinator.state.value is LyricsUiState.Loaded)
    }

    @Test
    fun retryResponseDoesNotAllowOldAttemptToOverwriteState() = runTest {
        val api = manualApi()
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)
        val unavailable = TrackLyricsResponse(
            found = false,
            synced = false,
            lines = emptyList()
        )
        val oldResponse = syncedResponse(1.0 to "Antiga")
        val newResponse = syncedResponse(2.0 to "Nova")

        // X1 fica pendente e é cancelada ao trocar para Y.
        coordinator.requestLyrics(request("v-x", title = "X"))
        runCurrent()
        coordinator.requestLyrics(request("v-y", title = "Y"))
        runCurrent()

        // Y termina Unavailable; X1 continua pendente (cancelamento não cooperativo).
        api.complete(1, unavailable)
        runCurrent()
        assertEquals(
            "Y",
            api.calls[1].title
        )
        assertEquals(LyricsUiState.Unavailable, coordinator.state.value)

        // Nova tentativa de X (X2) termina Unavailable.
        coordinator.requestLyrics(request("v-x", title = "X"))
        runCurrent()
        api.complete(1, unavailable)
        runCurrent()
        assertEquals(LyricsUiState.Unavailable, coordinator.state.value)

        // Retry explícito de X cria X3.
        coordinator.retry()
        assertEquals(LyricsUiState.Loading, coordinator.state.value)
        runCurrent()

        // Resposta antiga de X1 não pode sobrescrever o Loading de X3.
        api.complete(0, oldResponse)
        runCurrent()
        assertEquals(4, api.calls.size)
        assertEquals(LyricsUiState.Loading, coordinator.state.value)

        // X3 responde e publica o resultado atual.
        api.complete(0, newResponse)
        runCurrent()
        val loaded = coordinator.state.value as LyricsUiState.Loaded
        assertEquals(newResponse.lines, loaded.lines)
        assertNotEquals(oldResponse.lines, loaded.lines)
    }

    @Test
    fun changingTrackCancelsPreviousRequest() = runTest {
        val gateA = CompletableDeferred<TrackLyricsResponse>()
        val gateB = CompletableDeferred<TrackLyricsResponse>()
        val cancelledTitles = mutableListOf<String>()
        val api = fakeApi { call ->
            val gate = if (call.title == "A") gateA else gateB
            try {
                gate.await()
            } catch (e: CancellationException) {
                cancelledTitles += call.title
                throw e
            }
        }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v-a", title = "A"))
        runCurrent()
        assertEquals(LyricsUiState.Loading, coordinator.state.value)

        coordinator.requestLyrics(request("v-b", title = "B"))
        runCurrent()

        assertTrue(cancelledTitles.contains("A"))
        assertEquals(LyricsUiState.Loading, coordinator.state.value)

        val responseB = syncedResponse(1.0 to "B")
        gateB.complete(responseB)
        runCurrent()

        val loaded = coordinator.state.value as LyricsUiState.Loaded
        assertEquals(responseB.lines, loaded.lines)
    }

    @Test
    fun lateResponseFromOldTrackDoesNotOverwriteNewTrack() = runTest {
        val api = manualApi()
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)
        val responseA = syncedResponse(1.0 to "A")
        val responseB = syncedResponse(2.0 to "B")

        coordinator.requestLyrics(request("v-a", title = "A"))
        runCurrent()
        coordinator.requestLyrics(request("v-b", title = "B"))
        runCurrent()
        assertEquals(2, api.calls.size)

        // B responde primeiro.
        api.complete(1, responseB)
        runCurrent()
        assertEquals(
            responseB.lines,
            (coordinator.state.value as LyricsUiState.Loaded).lines
        )

        // A responde atrasada e deve ser ignorada.
        api.complete(0, responseA)
        runCurrent()
        val finalState = coordinator.state.value as LyricsUiState.Loaded
        assertEquals(responseB.lines, finalState.lines)
        assertNotEquals(responseA.lines, finalState.lines)
    }

    @Test
    fun cancelledRequestResponseDoesNotOverwriteNewTrackLoadingState() = runTest {
        val api = manualApi()
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)
        val responseA = syncedResponse(1.0 to "A")
        val responseB = syncedResponse(2.0 to "B")

        coordinator.requestLyrics(request("v-a", title = "A"))
        runCurrent()
        coordinator.requestLyrics(request("v-b", title = "B"))
        runCurrent()
        assertEquals(LyricsUiState.Loading, coordinator.state.value)

        api.complete(0, responseA)
        runCurrent()
        assertEquals(LyricsUiState.Loading, coordinator.state.value)

        api.complete(0, responseB)
        runCurrent()
        assertEquals(
            responseB.lines,
            (coordinator.state.value as LyricsUiState.Loaded).lines
        )
    }

    @Test
    fun clearResetsStateAndCancelsActiveRequest() = runTest {
        val gate = CompletableDeferred<TrackLyricsResponse>()
        var cancelled = false
        val api = fakeApi {
            try {
                gate.await()
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1"))
        runCurrent()
        assertEquals(LyricsUiState.Loading, coordinator.state.value)

        coordinator.clear()
        assertEquals(LyricsUiState.Idle, coordinator.state.value)

        runCurrent()
        assertTrue(cancelled)
        assertEquals(LyricsUiState.Idle, coordinator.state.value)
    }

    @Test
    fun cancellationExceptionIsNotConvertedToError() = runTest {
        val api = fakeApi { throw CancellationException("cancelada") }
        val coordinator = LyricsCoordinator(TrackLyricsRepository(api), backgroundScope)

        coordinator.requestLyrics(request("v1"))
        runCurrent()

        assertEquals(LyricsUiState.Idle, coordinator.state.value)
    }
}
