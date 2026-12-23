package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.auth.AuthUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Operações mínimas do [PlaylistMigrationCoordinator] usadas pelo
 * [PlaylistMigrationController].
 *
 * Existe apenas como costura interna de teste; a implementação de produção
 * delega aos métodos públicos do coordinator, sem reimplementar regras de
 * negócio, persistência ou autenticação.
 */
internal interface PlaylistMigrationOperations {

    suspend fun migrateIfNeeded(): PlaylistMigrationResult

    suspend fun reconcileAmbiguous(localId: String): PlaylistMigrationResult

    suspend fun skipAmbiguous(localId: String): PlaylistMigrationResult
}

internal class CoordinatorPlaylistMigrationOperations(
    private val coordinator: PlaylistMigrationCoordinator
) : PlaylistMigrationOperations {

    override suspend fun migrateIfNeeded(): PlaylistMigrationResult =
        coordinator.migrateIfNeeded()

    override suspend fun reconcileAmbiguous(localId: String): PlaylistMigrationResult =
        coordinator.reconcileAmbiguous(localId)

    override suspend fun skipAmbiguous(localId: String): PlaylistMigrationResult =
        coordinator.skipAmbiguous(localId)
}

/**
 * Controlador da migração de playlists (Etapa D.2).
 *
 * Responsabilidades:
 * - observar [AuthUiState] e expor um [StateFlow] de apresentação seguro;
 * - manter identidade própria por transição de autenticação e por execução;
 * - permitir somente uma execução ativa por instância;
 * - iniciar migração apenas por confirmação/retomada explícita;
 * - cancelar a execução ativa em logout, troca de conta, restauração que
 *   altere a sessão ou cancelamento do escopo hospedeiro;
 * - descartar resultados de execuções antigas antes de publicar qualquer
 *   estado;
 * - impedir a criação de run vazio quando não há playlists locais.
 *
 * A segurança de rede continua exclusivamente com o coordinator, a
 * `MigrationExecutionSession` e o `MigrationSessionGate`. Este controlador
 * nunca lê tokens, nunca cria contextos de autorização e nunca mantém locks
 * durante operações de rede ou suspensas.
 */
class PlaylistMigrationController internal constructor(
    private val operations: PlaylistMigrationOperations,
    private val authState: StateFlow<AuthUiState>,
    private val localPlaylists: LocalPlaylistSource,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher
) {

    constructor(
        coordinator: PlaylistMigrationCoordinator,
        authState: StateFlow<AuthUiState>,
        localPlaylists: LocalPlaylistSource,
        scope: CoroutineScope,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ) : this(
        operations = CoordinatorPlaylistMigrationOperations(coordinator),
        authState = authState,
        localPlaylists = localPlaylists,
        scope = scope,
        ioDispatcher = ioDispatcher
    )

    private val stateLock = Any()

    private val _state = MutableStateFlow(initialPresentation(authState.value))
    val state: StateFlow<PlaylistMigrationUiState> = _state.asStateFlow()

    private val _localPlaylistAvailability =
        MutableStateFlow<LocalPlaylistAvailability>(LocalPlaylistAvailability.Checking)
    /** Quantidade local segura e independente do estado de execução da migração. */
    val localPlaylistAvailability: StateFlow<LocalPlaylistAvailability> =
        _localPlaylistAvailability.asStateFlow()

    private var observedAuth: AuthUiState = authState.value
    private var sessionIdentity: Long = 0L
    private var nextExecutionId: Long = 0L
    private var activeExecutionId: Long = 0L
    private var activeJob: Job? = null
    private var availabilityRequestId: Long = 0L
    private var availabilityJob: Job? = null

    init {
        scope.launch {
            authState.collect { newState ->
                onAuthStateChanged(newState)
            }
        }
        refreshLocalPlaylistAvailability()
    }

    /**
     * Reconsulta a fonte local sem acessar coordinator, journal, backup ou rede.
     * Leituras substituídas por uma atualização mais recente não publicam resultado.
     */
    fun refreshLocalPlaylistAvailability() {
        val requestId: Long
        val previousJob: Job?
        synchronized(stateLock) {
            requestId = ++availabilityRequestId
            previousJob = availabilityJob
            availabilityJob = null
            _localPlaylistAvailability.value = LocalPlaylistAvailability.Checking
        }
        previousJob?.cancel()

        val job = scope.launch(start = CoroutineStart.LAZY) {
            val availability = try {
                val count = withContext(ioDispatcher) {
                    localPlaylists.getPlaylists().size
                }
                if (count == 0) LocalPlaylistAvailability.Empty
                else LocalPlaylistAvailability.Available(count)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                LocalPlaylistAvailability.Unavailable
            }

            synchronized(stateLock) {
                if (availabilityRequestId == requestId) {
                    _localPlaylistAvailability.value = availability
                    availabilityJob = null
                }
            }
        }
        synchronized(stateLock) {
            if (availabilityRequestId == requestId) availabilityJob = job
            else job.cancel()
        }
        job.start()
    }

    /**
     * Confirmação explícita do usuário para iniciar a migração.
     *
     * Aceita somente em [PlaylistMigrationUiState.Available], com sessão
     * autenticada válida, sem execução ativa e com pelo menos uma playlist
     * local. Retorna false quando a chamada é ignorada (nunca inicia sozinha).
     */
    fun confirmMigration(): Boolean = startInitialAction(allowResume = false)

    /**
     * Retomada explícita de uma migração disponível ou interrompida.
     *
     * Usa sempre `migrateIfNeeded()`, preservando a reconciliação de itens
     * `SENT` antes de qualquer novo POST.
     */
    fun resumeMigration(): Boolean = startInitialAction(allowResume = true)

    /**
     * Verifica novamente um item `AMBIGUOUS` da sessão/conta atuais.
     * Chama somente `reconcileAmbiguous(localId)` no coordinator.
     */
    fun reconcileAmbiguous(localId: String): Boolean =
        startAmbiguousAction(localId) {
            operations.reconcileAmbiguous(localId)
        }

    /**
     * Ignora um item `AMBIGUOUS` da sessão/conta atuais, mantendo a playlist
     * local intacta. Chama somente `skipAmbiguous(localId)` no coordinator;
     * nunca inicia POST diretamente.
     */
    fun skipAmbiguous(localId: String): Boolean =
        startAmbiguousAction(localId) {
            operations.skipAmbiguous(localId)
        }

    /**
     * Retorna a sessão atualmente observada somente enquanto a referência
     * ainda coincide com a fonte de autenticação. Usado por integrações que
     * precisam associar um efeito concluído à sessão que o produziu.
     */
    internal fun currentAuthenticatedSessionOrNull(): AuthUiState.LoggedIn? =
        synchronized(stateLock) {
            if (activeExecutionId != 0L) return@synchronized null

            val observed = observedAuth as? AuthUiState.LoggedIn
                ?: return@synchronized null
            observed.takeIf { authState.value === it }
        }

    private fun startInitialAction(allowResume: Boolean): Boolean {
        var executionId = 0L
        var sessionToken = 0L

        synchronized(stateLock) {
            if (currentLoggedInLocked() == null) return false

            val allowed = when (_state.value) {
                PlaylistMigrationUiState.Available -> true
                is PlaylistMigrationUiState.Interrupted -> allowResume
                else -> false
            }
            if (!allowed) return false

            executionId = ++nextExecutionId
            sessionToken = sessionIdentity
            activeExecutionId = executionId
            _state.value = PlaylistMigrationUiState.Preparing
        }

        launchOperation(executionId, sessionToken) {
            runInitialExecution(executionId, sessionToken)
        }
        return true
    }

    private fun startAmbiguousAction(
        localId: String,
        operation: suspend () -> PlaylistMigrationResult
    ): Boolean {
        if (localId.isBlank()) return false

        var executionId = 0L
        var sessionToken = 0L

        synchronized(stateLock) {
            if (currentLoggedInLocked() == null) return false
            val current = _state.value as? PlaylistMigrationUiState.AwaitingAmbiguity
                ?: return false
            if (current.ambiguousItems.none { it.localId == localId }) {
                return false
            }

            executionId = ++nextExecutionId
            sessionToken = sessionIdentity
            activeExecutionId = executionId
            _state.value = PlaylistMigrationUiState.InProgress
        }

        launchOperation(executionId, sessionToken) {
            val result = operation()
            if (!isExecutionCurrent(executionId, sessionToken)) {
                return@launchOperation
            }
            publishIfCurrent(executionId, sessionToken, mapMigrationResult(result))
        }
        return true
    }

    private suspend fun runInitialExecution(
        executionId: Long,
        sessionToken: Long
    ) {
        val hasLocalPlaylists = withContext(ioDispatcher) {
            localPlaylists.getPlaylists().isNotEmpty()
        }
        if (!isExecutionCurrent(executionId, sessionToken)) return

        if (!hasLocalPlaylists) {
            // Nunca cria run vazio: o coordinator nem é chamado.
            publishIfCurrent(
                executionId,
                sessionToken,
                PlaylistMigrationUiState.NothingToMigrate
            )
            return
        }

        if (!publishIfCurrent(
                executionId,
                sessionToken,
                PlaylistMigrationUiState.InProgress
            )
        ) {
            return
        }

        val result = operations.migrateIfNeeded()
        if (!isExecutionCurrent(executionId, sessionToken)) return
        publishIfCurrent(executionId, sessionToken, mapMigrationResult(result))
    }

    private fun launchOperation(
        executionId: Long,
        sessionToken: Long,
        block: suspend () -> Unit
    ) {
        val job = scope.launch {
            try {
                block()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                publishIfCurrent(
                    executionId,
                    sessionToken,
                    PlaylistMigrationUiState.Failed(
                        MigrationFailureReason.UNEXPECTED_FAILURE
                    )
                )
            } finally {
                clearActiveExecution(executionId)
            }
        }

        synchronized(stateLock) {
            if (activeExecutionId == executionId) {
                activeJob = job
            } else {
                // A identidade mudou antes de o job ser registrado:
                // cancela para não executar trabalho em sessão obsoleta.
                job.cancel()
            }
        }
    }

    private fun onAuthStateChanged(newState: AuthUiState) {
        var jobToCancel: Job? = null

        synchronized(stateLock) {
            // O primeiro valor coletado pode ser a própria referência já
            // observada na construção; transições reais geram novo objeto.
            if (newState === observedAuth) return

            observedAuth = newState
            sessionIdentity += 1L
            activeExecutionId = 0L
            jobToCancel = activeJob
            activeJob = null
            _state.value = initialPresentation(newState)
        }

        // Invalidação da identidade e publicação do novo estado já ocorreram
        // sob lock; o cancelamento acontece fora dele e o job antigo não
        // consegue mais publicar resultado.
        jobToCancel?.cancel()
    }

    private fun currentLoggedInLocked(): AuthUiState.LoggedIn? {
        if (activeExecutionId != 0L) return null

        val observed = observedAuth as? AuthUiState.LoggedIn ?: return null
        if (observed.user.id.isBlank()) return null

        // Referência, não igualdade de dados: logout + login do mesmo
        // usuário gera uma instância nova e invalida a identidade anterior.
        if (authState.value !== observed) return null

        return observed
    }

    private fun isExecutionCurrent(
        executionId: Long,
        sessionToken: Long
    ): Boolean = synchronized(stateLock) {
        isExecutionCurrentLocked(executionId, sessionToken)
    }

    private fun isExecutionCurrentLocked(
        executionId: Long,
        sessionToken: Long
    ): Boolean {
        if (activeExecutionId != executionId) return false
        if (sessionIdentity != sessionToken) return false

        val observed = observedAuth as? AuthUiState.LoggedIn ?: return false
        if (observed.user.id.isBlank()) return false
        return authState.value === observed
    }

    private fun publishIfCurrent(
        executionId: Long,
        sessionToken: Long,
        next: PlaylistMigrationUiState
    ): Boolean = synchronized(stateLock) {
        if (!isExecutionCurrentLocked(executionId, sessionToken)) {
            return@synchronized false
        }
        _state.value = next
        true
    }

    private fun clearActiveExecution(executionId: Long) {
        synchronized(stateLock) {
            if (activeExecutionId == executionId) {
                activeExecutionId = 0L
                activeJob = null
            }
        }
    }
}

private fun initialPresentation(authState: AuthUiState): PlaylistMigrationUiState =
    when (authState) {
        AuthUiState.Unknown -> PlaylistMigrationUiState.AwaitingAuthentication
        AuthUiState.LoggedOut -> PlaylistMigrationUiState.LoggedOut
        is AuthUiState.LoggedIn -> PlaylistMigrationUiState.Available
    }

private fun mapMigrationResult(
    result: PlaylistMigrationResult
): PlaylistMigrationUiState = when (result) {
    PlaylistMigrationResult.LoggedOut -> PlaylistMigrationUiState.LoggedOut
    PlaylistMigrationResult.AlreadyCompleted -> PlaylistMigrationUiState.Completed()
    PlaylistMigrationResult.AccountMismatch -> PlaylistMigrationUiState.AccountMismatch
    PlaylistMigrationResult.AlreadyRunning -> PlaylistMigrationUiState.InProgress
    PlaylistMigrationResult.StoreUnavailable ->
        PlaylistMigrationUiState.Blocked(MigrationBlockReason.PERSISTENCE_UNAVAILABLE)
    PlaylistMigrationResult.JournalCorrupted ->
        PlaylistMigrationUiState.Blocked(MigrationBlockReason.JOURNAL_CORRUPTED)
    PlaylistMigrationResult.InvalidState ->
        PlaylistMigrationUiState.Blocked(MigrationBlockReason.INVALID_STATE)
    PlaylistMigrationResult.SnapshotInvalid ->
        PlaylistMigrationUiState.Blocked(MigrationBlockReason.SNAPSHOT_INVALID)
    is PlaylistMigrationResult.BackupBlocked ->
        PlaylistMigrationUiState.Blocked(MigrationBlockReason.BACKUP_INVALID)
    is PlaylistMigrationResult.SnapshotReadBlocked ->
        PlaylistMigrationUiState.Blocked(MigrationBlockReason.BACKUP_INVALID)
    is PlaylistMigrationResult.InitialRemoteListFailed ->
        mapRemoteFailure(result.result, itemId = null)
    is PlaylistMigrationResult.RemoteListFailed ->
        mapRemoteFailure(result.result, itemId = null)
    is PlaylistMigrationResult.RemoteCreateFailed ->
        mapRemoteFailure(result.result, result.localId)
    is PlaylistMigrationResult.RemoteCreateRejected ->
        PlaylistMigrationUiState.Interrupted(
            reason = MigrationInterruptionReason.ITEM_REJECTED,
            itemId = result.localId
        )
    PlaylistMigrationResult.AccountChanged -> PlaylistMigrationUiState.SessionChanged
    PlaylistMigrationResult.PersistenceFailed ->
        PlaylistMigrationUiState.Blocked(MigrationBlockReason.PERSISTENCE_UNAVAILABLE)
    is PlaylistMigrationResult.Completed -> completedPresentation(result.run)
    is PlaylistMigrationResult.Incomplete -> incompletePresentation(result.run)
}

private fun mapRemoteFailure(
    result: MigrationRemotePlaylistResult<*>,
    itemId: String?
): PlaylistMigrationUiState = when (result) {
    is MigrationRemotePlaylistResult.Success<*> ->
        PlaylistMigrationUiState.Failed(
            MigrationFailureReason.UNEXPECTED_FAILURE,
            itemId
        )
    is MigrationRemotePlaylistResult.InvalidInput ->
        PlaylistMigrationUiState.Failed(
            MigrationFailureReason.INVALID_REQUEST,
            itemId
        )
    is MigrationRemotePlaylistResult.ValidationError ->
        PlaylistMigrationUiState.Failed(
            MigrationFailureReason.INVALID_REQUEST,
            itemId
        )
    is MigrationRemotePlaylistResult.Unauthorized ->
        PlaylistMigrationUiState.Failed(
            MigrationFailureReason.AUTH_REJECTED,
            itemId
        )
    is MigrationRemotePlaylistResult.Forbidden ->
        PlaylistMigrationUiState.Failed(
            MigrationFailureReason.AUTH_REJECTED,
            itemId
        )
    is MigrationRemotePlaylistResult.RateLimited ->
        PlaylistMigrationUiState.Interrupted(
            MigrationInterruptionReason.NETWORK_FAILURE,
            itemId = itemId
        )
    is MigrationRemotePlaylistResult.Timeout ->
        PlaylistMigrationUiState.Interrupted(
            MigrationInterruptionReason.NETWORK_FAILURE,
            itemId = itemId
        )
    is MigrationRemotePlaylistResult.ServerError ->
        PlaylistMigrationUiState.Interrupted(
            MigrationInterruptionReason.NETWORK_FAILURE,
            itemId = itemId
        )
    is MigrationRemotePlaylistResult.ConnectionFailure ->
        PlaylistMigrationUiState.Interrupted(
            MigrationInterruptionReason.NETWORK_FAILURE,
            itemId = itemId
        )
    is MigrationRemotePlaylistResult.InvalidResponse ->
        PlaylistMigrationUiState.Failed(
            MigrationFailureReason.INVALID_REMOTE_RESPONSE,
            itemId
        )
    is MigrationRemotePlaylistResult.AuthRejected ->
        PlaylistMigrationUiState.Failed(
            MigrationFailureReason.AUTH_REJECTED,
            itemId
        )
    is MigrationRemotePlaylistResult.HttpError ->
        PlaylistMigrationUiState.Failed(
            MigrationFailureReason.HTTP_ERROR,
            itemId
        )
    is MigrationRemotePlaylistResult.Ambiguous ->
        PlaylistMigrationUiState.Interrupted(
            MigrationInterruptionReason.UNCERTAIN_REMOTE_OUTCOME,
            itemId = itemId
        )
}

private fun completedPresentation(run: MigrationRun): PlaylistMigrationUiState {
    val summary = run.toPresentationSummary()
    return if (summary.rejectedCount > 0 || summary.skippedCount > 0) {
        PlaylistMigrationUiState.CompletedWithIssues(summary)
    } else {
        PlaylistMigrationUiState.Completed(summary)
    }
}

private fun incompletePresentation(run: MigrationRun): PlaylistMigrationUiState {
    val summary = run.toPresentationSummary()
    return when {
        summary.ambiguousCount > 0 -> PlaylistMigrationUiState.AwaitingAmbiguity(summary)
        run.items.any {
            it.status == MigrationItemStatus.DONE &&
                it.lastError == PlaylistMigrationValidator.COVER_MIRROR_FAILED
        } -> PlaylistMigrationUiState.Interrupted(
            reason = MigrationInterruptionReason.COVER_MIRROR_FAILED,
            summary = summary
        )
        else -> PlaylistMigrationUiState.Interrupted(
            reason = MigrationInterruptionReason.INCOMPLETE,
            summary = summary
        )
    }
}

private fun MigrationRun.toPresentationSummary(): MigrationRunSummary {
    val summaries = items.map { item ->
        MigrationItemSummary(
            localId = item.localId,
            name = item.name,
            outcome = when (item.status) {
                MigrationItemStatus.PENDING -> MigrationPlaylistOutcome.PENDING
                MigrationItemStatus.SENT -> MigrationPlaylistOutcome.SENT
                MigrationItemStatus.DONE -> MigrationPlaylistOutcome.MIGRATED
                MigrationItemStatus.FAILED -> MigrationPlaylistOutcome.REJECTED
                MigrationItemStatus.SKIPPED -> MigrationPlaylistOutcome.SKIPPED
                MigrationItemStatus.AMBIGUOUS -> MigrationPlaylistOutcome.AMBIGUOUS
            }
        )
    }

    return MigrationRunSummary(
        totalCount = summaries.size,
        pendingCount = summaries.count {
            it.outcome == MigrationPlaylistOutcome.PENDING ||
                it.outcome == MigrationPlaylistOutcome.SENT
        },
        migratedCount = summaries.count {
            it.outcome == MigrationPlaylistOutcome.MIGRATED
        },
        rejectedCount = summaries.count {
            it.outcome == MigrationPlaylistOutcome.REJECTED
        },
        skippedCount = summaries.count {
            it.outcome == MigrationPlaylistOutcome.SKIPPED
        },
        ambiguousCount = summaries.count {
            it.outcome == MigrationPlaylistOutcome.AMBIGUOUS
        },
        items = summaries
    )
}
