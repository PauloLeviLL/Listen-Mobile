package com.paulolevill.listen.mobile.data.playlist

/**
 * Backup local imutável das playlists antes da migração (Fase C4.2).
 *
 * A migração (Fase 3) só pode enviar playlists remotamente depois que um
 * backup completo e validado das playlists locais existir. Este contrato
 * descreve o ciclo "garantir backup" — capturar o JSON local bruto, criar
 * o artefato imutável (arquivo de conteúdo + sidecar SHA-256) ou
 * reconhecer um artefato válido existente — e a leitura verificada do
 * snapshot, sempre com verificação de integridade antes de qualquer
 * sucesso ou entrega de conteúdo.
 *
 * Regras de segurança do artefato:
 * - Imutável: tentativas posteriores nunca sobrescrevem nem recriam um
 *   backup existente; um par válido é reconhecido e reutilizado sem
 *   qualquer escrita.
 * - Explícito: falhas de captura/criação/leitura e inconsistências do par
 *   (arquivo/sidecar) voltam como resultados próprios — nunca sucesso
 *   implícito só porque "o arquivo existe".
 * - Pessimista: estado parcial (um dos dois arquivos), hash divergente,
 *   sidecar inválido ou conteúdo semanticamente inválido bloqueiam a
 *   operação e preservam os artefatos para investigação; nada é corrigido,
 *   substituído ou apagado automaticamente.
 *
 * Identificação determinística: um único artefato por dispositivo (nomes
 * fixos), compatível com a migração "por dispositivo, primeira conta" — a
 * primeira conta a migrar é a dona do backup; contas seguintes nunca
 * migram. O nome não carrega identificadores sensíveis nem dados de
 * outras contas.
 *
 * As operações são síncronas (IO de arquivo); quem as invoca (coordinator
 * da Fase 3) deve fazê-lo fora da main thread. O acesso é de uma única
 * sessão de migração por vez, sem concorrência entre chamadores.
 */
interface PlaylistMigrationBackup {

    /**
     * Garante um backup válido das playlists locais.
     *
     * - Sem artefato: captura o JSON local bruto, grava o par imutável
     *   (criação exclusiva, nunca sobrescrita) e verifica a integridade
     *   do que foi gravado → [MigrationBackupResult.Created].
     * - Par existente e íntegro: verificado e reconhecido sem nenhuma
     *   escrita → [MigrationBackupResult.Reused].
     * - Par existente inconsistente (só um dos arquivos, hash divergente,
     *   sidecar inválido ou conteúdo semântico inválido) →
     *   [MigrationBackupResult.Inconsistent]; os artefatos são preservados
     *   para investigação.
     * - Conteúdo local semanticamente inválido ou falha de captura,
     *   diretório, escrita ou leitura →
     *   [MigrationBackupResult.Failed].
     *
     * Apenas [MigrationBackupResult.Created] e
     * [MigrationBackupResult.Reused] autorizam prosseguir para a futura
     * migração; qualquer outro resultado bloqueia a operação.
     */
    fun ensureBackup(): MigrationBackupResult

    /**
     * Recupera o conteúdo exato do snapshot somente após verificar a
     * integridade SHA-256 do par existente.
     *
     * - Par existente e íntegro (SHA-256 confirmado e conteúdo
     *   semanticamente válido): lê os bytes do arquivo, recalcula o
     *   SHA-256, compara com o sidecar e entrega o JSON original exatamente
     *   como gravado → [MigrationBackupReadResult.Verified].
     * - Par existente inconsistente (só um dos arquivos, hash divergente,
     *   sidecar inválido ou conteúdo semanticamente inválido) →
     *   [MigrationBackupReadResult.Inconsistent].
     * - Falha de leitura do arquivo ou do sidecar →
     *   [MigrationBackupReadResult.Failed].
     * - Ausência de ambos os artefatos → [MigrationBackupReadResult.Failed]
     *   com [MigrationBackupFailure.ARTIFACTS_MISSING].
     *
     * Esta operação nunca cria, corrige, sobrescreve ou apaga artefatos e
     * nunca consulta o armazenamento local: o conteúdo entregue vem
     * exclusivamente dos bytes validados do backup. O chamador deve
     * chamá-la depois de [ensureBackup] para garantir que o backup exista.
     */
    fun readVerifiedBackup(): MigrationBackupReadResult
}

/**
 * Resultado do ciclo "garantir backup".
 *
 * Sucesso só existe com integridade confirmada: [Created] (par novo
 * criado e verificado) e [Reused] (par existente verificado e mantido
 * intacto). [Failed] e [Inconsistent] bloqueiam a migração.
 */
sealed interface MigrationBackupResult {

    /** Novo backup criado a partir do JSON local e verificado. */
    data object Created : MigrationBackupResult

    /**
     * Backup existente reconhecido como íntegro; conteúdo e sidecar
     * foram preservados sem qualquer escrita.
     */
    data object Reused : MigrationBackupResult

    /**
     * Não foi possível capturar, criar ou verificar o backup. A migração
     * não pode partir desta execução.
     */
    data class Failed(val failure: MigrationBackupFailure) : MigrationBackupResult

    /**
     * Os artefatos existem, mas não formam um par válido (estado parcial,
     * hash divergente, sidecar inválido ou conteúdo semanticamente
     * inválido). A operação está bloqueada e os artefatos permanecem no
     * disco para investigação — nenhuma correção automática é tentada.
     */
    data class Inconsistent(val failure: MigrationBackupFailure) : MigrationBackupResult
}

/**
 * Snapshot do backup entregue somente após verificação SHA-256.
 *
 * O construtor é `internal` de propósito: consumidores públicos não podem
 * fabricar um snapshot arbitrariamente e tratá-lo como validado. A única
 * origem legítima é a leitura verificada da implementação de
 * [PlaylistMigrationBackup].
 *
 * [json] é o texto decodificado dos bytes exatos do arquivo de backup que
 * foram conferidos contra o sidecar — sem reconstrução nem nova captura
 * do armazenamento local.
 */
class VerifiedPlaylistMigrationBackup internal constructor(
    val json: String
)

/**
 * Resultado da leitura verificada do backup.
 *
 * [Verified] só existe com integridade SHA-256 confirmada e carrega o
 * snapshot validado. [Failed] representa falha explícita de leitura ou
 * ausência dos artefatos; [Inconsistent] representa estado parcial, hash
 * divergente ou sidecar inválido. Apenas [Verified] entrega conteúdo.
 */
sealed interface MigrationBackupReadResult {

    /** Backup íntegro e snapshot validado entregue ao chamador. */
    class Verified internal constructor(
        val snapshot: VerifiedPlaylistMigrationBackup
    ) : MigrationBackupReadResult

    /**
     * Não foi possível ler ou localizar o par de artefatos. Nenhum
     * conteúdo é entregue.
     */
    data class Failed(val failure: MigrationBackupFailure) : MigrationBackupReadResult

    /**
     * O par existe, mas não é uma base íntegra (estado parcial, hash
     * divergente, sidecar inválido ou conteúdo semanticamente inválido).
     * Nenhum conteúdo é entregue e os artefatos permanecem intactos para
     * investigação.
     */
    data class Inconsistent(val failure: MigrationBackupFailure) : MigrationBackupReadResult
}

/**
 * Motivos explícitos de falha/inconsistência do backup.
 *
 * Cada valor representa um cenário previsível de falha; a implementação
 * nunca lança exceção por esses caminhos — falha vira resultado.
 */
enum class MigrationBackupFailure {

    /** O JSON local das playlists não pôde ser capturado. */
    CONTENT_READ_FAILED,

    /** O diretório de backup não pôde ser criado/acessado. */
    DIRECTORY_CREATE_FAILED,

    /** O arquivo de backup não pôde ser criado ou gravado. */
    BACKUP_WRITE_FAILED,

    /** O sidecar SHA-256 não pôde ser criado ou gravado. */
    SIDECAR_WRITE_FAILED,

    /** Os bytes do backup não puderam ser lidos na verificação. */
    BACKUP_READ_FAILED,

    /** O sidecar não pôde ser lido na verificação. */
    SIDECAR_READ_FAILED,

    /** Nem o arquivo de backup nem o sidecar existem (backup ausente). */
    ARTIFACTS_MISSING,

    /** Apenas um dos dois artefatos existe (interrupção ou manipulação). */
    PARTIAL_ARTIFACTS,

    /** Os bytes do backup não correspondem ao hash registrado no sidecar. */
    HASH_MISMATCH,

    /** O sidecar não contém um hash SHA-256 válido (64 hex). */
    SIDECAR_INVALID,

    /**
     * O conteúdo do backup não corresponde a uma coleção semanticamente
     * válida de playlists locais (JSON/estrutura inválidos, IDs vazios ou
     * duplicados, ou nomes vazios/somente espaços).
     */
    CONTENT_INVALID
}