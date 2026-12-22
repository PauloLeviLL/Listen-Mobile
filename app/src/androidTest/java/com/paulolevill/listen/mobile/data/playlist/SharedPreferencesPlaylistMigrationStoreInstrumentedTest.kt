package com.paulolevill.listen.mobile.data.playlist

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.Before
import org.junit.runner.RunWith

/**
 * Instrumented test do [SharedPreferencesPlaylistMigrationStore] real.
 *
 * Valida o contrato de persistência com SharedPreferences de verdade:
 * confirmação da gravação (commit), estado inicial ausente, recuperação
 * do estado completo após recriação do store, fidelidade de todos os
 * estados individuais e — o ponto crítico da C4 — o tratamento de
 * payload corrompido sem apagar o registro nem fabricar run vazio.
 *
 * A indisponibilidade da instância após commit() não confirmado não é
 * simulável em dispositivo; é coberta pelos testes JVM via seam
 * [MigrationRunStorage].
 *
 * A chave do run é fixa ("run"), então o arquivo é limpo entre os testes.
 * Os nomes do arquivo/chave repetem os do store de produção de propósito
 * (caso contrário não seria possível corromper o payload por fora).
 *
 * Run with:
 * .\gradlew.bat :app:connectedDebugAndroidTest --tests com.paulolevill.listen.mobile.data.playlist.SharedPreferencesPlaylistMigrationStoreInstrumentedTest
 *
 * Requires a connected device/emulator.
 */
@RunWith(AndroidJUnit4::class)
class SharedPreferencesPlaylistMigrationStoreInstrumentedTest {

    private val context: Context =
        InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun setUp() {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun load_withoutData_returnsNotFound() {
        val store = SharedPreferencesPlaylistMigrationStore(context)

        // Ausência de dados é estado inicial válido — e não corrupção.
        assertEquals(MigrationLoadResult.NotFound, store.loadRun())
    }

    @Test
    fun saveRun_onRealPreferences_returnsSaved() {
        val store = SharedPreferencesPlaylistMigrationStore(context)

        assertEquals(MigrationSaveResult.Saved, store.saveRun(fullRun()))
    }

    @Test
    fun save_thenLoadAcrossInstances_recoversFullState() {
        val run = fullRun()

        assertEquals(
            MigrationSaveResult.Saved,
            SharedPreferencesPlaylistMigrationStore(context).saveRun(run)
        )

        // "Recriação do store": nova instância sobre o mesmo arquivo.
        val recovered = SharedPreferencesPlaylistMigrationStore(context).loadRun()

        assertEquals(MigrationLoadResult.Found(run), recovered)
    }

    @Test
    fun updateOneItem_preservesOthersAcrossInstances() {
        val store = SharedPreferencesPlaylistMigrationStore(context)
        store.saveRun(
            runWith(
                item("a", MigrationItemStatus.DONE, remoteId = "remote-a"),
                item("b", MigrationItemStatus.PENDING),
                item("c", MigrationItemStatus.DONE, remoteId = "remote-c")
            )
        )

        val current = (SharedPreferencesPlaylistMigrationStore(context).loadRun()
            as MigrationLoadResult.Found).run
        assertEquals(3, current.items.size)

        SharedPreferencesPlaylistMigrationStore(context).saveRun(
            current.copy(
                items = current.items.map {
                    if (it.localId == "b") it.copy(status = MigrationItemStatus.SENT) else it
                }
            )
        )

        val final = (SharedPreferencesPlaylistMigrationStore(context).loadRun()
            as MigrationLoadResult.Found).run
        assertEquals(MigrationItemStatus.SENT, final.items[1].status)
        assertEquals("remote-a", final.items[0].remoteId)
        assertEquals("remote-c", final.items[2].remoteId)
        assertEquals("user-1", final.targetUserId)
    }

    @Test
    fun allItemStatuses_persist() {
        val items = MigrationItemStatus.entries.mapIndexed { index, status ->
            item(
                "l$index",
                status,
                remoteId = if (status == MigrationItemStatus.DONE) "r$index" else null
            )
        }

        SharedPreferencesPlaylistMigrationStore(context).saveRun(
            MigrationRun(
                targetUserId = "user-1",
                status = MigrationRunStatus.IN_PROGRESS,
                startedAtUtc = 0L,
                updatedAtUtc = 0L,
                items = items
            )
        )

        val recovered = (SharedPreferencesPlaylistMigrationStore(context).loadRun()
            as MigrationLoadResult.Found).run

        assertEquals(
            MigrationItemStatus.entries.toList(),
            recovered.items.map { it.status }
        )
    }

    @Test
    fun corruptedPayload_loadReturnsCorrupted_andPreservesStoredData() {
        val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        preferences.edit()
            .putString(KEY_RUN, "{payload corrompido")
            .commit()

        val store = SharedPreferencesPlaylistMigrationStore(context)

        // Falha de leitura é controlada, explícita e nunca vira ausência...
        assertEquals(MigrationLoadResult.Corrupted, store.loadRun())

        // ...o conteúdo permanece intacto após a leitura...
        assertEquals("{payload corrompido", preferences.getString(KEY_RUN, null))

        // ...a leitura não cria nem persiste um run vazio.
        assertEquals(MigrationLoadResult.Corrupted, store.loadRun())
        assertEquals("{payload corrompido", preferences.getString(KEY_RUN, null))
    }

    private fun fullRun() = MigrationRun(
        targetUserId = "user-1",
        status = MigrationRunStatus.IN_PROGRESS,
        startedAtUtc = 1000L,
        updatedAtUtc = 2000L,
        preMigrationSnapshot = listOf(
            RemotePlaylistSnapshot(id = "r1", name = "Existente", trackCount = 2)
        ),
        items = listOf(
            item("l1", MigrationItemStatus.DONE, remoteId = "remote-l1"),
            item("l2", MigrationItemStatus.SENT),
            item("l3", MigrationItemStatus.PENDING)
        )
    )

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

    private companion object {
        const val PREFS_NAME = "listen_playlist_migration"
        const val KEY_RUN = "run"
    }
}