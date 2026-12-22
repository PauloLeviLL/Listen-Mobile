package com.paulolevill.listen.mobile.data.playlist

import kotlinx.serialization.Serializable

/**
 * Store de progresso da migração de playlists locais (Fase C4).
 *
 * A migração envia as playlists locais existentes para a primeira conta
 * autenticada no dispositivo, uma única vez. Este store persiste o estado
 * completo do run (conta alvo, snapshot pré-migração, progresso item a
 * item e o mapeamento `localId → remoteId`), funcionando como journal de
 * recuperação: quem coordena a migração grava a cada transição
 * (write-ahead), de modo que um encerramento inesperado do aplicativo não
 * perde o fato de que uma playlist já foi enviada.
 *
 * Durabilidade da escrita: [saveRun] só reporta [MigrationSaveResult.Saved]
 * quando a gravação em disco foi confirmada (commit). Uma intenção `SENT`
 * nunca deve ser considerada persistida sem isso — antes de qualquer
 * operação remota futura, o chamador precisa de [MigrationSaveResult.Saved].
 *
 * Leitura e escrita nunca confundem estados: ausência
 * ([MigrationLoadResult.NotFound]), conteúdo válido
 * ([MigrationLoadResult.Found]), conteúdo ilegível
 * ([MigrationLoadResult.Corrupted]) e store indisponível após falha de
 * gravação ([MigrationLoadResult.Unavailable]) são resultados distintos.
 * A leitura nunca apaga o armazenamento, a corrupção nunca é tratada como
 * ausência e a decisão de recuperação pertence a uma etapa posterior.
 *
 * Não há API de atualização parcial: o run é substituído inteiro, o que
 * mantém a consistência entre o estado geral e os itens individuais sem
 * coordenar várias chaves. O acesso é sempre de uma única sessão de
 * migração por vez (guards de conta do coordinator), então não há
 * concorrência entre gravadores.
 */
interface PlaylistMigrationStore {

    /**
     * Recupera o estado completo da migração.
     *
     * - [MigrationLoadResult.NotFound]: não existe registro de migração.
     * - [MigrationLoadResult.Found]: registro válido recuperado.
     * - [MigrationLoadResult.Corrupted]: existe conteúdo persistido, mas
     *   não foi possível desserializá-lo; o conteúdo é preservado.
     * - [MigrationLoadResult.Unavailable]: uma gravação anterior nesta
     *   instância não foi confirmada em disco; leituras não podem ser
     *   confiáveis até a recuperação controlada do store.
     */
    fun loadRun(): MigrationLoadResult

    /**
     * Persiste o estado completo da migração, substituindo o registro
     * anterior de forma atômica.
     *
     * - [MigrationSaveResult.Saved]: gravação confirmada em disco; a
     *   escrita (ex.: intenção `SENT` write-ahead) pode ser tratada como
     *   durável antes de qualquer operação remota.
     * - [MigrationSaveResult.Failed]: gravação não confirmada. O
     *   chamador deve interromper a operação de migração — nenhum POST
     *   remoto pode partir desta escrita — e a instância passa a reportar
     *   [MigrationLoadResult.Unavailable] até recuperação controlada.
     */
    fun saveRun(run: MigrationRun): MigrationSaveResult
}

/**
 * Resultado da leitura do journal de migração.
 *
 * Os estados são mutuamente exclusivos e nunca se confundem: corrupção não
 * é ausência, e indisponibilidade não é corrupção.
 */
sealed interface MigrationLoadResult {

    /** Não existe registro de migração (estado inicial válido). */
    data object NotFound : MigrationLoadResult

    /** Registro válido recuperado. */
    data class Found(val run: MigrationRun) : MigrationLoadResult

    /**
     * Existe conteúdo persistido, mas não pôde ser desserializado ou
     * validado. O conteúdo nunca é removido nem sobrescrito pela leitura;
     * a recuperação é decisão de etapa posterior.
     */
    data object Corrupted : MigrationLoadResult

    /**
     * Store indisponível para leitura: uma gravação anterior nesta
     * instância não foi confirmada em disco ([MigrationSaveResult.Failed]),
     * e o estado em memória pode não refletir o disco. Nenhuma leitura
     * posterior pode ser interpretada como confirmação de durabilidade; a
     * recuperação é controlada (nova instância do store), nunca um retry
     * automático que possa sobrescrever dados válidos.
     */
    data object Unavailable : MigrationLoadResult
}

/**
 * Resultado da gravação do journal de migração.
 *
 * [Saved] significa que a gravação em disco foi confirmada; o chamador
 * pode tratar a escrita como durável antes de qualquer operação remota.
 * [Failed] significa não confirmada: o estado em memória pode ou não ter
 * sido atualizado — o Android não garante a preservação do valor anterior
 * — e a instância fica indisponível até recuperação controlada. O estado
 * em memória nunca é evidência de persistência.
 */
sealed interface MigrationSaveResult {

    /** Gravação confirmada em disco. */
    data object Saved : MigrationSaveResult

    /** Gravação não confirmada em disco; interromper a migração. */
    data object Failed : MigrationSaveResult
}

/**
 * Estado geral do run de migração.
 *
 * [MigrationRunStatus.IN_PROGRESS] pode ser retomado pela mesma conta
 * alvo; [MigrationRunStatus.COMPLETED] encerra o run (todas as playlists
 * resolvidas como [MigrationItemStatus.DONE], [MigrationItemStatus.FAILED]
 * ou [MigrationItemStatus.SKIPPED]) e nunca reexecuta.
 */
enum class MigrationRunStatus {
    IN_PROGRESS,
    COMPLETED
}

/**
 * Estado de cada playlist dentro do run.
 *
 * A recuperação após encerramento inesperado depende de [SENT]: a
 * intenção de envio é gravada antes do POST. Se o aplicativo morrer entre
 * o envio e a gravação do resultado, o item permanece [SENT] e a próxima
 * sessão reconcilia em vez de repostar às cegas — evitando duplicatas no
 * servidor, que não possui chave de idempotência.
 */
enum class MigrationItemStatus {
    /** Ainda não enviado. */
    PENDING,

    /** Intenção de envio gravada; resultado desconhecido (pode ter sido criado). */
    SENT,

    /** Criada no servidor; [MigrationItem.remoteId] registrado. */
    DONE,

    /** Rejeição definitiva do servidor (ex.: 4xx); terminal, sem nova tentativa. */
    FAILED,

    /** Usuário escolheu ignorar (ambiguidade); a playlist permanece somente local. */
    SKIPPED,

    /** Reconciliação não determinou com segurança; exige intervenção do usuário. */
    AMBIGUOUS
}

/**
 * Snapshot de uma playlist remota existente no início da migração.
 *
 * Usado pela reconciliação (etapas seguintes) para distinguir "já existia"
 * de "criada pela migração". Anulável em [MigrationRun.preMigrationSnapshot]
 * enquanto a captura não conclui.
 */
@Serializable
data class RemotePlaylistSnapshot(
    val id: String,
    val name: String,
    val trackCount: Int
)

/**
 * Progresso de uma playlist local dentro do run.
 *
 * Carrega o snapshot dos campos migráveis da playlist local
 * ([localId], [name], [coverId], [isPublic]) e o mapeamento
 * [localId] → [remoteId] quando [status] é [MigrationItemStatus.DONE].
 * [lastError] guarda a última falha observada (diagnóstico), presente em
 * qualquer estado.
 */
@Serializable
data class MigrationItem(
    val localId: String,
    val name: String,
    val coverId: String?,
    val isPublic: Boolean,
    val status: MigrationItemStatus,
    val remoteId: String? = null,
    val lastError: String? = null
)

/**
 * Estado completo de um run de migração.
 *
 * [targetUserId] fixa a conta que recebe a migração (pine no primeiro
 * login com dados locais; nenhuma outra conta a recebe).
 * [preMigrationSnapshot] traz os ids remotos existentes antes do primeiro
 * envio (null = captura ainda pendente). [items] é o snapshot das
 * playlists locais e o progresso individual de cada uma.
 *
 * [startedAtUtc]/[updatedAtUtc] são epochs em millis (UTC), usados como
 * linha do tempo do run e da última gravação.
 */
@Serializable
data class MigrationRun(
    val targetUserId: String,
    val status: MigrationRunStatus,
    val startedAtUtc: Long,
    val updatedAtUtc: Long,
    val preMigrationSnapshot: List<RemotePlaylistSnapshot>? = null,
    val items: List<MigrationItem> = emptyList()
)