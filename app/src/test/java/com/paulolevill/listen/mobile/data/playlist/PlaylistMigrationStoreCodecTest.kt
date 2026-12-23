package com.paulolevill.listen.mobile.data.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Testes do round-trip de serialização do run de migração.
 *
 * Validam o comportamento observável do contrato de persistência na seam
 * de codificação usada pelo store de produção: recuperação fiel do
 * estado completo, preservação do mapeamento localId → remoteId,
 * fidelidade de todos os estados individuais e tratamento controlado de
 * payloads corrompidos ou incompatíveis (null, nunca exceção).
 */
class PlaylistMigrationStoreCodecTest {

    @Test
    fun fullRun_roundTrips() {
        val run = MigrationRun(
            targetUserId = "user-1",
            status = MigrationRunStatus.IN_PROGRESS,
            startedAtUtc = 1000L,
            updatedAtUtc = 2000L,
            preMigrationSnapshot = listOf(
                RemotePlaylistSnapshot(id = "r1", name = "Existente", trackCount = 3)
            ),
            items = listOf(
                MigrationItem(
                    localId = "l1",
                    name = "Minha playlist",
                    coverId = "sunset",
                    isPublic = true,
                    status = MigrationItemStatus.DONE,
                    remoteId = "r2"
                ),
                MigrationItem(
                    localId = "l2",
                    name = "Sem capa",
                    coverId = null,
                    isPublic = true,
                    status = MigrationItemStatus.PENDING,
                    lastError = "falha anterior"
                )
            )
        )

        val decoded = PlaylistMigrationCodec.decode(PlaylistMigrationCodec.encode(run))

        assertEquals(run, decoded)
    }

    @Test
    fun allItemStatuses_surviveRoundTrip() {
        val items = MigrationItemStatus.entries.mapIndexed { index, status ->
            MigrationItem(
                localId = "l$index",
                name = "Playlist $index",
                coverId = null,
                isPublic = true,
                status = status,
                remoteId = if (status == MigrationItemStatus.DONE) "r$index" else null
            )
        }
        val run = MigrationRun(
            targetUserId = "u",
            status = MigrationRunStatus.IN_PROGRESS,
            startedAtUtc = 0L,
            updatedAtUtc = 0L,
            preMigrationSnapshot = emptyList(),
            items = items
        )

        val decoded = PlaylistMigrationCodec.decode(PlaylistMigrationCodec.encode(run))

        assertEquals(
            MigrationItemStatus.entries.toList(),
            decoded?.items?.map { it.status }
        )
    }

    @Test
    fun runStatuses_surviveRoundTrip() {
        MigrationRunStatus.entries.forEach { status ->
            val run = MigrationRun(
                targetUserId = "u",
                status = status,
                startedAtUtc = 0L,
                updatedAtUtc = 0L,
                preMigrationSnapshot = emptyList()
            )

            val decoded = PlaylistMigrationCodec.decode(PlaylistMigrationCodec.encode(run))

            assertEquals(status, decoded?.status)
        }
    }

    @Test
    fun localIdToRemoteIdMapping_isPreserved() {
        val run = runWith(
            item("a", MigrationItemStatus.DONE, remoteId = "remote-a"),
            item("b", MigrationItemStatus.DONE, remoteId = "remote-b"),
            item("c", MigrationItemStatus.PENDING)
        )

        val decoded = PlaylistMigrationCodec.decode(PlaylistMigrationCodec.encode(run))

        assertEquals(
            mapOf("a" to "remote-a", "b" to "remote-b", "c" to null),
            decoded?.items?.associate { it.localId to it.remoteId }
        )
    }

    @Test
    fun updatingOneItem_preservesOthersAndRunState() {
        val run = runWith(
            item("a", MigrationItemStatus.DONE, remoteId = "remote-a"),
            item("b", MigrationItemStatus.PENDING),
            item("c", MigrationItemStatus.DONE, remoteId = "remote-c")
        )
        val decoded = PlaylistMigrationCodec.decode(PlaylistMigrationCodec.encode(run))
        assertNotNull(decoded)

        val updated = decoded!!.copy(
            items = decoded.items.map {
                if (it.localId == "b") it.copy(status = MigrationItemStatus.SENT) else it
            }
        )

        val final = PlaylistMigrationCodec.decode(PlaylistMigrationCodec.encode(updated))

        // Item alterado refletido...
        assertEquals(MigrationItemStatus.SENT, final?.items?.get(1)?.status)
        // ...demais itens e metadados do run inalterados.
        assertEquals(MigrationItemStatus.DONE, final?.items?.get(0)?.status)
        assertEquals("remote-a", final?.items?.get(0)?.remoteId)
        assertEquals(MigrationItemStatus.DONE, final?.items?.get(2)?.status)
        assertEquals("remote-c", final?.items?.get(2)?.remoteId)
        assertEquals(run.targetUserId, final?.targetUserId)
        assertEquals(run.status, final?.status)
        assertEquals(run.startedAtUtc, final?.startedAtUtc)
    }

    @Test
    fun corruptedPayload_decodesToNull() {
        assertNull(PlaylistMigrationCodec.decode("{not json"))
        assertNull(PlaylistMigrationCodec.decode(""))
        // Tipo inesperado em campo conhecido.
        assertNull(PlaylistMigrationCodec.decode("""{"targetUserId":123}"""))
        // Enum desconhecido (formato de versão futura incompatível).
        assertNull(
            PlaylistMigrationCodec.decode(
                """{"targetUserId":"u","status":"FUTURE","startedAtUtc":0,"updatedAtUtc":0}"""
            )
        )
    }

    @Test
    fun unknownKeys_areIgnored() {
        val raw = """
            {
              "targetUserId":"u",
              "status":"IN_PROGRESS",
              "startedAtUtc":0,
              "updatedAtUtc":0,
              "futureField":"x",
              "items":[]
            }
        """.trimIndent()

        val decoded = PlaylistMigrationCodec.decode(raw)

        assertNotNull(decoded)
        assertEquals("u", decoded?.targetUserId)
    }

    @Test
    fun missingOptionalFields_useDefaults() {
        val raw = """
            {"targetUserId":"u","status":"IN_PROGRESS","startedAtUtc":1,"updatedAtUtc":2}
        """.trimIndent()

        val decoded = PlaylistMigrationCodec.decode(raw)

        assertNotNull(decoded)
        assertNull(decoded?.preMigrationSnapshot)
        assertTrue(decoded?.items.isNullOrEmpty())
        assertEquals(MigrationRunStatus.IN_PROGRESS, decoded?.status)
    }

    @Test
    fun emptyItemsAndNullSnapshot_roundTrip() {
        val run = MigrationRun(
            targetUserId = "u",
            status = MigrationRunStatus.IN_PROGRESS,
            startedAtUtc = 5L,
            updatedAtUtc = 6L
        )

        val decoded = PlaylistMigrationCodec.decode(PlaylistMigrationCodec.encode(run))

        assertEquals(run, decoded)
        assertTrue(decoded?.items.isNullOrEmpty())
    }

    private fun runWith(vararg items: MigrationItem) = MigrationRun(
        targetUserId = "user-1",
        status = MigrationRunStatus.IN_PROGRESS,
        startedAtUtc = 1000L,
        updatedAtUtc = 2000L,
        preMigrationSnapshot = emptyList(),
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