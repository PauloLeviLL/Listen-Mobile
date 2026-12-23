package com.paulolevill.listen.mobile.data.playlist

/**
 * Estado de apresentação da migração de playlists (Etapa D.2).
 *
 * O contrato carrega somente informações necessárias à interface:
 * identificadores locais, nomes, quantidades, status e motivos de bloqueio.
 * Nunca carrega token, `AuthSessionSnapshot`, `MigrationAuthContext`,
 * headers HTTP, mensagens técnicas brutas ou stack traces.
 *
 * Regras de ação derivadas do estado:
 * - [Available]: aceita confirmação explícita (`confirmMigration`) e
 *   retomada explícita (`resumeMigration`).
 * - [Interrupted]: aceita apenas retomada explícita (`resumeMigration`).
 * - [AwaitingAmbiguity]: aceita apenas `reconcileAmbiguous`/`skipAmbiguous`
 *   para um dos itens ambíguos listados.
 * - [NothingToMigrate], [Preparing], [InProgress], [Completed],
 *   [CompletedWithIssues], [Failed], [Blocked], [AccountMismatch] e
 *   [SessionChanged] não expõem ação de retry.
 * - [LoggedOut] e [AwaitingAuthentication] não aceitam ação de migração.
 */
sealed interface PlaylistMigrationUiState {

    /** Sessão ainda não resolvida (startup/restauração em andamento). */
    data object AwaitingAuthentication : PlaylistMigrationUiState

    /** Não há conta autenticada. */
    data object LoggedOut : PlaylistMigrationUiState

    /** Conta autenticada; a migração aguarda confirmação explícita. */
    data object Available : PlaylistMigrationUiState

    /**
     * Não existem playlists locais para migrar. Nenhum run vazio é criado;
     * uma nova transição de autenticação volta a avaliar a conta.
     */
    data object NothingToMigrate : PlaylistMigrationUiState

    /**
     * Confirmação recebida; verificação local/liberação da operação em
     * andamento, antes de chamar o coordinator.
     */
    data object Preparing : PlaylistMigrationUiState

    /** Execução ativa no coordinator (ou coordenação já em andamento). */
    data object InProgress : PlaylistMigrationUiState

    /**
     * Migração concluída sem itens rejeitados/ignorados.
     *
     * [summary] é nulo apenas quando o coordinator informa
     * `AlreadyCompleted` (resultado que não carrega o run persistido).
     */
    data class Completed(
        val summary: MigrationRunSummary? = null
    ) : PlaylistMigrationUiState

    /**
     * Run concluído com ao menos um item [MigrationPlaylistOutcome.REJECTED]
     * ou [MigrationPlaylistOutcome.SKIPPED]. Ambos são terminais e não
     * recebem retry.
     */
    data class CompletedWithIssues(
        val summary: MigrationRunSummary
    ) : PlaylistMigrationUiState

    /**
     * Migração interrompida de forma retomável por ação explícita.
     * Nunca há retry automático; a retomada usa `migrateIfNeeded()` e
     * preserva a reconciliação de `SENT` antes de qualquer novo POST.
     *
     * [itemId] identifica o item envolvido quando o resultado do
     * coordinator o informa; [summary] está presente quando o resultado
     * carrega o run persistido.
     */
    data class Interrupted(
        val reason: MigrationInterruptionReason,
        val itemId: String? = null,
        val summary: MigrationRunSummary? = null
    ) : PlaylistMigrationUiState

    /**
     * Falha não recuperável no fluxo remoto/protocolo (sem ação de retry).
     * Uma nova transição de autenticação reavalia a sessão.
     */
    data class Failed(
        val reason: MigrationFailureReason,
        val itemId: String? = null
    ) : PlaylistMigrationUiState

    /**
     * Há itens `AMBIGUOUS` que exigem decisão explícita do usuário:
     * reconciliar novamente ou ignorar (`skipAmbiguous`), mantendo a
     * playlist local intacta. A lista de itens ambíguos é derivada de
     * [summary].
     */
    data class AwaitingAmbiguity(
        val summary: MigrationRunSummary
    ) : PlaylistMigrationUiState {

        val ambiguousItems: List<MigrationItemSummary>
            get() = summary.items.filter {
                it.outcome == MigrationPlaylistOutcome.AMBIGUOUS
            }
    }

    /**
     * Bloqueio de integridade/persistência. Não oferece reparo, exclusão
     * nem retry automático; os artefatos são preservados.
     */
    data class Blocked(
        val reason: MigrationBlockReason
    ) : PlaylistMigrationUiState

    /** O journal pertence a outra conta; não migra para a conta atual. */
    data object AccountMismatch : PlaylistMigrationUiState

    /** A sessão/conta foi alterada durante a execução. */
    data object SessionChanged : PlaylistMigrationUiState
}

/** Disponibilidade local consultada sem iniciar o fluxo de migração. */
sealed interface LocalPlaylistAvailability {
    /** A consulta inicial ou uma atualização ainda está em andamento. */
    data object Checking : LocalPlaylistAvailability

    /** A consulta falhou; a quantidade não é conhecida. */
    data object Unavailable : LocalPlaylistAvailability

    /** A fonte local não contém playlists. */
    data object Empty : LocalPlaylistAvailability

    /** Quantidade de playlists locais, sempre maior que zero. */
    data class Available(val count: Int) : LocalPlaylistAvailability {
        init {
            require(count > 0)
        }
    }
}

/** Status de apresentação de um item do run de migração. */
enum class MigrationPlaylistOutcome {
    PENDING,
    SENT,
    MIGRATED,
    REJECTED,
    SKIPPED,
    AMBIGUOUS
}

/** Resumo seguro de um item do run (sem campos internos de autorização). */
data class MigrationItemSummary(
    val localId: String,
    val name: String,
    val outcome: MigrationPlaylistOutcome
)

/** Resumo seguro do run persistido para apresentação. */
data class MigrationRunSummary(
    val totalCount: Int,
    val pendingCount: Int,
    val migratedCount: Int,
    val rejectedCount: Int,
    val skippedCount: Int,
    val ambiguousCount: Int,
    val items: List<MigrationItemSummary>
)

/** Motivos recuperáveis/retomáveis de interrupção. */
enum class MigrationInterruptionReason {
    /** Falha transitória de rede/timeout/5xx/429; retomada explícita. */
    NETWORK_FAILURE,

    /**
     * Resultado incerto de escrita. O item permanece `SENT` persistido e
     * a retomada reconcilia via leitura antes de qualquer novo POST.
     */
    UNCERTAIN_REMOTE_OUTCOME,

    /** Incompleto por falha ao espelhar capa em item já criado. */
    COVER_MIRROR_FAILED,

    /**
     * Item rejeitado definitivamente (`FAILED`). O item não é reenviado;
     * a retomada continua apenas os itens ainda pendentes.
     */
    ITEM_REJECTED,

    /** Outro estado incompleto recuperável informado pelo coordinator. */
    INCOMPLETE
}

/** Motivos de falha não recuperável no fluxo remoto/protocolo. */
enum class MigrationFailureReason {
    AUTH_REJECTED,
    INVALID_REQUEST,
    INVALID_REMOTE_RESPONSE,
    HTTP_ERROR,
    UNEXPECTED_FAILURE
}

/** Motivos de bloqueio de integridade/persistência (sem retry). */
enum class MigrationBlockReason {
    JOURNAL_CORRUPTED,
    BACKUP_INVALID,
    SNAPSHOT_INVALID,
    PERSISTENCE_UNAVAILABLE,
    INVALID_STATE
}
