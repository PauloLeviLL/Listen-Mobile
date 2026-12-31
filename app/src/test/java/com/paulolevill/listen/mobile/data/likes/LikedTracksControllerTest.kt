package com.paulolevill.listen.mobile.data.likes

import com.paulolevill.listen.mobile.data.remote.HomeApi
import com.paulolevill.listen.mobile.data.remote.HomeFeedRepository
import com.paulolevill.listen.mobile.data.remote.dto.AlbumLikeToggleResponse
import com.paulolevill.listen.mobile.data.remote.dto.LikeToggleResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationsResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecordListeningEventRequest
import com.paulolevill.listen.mobile.data.remote.dto.SearchQueryLogRequest
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.ui.home.HomeFeedLoadState
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import retrofit2.HttpException
import retrofit2.Response
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LikedTracksControllerTest {

    private class FakeHomeApi : HomeApi {
        var likedTracksResponse: List<YouTubeCatalogTrack> = emptyList()
        var loadLikesCalls = 0
        var toggleCalls = 0
        var toggleHandler: suspend (YouTubeCatalogTrack) -> LikeToggleResponse = { track ->
            LikeToggleResponse(externalId = track.externalId, isLiked = true)
        }

        override suspend fun getHomeRecommendations(): RecommendationsResponse =
            RecommendationsResponse()

        override suspend fun getLikedTracks(): List<YouTubeCatalogTrack> {
            loadLikesCalls += 1
            return likedTracksResponse
        }

        override suspend fun getListeningHistory(): List<YouTubeCatalogTrack> = emptyList()

        override suspend fun recordListeningEvent(request: RecordListeningEventRequest) = Unit

        override suspend fun recordRecommendationExposures(
            request: com.paulolevill.listen.mobile.data.remote.dto.RecordRecommendationExposuresRequest,
            authorization: String?
        ): Response<Unit> = Response.success(204, Unit)

        override suspend fun recordListeningHistory(track: YouTubeCatalogTrack) = Unit

        override suspend fun getPlayedPlaylists(): List<com.paulolevill.listen.mobile.data.remote.dto.PlayedPlaylistResponse> =
            emptyList()

        override suspend fun recordPlaylistPlay(playlistId: String) = Unit

        override suspend fun toggleLike(track: YouTubeCatalogTrack): LikeToggleResponse {
            toggleCalls += 1
            return toggleHandler(track)
        }

        override suspend fun getLikedAlbums(): List<RecommendedAlbumResponse> = emptyList()

        override suspend fun toggleLikedAlbum(album: RecommendedAlbumResponse): AlbumLikeToggleResponse =
            AlbumLikeToggleResponse(album.id, album.sourceProvider ?: "listen", album.sourceAlbumId ?: album.id, true)

        override suspend fun recordSearch(request: SearchQueryLogRequest) = Unit
    }

    private val ytTrack = YouTubeCatalogTrack(
        provider = "YouTube",
        externalId = "abc123",
        title = "Mesmo Titulo",
        artist = "Artista A"
    )

    private val otherProviderSameTitleAndId = YouTubeCatalogTrack(
        provider = "deezer",
        externalId = "abc123",
        title = "Mesmo Titulo",
        artist = "Artista B"
    )

    @Test
    fun `trackLikeKey normaliza provider e externalId e rejeita vazios`() {
        assertEquals("youtube:abc123", trackLikeKey(" YouTube ", " abc123 "))
        assertNull(trackLikeKey("", "abc123"))
        assertNull(trackLikeKey("youtube", "   "))
        assertNull(trackLikeKey(null, "abc123"))
    }

    @Test
    fun `musicas com mesmo titulo e id mas provedores diferentes nao compartilham curtida`() =
        runTest {
            val api = FakeHomeApi().apply { likedTracksResponse = listOf(ytTrack) }
            val controller = createController(api)

            controller.setAuthenticated("user-1")
            advanceUntilIdle()

            assertTrue(controller.state.value.isLiked(ytTrack))
            assertFalse(controller.state.value.isLiked(otherProviderSameTitleAndId))
        }

    @Test
    fun `atualizacao otimista ocorre imediatamente e falha faz rollback com feedback`() =
        runTest {
            val deferred = CompletableDeferred<LikeToggleResponse>()
            val api = FakeHomeApi().apply {
                likedTracksResponse = emptyList()
                toggleHandler = { deferred.await() }
            }
            val messages = mutableListOf<String>()
            val controller = createController(api, onFeedback = messages::add)

            controller.setAuthenticated("user-1")
            advanceUntilIdle()

            controller.toggleLike(ytTrack)
            // Otimista: ja esta curtida antes da API responder.
            assertTrue(controller.state.value.isLiked(ytTrack))
            assertEquals(1, controller.state.value.likedTracks.size)

            deferred.completeExceptionally(IOException("boom"))
            advanceUntilIdle()

            // Rollback aplicado e feedback enviado.
            assertFalse(controller.state.value.isLiked(ytTrack))
            assertTrue(controller.state.value.likedTracks.isEmpty())
            assertEquals(1, messages.size)
        }

    @Test
    fun `descurtir remove imediatamente e reconcilia com resposta do servidor`() = runTest {
        val api = FakeHomeApi().apply {
            likedTracksResponse = listOf(ytTrack)
            toggleHandler = { LikeToggleResponse(externalId = ytTrack.externalId, isLiked = false) }
        }
        val controller = createController(api)

        controller.setAuthenticated("user-1")
        advanceUntilIdle()
        assertTrue(controller.state.value.isLiked(ytTrack))

        controller.toggleLike(ytTrack)
        assertFalse(controller.state.value.isLiked(ytTrack))
        assertTrue(controller.state.value.likedTracks.isEmpty())

        advanceUntilIdle()
        assertFalse(controller.state.value.isLiked(ytTrack))
        assertEquals(HomeFeedLoadState.Empty, controller.state.value.loadState)
    }

    @Test
    fun `troca de conta limpa curtidas anteriores e carrega apenas nova conta`() = runTest {
        val api = FakeHomeApi().apply { likedTracksResponse = listOf(ytTrack) }
        val controller = createController(api)

        controller.setAuthenticated("user-1")
        advanceUntilIdle()
        assertTrue(controller.state.value.isLiked(ytTrack))
        assertEquals(1, api.loadLikesCalls)

        // Mesma conta nao dispara requisicao duplicada.
        controller.setAuthenticated("user-1")
        advanceUntilIdle()
        assertEquals(1, api.loadLikesCalls)

        // Nova conta com outra curtida.
        api.likedTracksResponse = listOf(otherProviderSameTitleAndId)
        controller.setAuthenticated("user-2")
        assertFalse(controller.state.value.isLiked(ytTrack))
        advanceUntilIdle()

        assertFalse(controller.state.value.isLiked(ytTrack))
        assertTrue(controller.state.value.isLiked(otherProviderSameTitleAndId))
        assertEquals(2, api.loadLikesCalls)
    }

    @Test
    fun `normalizeTrackForLike normaliza provider e externalId e limita metadados aos limites do banco`() {
        val longTitle = "T".repeat(400)
        val longArtist = "A".repeat(250)
        val longAlbum = "B".repeat(250)
        val longArtwork = "https://img.example/" + "x".repeat(600)

        val raw = YouTubeCatalogTrack(
            provider = "  YouTube  ",
            externalId = "  dQw4w9WgXcQ  ",
            title = "  $longTitle  ",
            artist = "  $longArtist  ",
            album = "  $longAlbum  ",
            durationSeconds = 213,
            artworkUrl = "  $longArtwork  "
        )

        val normalized = normalizeTrackForLike(raw)

        assertEquals("youtube", normalized.provider)
        assertEquals("dQw4w9WgXcQ", normalized.externalId)
        assertEquals(300, normalized.title.length)
        assertEquals(200, normalized.artist.length)
        assertEquals(200, normalized.album.length)
        assertEquals(512, normalized.artworkUrl.length)
    }

    @Test
    fun `toggleLike envia payload normalizado para a api`() = runTest {
        var sentTrack: YouTubeCatalogTrack? = null
        val api = FakeHomeApi().apply {
            toggleHandler = { track ->
                sentTrack = track
                LikeToggleResponse(externalId = track.externalId, isLiked = true)
            }
        }
        val controller = createController(api)

        controller.setAuthenticated("user-1")
        advanceUntilIdle()

        controller.toggleLike(
            YouTubeCatalogTrack(
                provider = " YouTube ",
                externalId = " abc123 ",
                title = " Musica ",
                artist = " Artista ",
                artworkUrl = "https://img/" + "a".repeat(700)
            )
        )
        advanceUntilIdle()

        assertEquals("youtube", sentTrack?.provider)
        assertEquals("abc123", sentTrack?.externalId)
        assertEquals("Musica", sentTrack?.title)
        assertEquals("Artista", sentTrack?.artist)
        assertEquals(512, sentTrack?.artworkUrl?.length)
    }

    @Test
    fun `toggleLike em HttpError 500 sem apiMessage expoe status HTTP e faz rollback`() = runTest {
        val errorBody = "".toResponseBody("application/json".toMediaType())
        val api = FakeHomeApi().apply {
            toggleHandler = {
                throw HttpException(Response.error<LikeToggleResponse>(500, errorBody))
            }
        }
        val messages = mutableListOf<String>()
        val controller = createController(api, onFeedback = messages::add)

        controller.setAuthenticated("user-1")
        advanceUntilIdle()

        controller.toggleLike(ytTrack)
        advanceUntilIdle()

        assertFalse(controller.state.value.isLiked(ytTrack))
        assertEquals(listOf("Não foi possível atualizar a curtida (HTTP 500)."), messages)
    }

    @Test
    fun `toggleLike em InvalidResponse exibe mensagem especifica e faz rollback`() = runTest {
        val api = FakeHomeApi().apply {
            toggleHandler = { throw SerializationException("bad json") }
        }
        val messages = mutableListOf<String>()
        val controller = createController(api, onFeedback = messages::add)

        controller.setAuthenticated("user-1")
        advanceUntilIdle()

        controller.toggleLike(ytTrack)
        advanceUntilIdle()

        assertFalse(controller.state.value.isLiked(ytTrack))
        assertEquals(listOf("Resposta inválida ao atualizar a curtida."), messages)
    }

    @Test
    fun `usuario deslogado nao chama api e recebe feedback`() = runTest {
        val api = FakeHomeApi()
        val messages = mutableListOf<String>()
        val controller = createController(api, onFeedback = messages::add)

        controller.setAuthenticated(null)
        controller.toggleLike(ytTrack)
        advanceUntilIdle()

        assertEquals(0, api.loadLikesCalls)
        assertEquals(0, api.toggleCalls)
        assertEquals(1, messages.size)
    }

    private fun TestScope.createController(
        api: FakeHomeApi,
        onFeedback: (String) -> Unit = {}
    ): LikedTracksController {
        val repo = HomeFeedRepository(api = api)
        return LikedTracksController(
            repository = repo,
            scope = this,
            onFeedback = onFeedback
        )
    }
}
