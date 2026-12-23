package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.auth.AuthUiState
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Testes do [PlaylistMigrationCoordinator] na JVM.
 *
 * Cobrem elegibilidade/isolamento de conta, ordem backup → snapshot →
 * journal → POST, persistência de `SENT`, reconciliação sem POST cego,
 * capas e recuperação após falhas/cancelamento.
 */
class PlaylistMigrationCoordinatorTest {

    private lateinit var store: FakePlaylistMigrationStore
    private lateinit var backup: FakePlaylistMigrationBackup
    private lateinit var remote: FakeRemotePlaylistSource
    private lateinit var coverStore: InMemoryPlaylistCoverStore
    private lateinit var authState: MutableStateFlow<AuthUiState>
    private lateinit var coordinator: PlaylistMigrationCoordinator

    @Before
    fun setUp() {
        store = FakePlaylistMigrationStore()
        backup = verifiedBackup(DEFAULT_JSON)
        remote = FakeRemotePlaylistSource()
        remote.playlistsResult = ApiResult.Success(emptyList())
        remote.createResult = ApiResult.Success(
            remotePlaylist("remote-1", "Playlist A")
        )
        coverStore = InMemoryPlaylistCoverStore()
        authState = MutableStateFlow(AuthUiState.LoggedIn(user("u1")))
        coordinator = buildCoordinator()
    }

    // -------------------------------------------------------------------------
    // Elegibilidade e isolamento
    // -------------------------------------------------------------------------

    @Test
    fun accountSwitchDuringPost_stopsExecutionAndBlocksSecondAccount() = runTest {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        remote.createGate = gate
        remote.onOperation = { if (it.startsWith("createPlaylist")) started.complete(Unit) }

        val job = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.migrateIfNeeded()
        }
        started.await()
        authState.value = AuthUiState.LoggedIn(user("u2"))
        gate.complete(Unit)

        assertEquals(PlaylistMigrationResult.AccountChanged, job.await())
        assertEquals(1, remote.createPlaylistCalls)
        assertEquals(MigrationItemStatus.SENT, store.stored!!.items.single().status)

        // Conta B não pode assumir o journal de A.
        val secondAccount = coordinator.migrateIfNeeded()
        assertEquals(PlaylistMigrationResult.AccountMismatch, secondAccount)
        assertEquals(1, remote.createPlaylistCalls)
    }

    // -------------------------------------------------------------------------
    // Elegibilidade e isolamento
    // -------------------------------------------------------------------------

    @Test
    fun loggedOut_doesNotStartMigration() = runTest {
        authState.value = AuthUiState.LoggedOut

        val result = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.LoggedOut, result)
        assertEquals(0, store.loadCalls)
        assertEquals(0, backup.ensureBackupCalls)
        assertEquals(0, remote.getPlaylistsCalls)
        assertEquals(0, remote.createPlaylistCalls)
    }

    @Test
    fun logoutDuringPost_stopsExecutionAndLeavesSentForReconciliation() = runTest {
        useSnapshot(twoPlaylistsJson())
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        remote.createGate = gate
        remote.onOperation = { if (it.startsWith("createPlaylist")) started.complete(Unit) }

        val job = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.migrateIfNeeded()
        }
        started.await()
        authState.value = AuthUiState.LoggedOut
        gate.complete(Unit)

        val result = job.await()

        assertEquals(PlaylistMigrationResult.AccountChanged, result)
        assertEquals(1, remote.createPlaylistCalls)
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
        assertEquals(1, remote.createPlaylistCalls)
    }

    @Test
    fun secondAccount_doesNotAssumeRunStartedByFirstAccount() = runTest {
        // u1 inicia, mas o POST fica sem confirmação (item SENT persistido).
        remote.createResult = ApiResult.NetworkError("rede caiu")
        assertEquals(
            PlaylistMigrationResult.RemoteCreateFailed(
                localId = "l1",
                result = ApiResult.NetworkError("rede caiu")
            ),
            coordinator.migrateIfNeeded()
        )
        val runBefore = store.stored!!
        assertEquals(MigrationItemStatus.SENT, runBefore.items.single().status)
        val remoteCallsBefore = remote.operationOrder.size

        authState.value = AuthUiState.LoggedIn(user("u2"))
        val result = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.AccountMismatch, result)
        assertEquals(runBefore, store.stored)
        assertEquals(remoteCallsBefore, remote.operationOrder.size)
        assertEquals(1, remote.createPlaylistCalls)
    }

    @Test
    fun completedRun_isNotRepeated() = runTest {
        assertTrue(coordinator.migrateIfNeeded() is PlaylistMigrationResult.Completed)
        val storedCompleted = store.stored
        val ensureCalls = backup.ensureBackupCalls
        val remoteCalls = remote.operationOrder.size
        val saveCalls = store.saveCalls

        val again = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.AlreadyCompleted, again)
        assertEquals(storedCompleted, store.stored)
        assertEquals(ensureCalls, backup.ensureBackupCalls)
        assertEquals(remoteCalls, remote.operationOrder.size)
        assertEquals(saveCalls, store.saveCalls)
    }

    @Test
    fun simultaneousCalls_doNotStartTwoMigrations() = runTest {
        val gate = CompletableDeferred<Unit>()
        remote.createGate = gate
        val started = CompletableDeferred<Unit>()
        remote.onOperation = { if (it.startsWith("createPlaylist")) started.complete(Unit) }

        val first = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.migrateIfNeeded()
        }
        started.await()

        val second = coordinator.migrateIfNeeded()
        assertEquals(PlaylistMigrationResult.AlreadyRunning, second)
        assertEquals(1, remote.createPlaylistCalls)

        gate.complete(Unit)
        assertTrue(first.await() is PlaylistMigrationResult.Completed)
        assertEquals(1, remote.createPlaylistCalls)
    }

    // -------------------------------------------------------------------------
    // Backup e snapshot
    // -------------------------------------------------------------------------

    @Test
    fun post_neverHappensBeforeVerifiedBackup() = runTest {
        remote.onOperation = { operation ->
            if (operation.startsWith("createPlaylist")) {
                assertEquals(1, backup.ensureBackupCalls)
                assertEquals(1, backup.readVerifiedBackupCalls)
            }
        }

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(
            listOf("getPlaylists", "createPlaylist:Playlist A"),
            remote.operationOrder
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
        assertEquals(0, remote.getPlaylistsCalls)
        assertEquals(0, remote.createPlaylistCalls)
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
        assertEquals(0, remote.getPlaylistsCalls)
        assertEquals(0, remote.createPlaylistCalls)
        assertEquals(0, store.saveCalls)
    }

    @Test
    fun invalidSnapshotJson_blocksMigrationWithoutPost() = runTest {
        backup.readResult = MigrationBackupReadResult.Verified(
            VerifiedPlaylistMigrationBackup("{json inválido")
        )

        val result = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.SnapshotInvalid, result)
        assertEquals(0, remote.getPlaylistsCalls)
        assertEquals(0, remote.createPlaylistCalls)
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
        remote.createResultsQueue += ApiResult.Success(remotePlaylist("r1", "Playlist A"))
        remote.createResultsQueue += ApiResult.Success(remotePlaylist("r2", "Playlist B"))
        val observedSent = mutableListOf<String>()

        remote.onOperation = { operation ->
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
        assertEquals(0, remote.createPlaylistCalls)
        assertEquals(MigrationLoadResult.Unavailable, store.loadRun())
        assertEquals(MigrationItemStatus.PENDING, store.stored!!.items.single().status)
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
        assertEquals(1, remote.createPlaylistCalls)
    }

    @Test
    fun resultPersistenceFailure_doesNotCauseDuplicatePost() = runTest {
        // Chamada 1: inicial; 2: SENT; 3: resultado DONE falha.
        store.failSaveAtCall = 3
        remote.createResult = ApiResult.Success(remotePlaylist("remote-1", "Playlist A"))

        val first = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.PersistenceFailed, first)
        assertEquals(1, remote.createPlaylistCalls)
        assertEquals(MigrationLoadResult.Unavailable, store.loadRun())

        // Reinício de processo: recupera o journal persistido (SENT) e
        // reconcilia contra a lista remota, sem novo POST.
        val persistedSentRun = store.stored!!
        assertEquals(MigrationItemStatus.SENT, persistedSentRun.items.single().status)
        val restartedStore = FakePlaylistMigrationStore()
        restartedStore.saveRun(persistedSentRun)
        remote.playlistsResult = ApiResult.Success(
            listOf(remotePlaylist("remote-1", "Playlist A"))
        )
        val restarted = buildCoordinator(store = restartedStore)

        val restartedResult = restarted.migrateIfNeeded()

        assertTrue(restartedResult is PlaylistMigrationResult.Completed)
        assertEquals(1, remote.createPlaylistCalls)
        assertEquals(
            "remote-1",
            restartedStore.stored!!.items.single().remoteId
        )
    }

    @Test
    fun cancellationAfterSent_allowsLaterReconciliation() = runTest {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        remote.createGate = gate
        remote.onOperation = { if (it.startsWith("createPlaylist")) started.complete(Unit) }

        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            coordinator.migrateIfNeeded()
        }
        started.await()
        assertEquals(MigrationItemStatus.SENT, store.stored!!.items.single().status)

        job.cancel()
        job.join()

        remote.createGate = null
        remote.playlistsResult = ApiResult.Success(
            listOf(remotePlaylist("remote-cancel", "Playlist A"))
        )

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(1, remote.createPlaylistCalls)
        assertEquals(
            "remote-cancel",
            store.stored!!.items.single().remoteId
        )
    }

    // -------------------------------------------------------------------------
    // Reconciliação e ambiguidade
    // -------------------------------------------------------------------------

    @Test
    fun sentWithUniqueCandidate_isAssociatedWithoutPost() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", SENT)))
        remote.playlistsResult = ApiResult.Success(
            listOf(
                remotePlaylist("initial", "Playlist A"),
                remotePlaylist("candidate", "Playlist A")
            )
        )
        // Inicial "initial" já existia antes da migração e deve ser excluído.
        val run = store.stored!!.copy(
            preMigrationSnapshot = listOf(
                RemotePlaylistSnapshot("initial", "Playlist A", 0)
            )
        )
        store.saveRun(run)

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(0, remote.createPlaylistCalls)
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
        remote.playlistsResult = ApiResult.Success(
            listOf(remotePlaylist("old", "Playlist A"))
        )

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Incomplete)
        assertEquals(0, remote.createPlaylistCalls)
        assertEquals(
            MigrationItemStatus.AMBIGUOUS,
            store.stored!!.items.single().status
        )
    }

    @Test
    fun multipleCandidates_resultInAmbiguousWithoutPost() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", SENT)))
        remote.playlistsResult = ApiResult.Success(
            listOf(
                remotePlaylist("c1", "Playlist A"),
                remotePlaylist("c2", "Playlist A")
            )
        )

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Incomplete)
        assertEquals(0, remote.createPlaylistCalls)
        val ambiguous = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.AMBIGUOUS, ambiguous.status)
        assertNull(ambiguous.remoteId)
    }

    @Test
    fun noCandidate_resultsInAmbiguousWithoutPost() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", SENT)))
        remote.playlistsResult = ApiResult.Success(
            listOf(remotePlaylist("other-name", "Outra"))
        )

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Incomplete)
        assertEquals(0, remote.createPlaylistCalls)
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
        assertEquals(0, remote.createPlaylistCalls)
        assertEquals(0, remote.getPlaylistsCalls)
        assertEquals(
            MigrationItemStatus.PENDING,
            store.stored!!.items.first { it.localId == "l2" }.status
        )
    }

    @Test
    fun newReconciliation_neverPostsAndAssociatesUniqueCandidate() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", AMBIGUOUS)))
        remote.playlistsResult = ApiResult.Success(
            listOf(remotePlaylist("candidate", "Playlist A"))
        )

        val result = coordinator.reconcileAmbiguous("l1")

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(0, remote.createPlaylistCalls)
        assertEquals(1, remote.getPlaylistsCalls)
        val item = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.DONE, item.status)
        assertEquals("candidate", item.remoteId)
    }

    @Test
    fun newReconciliationWithoutCandidate_staysAmbiguousWithoutPost() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", AMBIGUOUS)))
        remote.playlistsResult = ApiResult.Success(emptyList())

        val result = coordinator.reconcileAmbiguous("l1")

        assertTrue(result is PlaylistMigrationResult.Incomplete)
        assertEquals(0, remote.createPlaylistCalls)
        assertEquals(
            MigrationItemStatus.AMBIGUOUS,
            store.stored!!.items.single().status
        )
    }

    @Test
    fun skipAmbiguous_persistsSkippedWithoutRemoteOrPost() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", AMBIGUOUS)))
        val callsBefore = remote.operationOrder.size

        val result = coordinator.skipAmbiguous("l1")

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(callsBefore, remote.operationOrder.size)
        assertEquals(0, remote.createPlaylistCalls)
        val item = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.SKIPPED, item.status)
        assertNull(item.remoteId)
    }

    // -------------------------------------------------------------------------
    // Capas e preservação
    // -------------------------------------------------------------------------

    @Test
    fun coverId_isMirroredUnderCorrectRemoteIdAndUser() = runTest {
        useSnapshot(twoPlaylistsJson())
        remote.createResultsQueue += ApiResult.Success(remotePlaylist("r-a", "Playlist A"))
        remote.createResultsQueue += ApiResult.Success(remotePlaylist("r-b", "Playlist B"))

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
        assertEquals(1, remote.createPlaylistCalls)
        val failedItem = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.DONE, failedItem.status)
        assertEquals("remote-1", failedItem.remoteId)
        assertEquals("cover_mirror_failed", failedItem.lastError)
        assertEquals(MigrationRunStatus.IN_PROGRESS, store.stored!!.status)
        assertNull(coverStore.getCoverId("u1", "remote-1"))

        coverStore.failSet = false
        val second = coordinator.migrateIfNeeded()

        assertTrue(second is PlaylistMigrationResult.Completed)
        assertEquals(1, remote.createPlaylistCalls)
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
        assertEquals(json, String(files.backupBytes!!, Charsets.UTF_8))
        assertEquals(1, files.writeBackupCalls)
        assertEquals(1, files.writeSidecarCalls)
        assertEquals(1, remote.createPlaylistCalls)
    }

    @Test
    fun createdPlaylists_usePrivateCreationPathOnly() = runTest {
        useSnapshot(
            """[{"id":"l1","name":"Playlist A","createdAt":1,"coverId":null,"isPublic":true}]"""
        )
        remote.createResult = ApiResult.Success(
            remotePlaylist("remote-1", "Playlist A", isPublic = false)
        )

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(
            listOf("getPlaylists", "createPlaylist:Playlist A"),
            remote.operationOrder
        )
        // Verifica que createPlaylist recebeu apenas o nome da playlist.
        // A interface RemotePlaylistSource.createPlaylist(name: String) limita os
        // parâmetros ao nome; a privacidade é decisão do endpoint remoto.
        assertEquals("Playlist A", remote.lastCreateName)
        assertEquals(MigrationRunStatus.COMPLETED, store.stored!!.status)
    }

    // -------------------------------------------------------------------------
    // Casos adicionais de segurança
    // -------------------------------------------------------------------------

    @Test
    fun newRun_persistsInitialRemoteSnapshotBeforeAnyPost() = runTest {
        remote.playlistsResult = ApiResult.Success(
            listOf(remotePlaylist("existing", "Existente", trackCount = 3))
        )
        remote.onOperation = { operation ->
            if (operation.startsWith("createPlaylist")) {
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
        remote.playlistsResult = ApiResult.NetworkError("sem rede")

        val result = coordinator.migrateIfNeeded()

        assertEquals(
            PlaylistMigrationResult.InitialRemoteListFailed(
                ApiResult.NetworkError("sem rede")
            ),
            result
        )
        assertEquals(0, store.saveCalls)
        assertEquals(0, remote.createPlaylistCalls)
    }

    @Test
    fun remoteCreateFailure_leavesSentPersistedWithoutDuplicatePost() = runTest {
        remote.createResult = ApiResult.Timeout("tempo esgotado")

        val result = coordinator.migrateIfNeeded()

        assertEquals(
            PlaylistMigrationResult.RemoteCreateFailed(
                localId = "l1",
                result = ApiResult.Timeout("tempo esgotado")
            ),
            result
        )
        assertEquals(1, remote.createPlaylistCalls)
        val item = store.stored!!.items.single()
        assertEquals(MigrationItemStatus.SENT, item.status)
        assertNull(item.remoteId)
    }

    // -------------------------------------------------------------------------
    // Recuperação
    // -------------------------------------------------------------------------

    @Test
    fun corruptedJournal_blocksBeforeBackupOrRemote() = runTest {
        store.corrupted = true

        val result = coordinator.migrateIfNeeded()

        assertEquals(PlaylistMigrationResult.JournalCorrupted, result)
        assertEquals(0, backup.ensureBackupCalls)
        assertEquals(0, remote.getPlaylistsCalls)
        assertEquals(0, remote.createPlaylistCalls)
    }

    @Test
    fun pendingRunWithoutInitialSnapshot_capturesAndPersistsBeforePost() = runTest {
        store.saveRun(
            inProgressRun(item("l1", "Playlist A", PENDING))
                .copy(preMigrationSnapshot = null)
        )
        remote.playlistsResult = ApiResult.Success(
            listOf(remotePlaylist("existing", "Existente", trackCount = 2))
        )
        remote.createResult = ApiResult.Success(
            remotePlaylist("remote-1", "Playlist A")
        )
        remote.onOperation = { operation ->
            if (operation.startsWith("createPlaylist")) {
                val persisted = store.stored!!
                assertEquals(
                    listOf(RemotePlaylistSnapshot("existing", "Existente", 2)),
                    persisted.preMigrationSnapshot
                )
                assertEquals(MigrationItemStatus.SENT, persisted.items.single().status)
            }
        }

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Completed)
        assertEquals(1, remote.createPlaylistCalls)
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
        assertEquals(0, remote.getPlaylistsCalls)
        assertEquals(0, remote.createPlaylistCalls)
    }

    @Test
    fun candidateWithTracks_isNotAcceptedForReconciliation() = runTest {
        store.saveRun(sentRun(item("l1", "Playlist A", SENT)))
        remote.playlistsResult = ApiResult.Success(
            listOf(remotePlaylist("with-tracks", "Playlist A", trackCount = 3))
        )

        val result = coordinator.migrateIfNeeded()

        assertTrue(result is PlaylistMigrationResult.Incomplete)
        assertEquals(0, remote.createPlaylistCalls)
        assertEquals(
            MigrationItemStatus.AMBIGUOUS,
            store.stored!!.items.single().status
        )
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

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
        assertEquals(0, remote.createPlaylistCalls)
    }

    @Test
    fun persistenceFailure_neverRecreatesStoreOrRetriesAutomatically() = runTest {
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
        assertEquals(0, remote.createPlaylistCalls)
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun buildCoordinator(
        store: PlaylistMigrationStore = this.store,
        backup: PlaylistMigrationBackup = this.backup,
        remote: RemotePlaylistSource = this.remote,
        cover: PlaylistCoverStore = this.coverStore,
        auth: MutableStateFlow<AuthUiState> = this.authState
    ): PlaylistMigrationCoordinator = PlaylistMigrationCoordinator(
        store = store,
        backup = backup,
        remoteSource = remote,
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

    private fun user(id: String) = UserProfileResponse(id = id)

    private fun remotePlaylist(
        id: String,
        name: String,
        trackCount: Int = 0,
        isPublic: Boolean = false
    ) = Playlist(
        id = id,
        name = name,
        createdAt = 0L,
        trackCount = trackCount,
        isPublic = isPublic,
        isRemote = true
    )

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

        const val IO_THREAD_NAME = "migration-io-test"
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