package com.paulolevill.listen.mobile.data.playlist

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Testes de conformidade do [FakePlaylistMigrationStore] com o contrato
 * de [PlaylistMigrationStore].
 *
 * O fake é a base dos testes do coordinator nas próximas etapas; estes
 * casos garantem que ele observa o mesmo comportamento do store de
 * produção: resultados explícitos de leitura/escrita, substituição
 * atômica do run, atualização de um item sem perder os demais e
 * indisponibilidade da instância após falha de gravação.
 */
class FakePlaylistMigrationStoreTest {

    @Test
    fun freshStore_loadsNotFound() {
        val store = FakePlaylistMigrationStore()

        assertEquals(MigrationLoadResult.NotFound, store.loadRun())
        assertEquals(1, store.loadCalls)
        assertEquals(0, store.saveCalls)
    }

    @Test
    fun save_thenLoad_returnsFoundRun() {
        val store = FakePlaylistMigrationStore()
        val run = runWith(item("a", MigrationItemStatus.PENDING))

        assertEquals(MigrationSaveResult.Saved, store.saveRun(run))
        assertEquals(MigrationLoadResult.Found(run), store.loadRun())
        assertEquals(1, store.saveCalls)
    }

    @Test
    fun saveReplacesPreviousRun() {
        val store = FakePlaylistMigrationStore()
        store.saveRun(runWith(item("a", MigrationItemStatus.PENDING)))

        val updated = runWith(
            item("a", MigrationItemStatus.DONE, remoteId = "remote-a")
        )
        assertEquals(MigrationSaveResult.Saved, store.saveRun(updated))

        assertEquals(MigrationLoadResult.Found(updated), store.loadRun())
        assertEquals(2, store.saveCalls)
    }

    @Test
    fun updateOneItem_preservesOthers() {
        val store = FakePlaylistMigrationStore()
        store.saveRun(
            runWith(
                item("a", MigrationItemStatus.DONE, remoteId = "remote-a"),
                item("b", MigrationItemStatus.PENDING),
                item("c", MigrationItemStatus.DONE, remoteId = "remote-c")
            )
        )

        val current = (store.loadRun() as MigrationLoadResult.Found).run

        store.saveRun(
            current.copy(
                items = current.items.map {
                    if (it.localId == "b") it.copy(status = MigrationItemStatus.SENT) else it
                }
            )
        )

        val final = (store.loadRun() as MigrationLoadResult.Found).run
        assertEquals(MigrationItemStatus.SENT, final.items[1].status)
        assertEquals("remote-a", final.items[0].remoteId)
        assertEquals("remote-c", final.items[2].remoteId)
    }

    @Test
    fun failSave_returnsFailed_andMakesInstanceUnavailable() {
        val store = FakePlaylistMigrationStore()
        store.saveRun(runWith(item("a", MigrationItemStatus.PENDING)))

        store.failSave = true

        assertEquals(
            MigrationSaveResult.Failed,
            store.saveRun(runWith(item("a", MigrationItemStatus.SENT)))
        )

        // A instância indisponível não serve leitura como confirmação...
        assertEquals(MigrationLoadResult.Unavailable, store.loadRun())

        // ...e novas escritas não prosseguem, mesmo com o hook desfeito:
        // a recuperação é a recriação, não o retry automático.
        store.failSave = false
        assertEquals(
            MigrationSaveResult.Failed,
            store.saveRun(runWith(item("a", MigrationItemStatus.DONE, remoteId = "r")))
        )
        assertEquals(MigrationLoadResult.Unavailable, store.loadRun())
    }

    @Test
    fun corrupted_loadReturnsCorrupted_withoutErasing() {
        val store = FakePlaylistMigrationStore()
        val run = runWith(item("a", MigrationItemStatus.SENT))
        store.saveRun(run)

        store.corrupted = true

        // Corrupção nunca é interpretada como ausência...
        assertEquals(MigrationLoadResult.Corrupted, store.loadRun())
        // ...e leituras repetidas permanecem Corrupted (sem run vazio).
        assertEquals(MigrationLoadResult.Corrupted, store.loadRun())

        // Desfeito o hook, o registro permanece recuperável: nada foi
        // apagado nem sobrescrito pela leitura corrompida.
        store.corrupted = false
        assertEquals(MigrationLoadResult.Found(run), store.loadRun())
    }

    private fun runWith(vararg items: MigrationItem) = MigrationRun(
        targetUserId = "user-1",
        status = MigrationRunStatus.IN_PROGRESS,
        startedAtUtc = 1000L,
        updatedAtUtc = 2000L,
        items = items.toList()
    )

    private fun item(
        localId: String,
        status: MigrationItemStatus,
        remoteId: String? = null
    ) = MigrationItem(
        localId = localId,
        name = "Playlist $localId",
        coverId = null,
        isPublic = true,
        status = status,
        remoteId = remoteId
    )
}