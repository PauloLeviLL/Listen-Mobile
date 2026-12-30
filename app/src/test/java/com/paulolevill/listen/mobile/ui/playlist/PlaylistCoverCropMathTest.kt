package com.paulolevill.listen.mobile.ui.playlist

import com.paulolevill.listen.mobile.data.auth.AuthUiState
import com.paulolevill.listen.mobile.data.playlist.FakeLocalPlaylistSource
import com.paulolevill.listen.mobile.data.playlist.FakeRemotePlaylistSource
import com.paulolevill.listen.mobile.data.playlist.InMemoryPlaylistCoverStore
import com.paulolevill.listen.mobile.data.playlist.Playlist
import com.paulolevill.listen.mobile.data.playlist.PlaylistCoordinator
import com.paulolevill.listen.mobile.data.playlist.PlaylistListUiState
import com.paulolevill.listen.mobile.data.playlist.uploadPlaylistCoverBytes
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistCoverCropMathTest {

    @Test
    fun `computeBaseFillScale preenche moldura para paisagem retrato e quadrada`() {
        assertEquals(0.5f, computeBaseFillScale(1600, 800, 400f), 0.0001f)
        assertEquals(0.5f, computeBaseFillScale(800, 1600, 400f), 0.0001f)
        assertEquals(0.4f, computeBaseFillScale(1000, 1000, 400f), 0.0001f)
    }

    @Test
    fun `clampCropOffsets impede bordas vazias dentro da moldura`() {
        val (clampedX, clampedY) = clampCropOffsets(
            imageWidth = 1600,
            imageHeight = 800,
            frameSizePx = 400f,
            scale = 1f,
            offsetX = 999f,
            offsetY = 999f
        )
        // Paisagem 2:1 na moldura 400 -> largura exibida 800 (sobra 200 cada lado), altura exibida 400 (sobra 0).
        assertEquals(200f, clampedX, 0.01f)
        assertEquals(0f, clampedY, 0.01f)
    }

    @Test
    fun `computeSourceCropRect centralizado em imagem paisagem recorta quadrado central`() {
        val rect = computeSourceCropRect(
            imageWidth = 1600,
            imageHeight = 800,
            frameSizePx = 400f,
            scale = 1f,
            offsetX = 0f,
            offsetY = 0f
        )
        assertEquals(CoverCropRect(left = 400, top = 0, width = 800, height = 800), rect)
    }

    @Test
    fun `computeSourceCropRect aplica pan e zoom corretamente`() {
        val rect = computeSourceCropRect(
            imageWidth = 1000,
            imageHeight = 1000,
            frameSizePx = 500f,
            scale = 2f,
            offsetX = -100f,
            offsetY = 50f
        )
        assertEquals(500, rect.width)
        assertEquals(500, rect.height)
        assertEquals(350, rect.left)
        assertEquals(200, rect.top)
    }

    @Test
    fun `applyRemoteCoverUpdate atualiza customCoverUrl coverUrl e limpa coverId`() = runTest {
        val user = UserProfileResponse(id = "user-1", username = "paulo")
        val authState = MutableStateFlow<AuthUiState>(AuthUiState.LoggedIn(user))
        val remote = FakeRemotePlaylistSource().apply {
            playlistsResult = ApiResult.Success(
                listOf(
                    Playlist(
                        id = "pl-1",
                        name = "Favoritas",
                        createdAt = 1L,
                        coverId = "sunset",
                        coverUrl = "https://tracks.example.com/auto.jpg",
                        isRemote = true
                    )
                )
            )
        }
        val coordinator = PlaylistCoordinator(
            localSource = FakeLocalPlaylistSource(),
            remoteSource = remote,
            coverStore = InMemoryPlaylistCoverStore(),
            authState = authState
        )
        coordinator.onAuthStateChanged(authState.value)

        val updated = coordinator.applyRemoteCoverUpdate(
            playlistId = "pl-1",
            customCoverUrl = "https://cdn.example.com/playlists/pl-1/cover.jpg",
            coverUrl = "https://cdn.example.com/playlists/pl-1/cover.jpg",
            updatedAtUtc = "2026-12-29T20:30:00Z"
        )

        assertEquals("https://cdn.example.com/playlists/pl-1/cover.jpg", updated?.customCoverUrl)
        assertEquals("https://cdn.example.com/playlists/pl-1/cover.jpg", updated?.coverUrl)
        assertEquals(null, updated?.coverId)
        val listState = coordinator.listState.value as PlaylistListUiState.Success
        assertEquals("https://cdn.example.com/playlists/pl-1/cover.jpg", listState.playlists.first().customCoverUrl)
    }

    @Test
    fun `computeSourceCropRect em extremos de pan atinge exatamente as bordas da imagem`() {
        val rightEdge = computeSourceCropRect(
            imageWidth = 1600,
            imageHeight = 800,
            frameSizePx = 400f,
            scale = 1f,
            offsetX = -9999f,
            offsetY = 0f
        )
        assertEquals(CoverCropRect(left = 800, top = 0, width = 800, height = 800), rightEdge)

        val leftEdge = computeSourceCropRect(
            imageWidth = 1600,
            imageHeight = 800,
            frameSizePx = 400f,
            scale = 1f,
            offsetX = 9999f,
            offsetY = 0f
        )
        assertEquals(CoverCropRect(left = 0, top = 0, width = 800, height = 800), leftEdge)
    }

    @Test
    fun `uploadPlaylistCoverBytes rejeita imagem vazia ou maior que 5MB`() = runTest {
        val fakeApi = com.paulolevill.listen.mobile.data.auth.FakeListenApi()
        assertTrue(uploadPlaylistCoverBytes(fakeApi, "pl-1", ByteArray(0)) is ApiResult.InvalidResponse)
        assertTrue(
            uploadPlaylistCoverBytes(
                fakeApi,
                "pl-1",
                ByteArray(MAX_PLAYLIST_COVER_BYTES + 1)
            ) is ApiResult.InvalidResponse
        )
    }
}
