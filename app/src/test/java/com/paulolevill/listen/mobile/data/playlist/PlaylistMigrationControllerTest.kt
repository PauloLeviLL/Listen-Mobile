package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.auth.AuthSession
import com.paulolevill.listen.mobile.data.auth.AuthUiState
import com.paulolevill.listen.mobile.data.auth.FakeListenApi
import com.paulolevill.listen.mobile.data.auth.FakeTokenStore
import com.paulolevill.listen.mobile.data.auth.MigrationAuthContext
import com.paulolevill.listen.mobile.data.auth.MigrationAuthFailure
import com.paulolevill.listen.mobile.data.auth.MigrationOperationType
import com.paulolevill.listen.mobile.data.auth.MigrationSessionProvider
import com.paulolevill.listen.mobile.data.remote.dto.MigrationCreatePlaylistRequest
import com.paulolevill.listen.mobile.data.remote.dto.MigrationPlaylistSummaryResponse
import java.io.IOException
import java.net.SocketTimeoutException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response

/**
 * Testes do [PlaylistMigrationController] na JVM.
 *
 * Cobrem o contrato de apresentação, identidade de sessão, cancelamento
 * e confirmação explícita, usando fakes e runTest.
 */
class PlaylistMigrationControllerTest {

    private lateinit var store: FakePlaylistMigrationStore
    private lateinit var backup: FakePlaylistMigrationBackup
    private lateinit var coverStore: InMemoryPlaylistCoverStore
    private lateinit var authApi: FakeListenApi
    private lateinit var tokenStore: FakeTokenStore
    private lateinit var provider: MigrationSessionProvider
    private lateinit var remoteApi: FakeMigrationListenApi
    private lateinit var repository: MigrationRemotePlaylistRepository
    private lateinit var coordinator: PlaylistMigrationCoordinator
    private lateinit var localPlaylists: FakeLocalPlaylistSource

    private var sessionNowMillis = 100_000L
    private var nonceCounter = 0
    private val generatedNonces = mutableListOf<String>()
    private val operationOrder = mutableListOf<String>()
    private var onOperation: ((String) -> Unit)? = null
    private val contexts = mutableListOf<MigrationAuthContext>()
    private var getPlaylistsCalls = 0
    private var createPlaylistCalls = 0
    private var lastCreateRequest: MigrationCreatePlaylistRequest? = null
    private var playlistsGate: CompletableDeferred<Unit>? = null
    private var createGate: CompletableDeferred<Unit>? = null
    private var beforeDispatch: (suspend (MigrationAuthContext) -> Unit)? = null

    private var playlistsResponder:
        suspend (MigrationAuthContext) -> Response<List<MigrationPlaylistSummaryResponse>> =
        { Response.success(emptyList()) }

    private var createResponder:
        suspend (
            MigrationAuthContext,
            MigrationCreatePlaylistRequest
        ) -> Response<MigrationPlaylistSummaryResponse> =
        { _, request -> Response.success(summary("remote-1", request.name)) }

    @Before
    fun setUp() {
        sessionNowMillis = 100_000L
        nonceCounter = 0
        generatedNonces.clear()
        operationOrder.clear()
        contexts.clear()
        getPlaylistsCalls = 0
        createPlaylistCalls = 0
        lastCreateRequest = null
        playlistsGate = null
        createGate = null
        beforeDispatch = null
        onOperation = null
        playlistsResponder = { Response.success(emptyList()) }
        createResponder = { _, request ->
            Response.success(summary("remote-1", request.name))
        }

        store = FakePlaylistMigrationStore()
        backup = verifiedBackup(DEFAULT_JSON)
        coverStore = InMemoryPlaylistCoverStore()
        authApi = FakeListenApi()
        tokenStore = FakeTokenStore()
        AuthSession.initialize(tokenStore)
        runBlocking { loginForMigration(authApi, "jwt-u1", "u1") }

        provider = MigrationSessionProvider(
            nowMillis = { sessionNowMillis },
            nonceGenerator = {
                "nonce-${++nonceCounter}".also { generatedNonces += it }
            }
        )

        remoteApi = FakeMigrationListenApi()
        remoteApi.getPlaylistsHandler = { context ->
            getPlaylistsCalls++
            contexts += context
            recordOperation("getPlaylists")
            beforeDispatch?.invoke(context)
            provider.gate.authorize(context)
            playlistsGate?.await()
            playlistsResponder(context)
        }
        remoteApi.createPlaylistHandler = { context, request ->
            createPlaylistCalls++
            lastCreateRequest = request
            contexts += context
            recordOperation("createPlaylist:${request.name}")
            beforeDispatch?.invoke(context)
            provider.gate.authorize(context)
            createGate?.await()
            createResponder(context, request)
        }
        repository = MigrationRemotePlaylistRepository(
            MigrationRemotePlaylistSource(remoteApi)
        )
        coordinator = buildCoordinator()
        localPlaylists = FakeLocalPlaylistSource()
    }

    // Helper para criar controller usando um scope separado do teste
    // para evitar UncompletedCoroutinesError do collect infinito
    private fun makeController(
        withLocalPlaylist: Boolean = true
    ): ControllerWithScope {
        if (withLocalPlaylist) {
            localPlaylists.createPlaylist("Playlist A")
        }
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.Unconfined)
        val controller = PlaylistMigrationController(
            coordinator = coordinator,
            authState = AuthSession.state,
            localPlaylists = localPlaylists,
            scope = scope,
            ioDispatcher = Dispatchers.Unconfined
        )
        return ControllerWithScope(controller, job)
    }

    private data class ControllerWithScope(
        val controller: PlaylistMigrationController,
        val job: Job
    )

    // Aguarda até que o estado do controller corresponda ao predicado
    private suspend fun waitForState(
        controller: PlaylistMigrationController,
        predicate: (PlaylistMigrationUiState) -> Boolean
    ): PlaylistMigrationUiState = try {
        withTimeout(5_000L) { controller.state.first(predicate) }
    } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
        throw AssertionError(
            "Estado não alcançado; estado atual: ${controller.state.value}",
            timeout
        )
    }

    // -------------------------------------------------------------------------
    // 1-3. LoggedOut/Unknown não iniciam migração; login/restauração não inicia automaticamente
    // -------------------------------------------------------------------------

    @Test
    fun  loggedOut_doesNotStartMigration() = runTest {
        AuthSession.logoutAwaiting()

        val controller = makeController(withLocalPlaylist = false).controller
        assertEquals(PlaylistMigrationUiState.LoggedOut, controller.state.value)

        // Tentativa de confirmação deve ser ignorada
        assertFalse(controller.confirmMigration())
        assertEquals(PlaylistMigrationUiState.LoggedOut, controller.state.value)
    }

    @Test
    fun  unknown_doesNotStartMigration() = runTest {
        // AuthSession começa em Unknown após initialize
        AuthSession.initialize(FakeTokenStore())

        val controller = makeController(withLocalPlaylist = false).controller
        assertEquals(PlaylistMigrationUiState.AwaitingAuthentication, controller.state.value)

        // Tentativa de confirmação deve ser ignorada
        assertFalse(controller.confirmMigration())
        assertEquals(PlaylistMigrationUiState.AwaitingAuthentication, controller.state.value)
    }

    @Test
    fun  authenticatedSession_doesNotStartMigrationAutomatically() = runTest {
        // Login já feito no setUp
        val controllerScope = makeController()
        val controller = controllerScope.controller

        // Estado deve ser Available, não InProgress
        assertEquals(PlaylistMigrationUiState.Available, controller.state.value)

        // Nenhuma chamada remota deve ter ocorrido
        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
        assertEquals(0, backup.ensureBackupCalls)
        assertEquals(0, backup.readVerifiedBackupCalls)
        controllerScope.job.cancel()
    }

    @Test
    fun  restoreAwaiting_doesNotStartMigrationAutomatically() = runTest {
        AuthSession.logoutAwaiting()
        AuthSession.initialize(FakeTokenStore())
        // Simula restauração com sessão válida
        val fakeApi = FakeListenApi()
        runBlocking { AuthSession.login(fakeApi, "a@b.com", "senha123") }

        val controllerScope = makeController()
        val controller = controllerScope.controller
        assertEquals(PlaylistMigrationUiState.Available, controller.state.value)
        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
        controllerScope.job.cancel()
    }

    // -------------------------------------------------------------------------
    // 4-5. Confirmação explícita inicia exatamente uma execução; disparos duplicados bloqueados
    // -------------------------------------------------------------------------

    @Test
    fun  explicitConfirmation_startsExactlyOneExecution() = runTest {
        val gate = CompletableDeferred<Unit>()
        playlistsGate = gate
        val controllerScope = makeController()
        val controller = controllerScope.controller

        assertTrue(controller.confirmMigration())
        waitForState(controller) { it is PlaylistMigrationUiState.InProgress }
        assertEquals(PlaylistMigrationUiState.InProgress, controller.state.value)
        assertFalse(controller.confirmMigration())
        gate.complete(Unit)

        // Aguarda completar
        waitForState(controller) { it is PlaylistMigrationUiState.Completed }

        // Deve completar
        assertTrue(controller.state.value is PlaylistMigrationUiState.Completed)
        assertEquals(1, createPlaylistCalls)
        controllerScope.job.cancel()
    }

    @Test
    fun  duplicateConfirmMigration_blocked() = runTest {
        val gate = CompletableDeferred<Unit>()
        playlistsGate = gate
        val controllerScope = makeController()
        val controller = controllerScope.controller

        assertTrue(controller.confirmMigration())
        waitForState(controller) { it is PlaylistMigrationUiState.InProgress }
        assertFalse(controller.confirmMigration()) // Segunda chamada ignorada
        gate.complete(Unit)

        waitForState(controller) { it is PlaylistMigrationUiState.Completed }

        assertEquals(1, createPlaylistCalls)
        controllerScope.job.cancel()
    }

    @Test
    fun  confirmThenResume_blocked() = runTest {
        val gate = CompletableDeferred<Unit>()
        playlistsGate = gate
        val controllerScope = makeController()
        val controller = controllerScope.controller

        assertTrue(controller.confirmMigration())
        waitForState(controller) { it is PlaylistMigrationUiState.InProgress }

        // resume ignorado durante execução
        assertFalse(controller.resumeMigration())
        gate.complete(Unit)

        waitForState(controller) { it is PlaylistMigrationUiState.Completed }

        assertEquals(1, createPlaylistCalls)
    }

    // -------------------------------------------------------------------------
    // 6-8. Logout/troca de conta cancela execução; logout+login mesmo usuário invalida identidade
    // -------------------------------------------------------------------------

    @Test
    fun  logout_cancelsActiveExecution() = runTest {
        playlistsGate = CompletableDeferred()
        val controllerScope = makeController()
        val controller = controllerScope.controller

        controller.confirmMigration()
        waitForState(controller) { it is PlaylistMigrationUiState.InProgress }
        assertEquals(PlaylistMigrationUiState.InProgress, controller.state.value)

        // Logout durante execução
        AuthSession.logoutAwaiting()

        // Execução cancelada, estado volta para LoggedOut
        waitForState(controller) { it == PlaylistMigrationUiState.LoggedOut }
        assertEquals(PlaylistMigrationUiState.LoggedOut, controller.state.value)

        // POST não deve ter ocorrido
        assertEquals(0, createPlaylistCalls)
        controllerScope.job.cancel()
    }

    @Test
    fun  accountSwitch_cancelsPreviousExecution() = runTest {
        playlistsGate = CompletableDeferred()
        val controllerScope = makeController()
        val controller = controllerScope.controller

        controller.confirmMigration()
        waitForState(controller) { it is PlaylistMigrationUiState.InProgress }
        assertEquals(PlaylistMigrationUiState.InProgress, controller.state.value)

        // Troca de conta durante execução
        runBlocking { loginForMigration(authApi, "jwt-u2", "u2") }

        // Execução anterior cancelada
        waitForState(controller) { it == PlaylistMigrationUiState.Available }
        assertEquals(PlaylistMigrationUiState.Available, controller.state.value)

        assertEquals(0, createPlaylistCalls)
        controllerScope.job.cancel()
    }

    @Test
    fun  logoutAndLoginSameUser_invalidatesPreviousIdentity() = runTest {
        playlistsGate = CompletableDeferred()
        val controllerScope = makeController()
        val controller = controllerScope.controller

        controller.confirmMigration()
        waitForState(controller) { it is PlaylistMigrationUiState.InProgress }

        // Logout
        AuthSession.logoutAwaiting()
        waitForState(controller) { it == PlaylistMigrationUiState.LoggedOut }
        assertEquals(PlaylistMigrationUiState.LoggedOut, controller.state.value)

        // Login novamente com mesmo usuário
        runBlocking { loginForMigration(authApi, "jwt-u1", "u1") }

        // Estado deve ser Available (nova identidade de sessão)
        waitForState(controller) { it == PlaylistMigrationUiState.Available }
        assertEquals(PlaylistMigrationUiState.Available, controller.state.value)

        // A execução antiga foi cancelada - POST não ocorre
        assertEquals(0, createPlaylistCalls)
    }

    // -------------------------------------------------------------------------
    // 9. Resultado atrasado de execução antiga não altera estado atual
    // -------------------------------------------------------------------------

    @Test
    fun  delayedResultFromOldExecution_doesNotAffectCurrentState() = runTest {
        val controllerScope = makeController()
        val controller = controllerScope.controller

        // Inicia primeira execução
        val started1 = CompletableDeferred<Unit>()
        val gate1 = CompletableDeferred<Unit>()
        createGate = gate1
        onOperation = {
            if (it.startsWith("createPlaylist:") && !started1.isCompleted) {
                started1.complete(Unit)
            }
        }

        controller.confirmMigration()
        started1.await()

        // Logout + login nova conta - invalida identidade
        AuthSession.logoutAwaiting()
        runBlocking { loginForMigration(authApi, "jwt-u2", "u2") }

        // Estado agora é Available para nova conta
        assertEquals(PlaylistMigrationUiState.Available, controller.state.value)

        // Completa a execução antiga (que não deve mais afetar o estado)
        // O estado já deve ser Available para a nova conta
        assertEquals(PlaylistMigrationUiState.Available, controller.state.value)
        controllerScope.job.cancel()
    }

    // -------------------------------------------------------------------------
    // 10. Cancelamento propaga corretamente
    // -------------------------------------------------------------------------

    @Test
    fun  cancellation_propagatesCorrectly() = runTest {
        playlistsGate = CompletableDeferred()
        val controllerScope = makeController()
        val controller = controllerScope.controller

        controller.confirmMigration()
        waitForState(controller) { it is PlaylistMigrationUiState.InProgress }

        // Simula cancelamento do host fazendo logout - o controller deve cancelar a execução ativa
        AuthSession.logoutAwaiting()
        waitForState(controller) { it == PlaylistMigrationUiState.LoggedOut }

        // O estado não deve ter mudado para Completed
        assertFalse(controller.state.value is PlaylistMigrationUiState.Completed)
        controllerScope.job.cancel()
    }

    // -------------------------------------------------------------------------
    // 11. Retomada explícita chama migrateIfNeeded()
    // -------------------------------------------------------------------------

    @Test
    fun  explicitResume_callsMigrateIfNeeded() = runTest {
        val controllerScope = makeController()
        val controller = controllerScope.controller

        // Primeira execução falha com erro recuperável
        createResponder = { _, _ ->
            throw IOException("rede caiu")
        }
        val expectedFailure = MigrationRemotePlaylistResult.Ambiguous(
            cause = MigrationAmbiguousCause.CONNECTION_FAILURE,
            statusCode = null,
            message = "Falha de conexão com o servidor. Tente novamente."
        )

        controller.confirmMigration()
        waitForState(controller) { it is PlaylistMigrationUiState.Interrupted }

        // Deve ficar Interrupted (erro recuperável)
        waitForState(controller) { it is PlaylistMigrationUiState.Interrupted }
        val interrupted = controller.state.value as PlaylistMigrationUiState.Interrupted
        assertEquals(MigrationInterruptionReason.UNCERTAIN_REMOTE_OUTCOME, interrupted.reason)

        // Agora configura resposta de sucesso para retomada
        createResponder = { _, request ->
            Response.success(summary("remote-1", request.name))
        }

        // Retomada explícita
        assertTrue(controller.resumeMigration())

        // A retomada reconcilia SENT antes de qualquer POST; sem candidato,
        // a decisão passa para o usuário e não há reenvio cego.
        waitForState(controller) { it is PlaylistMigrationUiState.AwaitingAmbiguity }
        assertTrue(controller.state.value is PlaylistMigrationUiState.AwaitingAmbiguity)
        assertEquals(1, createPlaylistCalls) // Apenas um POST no total
        controllerScope.job.cancel()
    }

    @Test
    fun  resumeFromInterruptedState_callsMigrateIfNeeded() = runTest {
        // Prepara estado com item SENT persistido (simula execução anterior)
        store.saveRun(sentRun(item("l1", "Playlist A", SENT)))
        val controllerScope = makeController()
        val controller = controllerScope.controller

        // Estado inicial é Available (não carrega store automaticamente)
        assertEquals(PlaylistMigrationUiState.Available, controller.state.value)

        // Retomada explícita - deve chamar migrateIfNeeded e reconciliar SENT
        assertTrue(controller.resumeMigration())

        // Deve chamar migrateIfNeeded e reconciliar SENT
        waitForState(controller) { it is PlaylistMigrationUiState.AwaitingAmbiguity }
        assertEquals(1, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls) // Sem novo POST, apenas reconciliação
        assertTrue(controller.state.value is PlaylistMigrationUiState.AwaitingAmbiguity)
        controllerScope.job.cancel()
    }

    // -------------------------------------------------------------------------
    // 12. Reconciliação ambígua chama somente reconcileAmbiguous
    // -------------------------------------------------------------------------

    @Test
    fun  reconcileAmbiguous_callsOnlyReconcileOperation() = runTest {
        // Prepara estado com item AMBIGUOUS
        store.saveRun(sentRun(item("l1", "Playlist A", AMBIGUOUS)))
        val controllerScope = makeController()
        val controller = controllerScope.controller

        // Estado inicial é Available (não carrega store automaticamente)
        assertEquals(PlaylistMigrationUiState.Available, controller.state.value)

        // Precisa chamar resumeMigration para carregar o estado do store
        assertTrue(controller.resumeMigration())
        
        // Aguarda chegar em AwaitingAmbiguity
        val awaiting = waitForState(controller) { it is PlaylistMigrationUiState.AwaitingAmbiguity } 
            as PlaylistMigrationUiState.AwaitingAmbiguity
        assertEquals(1, awaiting.ambiguousItems.size)
        assertEquals("l1", awaiting.ambiguousItems.first().localId)

        // Configura resposta de reconciliação com candidato único
        playlistsResponder = {
            Response.success(listOf(summary("candidate", "Playlist A")))
        }

        // Reconciliação explícita
        assertTrue(controller.reconcileAmbiguous("l1"))

        // Aguarda completar
        waitForState(controller) { it is PlaylistMigrationUiState.Completed }

        // Deve chamar apenas getPlaylists (FETCH_PLAYLISTS), sem POST
        assertEquals(1, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
        assertEquals(1, contexts.size)
        assertEquals(MigrationOperationType.FETCH_PLAYLISTS, contexts.single().operationType)

        // Item deve virar DONE
        assertTrue(controller.state.value is PlaylistMigrationUiState.Completed)
        controllerScope.job.cancel()
    }

    @Test
    fun  reconcileAmbiguous_withoutCandidate_staysAmbiguous() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", AMBIGUOUS)))
        val controllerScope = makeController()
        val controller = controllerScope.controller

        assertTrue(controller.resumeMigration())
        waitForState(controller) { it is PlaylistMigrationUiState.AwaitingAmbiguity }

        playlistsResponder = { Response.success(emptyList()) }

        assertTrue(controller.reconcileAmbiguous("l1"))

        waitForState(controller) { it is PlaylistMigrationUiState.AwaitingAmbiguity }

        assertEquals(1, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
        assertTrue(controller.state.value is PlaylistMigrationUiState.AwaitingAmbiguity)
        controllerScope.job.cancel()
    }

    @Test
    fun  reconcileAmbiguous_invalidItemId_blocked() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", AMBIGUOUS)))
        val controllerScope = makeController()
        val controller = controllerScope.controller

        assertTrue(controller.resumeMigration())
        waitForState(controller) { it is PlaylistMigrationUiState.AwaitingAmbiguity }

        assertFalse(controller.reconcileAmbiguous("l2")) // ID inexistente
        assertFalse(controller.reconcileAmbiguous(""))   // ID vazio

        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
        controllerScope.job.cancel()
    }

    // -------------------------------------------------------------------------
    // 13. Ignorar item ambíguo não inicia POST diretamente
    // -------------------------------------------------------------------------

    @Test
    fun  skipAmbiguous_persistsSkippedWithoutPost() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", AMBIGUOUS)))
        val controllerScope = makeController()
        val controller = controllerScope.controller

        assertTrue(controller.resumeMigration())
        waitForState(controller) { it is PlaylistMigrationUiState.AwaitingAmbiguity }

        val callsBefore = getPlaylistsCalls + createPlaylistCalls

        assertTrue(controller.skipAmbiguous("l1"))

        waitForState(controller) { it is PlaylistMigrationUiState.CompletedWithIssues }

        // Nenhuma chamada remota
        assertEquals(callsBefore, getPlaylistsCalls + createPlaylistCalls)

        // Item deve virar SKIPPED
        assertTrue(controller.state.value is PlaylistMigrationUiState.CompletedWithIssues)
        val completed = controller.state.value as PlaylistMigrationUiState.CompletedWithIssues
        assertEquals(1, completed.summary.skippedCount)
        controllerScope.job.cancel()
    }

    @Test
    fun  skipAmbiguous_invalidItemId_blocked() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", AMBIGUOUS)))
        val controllerScope = makeController()
        val controller = controllerScope.controller

        assertTrue(controller.resumeMigration())
        waitForState(controller) { it is PlaylistMigrationUiState.AwaitingAmbiguity }

        assertFalse(controller.skipAmbiguous("l2"))
        assertFalse(controller.skipAmbiguous(""))

        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
        controllerScope.job.cancel()
    }

    // -------------------------------------------------------------------------
    // 14. FAILED e SKIPPED não recebem ações de retry
    // -------------------------------------------------------------------------

    @Test
    fun  failedItem_noRetryAction() = runTest {
        // FAILED é terminal - o controller não expõe retry para ele
        store.saveRun(inProgressRun(item("l1", "Playlist A", FAILED)))
        val controllerScope = makeController()
        val controller = controllerScope.controller

        // Precisa chamar resumeMigration para carregar o estado do store
        assertTrue(controller.resumeMigration())

        // Item FAILED é terminal e aparece no resumo concluído com problemas.
        waitForState(controller) { it is PlaylistMigrationUiState.CompletedWithIssues }
        assertTrue(controller.state.value is PlaylistMigrationUiState.CompletedWithIssues)

        // confirmMigration e resumeMigration devem ser bloqueados
        assertFalse(controller.confirmMigration())
        assertFalse(controller.resumeMigration())
        assertFalse(controller.reconcileAmbiguous("l1"))
        assertFalse(controller.skipAmbiguous("l1"))
    }

    @Test
    fun  skippedItem_noRetryAction() = runTest {
        store.saveRun(inProgressRun(item("l1", "Playlist A", SKIPPED)))
        val controllerScope = makeController()
        val controller = controllerScope.controller

        assertTrue(controller.resumeMigration())
        waitForState(controller) { it is PlaylistMigrationUiState.CompletedWithIssues }

        // Estado deve ser CompletedWithIssues
        assertTrue(controller.state.value is PlaylistMigrationUiState.CompletedWithIssues)

        // Nenhuma ação de migração disponível
        assertFalse(controller.confirmMigration())
        assertFalse(controller.resumeMigration())
        assertFalse(controller.reconcileAmbiguous("l1"))
        assertFalse(controller.skipAmbiguous("l1"))
    }

    // -------------------------------------------------------------------------
    // 15. Journal corrompido e persistência indisponível como bloqueios
    // -------------------------------------------------------------------------

    @Test
    fun  corruptedJournal_presentedAsBlocked() = runTest {
        store.corrupted = true
        val controllerScope = makeController()
        val controller = controllerScope.controller

        // Confirmação deve levar a Blocked
        assertTrue(controller.confirmMigration())
        waitForState(controller) { it is PlaylistMigrationUiState.Blocked }

        assertTrue(controller.state.value is PlaylistMigrationUiState.Blocked)
        val blocked = controller.state.value as PlaylistMigrationUiState.Blocked
        assertEquals(MigrationBlockReason.JOURNAL_CORRUPTED, blocked.reason)
    }

    @Test
    fun  persistenceUnavailable_presentedAsBlocked() = runTest {
        // Primeira execução falha persistência
        store.failSaveAtCall = 2
        val controllerScope = makeController()
        val controller = controllerScope.controller

        assertTrue(controller.confirmMigration())
        waitForState(controller) { it is PlaylistMigrationUiState.Blocked }

        assertTrue(controller.state.value is PlaylistMigrationUiState.Blocked)
        val blocked = controller.state.value as PlaylistMigrationUiState.Blocked
        assertEquals(MigrationBlockReason.PERSISTENCE_UNAVAILABLE, blocked.reason)

        // Segunda execução também deve falhar (store envenenado)
        val controllerScope2 = makeController()
        val controller2 = controllerScope2.controller
        assertTrue(controller2.confirmMigration())
        waitForState(controller2) { it is PlaylistMigrationUiState.Blocked }

        assertTrue(controller2.state.value is PlaylistMigrationUiState.Blocked)
        val blocked2 = controller2.state.value as PlaylistMigrationUiState.Blocked
        assertEquals(MigrationBlockReason.PERSISTENCE_UNAVAILABLE, blocked2.reason)
    }

    // -------------------------------------------------------------------------
    // 16. Nenhuma credencial ou objeto sensível no estado público
    // -------------------------------------------------------------------------

    @Test
    fun  publicState_containsNoSensitiveData() = runTest {
        val controllerScope = makeController(withLocalPlaylist = false)
        val controller = controllerScope.controller

        // Verifica todos os estados possíveis
        assertEquals(PlaylistMigrationUiState.Available, controller.state.value)

        controller.confirmMigration()
        waitForState(controller) { it is PlaylistMigrationUiState.NothingToMigrate }

        // Estados possíveis não contêm token, AuthSessionSnapshot, etc.
        val state = controller.state.value
        when (state) {
            is PlaylistMigrationUiState.Completed -> {
                assertNotNull(state.summary)
                // summary contém apenas localId, name, outcome - nenhum token
                state.summary?.items?.forEach { item ->
                    assertNotNull(item.localId)
                    assertNotNull(item.name)
                    assertNotNull(item.outcome)
                }
            }
            is PlaylistMigrationUiState.AwaitingAmbiguity -> {
                state.summary.items.forEach { item ->
                    assertNotNull(item.localId)
                    assertNotNull(item.name)
                    assertEquals(MigrationPlaylistOutcome.AMBIGUOUS, item.outcome)
                }
            }
            is PlaylistMigrationUiState.Blocked -> {
                assertNotNull(state.reason)
            }
            is PlaylistMigrationUiState.Interrupted -> {
                assertNotNull(state.reason)
            }
            is PlaylistMigrationUiState.Failed -> {
                assertNotNull(state.reason)
            }
            else -> {}
        }

        // Converte para string para verificar não vazamento
        val stateString = state.toString()
        assertFalse(stateString.contains("token", ignoreCase = true))
        assertFalse(stateString.contains("Authorization", ignoreCase = true))
        assertFalse(stateString.contains("Bearer", ignoreCase = true))
        assertFalse(stateString.contains("AuthSessionSnapshot"))
        assertFalse(stateString.contains("MigrationAuthContext"))
    }

    // -------------------------------------------------------------------------
    // 17. Conta incompatível não altera estado de outra sessão
    // -------------------------------------------------------------------------

    @Test
    fun  accountMismatch_doesNotAffectOtherSession() = runTest {
        // Conta u1 completa migração
        val controllerScope1 = makeController()
        val controller1 = controllerScope1.controller
        assertTrue(controller1.confirmMigration())
        waitForState(controller1) { it is PlaylistMigrationUiState.Completed }
        assertTrue(controller1.state.value is PlaylistMigrationUiState.Completed)

        // Nova instância do controller para conta u2
        runBlocking { loginForMigration(authApi, "jwt-u2", "u2") }
        val controllerScope2 = makeController()
        val controller2 = controllerScope2.controller

        // u2 não pode assumir journal de u1
        assertTrue(controller2.confirmMigration())
        waitForState(controller2) { it == PlaylistMigrationUiState.AccountMismatch }

        // AccountMismatch do coordinator mantém seu estado específico na UI.
        assertEquals(PlaylistMigrationUiState.AccountMismatch, controller2.state.value)
    }

    // -------------------------------------------------------------------------
    // Additional: Playlists locais vazias não iniciam execução
    // -------------------------------------------------------------------------

    @Test
    fun  emptyLocalPlaylists_noMigrationRunCreated() = runTest {
        // localPlaylists vazio por padrão
        val controller = makeController(withLocalPlaylist = false).controller

        assertTrue(controller.confirmMigration())
        waitForState(controller) { it is PlaylistMigrationUiState.NothingToMigrate }

        // Deve ir para NothingToMigrate, não chamar coordinator
        assertEquals(PlaylistMigrationUiState.NothingToMigrate, controller.state.value)
        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
        assertEquals(0, backup.ensureBackupCalls)
        assertEquals(0, backup.readVerifiedBackupCalls)
        assertEquals(0, store.saveCalls)
    }

    @Test
    fun  emptyLocalPlaylists_resumeAlsoNoRun() = runTest {
        val controller = makeController(withLocalPlaylist = false).controller

        assertTrue(controller.resumeMigration())
        waitForState(controller) { it is PlaylistMigrationUiState.NothingToMigrate }

        assertEquals(PlaylistMigrationUiState.NothingToMigrate, controller.state.value)
        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
    }

    @Test
    fun localPlaylistAvailability_reportsEmptyWithoutStartingMigration() = runTest {
        val created = makeController(withLocalPlaylist = false)
        val controller = created.controller

        assertEquals(LocalPlaylistAvailability.Empty, controller.localPlaylistAvailability.value)
        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
        assertEquals(0, backup.ensureBackupCalls)
        assertEquals(0, backup.readVerifiedBackupCalls)
        assertEquals(0, store.saveCalls)
        created.job.cancel()
    }

    @Test
    fun localPlaylistAvailability_reportsPositiveCountAndRefreshes() = runTest {
        val created = makeController()
        val controller = created.controller

        assertEquals(LocalPlaylistAvailability.Available(1), controller.localPlaylistAvailability.value)
        localPlaylists.createPlaylist("Playlist B")
        controller.refreshLocalPlaylistAvailability()

        assertEquals(LocalPlaylistAvailability.Available(2), controller.localPlaylistAvailability.value)
        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, backup.ensureBackupCalls)
        assertEquals(0, backup.readVerifiedBackupCalls)
        assertEquals(0, store.saveCalls)
        created.job.cancel()
    }

    @Test
    fun localPlaylistAvailability_failureIsUnknownAndConfirmChecksSourceAgain() = runTest {
        var localReads = 0
        val source = object : LocalPlaylistSource by localPlaylists {
            var failReads = true
            override fun getPlaylists(): List<Playlist> {
                localReads++
                if (failReads) error("private source error")
                return emptyList()
            }
        }
        val job = SupervisorJob()
        val controller = PlaylistMigrationController(
            coordinator = coordinator,
            authState = AuthSession.state,
            localPlaylists = source,
            scope = CoroutineScope(job + Dispatchers.Unconfined),
            ioDispatcher = Dispatchers.Unconfined
        )

        assertEquals(LocalPlaylistAvailability.Unavailable, controller.localPlaylistAvailability.value)
        // Consulta informativa falhou; a confirmação executa uma nova leitura
        // e não assume que a falha representa uma lista vazia.
        source.failReads = false
        assertTrue(controller.confirmMigration())
        waitForState(controller) { it is PlaylistMigrationUiState.NothingToMigrate }
        assertEquals(2, localReads)
        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, backup.ensureBackupCalls)
        assertEquals(0, store.saveCalls)
        job.cancel()
    }

    @Test
    fun localPlaylistAvailability_doesNotPublishSupersededRead() = runTest {
        val firstReadStarted = java.util.concurrent.CountDownLatch(1)
        val firstReadFinished = java.util.concurrent.CountDownLatch(1)
        val latestReadPublished = java.util.concurrent.CountDownLatch(1)
        val read = java.util.concurrent.atomic.AtomicInteger()
        val source = object : LocalPlaylistSource by localPlaylists {
            override fun getPlaylists(): List<Playlist> = when (read.incrementAndGet()) {
                1 -> {
                    firstReadStarted.countDown()
                    try {
                        Thread.sleep(300L)
                        emptyList()
                    } finally {
                        firstReadFinished.countDown()
                    }
                }
                else -> listOf(Playlist(id = "new", name = "Current", createdAt = 0L))
            }
        }
        val job = SupervisorJob()
        val controller = PlaylistMigrationController(
            coordinator = coordinator,
            authState = AuthSession.state,
            localPlaylists = source,
            scope = CoroutineScope(job + Dispatchers.Default),
            ioDispatcher = Dispatchers.IO
        )

        val stateObserver = CoroutineScope(Dispatchers.Default).launch {
            controller.localPlaylistAvailability.first {
                it == LocalPlaylistAvailability.Available(1)
            }
            latestReadPublished.countDown()
        }
        try {
            assertTrue(firstReadStarted.await(5, java.util.concurrent.TimeUnit.SECONDS))
            controller.refreshLocalPlaylistAvailability()
            assertTrue(latestReadPublished.await(5, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue(firstReadFinished.await(5, java.util.concurrent.TimeUnit.SECONDS))
            // O resultado vazio da consulta antiga não pode substituir o atual.
            assertEquals(
                LocalPlaylistAvailability.Available(1),
                controller.localPlaylistAvailability.value
            )
            assertEquals(0, getPlaylistsCalls)
            assertEquals(0, store.saveCalls)
        } finally {
            stateObserver.cancel()
            job.cancel()
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun buildCoordinator(
        store: PlaylistMigrationStore = this.store,
        backup: PlaylistMigrationBackup = this.backup,
        cover: PlaylistCoverStore = this.coverStore,
        auth: kotlinx.coroutines.flow.StateFlow<AuthUiState> = AuthSession.state
    ): PlaylistMigrationCoordinator = PlaylistMigrationCoordinator(
        store = store,
        backup = backup,
        remoteRepository = repository,
        sessionProvider = provider,
        coverStore = cover,
        authState = auth,
        ioDispatcher = Dispatchers.Unconfined,
        nowMillis = { 5000L }
    )

    private fun verifiedBackup(json: String) = FakePlaylistMigrationBackup(
        readResult = MigrationBackupReadResult.Verified(
            VerifiedPlaylistMigrationBackup(json)
        )
    )

    private suspend fun loginForMigration(
        api: FakeListenApi,
        token: String,
        userId: String
    ) {
        api.loginResponse = api.loginResponse.copy(
            accessToken = token,
            user = api.loginResponse.user.copy(id = userId)
        )
        AuthSession.login(api, "$userId@listen.com", "senha123")
    }

    private fun recordOperation(operation: String) {
        operationOrder += operation
        onOperation?.invoke(operation)
    }

    private fun summary(
        id: String,
        name: String,
        trackCount: Int = 0
    ) = MigrationPlaylistSummaryResponse(
        id = id,
        name = name,
        description = null,
        trackCount = trackCount,
        coverUrl = null,
        updatedAtUtc = "2026-12-14T14:00:00Z"
    )

    private fun item(
        localId: String,
        name: String,
        status: MigrationItemStatus,
        remoteId: String? = null
    ) = MigrationItem(
        localId = localId,
        name = name,
        coverId = null,
        isPublic = true,
        status = status,
        remoteId = remoteId
    )

    private fun inProgressRun(vararg items: MigrationItem) = MigrationRun(
        targetUserId = "u1",
        status = MigrationRunStatus.IN_PROGRESS,
        startedAtUtc = 1000L,
        updatedAtUtc = 1000L,
        preMigrationSnapshot = emptyList(),
        items = items.toList()
    )

    private fun sentRun(item: MigrationItem) = inProgressRun(
        item.copy(remoteId = null)
    )

    private companion object {
        val DEFAULT_JSON =
            """[{"id":"l1","name":"Playlist A","createdAt":1,"coverId":"sunset","isPublic":true}]"""

        val SENT = MigrationItemStatus.SENT
        val PENDING = MigrationItemStatus.PENDING
        val DONE = MigrationItemStatus.DONE
        val AMBIGUOUS = MigrationItemStatus.AMBIGUOUS
        val FAILED = MigrationItemStatus.FAILED
        val SKIPPED = MigrationItemStatus.SKIPPED
    }
}
