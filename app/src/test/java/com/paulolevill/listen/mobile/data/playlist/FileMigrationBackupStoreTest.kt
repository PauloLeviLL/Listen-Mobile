package com.paulolevill.listen.mobile.data.playlist

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Testes da [FileMigrationBackupStore] real (java.nio) em diretório
 * temporário — comportamento que fakes não validam: criação de
 * diretório, round-trip de bytes e, principalmente, a imutabilidade na
 * filesystem via CREATE_NEW (segunda escrita no mesmo nome falha e não
 * toca o conteúdo existente).
 *
 * O diretório temporário é isolado por teste e descartado pelo JUnit;
 * nenhum teste depende de estado fora dele.
 */
class FileMigrationBackupStoreTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private fun store() =
        FileMigrationBackupStore(File(temporaryFolder.root, "playlist_migration"))

    @Test
    fun ensureDirectory_createsNestedDirectory() {
        val directory = File(temporaryFolder.root, "playlist_migration")

        assertTrue(store().ensureDirectory())
        assertTrue(directory.exists())
        assertTrue(directory.isDirectory)
    }

    @Test
    fun ensureDirectory_whenAlreadyExists_returnsTrue() {
        val store = store()

        assertTrue(store.ensureDirectory())
        assertTrue(store.ensureDirectory())
    }

    @Test
    fun writeAndRead_roundTrip() {
        val store = store()
        assertTrue(store.ensureDirectory())

        val bytes = """[{"id":"l1","name":"Músicas","createdAt":1}]"""
            .toByteArray(Charsets.UTF_8)

        assertTrue(store.writeBackupNew(bytes))
        assertTrue(store.writeSidecarNew("hash-de-exemplo"))

        assertTrue(store.backupFileExists())
        assertTrue(store.sidecarFileExists())
        assertArrayEquals(bytes, store.readBackupBytes())
        assertEquals("hash-de-exemplo", store.readSidecarText())
    }

    @Test
    fun writeBackupNew_whenFileExists_returnsFalseAndKeepsContent() {
        val store = store()
        assertTrue(store.ensureDirectory())

        val original = "original".toByteArray(Charsets.UTF_8)
        assertTrue(store.writeBackupNew(original))

        // CREATE_NEW: segunda escrita no mesmo nome falha explicitamente
        // e o conteúdo existente permanece intacto.
        assertFalse(store.writeBackupNew("outro".toByteArray(Charsets.UTF_8)))
        assertArrayEquals(original, store.readBackupBytes())
    }

    @Test
    fun writeSidecarNew_whenFileExists_returnsFalseAndKeepsContent() {
        val store = store()
        assertTrue(store.ensureDirectory())

        assertTrue(store.writeSidecarNew("primeiro"))

        assertFalse(store.writeSidecarNew("segundo"))
        assertEquals("primeiro", store.readSidecarText())
    }

    @Test
    fun read_whenFilesMissing_returnsNull_andExistsFalse() {
        val store = store()
        assertTrue(store.ensureDirectory())

        assertFalse(store.backupFileExists())
        assertFalse(store.sidecarFileExists())
        assertNull(store.readBackupBytes())
        assertNull(store.readSidecarText())
    }
}