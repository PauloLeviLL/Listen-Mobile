package com.paulolevill.listen.mobile.data.playlist

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/**
 * Testes do [FilePlaylistMigrationBackup] na JVM, via seams
 * [MigrationBackupSource] e [MigrationBackupFileStore].
 *
 * Cobrem o contrato completo: criação com conteúdo integral, hash
 * SHA-256 (conferido contra vetor conhecido, não contra a própria
 * implementação), reutilização sem sobrescrita, estados parciais, hash
 * divergente, sidecar inválido e falhas de captura/escrita/leitura —
 * todas com resultado explícito e artefatos preservados.
 */
class FilePlaylistMigrationBackupTest {

    // -------------------------------------------------------------------------
    // Criação
    // -------------------------------------------------------------------------

    @Test
    fun ensureBackup_withoutArtifacts_createsBackupWithExactLocalJson() {
        // JSON completo, com acentos e ordem de campos do armazenamento
        // local: o backup precisa carregar os bytes exatos, sem
        // reconstrução nem simplificação.
        val json = """
            [{"id":"l1","name":"Músicas da tarde","createdAt":1700000000000,"coverId":"sunset","isPublic":true},{"id":"l2","name":"Segunda —ação","createdAt":1700000000001,"coverId":null,"isPublic":true}]
        """.trimIndent()
        val source = FakeMigrationBackupSource(json)
        val store = FakeMigrationBackupFileStore()
        val backup = FilePlaylistMigrationBackup(source, store)

        val result = backup.ensureBackup()

        assertEquals(MigrationBackupResult.Created, result)
        assertArrayEquals(json.toByteArray(Charsets.UTF_8), store.backupBytes)
        assertEquals(1, store.writeBackupCalls)
        assertEquals(1, store.writeSidecarCalls)
    }

    @Test
    fun ensureBackup_sidecarContainsSha256_knownVector() {
        // Vetor SHA-256 conhecido publicamente para "[]" (snapshot local
        // vazio semanticamente válido): valida o algoritmo contra uma
        // verdade externa, não contra a própria implementação.
        val source = FakeMigrationBackupSource("[]")
        val store = FakeMigrationBackupFileStore()
        val backup = FilePlaylistMigrationBackup(source, store)

        backup.ensureBackup()

        assertEquals(
            "4f53cda18c2baa0c0354bb5f9a3ecbe5ed12ab4d8e11ba873c2f11161202b945",
            store.sidecarText
        )
    }

    // -------------------------------------------------------------------------
    // Par existente válido: verificação e reutilização
    // -------------------------------------------------------------------------

    @Test
    fun ensureBackup_existingValidPair_isVerifiedAndReused_withoutAnyWrite() {
        val store = seededValidStore()
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource("ignorado"), store)

        val result = backup.ensureBackup()

        // Verificação de integridade bem-sucedida + reutilização.
        assertEquals(MigrationBackupResult.Reused, result)
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    @Test
    fun ensureBackup_existingValidBackup_neverOverwritesContent() {
        val store = seededValidStore()
        val originalBytes = store.backupBytes
        val originalSidecar = store.sidecarText
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource("ignorado"), store)

        backup.ensureBackup()

        // Nova tentativa não sobrescreve nem recria o artefato.
        assertArrayEquals(originalBytes, store.backupBytes)
        assertEquals(originalSidecar, store.sidecarText)
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    @Test
    fun ensureBackup_secondAttemptAfterCreation_reusesWithoutNewWrites() {
        val store = FakeMigrationBackupFileStore()
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource("[]"), store)

        assertEquals(MigrationBackupResult.Created, backup.ensureBackup())
        val firstBytes = store.backupBytes
        val firstSidecar = store.sidecarText

        assertEquals(MigrationBackupResult.Reused, backup.ensureBackup())

        assertArrayEquals(firstBytes, store.backupBytes)
        assertEquals(firstSidecar, store.sidecarText)
        assertEquals(1, store.writeBackupCalls)
        assertEquals(1, store.writeSidecarCalls)
    }

    // -------------------------------------------------------------------------
    // Inconsistências do par (bloqueiam e preservam)
    // -------------------------------------------------------------------------

    @Test
    fun ensureBackup_modifiedBackupContent_isInconsistentAndPreserved() {
        val store = FakeMigrationBackupFileStore()
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource("[]"), store)
        assertEquals(MigrationBackupResult.Created, backup.ensureBackup())

        // Conteúdo do arquivo alterado depois da criação: o hash
        // registrado no sidecar deixa de corresponder.
        store.backupBytes = "conteúdo alterado".toByteArray(Charsets.UTF_8)

        val result = backup.ensureBackup()

        assertEquals(
            MigrationBackupResult.Inconsistent(MigrationBackupFailure.HASH_MISMATCH),
            result
        )
        // Artefato preservado para investigação; nenhuma correção.
        assertArrayEquals(
            "conteúdo alterado".toByteArray(Charsets.UTF_8),
            store.backupBytes
        )
        assertEquals(1, store.writeBackupCalls)
        assertEquals(1, store.writeSidecarCalls)
    }

    @Test
    fun ensureBackup_divergentSidecarHash_isInconsistent() {
        val store = FakeMigrationBackupFileStore()
        store.backupBytes = "abc".toByteArray(Charsets.UTF_8)
        // Hash com formato válido, mas de outro conteúdo.
        store.sidecarText =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource("abc"), store)

        val result = backup.ensureBackup()

        assertEquals(
            MigrationBackupResult.Inconsistent(MigrationBackupFailure.HASH_MISMATCH),
            result
        )
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    @Test
    fun ensureBackup_backupWithoutSidecar_isPartialAndBlocked() {
        val store = FakeMigrationBackupFileStore()
        store.backupBytes = "abc".toByteArray(Charsets.UTF_8)
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource("abc"), store)

        val result = backup.ensureBackup()

        // Estado parcial nunca é aceito como válido — nem porque o
        // arquivo de backup existe.
        assertEquals(
            MigrationBackupResult.Inconsistent(MigrationBackupFailure.PARTIAL_ARTIFACTS),
            result
        )
        assertArrayEquals("abc".toByteArray(Charsets.UTF_8), store.backupBytes)
        assertNull(store.sidecarText)
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    @Test
    fun ensureBackup_sidecarWithoutBackup_isPartialAndBlocked() {
        val store = FakeMigrationBackupFileStore()
        store.sidecarText =
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource("abc"), store)

        val result = backup.ensureBackup()

        assertEquals(
            MigrationBackupResult.Inconsistent(MigrationBackupFailure.PARTIAL_ARTIFACTS),
            result
        )
        assertNull(store.backupBytes)
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    @Test
    fun ensureBackup_invalidSidecarContent_isInconsistent() {
        listOf("xyz", "", "   ", "abc123").forEach { invalidSidecar ->
            val store = FakeMigrationBackupFileStore()
            store.backupBytes = "abc".toByteArray(Charsets.UTF_8)
            store.sidecarText = invalidSidecar
            val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource("abc"), store)

            assertEquals(
                "sidecar: '$invalidSidecar'",
                MigrationBackupResult.Inconsistent(MigrationBackupFailure.SIDECAR_INVALID),
                backup.ensureBackup()
            )
        }
    }

    @Test
    fun ensureBackup_sidecarWithWhitespaceAndUppercase_isStillValid() {
        // Normalização do sidecar (trim + minúsculas) não mascarará
        // divergência de hash: o vetor conhecido continua o mesmo.
        val store = seededValidStore()
        store.sidecarText =
            "  4F53CDA18C2BAA0C0354BB5F9A3ECBE5ED12AB4D8E11BA873C2F11161202B945\n"
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource("[]"), store)

        assertEquals(MigrationBackupResult.Reused, backup.ensureBackup())
    }

    // -------------------------------------------------------------------------
    // Falhas explícitas (captura, diretório, escrita, leitura)
    // -------------------------------------------------------------------------

    @Test
    fun ensureBackup_sourceReadFailure_isFailed() {
        val source = FakeMigrationBackupSource(json = null)
        val store = FakeMigrationBackupFileStore()
        val backup = FilePlaylistMigrationBackup(source, store)

        assertEquals(
            MigrationBackupResult.Failed(MigrationBackupFailure.CONTENT_READ_FAILED),
            backup.ensureBackup()
        )
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    @Test
    fun ensureBackup_directoryCreationFailure_isFailed() {
        val store = FakeMigrationBackupFileStore(directoryCreatable = false)
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource("abc"), store)

        assertEquals(
            MigrationBackupResult.Failed(MigrationBackupFailure.DIRECTORY_CREATE_FAILED),
            backup.ensureBackup()
        )
        assertEquals(0, store.writeBackupCalls)
    }

    @Test
    fun ensureBackup_backupWriteFailure_isFailed() {
        val store = FakeMigrationBackupFileStore(backupWritable = false)
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource("[]"), store)

        assertEquals(
            MigrationBackupResult.Failed(MigrationBackupFailure.BACKUP_WRITE_FAILED),
            backup.ensureBackup()
        )
        assertNull(store.backupBytes)
    }

    @Test
    fun ensureBackup_sidecarWriteFailure_isFailed_andNextAttemptSeesPartialState() {
        val store = FakeMigrationBackupFileStore(sidecarWritable = false)
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource("[]"), store)

        val first = backup.ensureBackup()

        assertEquals(
            MigrationBackupResult.Failed(MigrationBackupFailure.SIDECAR_WRITE_FAILED),
            first
        )
        // Estado parcial deixado no disco: backup sem sidecar.
        assertNotNull(store.backupBytes)

        // Nova tentativa não conserta nem sobrescreve: reconhece o parcial
        // e bloqueia.
        assertEquals(
            MigrationBackupResult.Inconsistent(MigrationBackupFailure.PARTIAL_ARTIFACTS),
            backup.ensureBackup()
        )
        assertNull(store.sidecarText)
        assertEquals(1, store.writeBackupCalls)
    }

    @Test
    fun ensureBackup_backupReadFailureDuringVerification_isFailed() {
        val store = seededValidStore()
        store.backupReadable = false
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource("abc"), store)

        assertEquals(
            MigrationBackupResult.Failed(MigrationBackupFailure.BACKUP_READ_FAILED),
            backup.ensureBackup()
        )
    }

    @Test
    fun ensureBackup_sidecarReadFailureDuringVerification_isFailed() {
        val store = seededValidStore()
        store.sidecarReadable = false
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource("abc"), store)

        assertEquals(
            MigrationBackupResult.Failed(MigrationBackupFailure.SIDECAR_READ_FAILED),
            backup.ensureBackup()
        )
    }

    @Test
    fun ensureBackup_sourceFailure_doesNotBlockValidExistingBackup() {
        // Captura só é necessária na criação: um par válido existente
        // continua reconhecível mesmo com a fonte local ilegível.
        val store = seededValidStore()
        val source = FakeMigrationBackupSource(json = null)
        val backup = FilePlaylistMigrationBackup(source, store)

        assertEquals(MigrationBackupResult.Reused, backup.ensureBackup())
    }

    // -------------------------------------------------------------------------
    // Preservação dos dados originais
    // -------------------------------------------------------------------------

    @Test
    fun ensureBackup_neverAltersOrClearsLocalContent() {
        val json = """[{"id":"l1","name":"Original","createdAt":1,"coverId":null,"isPublic":true}]"""
        val source = FakeMigrationBackupSource(json)
        val store = FakeMigrationBackupFileStore()
        val backup = FilePlaylistMigrationBackup(source, store)

        backup.ensureBackup()
        backup.ensureBackup()

        // O conteúdo local original permanece integral (a fonte é
        // somente-leitura por contrato) e foi consultada apenas na criação.
        assertEquals(json, source.json)
        assertEquals(1, source.readCalls)
    }

    // -------------------------------------------------------------------------
    // Leitura verificada do snapshot (Fase 3.1)
    // -------------------------------------------------------------------------

    @Test
    fun readVerifiedBackup_afterCreation_returnsExactOriginalJson() {
        val json = """
            [{"id":"l1","name":"Músicas da tarde","createdAt":1700000000000,"coverId":"sunset","isPublic":true},{"id":"l2","name":"Segunda —ação","createdAt":1700000000001,"coverId":null,"isPublic":true}]
        """.trimIndent()
        val store = FakeMigrationBackupFileStore()
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource(json), store)

        assertEquals(MigrationBackupResult.Created, backup.ensureBackup())

        assertVerifiedJson(json, backup.readVerifiedBackup())
        assertArrayEquals(json.toByteArray(Charsets.UTF_8), store.backupBytes)
    }

    @Test
    fun readVerifiedBackup_afterReusedBackup_returnsStoredJsonAndNeverWrites() {
        val json = """[{"id":"l1","name":"Reutilizada","createdAt":1,"coverId":null,"isPublic":true}]"""
        val store = seededValidStoreForJson(json)
        val source = FakeMigrationBackupSource("""[{"id":"outro","name":"Ignorado"}]""")
        val backup = FilePlaylistMigrationBackup(source, store)

        assertEquals(MigrationBackupResult.Reused, backup.ensureBackup())
        assertVerifiedJson(json, backup.readVerifiedBackup())

        assertEquals(0, source.readCalls)
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    @Test
    fun readVerifiedBackup_deliversContentIdenticalToOriginalBytes() {
        // Formatação, espaços e acentos precisam sobreviver exatamente:
        // o snapshot é o texto dos bytes gravados, não uma reconstrução.
        val json = "  [\n  {\"id\":\"l1\",\"name\":\"Ação — ç\",\"createdAt\":1,\"coverId\":null,\"isPublic\":true}\n  ]  "
        val store = FakeMigrationBackupFileStore()
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource(json), store)

        backup.ensureBackup()
        val result = backup.readVerifiedBackup()

        assertVerifiedJson(json, result)
        val verified = result as MigrationBackupReadResult.Verified
        assertArrayEquals(
            store.backupBytes,
            verified.snapshot.json.toByteArray(Charsets.UTF_8)
        )
    }

    @Test
    fun readVerifiedBackup_modifiedContentAfterCreation_isInconsistentAndPreserved() {
        val json = """[{"id":"l1","name":"Original","createdAt":1}]"""
        val store = FakeMigrationBackupFileStore()
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource(json), store)
        assertEquals(MigrationBackupResult.Created, backup.ensureBackup())

        val alteredBytes = """[{"id":"l1","name":"Alterado","createdAt":1}]"""
            .toByteArray(Charsets.UTF_8)
        store.backupBytes = alteredBytes

        assertEquals(
            MigrationBackupReadResult.Inconsistent(MigrationBackupFailure.HASH_MISMATCH),
            backup.readVerifiedBackup()
        )
        // Conteúdo alterado preservado; nenhuma escrita/correção automática.
        assertArrayEquals(alteredBytes, store.backupBytes)
        assertEquals(1, store.writeBackupCalls)
        assertEquals(1, store.writeSidecarCalls)
    }

    @Test
    fun readVerifiedBackup_divergentSidecarHash_isInconsistent() {
        val store = seededValidStore()
        store.sidecarText =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        val backup = FilePlaylistMigrationBackup(
            FakeMigrationBackupSource("ignorado"),
            store
        )

        assertEquals(
            MigrationBackupReadResult.Inconsistent(MigrationBackupFailure.HASH_MISMATCH),
            backup.readVerifiedBackup()
        )
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    @Test
    fun readVerifiedBackup_invalidSidecar_isInconsistentAndPreserved() {
        val store = seededValidStore()
        store.sidecarText = "xyz"
        val backup = FilePlaylistMigrationBackup(
            FakeMigrationBackupSource("ignorado"),
            store
        )

        assertEquals(
            MigrationBackupReadResult.Inconsistent(MigrationBackupFailure.SIDECAR_INVALID),
            backup.readVerifiedBackup()
        )
        assertEquals("xyz", store.sidecarText)
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    @Test
    fun readVerifiedBackup_sidecarAbsent_isInconsistentAndDoesNotDeliverContent() {
        val store = FakeMigrationBackupFileStore()
        store.backupBytes = """[{"id":"l1"}]""".toByteArray(Charsets.UTF_8)
        val backup = FilePlaylistMigrationBackup(
            FakeMigrationBackupSource("ignorado"),
            store
        )

        assertEquals(
            MigrationBackupReadResult.Inconsistent(MigrationBackupFailure.PARTIAL_ARTIFACTS),
            backup.readVerifiedBackup()
        )
        assertNotNull(store.backupBytes)
        assertNull(store.sidecarText)
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    @Test
    fun readVerifiedBackup_backupAbsent_isInconsistentAndDoesNotDeliverContent() {
        val store = FakeMigrationBackupFileStore()
        store.sidecarText =
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        val backup = FilePlaylistMigrationBackup(
            FakeMigrationBackupSource("ignorado"),
            store
        )

        assertEquals(
            MigrationBackupReadResult.Inconsistent(MigrationBackupFailure.PARTIAL_ARTIFACTS),
            backup.readVerifiedBackup()
        )
        assertNull(store.backupBytes)
        assertNotNull(store.sidecarText)
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    @Test
    fun readVerifiedBackup_bothArtifactsAbsent_isFailedMissing() {
        val store = FakeMigrationBackupFileStore()
        val backup = FilePlaylistMigrationBackup(
            FakeMigrationBackupSource("ignorado"),
            store
        )

        assertEquals(
            MigrationBackupReadResult.Failed(MigrationBackupFailure.ARTIFACTS_MISSING),
            backup.readVerifiedBackup()
        )
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    @Test
    fun readVerifiedBackup_backupReadFailure_isFailedExplicitly() {
        val store = seededValidStore()
        store.backupReadable = false
        val backup = FilePlaylistMigrationBackup(
            FakeMigrationBackupSource("ignorado"),
            store
        )

        assertEquals(
            MigrationBackupReadResult.Failed(MigrationBackupFailure.BACKUP_READ_FAILED),
            backup.readVerifiedBackup()
        )
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    @Test
    fun readVerifiedBackup_sidecarReadFailure_isFailedExplicitly() {
        val store = seededValidStore()
        store.sidecarReadable = false
        val backup = FilePlaylistMigrationBackup(
            FakeMigrationBackupSource("ignorado"),
            store
        )

        assertEquals(
            MigrationBackupReadResult.Failed(MigrationBackupFailure.SIDECAR_READ_FAILED),
            backup.readVerifiedBackup()
        )
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    @Test
    fun readVerifiedBackup_secondRead_doesNotAlterArtifactsOrWrite() {
        val json = """[{"id":"l1","name":"Estável","createdAt":1}]"""
        val store = FakeMigrationBackupFileStore()
        val backup = FilePlaylistMigrationBackup(FakeMigrationBackupSource(json), store)
        assertEquals(MigrationBackupResult.Created, backup.ensureBackup())
        val originalBytes = store.backupBytes
        val originalSidecar = store.sidecarText

        val first = backup.readVerifiedBackup()
        val second = backup.readVerifiedBackup()

        assertVerifiedJson(json, first)
        assertVerifiedJson(json, second)
        assertArrayEquals(originalBytes, store.backupBytes)
        assertEquals(originalSidecar, store.sidecarText)
        assertEquals(1, store.writeBackupCalls)
        assertEquals(1, store.writeSidecarCalls)
    }

    @Test
    fun readVerifiedBackup_existingValidBackup_neverReadsLocalStorage() {
        val json = """[{"id":"l1","name":"Backup prevalece","createdAt":1,"coverId":null,"isPublic":true}]"""
        val store = seededValidStoreForJson(json)
        val source = FakeMigrationBackupSource("""[{"id":"local","name":"Nunca lido"}]""")
        val backup = FilePlaylistMigrationBackup(source, store)

        assertVerifiedJson(json, backup.readVerifiedBackup())

        assertEquals(0, source.readCalls)
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    // -------------------------------------------------------------------------
    // Conteúdo semanticamente inválido (checksum não basta)
    // -------------------------------------------------------------------------

    @Test
    fun ensureBackup_invalidLocalSnapshotContent_failsWithoutWritingArtifacts() {
        listOf(
            "{not json",
            """[{"id":"","name":"A","createdAt":1,"coverId":null,"isPublic":true}]""",
            """[{"id":"dup","name":"A","createdAt":1,"coverId":null,"isPublic":true},""" +
                """{"id":"dup","name":"B","createdAt":2,"coverId":null,"isPublic":true}]""",
            """[{"id":"l1","name":"   ","createdAt":1,"coverId":null,"isPublic":true}]"""
        ).forEach { invalidJson ->
            val store = FakeMigrationBackupFileStore()
            val source = FakeMigrationBackupSource(invalidJson)
            val backup = FilePlaylistMigrationBackup(source, store)

            assertEquals(
                "Conteúdo inválido: $invalidJson",
                MigrationBackupResult.Failed(MigrationBackupFailure.CONTENT_INVALID),
                backup.ensureBackup()
            )
            assertNull(store.backupBytes)
            assertNull(store.sidecarText)
            assertEquals(0, store.writeBackupCalls)
            assertEquals(0, store.writeSidecarCalls)
            assertEquals(invalidJson, source.json)
        }
    }

    @Test
    fun ensureBackup_validChecksumWithSemanticallyInvalidContent_isInconsistentAndPreserved() {
        val invalidJson = """[{"id":"dup","name":"A","createdAt":1,"coverId":null,"isPublic":true},""" +
            """{"id":"dup","name":"B","createdAt":2,"coverId":null,"isPublic":true}]"""
        val store = seededValidStoreForJson(invalidJson)
        val originalBytes = store.backupBytes!!.copyOf()
        val originalSidecar = store.sidecarText
        val backup = FilePlaylistMigrationBackup(
            FakeMigrationBackupSource("ignorado"),
            store
        )

        assertEquals(
            MigrationBackupResult.Inconsistent(MigrationBackupFailure.CONTENT_INVALID),
            backup.ensureBackup()
        )
        assertArrayEquals(originalBytes, store.backupBytes)
        assertEquals(originalSidecar, store.sidecarText)
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    @Test
    fun readVerifiedBackup_validChecksumWithSemanticallyInvalidContent_isInconsistentAndPreserved() {
        val invalidJson = """[{"id":"l1","name":"   ","createdAt":1,"coverId":null,"isPublic":true}]"""
        val store = seededValidStoreForJson(invalidJson)
        val originalBytes = store.backupBytes!!.copyOf()
        val originalSidecar = store.sidecarText
        val backup = FilePlaylistMigrationBackup(
            FakeMigrationBackupSource("ignorado"),
            store
        )

        assertEquals(
            MigrationBackupReadResult.Inconsistent(MigrationBackupFailure.CONTENT_INVALID),
            backup.readVerifiedBackup()
        )
        assertArrayEquals(originalBytes, store.backupBytes)
        assertEquals(originalSidecar, store.sidecarText)
        assertEquals(0, store.writeBackupCalls)
        assertEquals(0, store.writeSidecarCalls)
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /** Par válido pré-existente: snapshot vazio "[]" + hash SHA-256 conhecido. */
    private fun seededValidStore(): FakeMigrationBackupFileStore {
        val store = FakeMigrationBackupFileStore()
        store.backupBytes = "[]".toByteArray(Charsets.UTF_8)
        store.sidecarText =
            "4f53cda18c2baa0c0354bb5f9a3ecbe5ed12ab4d8e11ba873c2f11161202b945"
        return store
    }

    /** Par válido pré-existente com o JSON informado e hash dos seus bytes. */
    private fun seededValidStoreForJson(json: String): FakeMigrationBackupFileStore {
        val store = FakeMigrationBackupFileStore()
        val bytes = json.toByteArray(Charsets.UTF_8)
        store.backupBytes = bytes
        store.sidecarText = MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
        return store
    }

    private fun assertVerifiedJson(
        expectedJson: String,
        result: MigrationBackupReadResult
    ) {
        assertTrue(
            "Resultado deveria ser Verified: $result",
            result is MigrationBackupReadResult.Verified
        )
        assertEquals(
            expectedJson,
            (result as MigrationBackupReadResult.Verified).snapshot.json
        )
    }
}

/** Fonte falsa: devolve o JSON configurado; null simula falha de captura. */
private class FakeMigrationBackupSource(
    var json: String? = "[]"
) : MigrationBackupSource {

    var readCalls = 0
        private set

    override fun readLocalPlaylistsJson(): String? {
        readCalls++
        return json
    }
}

/**
 * Store falso do par de arquivos: persiste em memória, respeita criação
 * exclusiva e permite injetar falhas de diretório/escrita/leitura.
 */
private class FakeMigrationBackupFileStore(
    var directoryCreatable: Boolean = true,
    var backupWritable: Boolean = true,
    var sidecarWritable: Boolean = true,
    var backupReadable: Boolean = true,
    var sidecarReadable: Boolean = true
) : MigrationBackupFileStore {

    var backupBytes: ByteArray? = null
    var sidecarText: String? = null

    var ensureDirectoryCalls = 0
        private set

    var writeBackupCalls = 0
        private set

    var writeSidecarCalls = 0
        private set

    override fun ensureDirectory(): Boolean {
        ensureDirectoryCalls++
        return directoryCreatable
    }

    override fun backupFileExists(): Boolean = backupBytes != null

    override fun sidecarFileExists(): Boolean = sidecarText != null

    override fun readBackupBytes(): ByteArray? =
        if (backupReadable) backupBytes else null

    override fun readSidecarText(): String? =
        if (sidecarReadable) sidecarText else null

    override fun writeBackupNew(bytes: ByteArray): Boolean {
        writeBackupCalls++

        if (!backupWritable || backupBytes != null) return false

        backupBytes = bytes
        return true
    }

    override fun writeSidecarNew(text: String): Boolean {
        writeSidecarCalls++

        if (!sidecarWritable || sidecarText != null) return false

        sidecarText = text
        return true
    }
}