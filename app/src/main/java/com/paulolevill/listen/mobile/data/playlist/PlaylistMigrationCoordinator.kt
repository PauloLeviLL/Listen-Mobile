package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.auth.AuthUiState
import com.paulolevill.listen.mobile.data.remote.ApiResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Coordena a migração inicial das playlists locais para a primeira conta
 * autenticada no dispositivo (C4, Fase 3).
 *
 * - O conteúdo migrado vem exclusivamente do snapshot validado por
 *   [PlaylistMigrationBackup.readVerifiedBackup]; o coordinator não lê o
 *   armazenamento local nem reconstrói playlists.
 * - O primeiro `userId` que inicia o run fica persistido em
 *   [MigrationRun.targetUserId]; nenhuma outra conta pode assumir o run.
 * - Cada item é persistido como [MigrationItemStatus.SENT] antes do POST.
 *   Falha de persistência interrompe a operação sem POST e sem recriar o
 *   store.
 * - Todo `SENT` é reconciliado contra a lista remota antes de qualquer
 *   novo POST; zero ou múltiplos candidatos viram `AMBIGUOUS`.
 * - Falha ao copiar capa não repete o POST: o item permanece `DONE` com
 *   `remoteId` e o run continua `IN_PROGRESS` para retry da capa.
 * - Operações síncronas de store/backup/capa rodam em [ioDispatcher],
 *   nunca na main thread. [CancellationException] nunca é convertida em
 *   resultado de erro.
 */
class PlaylistMigrationCoordinator(
    private val store: PlaylistMigrationStore,
    private val backup: PlaylistMigrationBackup,
    private val remoteSource: RemotePlaylistSource,
    private val coverStore: PlaylistCoverStore,
    private val authState: StateFlow<AuthUiState>,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val nowMillis: () -> Long = { System.currentTimeMillis() }
) {

    private val mutex = Mutex()

    /**
     * Executa a migração se a conta atual for elegível.
     *
     * Ordem: elegibilidade → leitura do journal → backup validado →
     * snapshot remoto inicial (quando o run é novo) → persistência do run
     * inicial → reconciliação de `SENT` → `SENT` + POST por item pendente →
     * capas → conclusão.
     */
    suspend fun migrateIfNeeded(): PlaylistMigrationResult {
        val userId = currentUserId() ?: return PlaylistMigrationResult.LoggedOut
        if (!mutex.tryLock()) return PlaylistMigrationResult.AlreadyRunning

        try {
            val existingRun = when (val loaded = loadRun()) {
                MigrationLoadResult.Unavailable -> return PlaylistMigrationResult.StoreUnavailable
                MigrationLoadResult.Corrupted -> return PlaylistMigrationResult.JournalCorrupted
                MigrationLoadResult.NotFound -> null
                is MigrationLoadResult.Found -> {
                    val run = loaded.run
                    if (run.targetUserId != userId) {
                        return PlaylistMigrationResult.AccountMismatch
                    }
                    if (run.status == MigrationRunStatus.COMPLETED) {
                        return PlaylistMigrationResult.AlreadyCompleted
                    }
                    if (run.preMigrationSnapshot == null &&
                        run.items.any { it.status != MigrationItemStatus.PENDING }
                    ) {
                        return PlaylistMigrationResult.InvalidState
                    }
                    run
                }
            }

            if (!isCurrentAccount(userId)) return PlaylistMigrationResult.AccountChanged

            val ensure = withContext(ioDispatcher) { backup.ensureBackup() }
            if (ensure != MigrationBackupResult.Created &&
                ensure != MigrationBackupResult.Reused
            ) {
                return PlaylistMigrationResult.BackupBlocked(ensure)
            }
            if (!isCurrentAccount(userId)) return PlaylistMigrationResult.AccountChanged

            val verified = when (val read = withContext(ioDispatcher) {
                backup.readVerifiedBackup()
            }) {
                is MigrationBackupReadResult.Verified -> read.snapshot
                else -> return PlaylistMigrationResult.SnapshotReadBlocked(read)
            }

            // Somente depois de Verified o JSON é interpretado.
            val localPlaylists = decodeLocalPlaylists(verified.json)
                ?: return PlaylistMigrationResult.SnapshotInvalid
            if (!isCurrentAccount(userId)) return PlaylistMigrationResult.AccountChanged

            val run = if (existingRun == null || existingRun.preMigrationSnapshot == null) {
                // Captura e persistência do snapshot inicial acontecem antes
                // de qualquer `SENT`/POST. Em um run existente, isso só é
                // seguro quando nenhum item saiu de `PENDING`.
                val initialResult = fetchRemotePlaylists()
                if (!isCurrentAccount(userId)) return PlaylistMigrationResult.AccountChanged
                val initialRemote = when (initialResult) {
                    is ApiResult.Success -> initialResult.data
                    else -> return PlaylistMigrationResult.InitialRemoteListFailed(initialResult)
                }
                val snapshot = initialRemote.map {
                    RemotePlaylistSnapshot(
                        id = it.id,
                        name = it.name,
                        trackCount = it.trackCount
                    )
                }
                val now = nowMillis()
                val prepared = if (existingRun == null) {
                    MigrationRun(
                        targetUserId = userId,
                        status = MigrationRunStatus.IN_PROGRESS,
                        startedAtUtc = now,
                        updatedAtUtc = now,
                        preMigrationSnapshot = snapshot,
                        items = localPlaylists.map {
                            MigrationItem(
                                localId = it.id,
                                name = it.name,
                                coverId = it.coverId,
                                isPublic = it.isPublic,
                                status = MigrationItemStatus.PENDING
                            )
                        }
                    )
                } else {
                    existingRun.copy(
                        preMigrationSnapshot = snapshot,
                        updatedAtUtc = now
                    )
                }
                if (!saveRun(prepared)) return PlaylistMigrationResult.PersistenceFailed
                prepared
            } else {
                existingRun
            }

            return processRun(userId, run)
        } finally {
            mutex.unlock()
        }
    }

    /**
     * Nova reconciliação de um item [MigrationItemStatus.AMBIGUOUS].
     * Nunca executa POST: apenas consulta a lista remota e usa os mesmos
     * critérios de reconciliação (snapshot inicial excluído, nome igual,
     * `trackCount == 0`, IDs não usados). Sem candidato único, permanece
     * `AMBIGUOUS`.
     */
    suspend fun reconcileAmbiguous(localId: String): PlaylistMigrationResult {
        val userId = currentUserId() ?: return PlaylistMigrationResult.LoggedOut
        if (!mutex.tryLock()) return PlaylistMigrationResult.AlreadyRunning

        try {
            val loaded = loadRun()
            if (loaded is MigrationLoadResult.Unavailable) {
                return PlaylistMigrationResult.StoreUnavailable
            }
            if (loaded is MigrationLoadResult.Corrupted) {
                return PlaylistMigrationResult.JournalCorrupted
            }
            if (loaded !is MigrationLoadResult.Found) {
                return PlaylistMigrationResult.InvalidState
            }

            val run = loaded.run
            if (run.targetUserId != userId) return PlaylistMigrationResult.AccountMismatch
            if (run.status == MigrationRunStatus.COMPLETED) {
                return PlaylistMigrationResult.AlreadyCompleted
            }
            if (run.preMigrationSnapshot == null) {
                return PlaylistMigrationResult.InvalidState
            }
            val item = run.items.firstOrNull { it.localId == localId }
                ?.takeIf { it.status == MigrationItemStatus.AMBIGUOUS }
                ?: return PlaylistMigrationResult.InvalidState

            if (!isCurrentAccount(userId)) return PlaylistMigrationResult.AccountChanged
            val remoteResult = fetchRemotePlaylists()
            if (!isCurrentAccount(userId)) return PlaylistMigrationResult.AccountChanged
            val remote = when (remoteResult) {
                is ApiResult.Success -> remoteResult.data
                else -> return PlaylistMigrationResult.RemoteListFailed(remoteResult)
            }

            val reconciled = reconcileItem(item, run, remote)
            if (reconciled.status != MigrationItemStatus.DONE) {
                return PlaylistMigrationResult.Incomplete(run)
            }

            val updated = run
                .replaceItem(reconciled)
                .copy(updatedAtUtc = nowMillis())
            if (!saveRun(updated)) return PlaylistMigrationResult.PersistenceFailed

            return finishRun(
                userId = userId,
                initialRun = updated,
                coverFailed = false,
                coverAttempted = emptySet()
            )
        } finally {
            mutex.unlock()
        }
    }

    /**
     * Persiste [MigrationItemStatus.SKIPPED] para um item `AMBIGUOUS`,
     * mantendo a playlist local intacta. Não faz POST nem consulta remota.
     */
    suspend fun skipAmbiguous(localId: String): PlaylistMigrationResult {
        val userId = currentUserId() ?: return PlaylistMigrationResult.LoggedOut
        if (!mutex.tryLock()) return PlaylistMigrationResult.AlreadyRunning

        try {
            val loaded = loadRun()
            if (loaded is MigrationLoadResult.Unavailable) {
                return PlaylistMigrationResult.StoreUnavailable
            }
            if (loaded is MigrationLoadResult.Corrupted) {
                return PlaylistMigrationResult.JournalCorrupted
            }
            if (loaded !is MigrationLoadResult.Found) {
                return PlaylistMigrationResult.InvalidState
            }

            val run = loaded.run
            if (run.targetUserId != userId) return PlaylistMigrationResult.AccountMismatch
            if (run.status == MigrationRunStatus.COMPLETED) {
                return PlaylistMigrationResult.AlreadyCompleted
            }
            val item = run.items.firstOrNull { it.localId == localId }
                ?.takeIf { it.status == MigrationItemStatus.AMBIGUOUS }
                ?: return PlaylistMigrationResult.InvalidState

            if (!isCurrentAccount(userId)) return PlaylistMigrationResult.AccountChanged
            val skipped = item.copy(
                status = MigrationItemStatus.SKIPPED,
                remoteId = null,
                lastError = null
            )
            val updated = run
                .replaceItem(skipped)
                .copy(updatedAtUtc = nowMillis())
            if (!saveRun(updated)) return PlaylistMigrationResult.PersistenceFailed

            return finishRun(
                userId = userId,
                initialRun = updated,
                coverFailed = false,
                coverAttempted = emptySet()
            )
        } finally {
            mutex.unlock()
        }
    }

    private suspend fun processRun(
        userId: String,
        initialRun: MigrationRun
    ): PlaylistMigrationResult {
        var run = initialRun
        val coverAttempted = mutableSetOf<String>()
        var coverFailed = false

        if (!isCurrentAccount(userId)) return PlaylistMigrationResult.AccountChanged

        // Todo SENT é reconciliado antes de qualquer novo POST.
        val sentItems = run.items.filter { it.status == MigrationItemStatus.SENT }
        if (sentItems.isNotEmpty()) {
            val remoteResult = fetchRemotePlaylists()
            if (!isCurrentAccount(userId)) return PlaylistMigrationResult.AccountChanged
            val remote = when (remoteResult) {
                is ApiResult.Success -> remoteResult.data
                else -> return PlaylistMigrationResult.RemoteListFailed(remoteResult)
            }

            for (item in sentItems) {
                if (!isCurrentAccount(userId)) return PlaylistMigrationResult.AccountChanged
                val reconciled = reconcileItem(item, run, remote)
                run = run
                    .replaceItem(reconciled)
                    .copy(updatedAtUtc = nowMillis())
                if (!saveRun(run)) return PlaylistMigrationResult.PersistenceFailed

                if (reconciled.status == MigrationItemStatus.DONE) {
                    coverAttempted += reconciled.localId
                    when (val outcome = mirrorItemCover(userId, run, reconciled)) {
                        CoverMirrorOutcome.AccountChanged ->
                            return PlaylistMigrationResult.AccountChanged
                        CoverMirrorOutcome.InvalidState ->
                            return PlaylistMigrationResult.InvalidState
                        CoverMirrorOutcome.PersistenceFailed ->
                            return PlaylistMigrationResult.PersistenceFailed
                        is CoverMirrorOutcome.Applied -> {
                            run = outcome.run
                            if (outcome.failed) coverFailed = true
                        }
                    }
                }
            }
        }

        // AMBIGUOUS aguarda decisão explícita: nenhum POST novo.
        if (run.items.none { it.status == MigrationItemStatus.AMBIGUOUS }) {
            while (true) {
                val pending = run.items.firstOrNull {
                    it.status == MigrationItemStatus.PENDING
                } ?: break

                if (!isCurrentAccount(userId)) {
                    return PlaylistMigrationResult.AccountChanged
                }

                val sent = pending.copy(
                    status = MigrationItemStatus.SENT,
                    remoteId = null,
                    lastError = null
                )
                run = run
                    .replaceItem(sent)
                    .copy(updatedAtUtc = nowMillis())
                if (!saveRun(run)) return PlaylistMigrationResult.PersistenceFailed

                if (!isCurrentAccount(userId)) {
                    return PlaylistMigrationResult.AccountChanged
                }

                val result = createRemotePlaylist(sent.name)
                if (!isCurrentAccount(userId)) {
                    return PlaylistMigrationResult.AccountChanged
                }

                when (result) {
                    is ApiResult.Success -> {
                        val remoteId = result.data.id
                        if (remoteId.isBlank()) {
                            return PlaylistMigrationResult.RemoteCreateFailed(
                                sent.localId,
                                result
                            )
                        }
                        val done = sent.copy(
                            status = MigrationItemStatus.DONE,
                            remoteId = remoteId,
                            lastError = null
                        )
                        run = run
                            .replaceItem(done)
                            .copy(updatedAtUtc = nowMillis())
                        if (!saveRun(run)) return PlaylistMigrationResult.PersistenceFailed

                        coverAttempted += done.localId
                        when (val outcome = mirrorItemCover(userId, run, done)) {
                            CoverMirrorOutcome.AccountChanged ->
                                return PlaylistMigrationResult.AccountChanged
                            CoverMirrorOutcome.InvalidState ->
                                return PlaylistMigrationResult.InvalidState
                            CoverMirrorOutcome.PersistenceFailed ->
                                return PlaylistMigrationResult.PersistenceFailed
                            is CoverMirrorOutcome.Applied -> {
                                run = outcome.run
                                if (outcome.failed) coverFailed = true
                            }
                        }
                    }

                    else -> return PlaylistMigrationResult.RemoteCreateFailed(
                        sent.localId,
                        result
                    )
                }
            }
        }

        return finishRun(userId, run, coverFailed, coverAttempted)
    }

    private suspend fun finishRun(
        userId: String,
        initialRun: MigrationRun,
        coverFailed: Boolean,
        coverAttempted: Set<String>
    ): PlaylistMigrationResult {
        var run = initialRun
        var failedCover = coverFailed
        val attempted = coverAttempted.toMutableSet()

        if (!isCurrentAccount(userId)) return PlaylistMigrationResult.AccountChanged

        val coverItems = run.items.filter {
            it.status == MigrationItemStatus.DONE && it.localId !in attempted
        }
        for (snapshotItem in coverItems) {
            attempted += snapshotItem.localId
            if (!isCurrentAccount(userId)) {
                return PlaylistMigrationResult.AccountChanged
            }
            val item = run.items.firstOrNull { it.localId == snapshotItem.localId }
                ?: continue
            when (val outcome = mirrorItemCover(userId, run, item)) {
                CoverMirrorOutcome.AccountChanged ->
                    return PlaylistMigrationResult.AccountChanged
                CoverMirrorOutcome.InvalidState ->
                    return PlaylistMigrationResult.InvalidState
                CoverMirrorOutcome.PersistenceFailed ->
                    return PlaylistMigrationResult.PersistenceFailed
                is CoverMirrorOutcome.Applied -> {
                    run = outcome.run
                    if (outcome.failed) failedCover = true
                }
            }
        }

        val allResolved = run.items.all {
            it.status == MigrationItemStatus.DONE ||
                it.status == MigrationItemStatus.FAILED ||
                it.status == MigrationItemStatus.SKIPPED
        }
        if (allResolved && !failedCover) {
            if (!isCurrentAccount(userId)) {
                return PlaylistMigrationResult.AccountChanged
            }
            run = run.copy(
                status = MigrationRunStatus.COMPLETED,
                updatedAtUtc = nowMillis()
            )
            if (!saveRun(run)) return PlaylistMigrationResult.PersistenceFailed
            return PlaylistMigrationResult.Completed(run)
        }

        return PlaylistMigrationResult.Incomplete(run)
    }

    private fun reconcileItem(
        item: MigrationItem,
        run: MigrationRun,
        remotePlaylists: List<Playlist>
    ): MigrationItem {
        val initialIds = run.preMigrationSnapshot
            .orEmpty()
            .mapTo(mutableSetOf()) { it.id }
        val usedRemoteIds = run.items
            .filter { it.localId != item.localId }
            .mapNotNullTo(mutableSetOf()) { it.remoteId }

        val candidates = remotePlaylists.filter { candidate ->
            candidate.id.isNotBlank() &&
                candidate.id !in initialIds &&
                candidate.id !in usedRemoteIds &&
                candidate.name.trim() == item.name.trim() &&
                candidate.trackCount == 0
        }

        return if (candidates.size == 1) {
            item.copy(
                status = MigrationItemStatus.DONE,
                remoteId = candidates.single().id,
                lastError = null
            )
        } else {
            item.copy(
                status = MigrationItemStatus.AMBIGUOUS,
                remoteId = null,
                lastError = null
            )
        }
    }

    private suspend fun mirrorItemCover(
        userId: String,
        run: MigrationRun,
        item: MigrationItem
    ): CoverMirrorOutcome {
        if (!isCurrentAccount(userId)) return CoverMirrorOutcome.AccountChanged
        val remoteId = item.remoteId ?: return CoverMirrorOutcome.InvalidState

        val coverError = mirrorCover(userId, remoteId, item.coverId)
        val updatedItem = if (coverError == null) {
            if (item.lastError == COVER_MIRROR_FAILED) {
                item.copy(lastError = null)
            } else {
                item
            }
        } else {
            item.copy(lastError = COVER_MIRROR_FAILED)
        }
        if (updatedItem == item) {
            return CoverMirrorOutcome.Applied(run, failed = coverError != null)
        }

        if (!isCurrentAccount(userId)) return CoverMirrorOutcome.AccountChanged
        val updatedRun = run
            .replaceItem(updatedItem)
            .copy(updatedAtUtc = nowMillis())
        if (!saveRun(updatedRun)) return CoverMirrorOutcome.PersistenceFailed
        return CoverMirrorOutcome.Applied(updatedRun, failed = coverError != null)
    }

    /**
     * Copia o `coverId` para o namespace `userId + remoteId`.
     * Retorna null em sucesso ou a descrição da falha; cancelamento
     * sempre propaga.
     */
    private suspend fun mirrorCover(
        userId: String,
        remoteId: String,
        coverId: String?
    ): String? {
        if (coverId.isNullOrBlank()) return null

        return withContext(ioDispatcher) {
            try {
                if (coverStore.getCoverId(userId, remoteId) == coverId) {
                    return@withContext null
                }
                coverStore.setCoverId(userId, remoteId, coverId)
                null
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: RuntimeException) {
                COVER_MIRROR_FAILED
            }
        }
    }

    private suspend fun loadRun(): MigrationLoadResult =
        withContext(ioDispatcher) { store.loadRun() }

    private suspend fun saveRun(run: MigrationRun): Boolean =
        withContext(ioDispatcher) {
            store.saveRun(run) == MigrationSaveResult.Saved
        }

    private suspend fun fetchRemotePlaylists(): ApiResult<List<Playlist>> =
        withContext(ioDispatcher) { remoteSource.getPlaylists() }

    private suspend fun createRemotePlaylist(name: String): ApiResult<Playlist> =
        withContext(ioDispatcher) { remoteSource.createPlaylist(name) }

    private fun currentUserId(): String? =
        (authState.value as? AuthUiState.LoggedIn)
            ?.user
            ?.id
            ?.takeIf { it.isNotBlank() }

    private fun isCurrentAccount(userId: String): Boolean =
        currentUserId() == userId

    private fun MigrationRun.replaceItem(updated: MigrationItem): MigrationRun =
        copy(items = items.map {
            if (it.localId == updated.localId) updated else it
        })

    private fun decodeLocalPlaylists(json: String): List<LocalMigrationPlaylist>? =
        try {
            val decoded = migrationSnapshotJson.decodeFromString<
                List<LocalMigrationPlaylist>
            >(json)
            val normalized = decoded.map {
                it.copy(
                    coverId = it.coverId?.takeIf { id ->
                        id.isNotBlank() && id != "null"
                    }
                )
            }
            val ids = normalized.map { it.id }
            if (ids.any { it.isBlank() } || ids.distinct().size != ids.size) {
                null
            } else {
                normalized
            }
        } catch (_: SerializationException) {
            null
        }

    private sealed interface CoverMirrorOutcome {
        data class Applied(
            val run: MigrationRun,
            val failed: Boolean
        ) : CoverMirrorOutcome

        data object PersistenceFailed : CoverMirrorOutcome

        data object InvalidState : CoverMirrorOutcome

        data object AccountChanged : CoverMirrorOutcome
    }

    private companion object {
        val migrationSnapshotJson = Json { ignoreUnknownKeys = true }
        const val COVER_MIRROR_FAILED = "cover_mirror_failed"
    }
}

@Serializable
private data class LocalMigrationPlaylist(
    val id: String,
    val name: String,
    val coverId: String? = null,
    val isPublic: Boolean = true
)

/**
 * Resultado explícito das operações do [PlaylistMigrationCoordinator].
 * Apenas [Completed] encerra o run; [Incomplete] preserva um run
 * `IN_PROGRESS` recuperável (ex.: item `AMBIGUOUS` ou capa pendente).
 */
sealed interface PlaylistMigrationResult {

    /** Não há conta autenticada. */
    data object LoggedOut : PlaylistMigrationResult

    /** O run já está concluído e não é repetido. */
    data object AlreadyCompleted : PlaylistMigrationResult

    /** O journal pertence a outra conta; os dados locais não são assumidos. */
    data object AccountMismatch : PlaylistMigrationResult

    /** Já existe uma execução em andamento nesta instância. */
    data object AlreadyRunning : PlaylistMigrationResult

    /** A instância do store está indisponível após falha de persistência. */
    data object StoreUnavailable : PlaylistMigrationResult

    /** O journal persistido está corrompido. */
    data object JournalCorrupted : PlaylistMigrationResult

    /** Estado do run ou item incompatível com a operação solicitada. */
    data object InvalidState : PlaylistMigrationResult

    /** O snapshot validado não pôde ser interpretado como JSON esperado. */
    data object SnapshotInvalid : PlaylistMigrationResult

    /** Falha ao garantir/verificar o backup antes de qualquer POST. */
    data class BackupBlocked(
        val result: MigrationBackupResult
    ) : PlaylistMigrationResult

    /** Falha ao recuperar o snapshot verificado. */
    data class SnapshotReadBlocked(
        val result: MigrationBackupReadResult
    ) : PlaylistMigrationResult

    /** Não foi possível capturar a lista remota inicial. */
    data class InitialRemoteListFailed(
        val result: ApiResult<*>
    ) : PlaylistMigrationResult

    /** Não foi possível buscar a lista remota para reconciliação. */
    data class RemoteListFailed(
        val result: ApiResult<*>
    ) : PlaylistMigrationResult

    /**
     * POST não confirmado. O item permanece `SENT` persistido e será
     * reconciliado antes de qualquer nova tentativa.
     */
    data class RemoteCreateFailed(
        val localId: String,
        val result: ApiResult<*>
    ) : PlaylistMigrationResult

    /** A conta mudou/deslogou durante a operação; execução interrompida. */
    data object AccountChanged : PlaylistMigrationResult

    /** Uma persistência necessária falhou; migração interrompida. */
    data object PersistenceFailed : PlaylistMigrationResult

    /** Todos os itens resolvidos, capas espelhadas e run concluído. */
    data class Completed(
        val run: MigrationRun
    ) : PlaylistMigrationResult

    /**
     * Run permanece `IN_PROGRESS` recuperável (ex.: `AMBIGUOUS` aguardando
     * decisão ou cópia de capa pendente). Nenhum POST cego foi feito.
     */
    data class Incomplete(
        val run: MigrationRun
    ) : PlaylistMigrationResult
}
