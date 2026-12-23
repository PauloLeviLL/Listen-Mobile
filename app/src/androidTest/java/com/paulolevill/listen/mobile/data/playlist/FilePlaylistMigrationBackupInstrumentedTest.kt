package com.paulolevill.listen.mobile.data.playlist

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest

/**
 * Instrumented test da [FilePlaylistMigrationBackup] real: filesDir de
 * produção, java.nio de verdade e o SharedPreferences
 * "listen_playlists"/"playlists" que o PlaylistRepository escreve.
 *
 * Valida a integração que a JVM não cobre: o conteúdo do backup é a
 * string bruta local (sem reconstrução), o sidecar corresponde aos bytes
 * gravados, o par é reutilizado sem sobrescrita e estados parciais/
 * corrompidos bloqueiam preservando os artefatos. A manipulação de
 * arquivos nestes testes é exclusividade do teste — a implementação
 * nunca apaga nem substitui artefatos.
 *
 * Os nomes do arquivo local e do diretório de backup repetem de propósito
 * os valores de produção (a classe de produção não expõe essas
 * constantes e não pode ser alterada nesta fase).
 *
 * Run with:
 * .\gradlew.bat :app:connectedDebugAndroidTest --tests com.paulolevill.listen.mobile.data.playlist.FilePlaylistMigrationBackupInstrumentedTest
 *
 * Requires a connected device/emulator.
 */
@RunWith(AndroidJUnit4::class)
class FilePlaylistMigrationBackupInstrumentedTest {

    private val context: Context =
        InstrumentationRegistry.getInstrumentation().targetContext

    private val migrationDirectory =
        File(context.filesDir, "playlist_migration")

    private val backupFile =
        File(migrationDirectory, "local_playlists_backup.json")

    private val sidecarFile =
        File(migrationDirectory, "local_playlists_backup.json.sha256")

    @Before
    fun setUp() = cleanState()

    @After
    fun tearDown() = cleanState()

    /** Limpeza exclusivamente de teste: artefatos do backup e prefs locais. */
    private fun cleanState() {
        migrationDirectory.listFiles()?.forEach { it.delete() }

        localPreferences()
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun ensureBackup_createsExactLocalJsonAndMatchingSidecar() {
        seedLocalPlaylists(EXACT_LOCAL_JSON)

        val result = FilePlaylistMigrationBackup(context).ensureBackup()

        assertEquals(MigrationBackupResult.Created, result)
        assertTrue(backupFile.exists())
        assertTrue(sidecarFile.exists())

        // Conteúdo integral e exato: a string bruta local, sem reconstrução.
        assertEquals(EXACT_LOCAL_JSON, backupFile.readText())

        // Sidecar corresponde aos bytes efetivamente gravados.
        val storedHash = sha256Hex(backupFile.readBytes())
        assertEquals(storedHash, sidecarFile.readText().trim())

        // O armazenamento local original permanece intacto.
        assertEquals(
            EXACT_LOCAL_JSON,
            localPreferences().getString(KEY_PLAYLISTS, null)
        )
    }

    @Test
    fun ensureBackup_secondAttempt_reusesWithoutOverwriting() {
        seedLocalPlaylists(EXACT_LOCAL_JSON)

        assertEquals(
            MigrationBackupResult.Created,
            FilePlaylistMigrationBackup(context).ensureBackup()
        )
        val firstBytes = backupFile.readBytes()
        val firstSidecar = sidecarFile.readText()

        assertEquals(
            MigrationBackupResult.Reused,
            FilePlaylistMigrationBackup(context).ensureBackup()
        )

        assertArrayEquals(firstBytes, backupFile.readBytes())
        assertEquals(firstSidecar, sidecarFile.readText())
    }

    @Test
    fun ensureBackup_tamperedBackup_isInconsistentAndPreserved() {
        seedLocalPlaylists(EXACT_LOCAL_JSON)
        FilePlaylistMigrationBackup(context).ensureBackup()

        // Manipulação do artefato pelo teste (simula corrupção/alteração).
        backupFile.writeText("{conteúdo alterado", Charsets.UTF_8)

        val result = FilePlaylistMigrationBackup(context).ensureBackup()

        assertEquals(
            MigrationBackupResult.Inconsistent(MigrationBackupFailure.HASH_MISMATCH),
            result
        )
        // Preservado para investigação — não corrigido nem sobrescrito.
        assertEquals("{conteúdo alterado", backupFile.readText())
    }

    @Test
    fun ensureBackup_backupWithoutSidecar_isPartialAndPreserved() {
        seedLocalPlaylists(EXACT_LOCAL_JSON)
        FilePlaylistMigrationBackup(context).ensureBackup()

        // Simula interrupção do processo após a escrita do backup.
        assertTrue(sidecarFile.delete())

        val result = FilePlaylistMigrationBackup(context).ensureBackup()

        assertEquals(
            MigrationBackupResult.Inconsistent(MigrationBackupFailure.PARTIAL_ARTIFACTS),
            result
        )
        // O artefato existente permanece; o sidecar não é recriado.
        assertTrue(backupFile.exists())
        assertFalse(sidecarFile.exists())
    }

    @Test
    fun ensureBackup_withoutStoredKey_capturesRepositoryEmptyDefault() {
        // Chave ausente: mesma semântica de leitura do PlaylistRepository.
        val result = FilePlaylistMigrationBackup(context).ensureBackup()

        assertEquals(MigrationBackupResult.Created, result)
        assertEquals("[]", backupFile.readText())
    }

    private fun seedLocalPlaylists(json: String) {
        localPreferences()
            .edit()
            .putString(KEY_PLAYLISTS, json)
            .commit()
    }

    private fun localPreferences() = context.getSharedPreferences(
        PLAYLISTS_PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val PLAYLISTS_PREFS_NAME = "listen_playlists"
        const val KEY_PLAYLISTS = "playlists"

        val EXACT_LOCAL_JSON =
            """[{"id":"11111111-2222-3333-4444-555555555555","name":"Músicas da tarde","createdAt":1700000000000,"coverId":"sunset","isPublic":true},{"id":"22222222-3333-4444-555555555555","name":"Segunda —ação","createdAt":1700000000001,"coverId":null,"isPublic":true}]"""
    }
}