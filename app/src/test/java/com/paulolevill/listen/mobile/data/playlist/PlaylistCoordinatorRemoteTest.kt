package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.auth.AuthUiState
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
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
    fun migrationRefresh_updatesLibraryForCurrentSession() = runTest {
        val session = AuthUiState.LoggedIn(user("u1"))
        authState.value = session
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("before")))
        coordinator.onAuthStateChanged(session)
        assertEquals(listOf("before"), successIds(coordinator.listState.value))

        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("migrated")))
        coordinator.refreshAfterMigration(session)

        assertEquals(listOf("migrated"), successIds(coordinator.listState.value))
        assertEquals(2, remoteSource.getPlaylistsCalls)
    }

    @Test
    fun migrationRefresh_discardsResponseFromPreviousSessionOfSameAccount() = runTest {
        val oldSession = AuthUiState.LoggedIn(user("u1"))
        authState.value = oldSession
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("initial")))
        coordinator.onAuthStateChanged(oldSession)

        val gate = CompletableDeferred<Unit>()
        remoteSource.playlistsGate = gate
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("old-result")))
        val oldRefresh = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.refreshAfterMigration(oldSession)
        }

        // StateFlow só substitui LoggedIn por outra instância igual depois
        // de uma transição observável de sessão, como no fluxo real.
        authState.value = AuthUiState.LoggedOut
        val currentSession = AuthUiState.LoggedIn(user("u1"))
        authState.value = currentSession
        remoteSource.playlistsGate = null
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("current-result")))
        coordinator.refreshAfterMigration(currentSession)

        assertEquals(listOf("current-result"), successIds(coordinator.listState.value))

        gate.complete(Unit)
        oldRefresh.join()

        assertEquals(listOf("current-result"), successIds(coordinator.listState.value))
        assertEquals(3, remoteSource.getPlaylistsCalls)
    }

    @Test
    fun migrationRefresh_doesNotStartForStaleSession() = runTest {
        val oldSession = AuthUiState.LoggedIn(user("u1"))
        authState.value = oldSession
        coordinator.onAuthStateChanged(oldSession)

        authState.value = AuthUiState.LoggedOut
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.refreshAfterMigration(oldSession)

        assertEquals(1, remoteSource.getPlaylistsCalls)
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

    // -------------------------------------------------------------------------
    // Escritas (C3)
    // -------------------------------------------------------------------------

    @Test
    fun createLoggedIn_callsRemoteOnly_andPatchesList() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("p1")))
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        remoteSource.createResult = ApiResult.Success(remotePlaylist("p2"))

        val result = coordinator.createPlaylist("Nova")

        assertTrue(result is PlaylistWriteResult.Success)
        assertEquals("p2", (result as PlaylistWriteResult.Success).playlist.id)
        assertEquals(listOf("p1", "p2"), successIds(coordinator.listState.value))
        assertEquals("Nova", remoteSource.lastCreateName)
        assertEquals(1, remoteSource.createPlaylistCalls)

        // A criação remota nunca toca o armazenamento local.
        assertEquals(0, localSource.createPlaylistCalls)
    }

    @Test
    fun createLoggedOut_usesLocalOnly() = runTest {
        val result = coordinator.createPlaylist("Local")

        assertTrue(result is PlaylistWriteResult.Success)
        assertEquals("fake-1", (result as PlaylistWriteResult.Success).playlist.id)
        assertEquals(1, localSource.createPlaylistCalls)
        assertEquals(0, remoteSource.createPlaylistCalls)

        val state = coordinator.listState.value as PlaylistListUiState.Success
        assertEquals(listOf("fake-1"), state.playlists.map { it.id })
    }

    @Test
    fun createBlankName_doesNotCallRemoteNorLocal() = runTest {
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        val result = coordinator.createPlaylist("   ")

        assertTrue(result is PlaylistWriteResult.Error)
        assertEquals(0, remoteSource.createPlaylistCalls)
        assertEquals(0, localSource.createPlaylistCalls)
    }

    @Test
    fun create_httpError_prefersApiMessage_andKeepsList() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("p1")))
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        remoteSource.createResult = ApiResult.HttpError(
            code = 400,
            message = "HTTP 400",
            apiMessage = "Nome inválido."
        )

        val result = coordinator.createPlaylist("Nova")

        assertTrue(result is PlaylistWriteResult.Error)
        assertEquals("Nome inválido.", (result as PlaylistWriteResult.Error).message)
        assertEquals(listOf("p1"), successIds(coordinator.listState.value))
        assertEquals(0, localSource.createPlaylistCalls)
    }

    @Test
    fun create_httpErrorWithoutApiMessage_usesOperationFallback() = runTest {
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        remoteSource.createResult = ApiResult.HttpError(500, null)

        val result = coordinator.createPlaylist("Nova")

        assertEquals(
            "Não foi possível criar a playlist.",
            (result as PlaylistWriteResult.Error).message
        )
    }

    @Test
    fun create_networkError_returnsConnectionMessage() = runTest {
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        remoteSource.createResult = ApiResult.NetworkError(null)

        val result = coordinator.createPlaylist("Nova")

        assertEquals(
            "Sem conexão com a internet. Verifique sua conexão e tente novamente.",
            (result as PlaylistWriteResult.Error).message
        )
    }

    @Test
    fun create_timeout_returnsTimeoutMessage() = runTest {
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        remoteSource.createResult = ApiResult.Timeout(null)

        val result = coordinator.createPlaylist("Nova")

        assertEquals(
            "A conexão demorou demais. Tente novamente.",
            (result as PlaylistWriteResult.Error).message
        )
    }

    @Test
    fun create_accountSwitchDuringRequest_isDiscarded() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("rA")))
        authState.value = AuthUiState.LoggedIn(user("a"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("a")))

        // Criação em voo para a conta A.
        val gate = CompletableDeferred<Unit>()
        remoteSource.createGate = gate
        remoteSource.createResult = ApiResult.Success(remotePlaylist("rNew"))

        val deferred = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.createPlaylist("Nova")
        }

        // Troca para a conta B enquanto a criação está em voo.
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("rB")))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("b")))
        assertEquals(listOf("rB"), successIds(coordinator.listState.value))

        gate.complete(Unit)

        // O resultado da conta A é descartado; a lista da conta B permanece.
        assertTrue(deferred.await() is PlaylistWriteResult.Discarded)
        assertEquals(listOf("rB"), successIds(coordinator.listState.value))
    }

    @Test
    fun create_logoutDuringRequest_isDiscarded() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("rA")))
        authState.value = AuthUiState.LoggedIn(user("a"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("a")))

        val gate = CompletableDeferred<Unit>()
        remoteSource.createGate = gate
        remoteSource.createResult = ApiResult.Success(remotePlaylist("rNew"))

        val deferred = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.createPlaylist("Nova")
        }

        coordinator.onAuthStateChanged(AuthUiState.LoggedOut)

        gate.complete(Unit)

        assertTrue(deferred.await() is PlaylistWriteResult.Discarded)
        // A lista volta ao contexto local (vazio neste teste).
        assertEquals(PlaylistListUiState.Empty, coordinator.listState.value)
    }

    @Test
    fun createDuringFetch_invalidatesStaleFetch_andConverges() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("p1")))
        val fetchGate = CompletableDeferred<Unit>()
        remoteSource.playlistsGate = fetchGate
        authState.value = AuthUiState.LoggedIn(user("u1"))

        val fetchJob = launch(start = CoroutineStart.UNDISPATCHED) {
            coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))
        }
        assertEquals(PlaylistListUiState.Loading, coordinator.listState.value)

        // A criação conclui enquanto a busca está em voo: não há lista
        // patchável (Loading), então o coordinator recarrega.
        remoteSource.createResult = ApiResult.Success(remotePlaylist("p2"))
        remoteSource.playlistsGate = null
        remoteSource.playlistsResult = ApiResult.Success(
            listOf(remotePlaylist("p1"), remotePlaylist("p2"))
        )

        val result = coordinator.createPlaylist("Nova")

        assertTrue(result is PlaylistWriteResult.Success)

        fetchGate.complete(Unit)
        fetchJob.join()

        // A busca antiga (geração invalidada pela escrita) não publica; a
        // recarga traz a playlist criada.
        assertEquals(listOf("p1", "p2"), successIds(coordinator.listState.value))
    }

    @Test
    fun renameLoggedIn_sendsTrimmedName_andPatchesList() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(
            listOf(remotePlaylist("p1"), remotePlaylist("p2"))
        )
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        remoteSource.renameResult = ApiResult.Success(
            Playlist(id = "p1", name = "Novo nome", createdAt = 0L, isRemote = true)
        )

        val result = coordinator.renamePlaylist("p1", "  Novo nome  ")

        assertTrue(result is PlaylistWriteResult.Success)
        assertEquals("Novo nome", (result as PlaylistWriteResult.Success).playlist.name)
        assertEquals("p1", remoteSource.lastRenameId)
        assertEquals("Novo nome", remoteSource.lastRenameName)
        assertEquals(1, remoteSource.renamePlaylistCalls)
        assertEquals(0, localSource.renamePlaylistCalls)

        val state = coordinator.listState.value as PlaylistListUiState.Success
        assertEquals("Novo nome", state.playlists.first { it.id == "p1" }.name)
        assertEquals("Playlist p2", state.playlists.first { it.id == "p2" }.name)
    }

    @Test
    fun renameLoggedIn_appliesCoverMirrorToRenamedItem() = runTest {
        coverStore.setCoverId("u1", "p1", "sunset")
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("p1")))
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        remoteSource.renameResult = ApiResult.Success(
            Playlist(id = "p1", name = "Novo nome", createdAt = 0L, isRemote = true)
        )

        val result = coordinator.renamePlaylist("p1", "Novo nome")

        assertEquals(
            "sunset",
            (result as PlaylistWriteResult.Success).playlist.coverId
        )
    }

    @Test
    fun renameBlankName_doesNotCallRemote() = runTest {
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        val result = coordinator.renamePlaylist("p1", "   ")

        assertTrue(result is PlaylistWriteResult.Error)
        assertEquals(0, remoteSource.renamePlaylistCalls)
    }

    @Test
    fun rename_httpError_keepsListUnchanged() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("p1")))
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        remoteSource.renameResult = ApiResult.HttpError(
            code = 404,
            message = "HTTP 404",
            apiMessage = "Playlist não encontrada."
        )

        val result = coordinator.renamePlaylist("p1", "Novo")

        assertEquals(
            "Playlist não encontrada.",
            (result as PlaylistWriteResult.Error).message
        )
        assertEquals(listOf("p1"), successIds(coordinator.listState.value))
    }

    @Test
    fun rename_accountSwitchDuringRequest_isDiscarded() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("rA")))
        authState.value = AuthUiState.LoggedIn(user("a"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("a")))

        val gate = CompletableDeferred<Unit>()
        remoteSource.renameGate = gate
        remoteSource.renameResult = ApiResult.Success(
            Playlist(id = "rA", name = "Renomeada", createdAt = 0L, isRemote = true)
        )

        val deferred = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.renamePlaylist("rA", "Renomeada")
        }

        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("rB")))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("b")))

        gate.complete(Unit)

        assertTrue(deferred.await() is PlaylistWriteResult.Discarded)
        assertEquals(listOf("rB"), successIds(coordinator.listState.value))
    }

    @Test
    fun renameLoggedOut_usesLocalOnly() = runTest {
        localSource.createPlaylist("Local")

        val result = coordinator.renamePlaylist("fake-1", "Novo nome")

        assertTrue(result is PlaylistWriteResult.Success)
        assertEquals("Novo nome", (result as PlaylistWriteResult.Success).playlist.name)
        assertEquals(1, localSource.renamePlaylistCalls)
        assertEquals(0, remoteSource.renamePlaylistCalls)

        val state = coordinator.listState.value as PlaylistListUiState.Success
        assertEquals("Novo nome", state.playlists.single().name)
    }

    @Test
    fun deleteLoggedIn_removesFromList_cleansCoverOnlyForThatUser_resetsDetail() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(
            listOf(remotePlaylist("p1"), remotePlaylist("p2"))
        )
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

        // Espelhos de duas contas sobre a mesma playlist.
        coverStore.setCoverId("u1", "p1", "sunset")
        coverStore.setCoverId("u2", "p1", "ocean")

        val result = coordinator.deletePlaylist("p1")

        assertTrue(result is PlaylistWriteResult.Deleted)
        assertEquals("p1", remoteSource.lastDeleteId)
        assertEquals(1, remoteSource.deletePlaylistCalls)

        assertEquals(listOf("p2"), successIds(coordinator.listState.value))
        assertEquals(PlaylistDetailUiState.Idle, coordinator.detailState.value)

        // A capa foi removida apenas da conta atual.
        assertNull(coverStore.getCoverId("u1", "p1"))
        assertEquals("ocean", coverStore.getCoverId("u2", "p1"))
    }

    @Test
    fun deleteLastPlaylist_transitionsToEmpty() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("p1")))
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        val result = coordinator.deletePlaylist("p1")

        assertTrue(result is PlaylistWriteResult.Deleted)
        assertEquals(PlaylistListUiState.Empty, coordinator.listState.value)
    }

    @Test
    fun delete_httpError_keepsListAndCover() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("p1")))
        coverStore.setCoverId("u1", "p1", "sunset")
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        remoteSource.deleteResult = ApiResult.HttpError(
            code = 404,
            message = "HTTP 404",
            apiMessage = "Playlist não encontrada."
        )

        val result = coordinator.deletePlaylist("p1")

        assertEquals(
            "Playlist não encontrada.",
            (result as PlaylistWriteResult.Error).message
        )
        assertEquals(listOf("p1"), successIds(coordinator.listState.value))
        assertEquals("sunset", coverStore.getCoverId("u1", "p1"))
    }

    @Test
    fun delete_accountSwitchDuringRequest_isDiscarded() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("rA")))
        coverStore.setCoverId("a", "rA", "sunset")
        authState.value = AuthUiState.LoggedIn(user("a"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("a")))

        val gate = CompletableDeferred<Unit>()
        remoteSource.deleteGate = gate

        val deferred = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.deletePlaylist("rA")
        }

        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("rB")))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("b")))

        gate.complete(Unit)

        assertTrue(deferred.await() is PlaylistWriteResult.Discarded)
        assertEquals(listOf("rB"), successIds(coordinator.listState.value))
        // O espelho da conta A não foi tocado pela operação descartada.
        assertEquals("sunset", coverStore.getCoverId("a", "rA"))
    }

    @Test
    fun deleteLoggedOut_isDiscarded() = runTest {
        val result = coordinator.deletePlaylist("fake-1")

        assertTrue(result is PlaylistWriteResult.Discarded)
        assertEquals(0, remoteSource.deletePlaylistCalls)
    }

    @Test
    fun coverLoggedIn_writesMirrorAndPatchesList_preservingCoverUrl() = runTest {
        remoteSource.playlistsResult = ApiResult.Success(
            listOf(remotePlaylist("p1", coverUrl = "https://img/p1.jpg"))
        )
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        val updated = coordinator.updateCover("p1", "sunset")

        assertEquals("sunset", updated?.coverId)
        assertEquals("sunset", coverStore.getCoverId("u1", "p1"))
        assertEquals(0, localSource.updateCoverCalls)

        val item = (coordinator.listState.value as PlaylistListUiState.Success)
            .playlists.single()
        assertEquals("sunset", item.coverId)
        // O coverUrl remoto permanece como fallback.
        assertEquals("https://img/p1.jpg", item.coverUrl)
    }

    @Test
    fun coverLoggedIn_defaultChoiceClearsMirror_keepsCoverUrlFallback() = runTest {
        coverStore.setCoverId("u1", "p1", "sunset")
        remoteSource.playlistsResult = ApiResult.Success(
            listOf(remotePlaylist("p1", coverUrl = "https://img/p1.jpg"))
        )
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        val updated = coordinator.updateCover("p1", null)

        assertNull(updated?.coverId)
        assertNull(coverStore.getCoverId("u1", "p1"))

        val item = (coordinator.listState.value as PlaylistListUiState.Success)
            .playlists.single()
        assertNull(item.coverId)
        assertEquals("https://img/p1.jpg", item.coverUrl)
    }

    @Test
    fun coverLoggedIn_doesNotAffectOtherAccountsMirror() = runTest {
        coverStore.setCoverId("u2", "p1", "ocean")
        remoteSource.playlistsResult = ApiResult.Success(listOf(remotePlaylist("p1")))
        authState.value = AuthUiState.LoggedIn(user("u1"))
        coordinator.onAuthStateChanged(AuthUiState.LoggedIn(user("u1")))

        coordinator.updateCover("p1", "sunset")

        assertEquals("ocean", coverStore.getCoverId("u2", "p1"))
        assertEquals("sunset", coverStore.getCoverId("u1", "p1"))
    }

    @Test
    fun coverLoggedOut_usesLocalSource() = runTest {
        localSource.createPlaylist("Local")

        val updated = coordinator.updateCover("fake-1", "sunset")

        assertEquals("sunset", updated?.coverId)
        assertEquals(1, localSource.updateCoverCalls)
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
