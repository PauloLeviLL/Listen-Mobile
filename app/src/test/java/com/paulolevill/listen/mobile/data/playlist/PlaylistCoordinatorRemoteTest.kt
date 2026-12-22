package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.auth.AuthUiState
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PlaylistCoordinatorRemoteTest {

    private lateinit var localSource: FakeLocalPlaylistSource
    private lateinit var remoteSource: FakeRemotePlaylistSource
    private lateinit var coverStore: InMemoryPlaylistCoverStore
    private lateinit var authState: MutableStateFlow<AuthUiState>
    private lateinit var coordinator: PlaylistCoordinator

    @Before
    fun setUp() {
        localSource = FakeLocalPlaylistSource()
        remoteSource = FakeRemotePlaylistSource()
        coverStore = InMemoryPlaylistCoverStore()
        authState = MutableStateFlow(AuthUiState.LoggedOut)
        coordinator = PlaylistCoordinator(
            localSource = localSource,
            remoteSource = remoteSource,
            coverStore = coverStore,
            authState = authState
        )
    }

    @Test
    fun loggedOut_usesOnlyLocalSource() = runTest {
        localSource.createPlaylist("Local 1")
        localSource.createPlaylist("Local 2")
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("rRemote")))

        coordinator.onAuthStateChanged(AuthUiState.LoggedOut)

        val state = coordinator.listState.value as PlaylistListUiState.Success
        assertEquals(listOf("fake-1", "fake-2"), state.playlists.map { it.id })
        assertEquals(0, remoteSource.getPlaylistsCalls)
    }

    @Test
    fun loggedIn_usesOnlyRemoteSource() = runTest {
        localSource.createPlaylist("Local 1")
        remoteSource.playlistsResult = ApiResult.Success(
            listOf(remotePlaylist("r1"), remotePlaylist("r2"))
        )

        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        assertEquals(listOf("r1", "r2"), successIds(coordinator.listState.value))
        assertEquals(0, localSource.getPlaylistsCalls)
    }

    @Test
    fun remoteFailure_doesNotShowLocalData() = runTest {
        localSource.createPlaylist("Local 1")
        remoteSource.playlistsResult = ApiResult.HttpError(500, null)

        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        val state = coordinator.listState.value
        assertTrue(state is PlaylistListUiState.Error)
        assertEquals(
            "Não foi possível carregar suas playlists.",
            (state as PlaylistListUiState.Error).message
        )
        assertEquals(0, localSource.getPlaylistsCalls)
    }

    @Test
    fun accountSwitch_invalidatesPreviousAccountData() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("rA")))
        authState.value = AuthUiState.LoggedIn(user("a"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("a")))
        assertEquals(listOf("rA"), successIds(coordinator.listState.value))

        // Fluxo real do AuthSession: logout antes do próximo login.
        coordinator.onAuthStateChanged(AuthUiState.LoggedOut)
        assertEquals(PlaylistListUiState.Empty, coordinator.listState.value)

        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("rB")))
        authState.value = AuthUiState.LoggedIn(user("b"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("b")))

        assertEquals(listOf("rB"), successIds(coordinator.listState.value))
        assertEquals(2, remoteSource.getPlaylistsCalls)
    }

    @Test
    fun staleResponseFromPreviousAccount_doesNotUpdateState() = runTest {
        val gate = CompletableDeferred<Unit>()
        remoteSource.playlistsGate = gate
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("rA")))

        val jobA = launch(start = CoroutineStart.UNDISPATCHED) {
            coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("a")))
        }

        // Troca para a conta B enquanto a resposta de A ainda está em voo.
        remoteSource.playlistsGate = null
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("rB")))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("b")))

        assertEquals(listOf("rB"), successIds(coordinator.listState.value))

        gate.complete(Unit)
        jobA.join()

        // A resposta atrasada de A não pode sobrescrever o estado de B.
        assertEquals(listOf("rB"), successIds(coordinator.listState.value))
    }

    @Test
    fun retry_recoversFromFailure() = runTest {
        authState.value = AuthUiState.LoggedIn(user("u1"))
        remoteSource.playlistsResult = ApiResult.HttpError(500, null)
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))
        assertTrue(coordinator.listState.value is PlaylistListUiState.Error)

        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("p1")))
        coordinator.retry()

        assertEquals(listOf("p1"), successIds(coordinator.listState.value))
    }

    @Test
    fun remoteDetail_loadsRealTracks() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("p1")))
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        remoteSource.detailResult = ApiResult.Success(
            RemotePlaylistDetail(
                playlist = remotePlaylist("p1"),
                tracks = listOf(track("v1"), track("v2"))
            )
        )
        coordinator.loadDetail("p1")

        val state = coordinator.detailState.value
        assertTrue(state is PlaylistDetailUiState.Success)
        assertEquals(2, (state as PlaylistDetailUiState.Success).tracks.size)
        assertEquals("v1", state.tracks[0].externalId)
        assertEquals(1, remoteSource.getPlaylistDetailCalls)
        assertEquals("p1", remoteSource.lastDetailPlaylistId)
    }

    @Test
    fun detail_withoutSession_doesNotCallRemote() = runTest {
        coordinator.loadDetail("p1")

        assertEquals(PlaylistDetailUiState.Idle, coordinator.detailState.value)
        assertEquals(0, remoteSource.getPlaylistDetailCalls)
    }

    @Test
    fun remoteDetail_httpError_prefersApiMessage() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("p1")))
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        remoteSource.detailResult = ApiResult.HttpError(
            code = 404,
            message = "HTTP 404",
            apiMessage = "Playlist não encontrada."
        )
        coordinator.loadDetail("p1")

        val state = coordinator.detailState.value
        assertTrue(state is PlaylistDetailUiState.Error)
        assertEquals(
            "Playlist não encontrada.",
            (state as PlaylistDetailUiState.Error).message
        )
    }

    @Test
    fun covers_followPriority_mirrorBeatsCoverUrl() = runTest {
        coverStore.setCoverId("u1", "p2", "sunset")
        remoteSource.playlistsResult = ApiResult.Success(
            listOf(
                remotePlaylist("p1", coverUrl = "https://img/p1.jpg"),
                remotePlaylist("p2", coverUrl = "https://img/p2.jpg"),
                remotePlaylist("p3")
            )
        )
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        val state = coordinator.listState.value as PlaylistListUiState.Success
        val p1 = state.playlists.first { it.id == "p1" }
        val p2 = state.playlists.first { it.id == "p2" }
        val p3 = state.playlists.first { it.id == "p3" }

        // Sem espelho: coverUrl remoto permanece como fallback.
        assertNull(p1.coverId)
        assertEquals("https://img/p1.jpg", p1.coverUrl)

        // Espelho tem prioridade; coverUrl continua disponível no modelo.
        assertEquals("sunset", p2.coverId)
        assertEquals("https://img/p2.jpg", p2.coverUrl)

        // Sem espelho e sem coverUrl: UI usa a capa padrão (ambos nulos).
        assertNull(p3.coverId)
        assertNull(p3.coverUrl)
    }

    @Test
    fun coverStore_isIsolatedPerAccount() = runTest {
        coverStore.setCoverId("user-a", "p1", "sunset")
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("p1")))

        authState.value = AuthUiState.LoggedIn(user("user-b"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("user-b")))

        val state = coordinator.listState.value as PlaylistListUiState.Success
        assertNull(state.playlists.single().coverId)
    }

    @Test
    fun logout_invalidatesRemoteStateAndDetail_butKeepsCoverStore() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("p1")))
        remoteSource.detailResult = ApiResult.Success(
            RemotePlaylistDetail(
                playlist = remotePlaylist("p1"),
                tracks = listOf(track("v1"))
            )
        )
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))
        coordinator.loadDetail("p1")
        assertTrue(coordinator.detailState.value is PlaylistDetailUiState.Success)

        coverStore.setCoverId("u1", "p1", "sunset")

        coordinator.onAuthStateChanged(AuthUiState.LoggedOut)

        // Dados remotos em memória invalidados...
        assertEquals(PlaylistListUiState.Empty, coordinator.listState.value)
        assertEquals(PlaylistDetailUiState.Idle, coordinator.detailState.value)

        // ...mas o armazenamento persistente de capas é preservado.
        assertEquals("sunset", coverStore.getCoverId("u1", "p1"))
    }

    @Test
    fun remoteEmptyList_publishesEmptyState() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(emptyList())

        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        // Estado vazio apenas quando a consulta tem sucesso com lista
        // vazia — base para o perfil diferenciar vazio de falha.
        assertEquals(PlaylistListUiState.Empty, coordinator.listState.value)
    }

    @Test
    fun localCreationWhileLoggedIn_isReplacedByRemoteRefresh() = runTest {
        // Comportamento transitório documentado na C2: criação local
        // enquanto autenticado não integra a visão remota e é
        // substituída a cada carregamento remoto.
        localSource.createPlaylist("Local autenticada")
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("r1")))

        // No app real, o flow de auth e o coordinator ficam sincronizados
        // pelo LaunchedEffect; o teste replica essa ligação (retry lê o
        // mesmo flow injetado que a UI usa).
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))
        assertEquals(listOf("r1"), successIds(coordinator.listState.value))

        coordinator.retry()

        assertEquals(listOf("r1"), successIds(coordinator.listState.value))

        // A playlist local permanece no armazenamento local (preservada
        // como fonte da migração — nenhuma exclusão foi feita).
        assertEquals(1, localSource.getPlaylists().size)
    }

    private fun user(id: String) = UserProfileResponse(
        id = id,
        username = "user-$id",
        name = "User $id",
        displayName = "User $id",
        email = "$id@listen.com"
    )

    private fun remotePlaylist(id: String, coverUrl: String? = null) = Playlist(
        id = id,
        name = "Playlist $id",
        createdAt = 0L,
        coverUrl = coverUrl,
        isRemote = true
    )

    private fun track(externalId: String) = YouTubeCatalogTrack(
        provider = "youtube",
        externalId = externalId,
        title = "Song $externalId",
        artist = "Eminem"
    )

    private fun successIds(state: PlaylistListUiState): List<String> =
        (state as PlaylistListUiState.Success).playlists.map { it.id }
}