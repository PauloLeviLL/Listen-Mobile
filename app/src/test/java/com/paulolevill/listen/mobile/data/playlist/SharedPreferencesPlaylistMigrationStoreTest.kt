package com.paulolevill.listen.mobile.data.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Testes do store de produção na JVM, via seam [MigrationRunStorage].
 *
 * Cobrem o contrato completo de leitura/escrita — incluindo commit() não
 * confirmado, que não é simulável em dispositivo — e as garantias de
 * segurança do journal da migração:
 * - falha de gravação nunca vira intenção SENT durável;
 * - nenhuma leitura posterior usa o estado em memória como evidência;
 * - corrupção nunca vira ausência nem apaga o conteúdo;
 * - leitura nunca grava; falha nunca cria run vazio.
 */
class SharedPreferencesPlaylistMigrationStoreTest {

    // -------------------------------------------------------------------------
    // Escrita confirmada
    // -------------------------------------------------------------------------

    @Test
    fun saveRun_commitConfirmed_returnsSaved() {
        val storage = FakeMigrationRunStorage()
        val store = SharedPreferencesPlaylistMigrationStore(storage)

        val result = store.saveRun(sampleRun())

        assertEquals(MigrationSaveResult.Saved, result)
        assertEquals(1, storage.writeCalls)
    }

    @Test
    fun saveRun_commitConfirmed_persistsFullPayload() {
        val storage = FakeMigrationRunStorage()
        val store = SharedPreferencesPlaylistMigrationStore(storage)
        val run = sampleRun()

        store.saveRun(run)

        // Consistência do JSON completo: o payload recuperado é o run inteiro.
        val payload = storage.content
        assertTrue(payload != null)
        assertEquals(run, PlaylistMigrationCodec.decode(payload!!))
    }

    @Test
    fun saveRun_commitConfirmed_thenLoad_returnsFound() {
        val storage = FakeMigrationRunStorage()
        val store = SharedPreferencesPlaylistMigrationStore(storage)
        val run = sampleRun()

        assertEquals(MigrationSaveResult.Saved, store.saveRun(run))
        assertEquals(MigrationLoadResult.Found(run), store.loadRun())
    }

    // -------------------------------------------------------------------------
    // Escrita não confirmada (commit() == false)
    // -------------------------------------------------------------------------

    @Test
    fun saveRun_commitFailed_returnsFailed() {
        val storage = FakeMigrationRunStorage(writeConfirmed = false)
        val store = SharedPreferencesPlaylistMigrationStore(storage)

        val result = store.saveRun(sampleRun())

        assertEquals(MigrationSaveResult.Failed, result)
    }

    @Test
    fun saveRun_commitFailed_doesNotServeFoundFromMemoryAlone() {
        // Simula o comportamento do Android: a memória recebe o novo valor
        // mesmo quando o commit falha. Nenhuma leitura posterior pode
        // tratá-la como confirmação de durabilidade.
        val storage = FakeMigrationRunStorage(
            writeConfirmed = false,
            updateMemoryOnFailure = true
        )
        val store = SharedPreferencesPlaylistMigrationStore(storage)

        assertEquals(MigrationSaveResult.Failed, store.saveRun(sampleRun()))

        assertEquals(MigrationLoadResult.Unavailable, store.loadRun())
        assertEquals(MigrationLoadResult.Unavailable, store.loadRun())
    }

    @Test
    fun saveRun_afterFailure_storeDoesNotProceedAsIntact() {
        val storage = FakeMigrationRunStorage(writeConfirmed = false)
        val store = SharedPreferencesPlaylistMigrationStore(storage)

        assertEquals(MigrationSaveResult.Failed, store.saveRun(sampleRun()))

        // Mesmo com a "disco" voltando a confirmar, a instância já
        // indisponível não prossegue: não há retry automático.
        storage.writeConfirmed = true
        assertEquals(MigrationSaveResult.Failed, store.saveRun(sampleRun()))
        assertEquals(MigrationLoadResult.Unavailable, store.loadRun())
    }

    @Test
    fun saveRun_afterFailure_recreationReadsPersistentLayerOnly() {
        // Recuperação controlada: nova instância sobre a camada
        // persistente. Como a escrita falhou, nada foi confirmado — a
        // leitura recomeça pelo estado real do disco (aqui, vazio).
        val storage = FakeMigrationRunStorage(writeConfirmed = false)
        val failedStore = SharedPreferencesPlaylistMigrationStore(storage)
        failedStore.saveRun(sampleRun())

        val recreated = SharedPreferencesPlaylistMigrationStore(storage)

        assertEquals(MigrationLoadResult.NotFound, recreated.loadRun())

        // Camada persistente saudável na recuperação (ex.: processo novo).
        storage.writeConfirmed = true
        assertEquals(MigrationSaveResult.Saved, recreated.saveRun(sampleRun()))
        assertEquals(
            MigrationLoadResult.Found(sampleRun()),
            recreated.loadRun()
        )
    }

    @Test
    fun saveRun_commitFailed_doesNotFabricateEmptyRun() {
        val storage = FakeMigrationRunStorage(writeConfirmed = false)
        val store = SharedPreferencesPlaylistMigrationStore(storage)

        store.saveRun(sampleRun())

        // A falha não provoca gravação adicional nem run vazio inicial:
        // apenas a tentativa única, sem conteúdo confirmado.
        assertEquals(1, storage.writeCalls)
        assertNull(storage.content)
        assertEquals(MigrationLoadResult.Unavailable, store.loadRun())
    }

    // -------------------------------------------------------------------------
    // Leitura
    // -------------------------------------------------------------------------

    @Test
    fun loadRun_withoutKey_returnsNotFound_andNeverWrites() {
        val storage = FakeMigrationRunStorage()
        val store = SharedPreferencesPlaylistMigrationStore(storage)

        assertEquals(MigrationLoadResult.NotFound, store.loadRun())
        assertEquals(0, storage.writeCalls)
    }

    @Test
    fun loadRun_validJson_returnsFound() {
        val run = sampleRun()
        val storage = FakeMigrationRunStorage()
        storage.content = PlaylistMigrationCodec.encode(run)
        val store = SharedPreferencesPlaylistMigrationStore(storage)

        assertEquals(MigrationLoadResult.Found(run), store.loadRun())
    }

    @Test
    fun loadRun_corruptedJson_returnsCorrupted_andPreservesContent() {
        val corruptedPayload = "{json inválido"
        val storage = FakeMigrationRunStorage()
        storage.content = corruptedPayload
        val store = SharedPreferencesPlaylistMigrationStore(storage)

        assertEquals(MigrationLoadResult.Corrupted, store.loadRun())

        // Conteúdo intacto; a leitura não reescreve nem apaga.
        assertEquals(corruptedPayload, storage.content)
        assertEquals(0, storage.writeCalls)

        // Leitura repetida permanece Corrupted: corrupção nunca vira
        // ausência e não gera run vazio automaticamente.
        assertEquals(MigrationLoadResult.Corrupted, store.loadRun())
        assertEquals(corruptedPayload, storage.content)
    }

    @Test
    fun loadRun_unknownEnum_returnsCorrupted() {
        val storage = FakeMigrationRunStorage()
        storage.content = """
            {"targetUserId":"u","status":"FUTURE_STATUS","startedAtUtc":0,"updatedAtUtc":0}
        """.trimIndent()
        val store = SharedPreferencesPlaylistMigrationStore(storage)

        assertEquals(MigrationLoadResult.Corrupted, store.loadRun())
    }

    @Test
    fun loadRun_incompatibleStructure_returnsCorrupted() {
        val storage = FakeMigrationRunStorage()
        storage.content = """{"targetUserId":123}"""
        val store = SharedPreferencesPlaylistMigrationStore(storage)

        assertEquals(MigrationLoadResult.Corrupted, store.loadRun())
    }

    @Test
    fun loadRun_semanticallyInvalidPayload_returnsCorruptedAndPreservesBytes() {
        // JSON estruturalmente válido, mas com run semanticamente inválido
        // (COMPLETED com item PENDING). A leitura deve rejeitá-lo como
        // corrupção sem sobrescrever nem apagar os bytes persistidos.
        val invalidRun = sampleRun().copy(
            status = MigrationRunStatus.COMPLETED,
            items = listOf(
                sampleRun().items.single().copy(status = MigrationItemStatus.PENDING)
            )
        )
        val raw = PlaylistMigrationCodec.encode(invalidRun)
        val storage = FakeMigrationRunStorage()
        storage.content = raw
        val store = SharedPreferencesPlaylistMigrationStore(storage)

        assertEquals(MigrationLoadResult.Corrupted, store.loadRun())
        assertEquals(raw, storage.content)
        assertEquals(0, storage.writeCalls)

        // Corrupção semântica nunca vira ausência nem é "reparada".
        assertEquals(MigrationLoadResult.Corrupted, store.loadRun())
        assertEquals(raw, storage.content)
        assertEquals(0, storage.writeCalls)
    }

    private fun sampleRun() = MigrationRun(
        targetUserId = "user-1",
        status = MigrationRunStatus.IN_PROGRESS,
        startedAtUtc = 1000L,
        updatedAtUtc = 2000L,
        preMigrationSnapshot = listOf(
            RemotePlaylistSnapshot(id = "r1", name = "Existente", trackCount = 0)
        ),
        items = listOf(
            MigrationItem(
                localId = "l1",
                name = "Minha playlist",
                coverId = "sunset",
                isPublic = true,
                status = MigrationItemStatus.SENT
            )
        )
    )
}

/**
 * Storage falso da seam [MigrationRunStorage]: simula confirmação (ou não)
 * do commit() e a divergência memória×disco do Android quando
 * [updateMemoryOnFailure] está ativo, sem dispositivo.
 */
private class FakeMigrationRunStorage(
    var writeConfirmed: Boolean = true,
    var updateMemoryOnFailure: Boolean = false
) : MigrationRunStorage {

    var content: String? = null

    var readCalls = 0
        private set

    var writeCalls = 0
        private set

    override fun read(): String? {
        readCalls++
        return content
    }

    override fun write(payload: String): Boolean {
        writeCalls++

        // Em produção a memória é atualizada durante o commit mesmo quando
        // a gravação em disco falha; reproduzimos isso com o flag.
        if (writeConfirmed || updateMemoryOnFailure) {
            content = payload
        }

        return writeConfirmed
    }
}