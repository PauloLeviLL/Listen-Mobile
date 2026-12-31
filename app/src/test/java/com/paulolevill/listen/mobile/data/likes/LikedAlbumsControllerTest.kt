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
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LikedAlbumsControllerTest {

    private class FakeHomeApi : HomeApi {
        var likedAlbumsResponse: List<RecommendedAlbumResponse> = emptyList()
        var loadCalls = 0
        var toggleCalls = 0
        var toggleHandler: suspend (RecommendedAlbumResponse) -> AlbumLikeToggleResponse = { album ->
            AlbumLikeToggleResponse(
                id = "${album.sourceProvider ?: "listen"}:${album.sourceAlbumId ?: album.id}",
                provider = album.sourceProvider ?: "listen",
                externalId = album.sourceAlbumId ?: album.id,
                isLiked = true
            )
        }

        override suspend fun getHomeRecommendations() = RecommendationsResponse()
        override suspend fun getLikedTracks(): List<YouTubeCatalogTrack> = emptyList()
        override suspend fun getListeningHistory(): List<YouTubeCatalogTrack> = emptyList()
        override suspend fun recordListeningEvent(request: RecordListeningEventRequest) = Unit
        override suspend fun recordRecommendationExposures(
            request: com.paulolevill.listen.mobile.data.remote.dto.RecordRecommendationExposuresRequest,
            authorization: String?
        ): retrofit2.Response<Unit> = retrofit2.Response.success(204, Unit)
        override suspend fun recordListeningHistory(track: YouTubeCatalogTrack) = Unit
        override suspend fun getPlayedPlaylists(): List<com.paulolevill.listen.mobile.data.remote.dto.PlayedPlaylistResponse> = emptyList()
        override suspend fun recordPlaylistPlay(playlistId: String) = Unit
        override suspend fun toggleLike(track: YouTubeCatalogTrack) = LikeToggleResponse(track.externalId, true)
        override suspend fun getLikedAlbums(): List<RecommendedAlbumResponse> {
            loadCalls += 1
            return likedAlbumsResponse
        }
        override suspend fun toggleLikedAlbum(album: RecommendedAlbumResponse): AlbumLikeToggleResponse {
            toggleCalls += 1
            return toggleHandler(album)
        }
        override suspend fun recordSearch(request: SearchQueryLogRequest) = Unit
    }

    private val albumA = RecommendedAlbumResponse(
        id = "deezer:100",
        title = "In Rainbows",
        artist = "Radiohead",
        artworkUrl = "https://img/ir.jpg",
        trackCount = 10,
        tracks = emptyList(),
        sourceProvider = "deezer",
        sourceAlbumId = "100",
        tracksLoaded = false
    )

    private val albumB = RecommendedAlbumResponse(
        id = "deezer:200",
        title = "OK Computer",
        artist = "Radiohead",
        artworkUrl = "https://img/ok.jpg",
        trackCount = 12,
        tracks = emptyList(),
        sourceProvider = "deezer",
        sourceAlbumId = "200",
        tracksLoaded = false
    )

    @Test
    fun `albumLikeKey prefixa album e nunca colide com trackLikeKey`() {
        assertEquals("album:deezer:100", albumLikeKey(" Deezer ", " 100 "))
        assertNotEquals(trackLikeKey("deezer", "100"), albumLikeKey("deezer", "100"))
        assertNull(albumLikeKey("deezer", "", "   "))
    }

    @Test
    fun `atualizacao otimista e rollback apos erro preservam estado consistente`() = runTest {
        val deferred = CompletableDeferred<AlbumLikeToggleResponse>()
        val api = FakeHomeApi().apply { toggleHandler = { deferred.await() } }
        val messages = mutableListOf<String>()
        val controller = createController(api, messages::add)

        controller.setAuthenticated("user-1")
        advanceUntilIdle()

        controller.toggleLike(albumA)
        assertTrue(controller.state.value.isLiked(albumA))
        assertEquals(1, controller.state.value.likedAlbums.size)

        deferred.completeExceptionally(IOException("offline"))
        advanceUntilIdle()

        assertFalse(controller.state.value.isLiked(albumA))
        assertTrue(controller.state.value.likedAlbums.isEmpty())
        assertEquals(1, messages.size)
    }

    @Test
    fun `descurtir album remove da lista e reconcilia com servidor`() = runTest {
        val api = FakeHomeApi().apply {
            likedAlbumsResponse = listOf(albumA)
            toggleHandler = { AlbumLikeToggleResponse("deezer:100", "deezer", "100", isLiked = false) }
        }
        val controller = createController(api)

        controller.setAuthenticated("user-1")
        advanceUntilIdle()
        assertTrue(controller.state.value.isLiked(albumA))

        controller.toggleLike(albumA)
        assertFalse(controller.state.value.isLiked(albumA))
        advanceUntilIdle()

        assertFalse(controller.state.value.isLiked(albumA))
        assertEquals(HomeFeedLoadState.Empty, controller.state.value.loadState)
    }

    @Test
    fun `troca de conta limpa albuns anteriores e ignora respostas antigas`() = runTest {
        val api = FakeHomeApi().apply { likedAlbumsResponse = listOf(albumA) }
        val controller = createController(api)

        controller.setAuthenticated("user-1")
        advanceUntilIdle()
        assertTrue(controller.state.value.isLiked(albumA))

        api.likedAlbumsResponse = listOf(albumB)
        controller.setAuthenticated("user-2")
        assertFalse(controller.state.value.isLiked(albumA))
        advanceUntilIdle()

        assertFalse(controller.state.value.isLiked(albumA))
        assertTrue(controller.state.value.isLiked(albumB))
    }

    @Test
    fun `usuario deslogado nao chama api e recebe feedback`() = runTest {
        val api = FakeHomeApi()
        val messages = mutableListOf<String>()
        val controller = createController(api, messages::add)

        controller.setAuthenticated(null)
        controller.toggleLike(albumA)
        advanceUntilIdle()

        assertEquals(0, api.loadCalls)
        assertEquals(0, api.toggleCalls)
        assertEquals(1, messages.size)
    }

    private fun TestScope.createController(
        api: FakeHomeApi,
        onFeedback: (String) -> Unit = {}
    ) = LikedAlbumsController(
        repository = HomeFeedRepository(api = api),
        scope = this,
        onFeedback = onFeedback
    )
}
