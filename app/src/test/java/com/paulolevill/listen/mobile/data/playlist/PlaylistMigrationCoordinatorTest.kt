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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response

/**
 * Testes do [PlaylistMigrationCoordinator] na JVM.
 *
 * Usam o repositório/fonte dedicados de migração sobre um
 * [FakeMigrationListenApi] e sessão real via [AuthSession] e
 * [MigrationSessionProvider], cobrindo:
 * - sessão de execução única e contexto novo por operação;
 * - revalidação no gate antes do despacho;
 * - persistência de `SENT`, reconciliação sem POST cego e ambiguidade;
 * - política de `FAILED` apenas para rejeição definitiva;
 * - validação de `remoteId` pós-criação;
 * - backup/capas locais, falha de journal e cancelamento.
 */
class PlaylistMigrationCoordinatorTest {

    private lateinit var store: FakePlaylistMigrationStore
    private lateinit var backup: FakePlaylistMigrationBackup
    private lateinit var coverStore: InMemoryPlaylistCoverStore
    private lateinit var authApi: FakeListenApi
    private lateinit var tokenStore: FakeTokenStore
    private lateinit var provider: MigrationSessionProvider
    private lateinit var remoteApi: FakeMigrationListenApi
    private lateinit var repository: MigrationRemotePlaylistRepository
    private lateinit var coordinator: PlaylistMigrationCoordinator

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
    }

    // -------------------------------------------------------------------------
    // Sessão de execução, contextos e autenticação
    // -------------------------------------------------------------------------

    @Test
    fun migrateIfNeeded_usesSingleExecutionSessionAndFreshContextPerOperation() =
        runTest {
            useSnapshot(twoPlaylistsJson())
            var created = 0
            createResponder = { _, request ->
                created++
                Response.success(summary("remote-$created", request.name))
            }

            val result = coordinator.migrateIfNeeded()

            assertTrue(result is PlaylistMigrationResult.Completed)
            assertEquals(3, contexts.size)
            val executionNonce = contexts.first().executionNonce
            assertTrue(executionNonce.isNotBlank())
            assertTrue(contexts.all { it.executionNonce == executionNonce })
            assertTrue(contexts.all { it.targetUserId == "u1" })
            assertTrue(
                contexts.all { it.snapshot === contexts.first().snapshot }
            )
            assertEquals(3, contexts.map { it.operationNonce }.distinct().size)
            assertEquals(
                listOf(
                    MigrationOperationType.FETCH_PLAYLISTS,
                    MigrationOperationType.CREATE_PLAYLIST,
                    MigrationOperationType.CREATE_PLAYLIST
                ),
                contexts.map { it.operationType }
            )
            assertEquals(
                listOf(null, "l1", "l2"),
                contexts.map { it.localPlaylistId }
            )
            // 1 nonce da sessão de execução + 3 nonces de operação.
            assertEquals(4, generatedNonces.size)
            assertEquals(executionNonce, generatedNonces.first())
        }

    @Test
    fun logoutBetweenContextCreationAndDispatch_rejectsWithoutPost() = runTest {
        var responseReturned = false
        createResponder = { _, request ->
            responseReturned = true
            Response.success(summary("remote-1", request.name))
        }
        beforeDispatch = { context ->
            if (context.operationType == MigrationOperationType.CREATE_PLAYLIST) {
                AuthSession.logoutAwaiting()
            }
        }

        val result = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.AccountChanged, result)
        assertFalse(responseReturned)
        assertEquals(1, createPlaylistCalls)
        val item = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.SENT, item.status)
        assertNull(item.remoteId)
    }

    @Test
    fun accountSwitchBetweenContextCreationAndDispatch_rejectsWithoutPost() =
        runTest {
            var responseReturned = false
            createResponder = { _, request ->
                responseReturned = true
                Response.success(summary("remote-1", request.name))
            }
            beforeDispatch = { context ->
                if (context.operationType ==
                    MigrationOperationType.CREATE_PLAYLIST
                ) {
                    loginForMigration(authApi, "jwt-u2", "u2")
                }
            }

            val result = coordinator.migrateIfNeeded()

            assertEquals(PlaylistMigrationResult.AccountChanged, result)
            assertFalse(responseReturned)
            assertEquals(1, createPlaylistCalls)
            val item = store.stored!!.items.single()
            assertEquals(MigrationItemStatus.SENT, item.status)
            assertNull(item.remoteId)
            assertEquals(
                PlaylistMigrationResult.AccountMismatch,
                coordinator.migrateIfNeeded()
            )
            assertEquals(1, createPlaylistCalls)
        }

    @Test
    fun contextExpiryBetweenCreationAndDispatch_rejectsWithoutPost() =
        runTest {
            var responseReturned = false
            createResponder = { _, request ->
                responseReturned = true
                Response.success(summary("remote-1", request.name))
            }
            beforeDispatch = { context ->
                if (context.operationType ==
                    MigrationOperationType.CREATE_PLAYLIST
                ) {
                    sessionNowMillis +=
                        MigrationSessionProvider.DEFAULT_CONTEXT_TTL_MILLIS + 1L
                }
            }

            val result = coordinator.migrateIfNeeded()

            assertEquals(PlaylistMigrationResult.AccountChanged, result)
            assertFalse(responseReturned)
            assertEquals(1, createPlaylistCalls)
            val item = store.stored!!.items.single()
            assertEquals(MigrationItemStatus.SENT, item.status)
            assertNull(item.remoteId)
        }

    @Test
    fun accountSwitchDuringPost_stopsExecutionAndBlocksSecondAccount() =
        runTest {
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            createGate = gate
            onOperation = {
                if (it.startsWith("createPlaylist:") &&
                    !started.isCompleted
                ) {
                    started.complete(Unit)
                }
            }

            val job = async(start = CoroutineStart.UNDISPATCHED) {
                coordinator.migrateIfNeeded()
            }
            started.await()
            loginForMigration(authApi, "jwt-u2", "u2")
            gate.complete(Unit)

            assertEquals(PlaylistMigrationResult.AccountChanged, job.await())
            assertEquals(1, createPlaylistCalls)
            assertEquals(
                MigrationItemStatus.SENT,
                store.stored!!.items.single().status
            )

            // Conta B não pode assumir o journal de A.
            val secondAccount = coordinator.migrateIfNeeded()
            assertEquals(PlaylistMigrationResult.AccountMismatch, secondAccount)
            assertEquals(1, createPlaylistCalls)
        }

    // -------------------------------------------------------------------------
    // Elegibilidade e isolamento
    // -------------------------------------------------------------------------

    @Test
    fun loggedOut_doesNotStartMigration() = runTest {
        AuthSession.logoutAwaiting()

        val result = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.LoggedOut, result)
        assertEquals(0, store.loadCalls)
        assertEquals(0, backup.ensureBackupCalls)
        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
        assertTrue(generatedNonces.isEmpty())
    }

    @Test
    fun logoutDuringPost_stopsExecutionAndLeavesSentForReconciliation() =
        runTest {
            useSnapshot(twoPlaylistsJson())
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            createGate = gate
            onOperation = {
                if (it.startsWith("createPlaylist:") &&
                    !started.isCompleted
                ) {
                    started.complete(Unit)
                }
            }

            val job = async(start = CoroutineStart.UNDISPATCHED) {
                coordinator.migrateIfNeeded()
            }
            started.await()
            AuthSession.logoutAwaiting()
            gate.complete(Unit)

            val result = job.await()

            assertEquals(PlaylistMigrationResult.AccountChanged, result)
            assertEquals(1, createPlaylistCalls)
            val items = store.stored!!.items
            assertEquals(MigrationItemStatus.SENT, items.first().status)
            assertEquals(MigrationItemStatus.PENDING, items.last().status)
            assertEquals(MigrationRunStatus.IN_PROGRESS, store.stored!!.status)
        }

    @Test
    fun firstAuthenticatedAccount_canStartAndOwnsRun() = runTest {
        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        val run = store.stored!!
        assertEquals("u1", run.targetUserId)
        assertEquals(MigrationRunStatus.COMPLETED, run.status)
        assertEquals(MigrationItemStatus.DONE, run.items.single().status)
        assertEquals("remote-1", run.items.single().remoteId)
        assertEquals(1, createPlaylistCalls)
    }

    @Test
    fun secondAccount_doesNotAssumeRunStartedByFirstAccount() = runTest {
        // u1 inicia, mas o POST fica sem confirmação (item SENT persistido).
        createResponder = { _, _ -> throw IOException("rede caiu") }
        val expectedFailure = MigrationRemotePlaylistResult.Ambiguous(
            cause = MigrationAmbiguousCause.CONNECTION_FAILURE,
            statusCode = null,
            message = "Falha de conexão com o servidor. Tente novamente."
        )
        assertEquals(
            PlaylistMigrationResult.RemoteCreateFailed(
                localId = "l1",
                result = expectedFailure
            ),
            coordinator.migrateIfNeeded()
        )
        val runBefore = store.stored!!
        assertEquals(MigrationItemStatus.SENT, runBefore.items.single().status)
        val remoteCallsBefore = operationOrder.size

        loginForMigration(authApi, "jwt-u2", "u2")
        val result = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.AccountMismatch, result)
        assertEquals(runBefore, store.stored)
        assertEquals(remoteCallsBefore, operationOrder.size)
        assertEquals(1, createPlaylistCalls)
    }

    @Test
    fun completedRun_isNotRepeated() = runTest {
        assertTrue(coordinator.migrateIfNeeded() is PlaylistMigrationResult.Completed)
        val storedCompleted = store.stored
        val ensureCalls = backup.ensureBackupCalls
        val remoteCalls = operationOrder.size
        val saveCalls = store.saveCalls

        val again = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.AlreadyCompleted, again)
        assertEquals(storedCompleted, store.stored)
        assertEquals(ensureCalls, backup.ensureBackupCalls)
        assertEquals(remoteCalls, operationOrder.size)
        assertEquals(saveCalls, store.saveCalls)
    }

    @Test
    fun simultaneousCalls_doNotStartTwoMigrations() = runTest {
        val gate = CompletableDeferred<Unit>()
        createGate = gate
        val started = CompletableDeferred<Unit>()
        onOperation = {
            if (it.startsWith("createPlaylist:") && !started.isCompleted) {
                started.complete(Unit)
            }
        }

        val first = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.migrateIfNeeded()
        }
        started.await()

        val second = coordinator.migrateIfNeeded()
        assertEquals(PlaylistMigrationResult.AlreadyRunning, second)
        assertEquals(1, createPlaylistCalls)

        gate.complete(Unit)
        assertTrue(first.await() is PlaylistMigrationResult.Completed)
        assertEquals(1, createPlaylistCalls)
    }

    // -------------------------------------------------------------------------
    // Backup e snapshot
    // -------------------------------------------------------------------------

    @Test
    fun post_neverHappensBeforeVerifiedBackup() = runTest {
        onOperation = { operation ->
            if (operation.startsWith("createPlaylist:")) {
                assertEquals(1, backup.ensureBackupCalls)
                assertEquals(1, backup.readVerifiedBackupCalls)
            }
        }

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(
            listOf("getPlaylists", "createPlaylist:Playlist A"),
            operationOrder
        )
    }

    @Test
    fun backupFailure_blocksMigrationWithoutPost() = runTest {
        val failed = MigrationBackupResult.Inconsistent(
            MigrationBackupFailure.HASH_MISMATCH
        )
        backup.result = failed

        val result = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.BackupBlocked(failed), result)
        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
        assertEquals(0, store.saveCalls)
    }

    @Test
    fun snapshotReadRejected_blocksMigrationWithoutPost() = runTest {
        val read = MigrationBackupReadResult.Inconsistent(
            MigrationBackupFailure.HASH_MISMATCH
        )
        backup.readResult = read

        val result = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.SnapshotReadBlocked(read), result)
        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
        assertEquals(0, store.saveCalls)
    }

    @Test
    fun invalidSnapshotJson_blocksMigrationWithoutPost() = runTest {
        backup.readResult = MigrationBackupReadResult.Verified(
            VerifiedPlaylistMigrationBackup("{json inválido")
        )

        val result = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.SnapshotInvalid, result)
        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
        assertEquals(0, store.saveCalls)
    }

    @Test
    fun existingValidBackup_isReadWithoutConsultingLocalStorage() = runTest {
        val json = """[{"id":"l1","name":"Playlist A","createdAt":1,"coverId":null,"isPublic":true}]"""
        val source = RecordingBackupSource(
            """[{"id":"local-outro","name":"Nunca lido"}]"""
        )
        val files = InMemoryBackupFileStore()
        val bytes = json.toByteArray(Charsets.UTF_8)
        files.backupBytes = bytes
        files.sidecarText = sha256Hex(bytes)
        val realBackup = FilePlaylistMigrationBackup(source, files)
        val localCoordinator = buildCoordinator(backup = realBackup)

        val result = localCoordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(0, source.readCalls)
        assertEquals(0, files.writeBackupCalls)
        assertEquals(0, files.writeSidecarCalls)
        assertArrayEquals(bytes, files.backupBytes)
        assertEquals(sha256Hex(bytes), files.sidecarText)
    }

    // -------------------------------------------------------------------------
    // Persistência e POST
    // -------------------------------------------------------------------------

    @Test
    fun sentIsPersistedBeforeEachPost() = runTest {
        useSnapshot(twoPlaylistsJson())
        var created = 0
        createResponder = { _, request ->
            created++
            Response.success(summary("r$created", request.name))
        }
        val observedSent = mutableListOf<String>()

        onOperation = { operation ->
            if (operation.startsWith("createPlaylist:")) {
                val name = operation.removePrefix("createPlaylist:")
                val item = store.stored!!.items.first { it.name == name }
                assertEquals(MigrationItemStatus.SENT, item.status)
                observedSent += name
            }
        }

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(listOf("Playlist A", "Playlist B"), observedSent)
        val items = store.stored!!.items
        assertEquals(listOf("r1", "r2"), items.map { it.remoteId })
        assertTrue(items.all { it.status == MigrationItemStatus.DONE })
    }

    @Test
    fun sentPersistenceFailure_preventsPost() = runTest {
        // Chamada 1: run inicial. Chamada 2: persistência de SENT falha.
        store.failSaveAtCall = 2

        val result = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.PersistenceFailed, result)
        assertEquals(0, createPlaylistCalls)
        assertEquals(MigrationLoadResult.Unavailable, store.loadRun())
        assertEquals(
            MigrationItemStatus.PENDING,
            store.stored!!.items.single().status
        )
    }

    @Test
    fun confirmedResult_isRegisteredInJournalWithRemoteId() = runTest {
        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        val item = store.stored!!.items.single()
        assertEquals("l1", item.localId)
        assertEquals("Playlist A", item.name)
        assertEquals("sunset", item.coverId)
        assertEquals(true, item.isPublic)
        assertEquals(MigrationItemStatus.DONE, item.status)
        assertEquals("remote-1", item.remoteId)
        assertNull(item.lastError)
        assertEquals(1, createPlaylistCalls)
    }

    @Test
    fun resultPersistenceFailure_doesNotCauseDuplicatePost() = runTest {
        // Chamada 1: inicial; 2: SENT; 3: resultado DONE falha.
        store.failSaveAtCall = 3

        val first = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.PersistenceFailed, first)
        assertEquals(1, createPlaylistCalls)
        assertEquals(MigrationLoadResult.Unavailable, store.loadRun())

        // Reinício de processo: recupera o journal persistido (SENT) e
        // reconcilia contra a lista remota, sem novo POST.
        val persistedSentRun = store.stored!!
        assertEquals(
            MigrationItemStatus.SENT,
            persistedSentRun.items.single().status
        )
        val restartedStore = FakePlaylistMigrationStore()
        restartedStore.saveRun(persistedSentRun)
        playlistsResponder = {
            Response.success(
                listOf(summary("remote-1", "Playlist A"))
            )
        }
        val restarted = buildCoordinator(store = restartedStore)

        val restartedResult = restarted.migrateIfNeeded()

        assertTrue(restartedResult is PlaylistMigrationResult.Completed)
        assertEquals(1, createPlaylistCalls)
        assertEquals(
            "remote-1",
            restartedStore.stored!!.items.single().remoteId
        )
    }

    @Test
    fun cancellationAfterSent_allowsLaterReconciliation() = runTest {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        createGate = gate
        onOperation = {
            if (it.startsWith("createPlaylist:") && !started.isCompleted) {
                started.complete(Unit)
            }
        }

        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            coordinator.migrateIfNeeded()
        }
        started.await()
        assertEquals(
            MigrationItemStatus.SENT,
            store.stored!!.items.single().status
        )

        job.cancel()
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(
            MigrationItemStatus.SENT,
            store.stored!!.items.single().status
        )

        createGate = null
        playlistsResponder = {
            Response.success(
                listOf(summary("remote-cancel", "Playlist A"))
            )
        }

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(1, createPlaylistCalls)
        assertEquals(
            "remote-cancel",
            store.stored!!.items.single().remoteId
        )
        // A retomada é uma nova execução lógica: novo executionNonce, mas
        // os contextos da primeira execução permanecem com a identidade dela.
        assertEquals(3, contexts.size)
        val firstExecutionNonce = contexts[0].executionNonce
        assertEquals(firstExecutionNonce, contexts[1].executionNonce)
        assertTrue(firstExecutionNonce != contexts[2].executionNonce)
        assertEquals(
            MigrationOperationType.FETCH_PLAYLISTS,
            contexts[2].operationType
        )
    }

    @Test
    fun authRejectedWithoutSessionChange_preservesSentWithoutRetry() =
        runTest {
            beforeDispatch = { context ->
                if (context.operationType ==
                    MigrationOperationType.CREATE_PLAYLIST
                ) {
                    // Consome o contexto antes do gate do handler; a segunda
                    // autorização falha sem trocar a sessão.
                    provider.gate.authorize(context)
                }
            }

            val result = coordinator.migrateIfNeeded()

            assertTrue(result is PlaylistMigrationResult.RemoteCreateFailed)
            val failed = result as PlaylistMigrationResult.RemoteCreateFailed
            assertEquals("l1", failed.localId)
            val rejected = failed.result
            assertTrue(rejected is MigrationRemotePlaylistResult.AuthRejected)
            assertEquals(
                MigrationAuthFailure.CONTEXT_ALREADY_USED,
                (rejected as MigrationRemotePlaylistResult.AuthRejected).failure
            )
            assertEquals(1, createPlaylistCalls)
            val item = store.stored!!.items.single()
            assertEquals(MigrationItemStatus.SENT, item.status)
            assertNull(item.remoteId)
        }

    // -------------------------------------------------------------------------
    // Reconciliação e ambiguidade
    // -------------------------------------------------------------------------

    @Test
    fun sentWithUniqueCandidate_isAssociatedWithoutPost() = runTest {
        store.saveRun(
            sentRun(item("l1", "Playlist A", SENT)).copy(
                preMigrationSnapshot = listOf(
                    RemotePlaylistSnapshot("initial", "Playlist A", 0)
                )
            )
        )
        playlistsResponder = {
            Response.success(
                listOf(
                    summary("initial", "Playlist A"),
                    summary("candidate", "Playlist A")
                )
            )
        }

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(0, createPlaylistCalls)
        val item = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.DONE, item.status)
        assertEquals("candidate", item.remoteId)
    }

    @Test
    fun candidateFromInitialSnapshot_isExcluded() = runTest {
        val seeded = sentRun(item("l1", "Playlist A", SENT)).copy(
            preMigrationSnapshot = listOf(
                RemotePlaylistSnapshot("old", "Playlist A", 0)
            )
        )
        store.saveRun(seeded)
        playlistsResponder = {
            Response.success(listOf(summary("old", "Playlist A")))
        }

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Incomplete)
        assertEquals(0, createPlaylistCalls)
        assertEquals(
            MigrationItemStatus.AMBIGUOUS,
            store.stored!!.items.single().status
        )
    }

    @Test
    fun multipleCandidates_resultInAmbiguousWithoutPost() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", SENT)))
        playlistsResponder = {
            Response.success(
                listOf(
                    summary("c1", "Playlist A"),
                    summary("c2", "Playlist A")
                )
            )
        }

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Incomplete)
        assertEquals(0, createPlaylistCalls)
        val ambiguous = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.AMBIGUOUS, ambiguous.status)
        assertNull(ambiguous.remoteId)
    }

    @Test
    fun noCandidate_resultsInAmbiguousWithoutPost() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", SENT)))
        playlistsResponder = {
            Response.success(listOf(summary("other-name", "Outra")))
        }

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Incomplete)
        assertEquals(0, createPlaylistCalls)
        assertEquals(
            MigrationItemStatus.AMBIGUOUS,
            store.stored!!.items.single().status
        )
    }

    @Test
    fun ambiguousItem_neverTriggersAutomaticPost() = runTest {
        store.saveRun(
            inProgressRun(
                item("l1", "Playlist A", AMBIGUOUS),
                item("l2", "Playlist B", PENDING)
            )
        )
        useSnapshot(twoPlaylistsJson())

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Incomplete)
        assertEquals(0, createPlaylistCalls)
        assertEquals(0, getPlaylistsCalls)
        assertEquals(
            MigrationItemStatus.PENDING,
            store.stored!!.items.first { it.localId == "l2" }.status
        )
    }

    @Test
    fun ambiguousCreate_isNotRetriedOnResumeAndReconciles() = runTest {
        createResponder = { _, _ -> summaryError(500, "erro") }

        val first = coordinator.migrateIfNeeded()

        assertTrue(first is PlaylistMigrationResult.RemoteCreateFailed)
        assertEquals(1, createPlaylistCalls)
        val sentItem = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.SENT, sentItem.status)
        assertNull(sentItem.remoteId)

        // Retomada: sem candidato, vira AMBIGUOUS sem novo POST.
        playlistsResponder = { Response.success(emptyList()) }

        val second = coordinator.migrateIfNeeded()

        assertTrue(second is PlaylistMigrationResult.Incomplete)
        assertEquals(1, createPlaylistCalls)
        assertEquals(
            MigrationItemStatus.AMBIGUOUS,
            store.stored!!.items.single().status
        )
    }

    @Test
    fun newReconciliation_neverPostsAndAssociatesUniqueCandidate() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", AMBIGUOUS)))
        playlistsResponder = {
            Response.success(listOf(summary("candidate", "Playlist A")))
        }

        val result = coordinator.reconcileAmbiguous("l1")

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(0, createPlaylistCalls)
        assertEquals(1, getPlaylistsCalls)
        assertEquals(1, contexts.size)
        assertEquals(
            MigrationOperationType.FETCH_PLAYLISTS,
            contexts.single().operationType
        )
        val item = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.DONE, item.status)
        assertEquals("candidate", item.remoteId)
    }

    @Test
    fun newReconciliationWithoutCandidate_staysAmbiguousWithoutPost() =
        runTest {
            store.saveRun(sentRun(item("l1", "Playlist A", AMBIGUOUS)))
            playlistsResponder = { Response.success(emptyList()) }

            val result = coordinator.reconcileAmbiguous("l1")

            assertTrue(result is PlaylistMigrationResult.Incomplete)
            assertEquals(0, createPlaylistCalls)
            assertEquals(
                MigrationItemStatus.AMBIGUOUS,
                store.stored!!.items.single().status
            )
        }

    @Test
    fun skipAmbiguous_persistsSkippedWithoutRemoteOrPost() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", AMBIGUOUS)))
        val callsBefore = operationOrder.size
        val noncesBefore = generatedNonces.size

        val result = coordinator.skipAmbiguous("l1")

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(callsBefore, operationOrder.size)
        assertEquals(noncesBefore, generatedNonces.size)
        assertEquals(0, createPlaylistCalls)
        val item = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.SKIPPED, item.status)
        assertNull(item.remoteId)
    }

    @Test
    fun reconciliationFailure_mapsTypedServerErrorWithoutPost() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", SENT)))
        playlistsResponder = { listError(503, "indisponível") }

        val result = coordinator.migrateIfNeeded()

        assertEquals(
            PlaylistMigrationResult.RemoteListFailed(
                MigrationRemotePlaylistResult.ServerError(
                    statusCode = 503,
                    message = "indisponível"
                )
            ),
            result
        )
        assertEquals(0, createPlaylistCalls)
        assertEquals(
            MigrationItemStatus.SENT,
            store.stored!!.items.single().status
        )
    }

    // -------------------------------------------------------------------------
    // Política de FAILED e validação de remoteId
    // -------------------------------------------------------------------------

    @Test
    fun remoteCreateValidationError_marksFailedWithoutRetry() = runTest {
        createResponder = { _, _ -> summaryError(400, "nome inválido") }

        val first = coordinator.migrateIfNeeded()

        assertEquals(
            PlaylistMigrationResult.RemoteCreateRejected(
                localId = "l1",
                result = MigrationRemotePlaylistResult.ValidationError(
                    statusCode = 400,
                    message = "nome inválido"
                )
            ),
            first
        )
        val failedItem = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.FAILED, failedItem.status)
        assertNull(failedItem.remoteId)
        assertEquals("create_rejected", failedItem.lastError)
        assertEquals(1, createPlaylistCalls)

        // Retomada conclui o run sem novo POST.
        val second = coordinator.migrateIfNeeded()

        assertTrue(second is PlaylistMigrationResult.Completed)
        assertEquals(1, createPlaylistCalls)
    }

    @Test
    fun localSnapshotWithBlankName_blocksBeforePostAsSnapshotInvalid() = runTest {
        useSnapshot(
            """[{"id":"l1","name":"   ","createdAt":1,"coverId":null,"isPublic":true}]"""
        )

        val result = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.SnapshotInvalid, result)
        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
        assertEquals(0, store.saveCalls)
    }

    @Test
    fun remoteCreateTimeout_staysSent() = runTest {
        createResponder = { _, _ ->
            throw SocketTimeoutException("read timed out")
        }

        val result = coordinator.migrateIfNeeded()

        assertEquals(
            PlaylistMigrationResult.RemoteCreateFailed(
                localId = "l1",
                result = MigrationRemotePlaylistResult.Ambiguous(
                    cause = MigrationAmbiguousCause.TIMEOUT,
                    statusCode = null,
                    message = "A conexão demorou demais. Tente novamente."
                )
            ),
            result
        )
        val item = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.SENT, item.status)
        assertNull(item.remoteId)
    }

    @Test
    fun remoteCreateHttp408_staysSent() = runTest {
        createResponder = { _, _ -> summaryError(408, "timeout") }

        val result = coordinator.migrateIfNeeded()

        assertEquals(
            PlaylistMigrationResult.RemoteCreateFailed(
                localId = "l1",
                result = MigrationRemotePlaylistResult.Ambiguous(
                    cause = MigrationAmbiguousCause.TIMEOUT,
                    statusCode = 408,
                    message = "timeout"
                )
            ),
            result
        )
        assertEquals(
            MigrationItemStatus.SENT,
            store.stored!!.items.single().status
        )
    }

    @Test
    fun remoteCreateServerError_staysSentAsAmbiguous() = runTest {
        createResponder = { _, _ -> summaryError(500, "tempo esgotado") }

        val result = coordinator.migrateIfNeeded()

        assertEquals(
            PlaylistMigrationResult.RemoteCreateFailed(
                localId = "l1",
                result = MigrationRemotePlaylistResult.Ambiguous(
                    cause = MigrationAmbiguousCause.SERVER_ERROR,
                    statusCode = 500,
                    message = "tempo esgotado"
                )
            ),
            result
        )
        assertEquals(1, createPlaylistCalls)
        val item = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.SENT, item.status)
        assertNull(item.remoteId)
    }

    @Test
    fun remoteCreateInvalidResponseAfterWrite_staysSent() = runTest {
        createResponder = { _, _ ->
            Response.success(summary(id = "", name = "Playlist A"))
        }

        val result = coordinator.migrateIfNeeded()

        assertEquals(
            PlaylistMigrationResult.RemoteCreateFailed(
                localId = "l1",
                result = MigrationRemotePlaylistResult.Ambiguous(
                    cause = MigrationAmbiguousCause.INVALID_RESPONSE,
                    statusCode = 200,
                    message = "Resposta inválida do servidor."
                )
            ),
            result
        )
        val item = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.SENT, item.status)
        assertNull(item.remoteId)
    }

    @Test
    fun remoteCreateConnectionFailureAfterPotentialSend_staysSent() =
        runTest {
            createResponder = { _, _ -> throw IOException("reset after write") }

            val result = coordinator.migrateIfNeeded()

            assertEquals(
                PlaylistMigrationResult.RemoteCreateFailed(
                    localId = "l1",
                    result = MigrationRemotePlaylistResult.Ambiguous(
                        cause = MigrationAmbiguousCause.CONNECTION_FAILURE,
                        statusCode = null,
                        message =
                            "Falha de conexão com o servidor. Tente novamente."
                    )
                ),
                result
            )
            val item = store.stored!!.items.single()
            assertEquals(MigrationItemStatus.SENT, item.status)
            assertNull(item.remoteId)
        }

    @Test
    fun remoteIdFromInitialSnapshot_isRejectedAndPreservesSent() = runTest {
        playlistsResponder = {
            Response.success(listOf(summary("existing", "Existente")))
        }
        createResponder = { _, _ ->
            Response.success(summary("existing", "Playlist A"))
        }

        val result = coordinator.migrateIfNeeded()

        assertEquals(
            PlaylistMigrationResult.RemoteCreateFailed(
                localId = "l1",
                result = MigrationRemotePlaylistResult.Success(
                    summary("existing", "Playlist A")
                )
            ),
            result
        )
        assertEquals(1, createPlaylistCalls)
        val item = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.SENT, item.status)
        assertNull(item.remoteId)
    }

    @Test
    fun remoteIdUsedByAnotherItem_isRejectedAndPreservesSent() = runTest {
        useSnapshot(twoPlaylistsJson())
        createResponder = { _, request ->
            Response.success(summary("shared", request.name))
        }

        val result = coordinator.migrateIfNeeded()

        assertEquals(
            PlaylistMigrationResult.RemoteCreateFailed(
                localId = "l2",
                result = MigrationRemotePlaylistResult.Success(
                    summary("shared", "Playlist B")
                )
            ),
            result
        )
        assertEquals(2, createPlaylistCalls)
        val first = store.stored!!.items.first { it.localId == "l1" }
        val second = store.stored!!.items.first { it.localId == "l2" }
        assertEquals(MigrationItemStatus.DONE, first.status)
        assertEquals("shared", first.remoteId)
        assertEquals(MigrationItemStatus.SENT, second.status)
        assertNull(second.remoteId)
    }

    // -------------------------------------------------------------------------
    // Capas e preservação
    // -------------------------------------------------------------------------

    @Test
    fun coverId_isMirroredUnderCorrectRemoteIdAndUser() = runTest {
        useSnapshot(twoPlaylistsJson())
        createResponder = { _, request ->
            val id = when (request.name) {
                "Playlist A" -> "r-a"
                else -> "r-b"
            }
            Response.success(summary(id, request.name))
        }

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals("sunset", coverStore.getCoverId("u1", "r-a"))
        assertEquals("forest", coverStore.getCoverId("u1", "r-b"))
        assertNull(coverStore.getCoverId("u1", "l1"))
        assertNull(coverStore.getCoverId("u2", "r-a"))
    }

    @Test
    fun coverCopyFailure_doesNotRepeatPostAndIsRecoverable() = runTest {
        coverStore.failSet = true

        val first = coordinator.migrateIfNeeded()

        assertTrue(first is PlaylistMigrationResult.Incomplete)
        assertEquals(1, createPlaylistCalls)
        val failedItem = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.DONE, failedItem.status)
        assertEquals("remote-1", failedItem.remoteId)
        assertEquals("cover_mirror_failed", failedItem.lastError)
        assertEquals(MigrationRunStatus.IN_PROGRESS, store.stored!!.status)
        assertNull(coverStore.getCoverId("u1", "remote-1"))

        coverStore.failSet = false
        val second = coordinator.migrateIfNeeded()

        assertTrue(second is PlaylistMigrationResult.Completed)
        assertEquals(1, createPlaylistCalls)
        assertEquals("sunset", coverStore.getCoverId("u1", "remote-1"))
        assertEquals(MigrationRunStatus.COMPLETED, store.stored!!.status)
        assertNull(store.stored!!.items.single().lastError)
    }

    @Test
    fun localSourceAndBackupRemainUntouchedDuringMigration() = runTest {
        val json = DEFAULT_JSON
        val source = RecordingBackupSource(json)
        val files = InMemoryBackupFileStore()
        val realBackup = FilePlaylistMigrationBackup(source, files)
        val localCoordinator = buildCoordinator(backup = realBackup)

        val result = localCoordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(json, source.json)
        assertEquals(1, source.readCalls)
        assertEquals(
            json,
            String(files.backupBytes!!, Charsets.UTF_8)
        )
        assertEquals(1, files.writeBackupCalls)
        assertEquals(1, files.writeSidecarCalls)
        assertEquals(1, createPlaylistCalls)
    }

    @Test
    fun createdPlaylists_usePrivateCreationPathOnly() = runTest {
        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(
            listOf("getPlaylists", "createPlaylist:Playlist A"),
            operationOrder
        )
        assertEquals(
            MigrationCreatePlaylistRequest(
                name = "Playlist A",
                isPublic = false
            ),
            lastCreateRequest
        )
        assertEquals(MigrationRunStatus.COMPLETED, store.stored!!.status)
    }

    // -------------------------------------------------------------------------
    // Casos adicionais de segurança
    // -------------------------------------------------------------------------

    @Test
    fun newRun_persistsInitialRemoteSnapshotBeforeAnyPost() = runTest {
        playlistsResponder = {
            Response.success(
                listOf(summary("existing", "Existente", trackCount = 3))
            )
        }
        onOperation = { operation ->
            if (operation.startsWith("createPlaylist:")) {
                assertEquals(
                    listOf(RemotePlaylistSnapshot("existing", "Existente", 3)),
                    store.stored!!.preMigrationSnapshot
                )
            }
        }

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(
            listOf(RemotePlaylistSnapshot("existing", "Existente", 3)),
            store.stored!!.preMigrationSnapshot
        )
    }

    @Test
    fun initialRemoteListFailure_preventsJournalAndPost() = runTest {
        playlistsResponder = { listError(500, "sem rede") }

        val result = coordinator.migrateIfNeeded()

        assertEquals(
            PlaylistMigrationResult.InitialRemoteListFailed(
                MigrationRemotePlaylistResult.ServerError(
                    statusCode = 500,
                    message = "sem rede"
                )
            ),
            result
        )
        assertEquals(0, store.saveCalls)
        assertEquals(0, createPlaylistCalls)
    }

    @Test
    fun corruptedJournal_blocksBeforeBackupOrRemote() = runTest {
        store.corrupted = true

        val result = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.JournalCorrupted, result)
        assertEquals(0, backup.ensureBackupCalls)
        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
    }

    @Test
    fun pendingRunWithoutInitialSnapshot_capturesAndPersistsBeforePost() =
        runTest {
            store.saveRun(
                inProgressRun(item("l1", "Playlist A", PENDING))
                    .copy(preMigrationSnapshot = null)
            )
            playlistsResponder = {
                Response.success(
                    listOf(summary("existing", "Existente", trackCount = 2))
                )
            }
            onOperation = { operation ->
                if (operation.startsWith("createPlaylist:")) {
                    val persisted = store.stored!!
                    assertEquals(
                        listOf(
                            RemotePlaylistSnapshot("existing", "Existente", 2)
                        ),
                        persisted.preMigrationSnapshot
                    )
                    assertEquals(
                        MigrationItemStatus.SENT,
                        persisted.items.single().status
                    )
                }
            }

            val result = coordinator.migrateIfNeeded()

            assertTrue(result is PlaylistMigrationResult.Completed)
            assertEquals(1, createPlaylistCalls)
            assertEquals(
                listOf(RemotePlaylistSnapshot("existing", "Existente", 2)),
                store.stored!!.preMigrationSnapshot
            )
        }

    @Test
    fun sentRunWithoutInitialSnapshot_isInvalidWithoutRemoteOrPost() = runTest {
        store.saveRun(
            sentRun(item("l1", "Playlist A", SENT))
                .copy(preMigrationSnapshot = null)
        )

        val result = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.InvalidState, result)
        assertEquals(0, backup.ensureBackupCalls)
        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
    }

    @Test
    fun candidateWithTracks_isNotAcceptedForReconciliation() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", SENT)))
        playlistsResponder = {
            Response.success(
                listOf(summary("with-tracks", "Playlist A", trackCount = 3))
            )
        }

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Incomplete)
        assertEquals(0, createPlaylistCalls)
        assertEquals(
            MigrationItemStatus.AMBIGUOUS,
            store.stored!!.items.single().status
        )
    }

    @Test
    fun storeUnavailableAfterSaveFailure_stopsSession() = runTest {
        store.failSaveAtCall = 2

        assertEquals(
            PlaylistMigrationResult.PersistenceFailed,
            coordinator.migrateIfNeeded()
        )
        val loadCallsAfterFailure = store.loadCalls
        val saveCallsAfterFailure = store.saveCalls
        val backupCalls = backup.ensureBackupCalls

        val second = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.StoreUnavailable, second)
        assertEquals(loadCallsAfterFailure + 1, store.loadCalls)
        assertEquals(saveCallsAfterFailure, store.saveCalls)
        assertEquals(backupCalls, backup.ensureBackupCalls)
        assertEquals(0, createPlaylistCalls)
    }

    @Test
    fun persistenceFailure_neverRecreatesStoreOrRetriesAutomatically() =
        runTest {
            store.failSaveAtCall = 2
            assertEquals(
                PlaylistMigrationResult.PersistenceFailed,
                coordinator.migrateIfNeeded()
            )

            // A mesma instância continua envenenada e nenhuma escrita é feita.
            store.failSaveAtCall = null
            val saves = store.saveCalls
            assertEquals(
                PlaylistMigrationResult.StoreUnavailable,
                coordinator.migrateIfNeeded()
            )
            assertEquals(saves, store.saveCalls)
            assertEquals(0, createPlaylistCalls)
        }

    // -------------------------------------------------------------------------
    // Validação semântica do journal, snapshot local e backup
    // -------------------------------------------------------------------------

    @Test
    fun semanticallyInvalidJournal_isCorruptedWithoutBackupOrRemote() = runTest {
        val invalidRuns = listOf(
            // COMPLETED com item PENDING.
            inProgressRun(item("l1", "Playlist A", PENDING)).copy(
                status = MigrationRunStatus.COMPLETED
            ),
            // IDs locais duplicados.
            inProgressRun(
                item("dup", "Playlist A", PENDING),
                item("dup", "Playlist B", PENDING)
            ),
            // DONE sem remoteId.
            inProgressRun(item("l1", "Playlist A", DONE)),
            // Usuário inválido.
            inProgressRun(item("l1", "Playlist A", PENDING)).copy(
                targetUserId = "   "
            )
        )

        invalidRuns.forEach { invalid ->
            store.saveRun(invalid)
            val saves = store.saveCalls
            val ensures = backup.ensureBackupCalls
            val reads = backup.readVerifiedBackupCalls

            assertEquals(
                PlaylistMigrationResult.JournalCorrupted,
                coordinator.migrateIfNeeded()
            )
            assertEquals(saves, store.saveCalls)
            assertEquals(ensures, backup.ensureBackupCalls)
            assertEquals(reads, backup.readVerifiedBackupCalls)
            assertEquals(0, getPlaylistsCalls)
            assertEquals(0, createPlaylistCalls)
            assertEquals(invalid, store.stored)
        }
    }

    @Test
    fun invalidStoredJournal_isRejectedByReconcileAndSkipWithoutRemote() = runTest {
        val invalid = inProgressRun(
            item("dup", "Playlist A", AMBIGUOUS),
            item("dup", "Playlist B", PENDING)
        )
        store.saveRun(invalid)
        val saves = store.saveCalls

        assertEquals(
            PlaylistMigrationResult.JournalCorrupted,
            coordinator.reconcileAmbiguous("dup")
        )
        assertEquals(
            PlaylistMigrationResult.JournalCorrupted,
            coordinator.skipAmbiguous("dup")
        )
        assertEquals(saves, store.saveCalls)
        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
        assertEquals(invalid, store.stored)
    }

    @Test
    fun invalidLocalSnapshots_areRejectedWithoutRemoteOrPost() = runTest {
        val invalidSnapshots = listOf(
            "{not json",
            "{}",
            """[{"id":"","name":"Playlist A","createdAt":1,"coverId":null,"isPublic":true}]""",
            """[{"id":"   ","name":"Playlist A","createdAt":1,"coverId":null,"isPublic":true}]""",
            """[{"id":"dup","name":"A","createdAt":1,"coverId":null,"isPublic":true},""" +
                """{"id":"dup","name":"B","createdAt":2,"coverId":null,"isPublic":true}]""",
            """[{"id":"l1","name":"","createdAt":1,"coverId":null,"isPublic":true}]""",
            """[{"id":"l1","name":"   ","createdAt":1,"coverId":null,"isPublic":true}]""",
            """[{"id":"l1","name":"Sem createdAt","coverId":null,"isPublic":true}]"""
        )

        invalidSnapshots.forEach { invalidJson ->
            useSnapshot(invalidJson)
            val reads = backup.readVerifiedBackupCalls

            assertEquals(PlaylistMigrationResult.SnapshotInvalid, coordinator.migrateIfNeeded())
            assertEquals(reads + 1, backup.readVerifiedBackupCalls)
            assertEquals(0, getPlaylistsCalls)
            assertEquals(0, createPlaylistCalls)
            assertEquals(0, store.saveCalls)
        }
    }

    @Test
    fun checksumValidSemanticallyInvalidBackup_blocksWithoutRemoteAndPreservesArtifacts() =
        runTest {
            val invalidJson =
                """[{"id":"dup","name":"A","createdAt":1,"coverId":null,"isPublic":true},""" +
                    """{"id":"dup","name":"B","createdAt":2,"coverId":null,"isPublic":true}]"""
            val bytes = invalidJson.toByteArray(Charsets.UTF_8)
            val source = RecordingBackupSource(invalidJson)
            val files = InMemoryBackupFileStore()
            files.backupBytes = bytes
            files.sidecarText = sha256Hex(bytes)
            val localCoordinator = buildCoordinator(
                backup = FilePlaylistMigrationBackup(source, files)
            )

            val result = localCoordinator.migrateIfNeeded()

            assertEquals(
                PlaylistMigrationResult.BackupBlocked(
                    MigrationBackupResult.Inconsistent(
                        MigrationBackupFailure.CONTENT_INVALID
                    )
                ),
                result
            )
            assertEquals(0, getPlaylistsCalls)
            assertEquals(0, createPlaylistCalls)
            assertEquals(0, store.saveCalls)
            assertEquals(0, source.readCalls)
            assertEquals(0, files.writeBackupCalls)
            assertEquals(0, files.writeSidecarCalls)
            assertArrayEquals(bytes, files.backupBytes)
            assertEquals(sha256Hex(bytes), files.sidecarText)
        }

    @Test
    fun invalidLocalSnapshotForNewBackup_blocksWithoutArtifactsOrRemote() = runTest {
        val invalidJson =
            """[{"id":"l1","name":"   ","createdAt":1,"coverId":null,"isPublic":true}]"""
        val source = RecordingBackupSource(invalidJson)
        val files = InMemoryBackupFileStore()
        val localCoordinator = buildCoordinator(
            backup = FilePlaylistMigrationBackup(source, files)
        )

        val result = localCoordinator.migrateIfNeeded()

        assertEquals(
            PlaylistMigrationResult.BackupBlocked(
                MigrationBackupResult.Failed(MigrationBackupFailure.CONTENT_INVALID)
            ),
            result
        )
        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
        assertEquals(0, store.saveCalls)
        assertEquals(0, files.writeBackupCalls)
        assertEquals(0, files.writeSidecarCalls)
        assertNull(files.backupBytes)
        assertNull(files.sidecarText)
        assertEquals(invalidJson, source.json)
        assertEquals(1, source.readCalls)
    }

    @Test
    fun cancellationFromBackup_isPropagatedWithoutRemoteOrSave() = runTest {
        val cancellation = CancellationException("cancelado")
        val cancellingBackup = object : PlaylistMigrationBackup {
            override fun ensureBackup(): MigrationBackupResult = throw cancellation

            override fun readVerifiedBackup(): MigrationBackupReadResult =
                throw AssertionError("readVerifiedBackup não deveria ser chamado")
        }
        val localCoordinator = buildCoordinator(backup = cancellingBackup)

        try {
            localCoordinator.migrateIfNeeded()
            throw AssertionError("CancellationException deveria ter sido propagada")
        } catch (caught: CancellationException) {
            assertTrue(caught === cancellation)
        }

        assertEquals(0, getPlaylistsCalls)
        assertEquals(0, createPlaylistCalls)
        assertEquals(0, store.saveCalls)
    }

    @Test
    fun reconciliation_preservesTrimComparison() = runTest {
        store.saveRun(sentRun(item("l1", "  Playlist A  ", SENT)))
        playlistsResponder = {
            Response.success(listOf(summary("candidate", "Playlist A")))
        }

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(0, createPlaylistCalls)
        val item = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.DONE, item.status)
        assertEquals("candidate", item.remoteId)
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun recordOperation(operation: String) {
        operationOrder += operation
        onOperation?.invoke(operation)
    }

    private fun buildCoordinator(
        store: PlaylistMigrationStore = this.store,
        backup: PlaylistMigrationBackup = this.backup,
        cover: PlaylistCoverStore = this.coverStore,
        auth: StateFlow<AuthUiState> = AuthSession.state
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

    private fun useSnapshot(json: String) {
        backup.readResult = MigrationBackupReadResult.Verified(
            VerifiedPlaylistMigrationBackup(json)
        )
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

    private fun summaryError(
        code: Int,
        message: String
    ): Response<MigrationPlaylistSummaryResponse> =
        Response.error(code, errorBody(message))

    private fun listError(
        code: Int,
        message: String
    ): Response<List<MigrationPlaylistSummaryResponse>> =
        Response.error(code, errorBody(message))

    private fun errorBody(message: String) =
        """{"message":"$message"}"""
            .toResponseBody("application/json".toMediaType())

    private fun twoPlaylistsJson(): String =
        """[{"id":"l1","name":"Playlist A","createdAt":1,"coverId":"sunset","isPublic":true},""" +
            """{"id":"l2","name":"Playlist B","createdAt":2,"coverId":"forest","isPublic":false}]"""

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

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private companion object {
        val DEFAULT_JSON =
            """[{"id":"l1","name":"Playlist A","createdAt":1,"coverId":"sunset","isPublic":true}]"""

        val SENT = MigrationItemStatus.SENT
        val PENDING = MigrationItemStatus.PENDING
        val DONE = MigrationItemStatus.DONE
        val AMBIGUOUS = MigrationItemStatus.AMBIGUOUS
    }
}

private class RecordingBackupSource(
    var json: String?
) : MigrationBackupSource {

    var readCalls = 0
        private set

    override fun readLocalPlaylistsJson(): String? {
        readCalls++
        return json
    }
}

private class InMemoryBackupFileStore : MigrationBackupFileStore {

    var backupBytes: ByteArray? = null
    var sidecarText: String? = null

    var writeBackupCalls = 0
        private set

    var writeSidecarCalls = 0
        private set

    override fun ensureDirectory(): Boolean = true

    override fun backupFileExists(): Boolean = backupBytes != null

    override fun sidecarFileExists(): Boolean = sidecarText != null

    override fun readBackupBytes(): ByteArray? = backupBytes

    override fun readSidecarText(): String? = sidecarText

    override fun writeBackupNew(bytes: ByteArray): Boolean {
        writeBackupCalls++
        if (backupBytes != null) return false
        backupBytes = bytes
        return true
    }

    override fun writeSidecarNew(text: String): Boolean {
        writeSidecarCalls++
        if (sidecarText != null) return false
        sidecarText = text
        return true
    }
}
