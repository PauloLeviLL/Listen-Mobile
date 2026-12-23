package com.paulolevill.listen.mobile.data.playlist

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.security.MessageDigest

/**
 * Implementação de [PlaylistMigrationBackup] em arquivos privados do app.
 *
 * Artefato determinístico por dispositivo:
 * `filesDir/playlist_migration/local_playlists_backup.json` (JSON bruto
 * das playlists locais) + sidecar
 * `local_playlists_backup.json.sha256` (hash SHA-256 dos bytes
 * efetivamente gravados). Nomes fixos — um único backup por dispositivo,
 * sem identificadores sensíveis e sem dados de conta.
 *
 * Imutabilidade: toda criação usa `CREATE_NEW` (java.nio) — arquivo
 * existente nunca é sobrescrito, nem mesmo por corrida de tempo. Um par
 * existente é sempre verificado antes de qualquer decisão; um par válido
 * é reconhecido ([MigrationBackupResult.Reused]) sem nenhuma escrita.
 *
 * Integridade: a verificação lê os bytes do arquivo de backup, recalcula
 * o SHA-256 e compara com o sidecar (normalizado: trim + minúsculas);
 * sucesso somente com identidade. O hash é sempre do conteúdo gravado —
 * nunca de uma representação JSON reconstruída (o backup copia a string
 * bruta do armazenamento local, sem reconstruí-la nem reescrevê-la). Depois
 * do hash, o conteúdo ainda precisa ser um snapshot semanticamente válido
 * de playlists locais; nunca é aceito como
 * [VerifiedPlaylistMigrationBackup] apenas por ter checksum correto.
 *
 * Falhas viram resultados explícitos ([MigrationBackupResult] e
 * [MigrationBackupReadResult]); nenhum cenário apaga, substitui ou
 * "conserta" artefatos existentes — estado parcial ou divergente fica no
 * disco para investigação.
 *
 * IO síncrono: a Fase 3 deve invocar fora da main thread.
 */
class FilePlaylistMigrationBackup internal constructor(
    private val source: MigrationBackupSource,
    private val files: MigrationBackupFileStore
) : PlaylistMigrationBackup {

    constructor(context: Context) : this(
        SharedPreferencesMigrationBackupSource(context),
        FileMigrationBackupStore(
            File(context.filesDir, MIGRATION_DIRECTORY_NAME)
        )
    )

    override fun ensureBackup(): MigrationBackupResult {
        if (!files.ensureDirectory()) {
            return MigrationBackupResult.Failed(MigrationBackupFailure.DIRECTORY_CREATE_FAILED)
        }

        val backupExists = files.backupFileExists()
        val sidecarExists = files.sidecarFileExists()

        return when {
            // Par completo: verificar antes de decidir — sucesso nunca
            // só porque o arquivo existe.
            backupExists && sidecarExists -> verifyExistingPair()

            // Só um dos artefatos: interrupção ou manipulação. Bloqueia e
            // preserva os dois para investigação; nunca tenta corrigir.
            backupExists != sidecarExists ->
                MigrationBackupResult.Inconsistent(MigrationBackupFailure.PARTIAL_ARTIFACTS)

            else -> createBackup()
        }
    }

    override fun readVerifiedBackup(): MigrationBackupReadResult {
        val backupExists = files.backupFileExists()
        val sidecarExists = files.sidecarFileExists()

        return when {
            // Par completo: integridade verificada nos bytes lidos antes de
            // qualquer entrega de conteúdo.
            backupExists && sidecarExists -> readAndVerifyExistingPair()

            // Só um dos artefatos: interrupção ou manipulação. Nenhum
            // conteúdo é entregue e nada é corrigido.
            backupExists != sidecarExists ->
                MigrationBackupReadResult.Inconsistent(
                    MigrationBackupFailure.PARTIAL_ARTIFACTS
                )

            // Nenhum artefato: o backup ainda não foi garantido. A leitura
            // não cria nem consulta o armazenamento local.
            else -> MigrationBackupReadResult.Failed(
                MigrationBackupFailure.ARTIFACTS_MISSING
            )
        }
    }

    /**
     * Cria o par imutável a partir do JSON local bruto e valida o que
     * foi gravado (a escrita só reportou sucesso; a integridade é
     * confirmada relendo os bytes).
     */
    private fun createBackup(): MigrationBackupResult {
        val json = source.readLocalPlaylistsJson()
            ?: return MigrationBackupResult.Failed(MigrationBackupFailure.CONTENT_READ_FAILED)

        // Snapshot local inválido nunca vira backup aceito: falha explícita
        // antes de criar qualquer artefato, sem tocar nos dados locais.
        if (LocalPlaylistSnapshotCodec.decode(json) == null) {
            return MigrationBackupResult.Failed(MigrationBackupFailure.CONTENT_INVALID)
        }

        val bytes = json.toByteArray(Charsets.UTF_8)
        val hash = sha256Hex(bytes)

        // CREATE_NEW: se o arquivo apareceu (interferência externa), a
        // escrita falha explicitamente em vez de sobrescrever.
        if (!files.writeBackupNew(bytes)) {
            return MigrationBackupResult.Failed(MigrationBackupFailure.BACKUP_WRITE_FAILED)
        }

        if (!files.writeSidecarNew(hash)) {
            return MigrationBackupResult.Failed(MigrationBackupFailure.SIDECAR_WRITE_FAILED)
        }

        return when (val verification = verifyExistingPair()) {
            MigrationBackupResult.Reused -> MigrationBackupResult.Created
            else -> verification
        }
    }

    /**
     * Converte a verificação do par existente para o resultado de
     * [ensureBackup]: qualquer sucesso da verificação significa que o par
     * existente foi reutilizado sem escrita.
     */
    private fun verifyExistingPair(): MigrationBackupResult =
        when (val verified = readAndVerifyExistingPair()) {
            is MigrationBackupReadResult.Verified -> MigrationBackupResult.Reused
            is MigrationBackupReadResult.Failed ->
                MigrationBackupResult.Failed(verified.failure)
            is MigrationBackupReadResult.Inconsistent ->
                MigrationBackupResult.Inconsistent(verified.failure)
        }

    /**
     * Verificação de integridade do par existente: lê os bytes do backup,
     * recalcula o SHA-256 e compara com o hash registrado no sidecar.
     * O snapshot só é construído a partir dos mesmos bytes verificados e
     * somente após a comparação de hash ser bem-sucedida.
     */
    private fun readAndVerifyExistingPair(): MigrationBackupReadResult {
        val bytes = files.readBackupBytes()
            ?: return MigrationBackupReadResult.Failed(MigrationBackupFailure.BACKUP_READ_FAILED)

        val sidecar = files.readSidecarText()
            ?: return MigrationBackupReadResult.Failed(MigrationBackupFailure.SIDECAR_READ_FAILED)

        val expectedHash = sidecar.trim().lowercase()

        if (!SHA_256_HEX_PATTERN.matches(expectedHash)) {
            return MigrationBackupReadResult.Inconsistent(
                MigrationBackupFailure.SIDECAR_INVALID
            )
        }

        if (sha256Hex(bytes) != expectedHash) {
            return MigrationBackupReadResult.Inconsistent(
                MigrationBackupFailure.HASH_MISMATCH
            )
        }

        val content = String(bytes, Charsets.UTF_8)
        if (LocalPlaylistSnapshotCodec.decode(content) == null) {
            return MigrationBackupReadResult.Inconsistent(
                MigrationBackupFailure.CONTENT_INVALID
            )
        }

        return MigrationBackupReadResult.Verified(
            VerifiedPlaylistMigrationBackup(content)
        )
    }

    /** SHA-256 em hex minúsculo dos bytes exatos gravados. */
    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val MIGRATION_DIRECTORY_NAME = "playlist_migration"
        private val SHA_256_HEX_PATTERN = Regex("^[0-9a-f]{64}$")
    }
}

/**
 * Captura do JSON local das playlists: a string bruta exatamente como o
 * repositório local a armazena, sem reconstrução nem simplificação.
 * null representa captura ilegível (falha explícita, nunca "vazio").
 */
internal interface MigrationBackupSource {

    fun readLocalPlaylistsJson(): String?
}

/**
 * Fonte que lê o mesmo arquivo/chave que o [PlaylistRepository] escreve
 * ("listen_playlists"/"playlists"), espelhando a semântica de leitura
 * dele (default "[]" quando a chave está ausente).
 *
 * Somente leitura: nunca altera nem limpa o SharedPreferences original.
 * As constantes repetem de propósito os valores privados do
 * PlaylistRepository — essa classe não pode ser modificada nesta fase.
 */
internal class SharedPreferencesMigrationBackupSource(
    context: Context
) : MigrationBackupSource {

    private val preferences = context.applicationContext.getSharedPreferences(
        PLAYLISTS_PREFS_NAME,
        Context.MODE_PRIVATE
    )

    override fun readLocalPlaylistsJson(): String? = try {
        preferences.getString(KEY_PLAYLISTS, DEFAULT_EMPTY_JSON)
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val PLAYLISTS_PREFS_NAME = "listen_playlists"
        private const val KEY_PLAYLISTS = "playlists"
        private const val DEFAULT_EMPTY_JSON = "[]"
    }
}

/**
 * Seam mínima do par de arquivos do backup: permite simular na JVM as
 * falhas de criação/escrita/leitura sem dispositivo, sem dependências.
 */
internal interface MigrationBackupFileStore {

    /** Cria o diretório do backup; false quando não pôde. */
    fun ensureDirectory(): Boolean

    fun backupFileExists(): Boolean

    fun sidecarFileExists(): Boolean

    /** Bytes do backup; null quando a leitura falhou. */
    fun readBackupBytes(): ByteArray?

    /** Texto do sidecar; null quando a leitura falhou. */
    fun readSidecarText(): String?

    /** Cria o backup exclusivamente (falha se já existir); false quando falhou. */
    fun writeBackupNew(bytes: ByteArray): Boolean

    /** Cria o sidecar exclusivamente (falha se já existir); false quando falhou. */
    fun writeSidecarNew(text: String): Boolean
}

/**
 * Implementação em arquivos do diretório de backup
 * (`filesDir/playlist_migration`), com nomes fixos e determinísticos.
 *
 * - Criação via `Files.write` com `CREATE_NEW`: operação que substituiria
 *   silenciosamente um arquivo existente não é usada; colisão com arquivo
 *   pré-existente falha explicitamente.
 * - Toda falha de IO vira false/null: o contrato converte problemas de
 *   disco em resultados explícitos, nunca em exceção nem em sucesso.
 */
internal class FileMigrationBackupStore(
    private val directory: File
) : MigrationBackupFileStore {

    private val backupFile = File(directory, BACKUP_FILE_NAME)
    private val sidecarFile = File(directory, SIDECAR_FILE_NAME)

    override fun ensureDirectory(): Boolean = try {
        directory.mkdirs() || directory.isDirectory
    } catch (_: Exception) {
        false
    }

    override fun backupFileExists(): Boolean = try {
        backupFile.exists()
    } catch (_: Exception) {
        false
    }

    override fun sidecarFileExists(): Boolean = try {
        sidecarFile.exists()
    } catch (_: Exception) {
        false
    }

    override fun readBackupBytes(): ByteArray? = try {
        Files.readAllBytes(backupFile.toPath())
    } catch (_: Exception) {
        null
    }

    override fun readSidecarText(): String? = try {
        String(Files.readAllBytes(sidecarFile.toPath()), Charsets.UTF_8)
    } catch (_: Exception) {
        null
    }

    override fun writeBackupNew(bytes: ByteArray): Boolean = try {
        Files.write(
            backupFile.toPath(),
            bytes,
            StandardOpenOption.CREATE_NEW,
            StandardOpenOption.WRITE
        )
        true
    } catch (_: Exception) {
        false
    }

    override fun writeSidecarNew(text: String): Boolean = try {
        Files.write(
            sidecarFile.toPath(),
            text.toByteArray(Charsets.UTF_8),
            StandardOpenOption.CREATE_NEW,
            StandardOpenOption.WRITE
        )
        true
    } catch (_: Exception) {
        false
    }

    companion object {
        private const val BACKUP_FILE_NAME = "local_playlists_backup.json"
        private const val SIDECAR_FILE_NAME = "local_playlists_backup.json.sha256"
    }
}