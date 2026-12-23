package com.paulolevill.listen.mobile.data.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Testes determinísticos da validação semântica do journal e do snapshot
 * local de playlists.
 *
 * Cobrem estados legítimos de recuperação, combinações impossíveis por
 * status, duplicidades e referências inconsistentes entre run, snapshot
 * inicial e itens. Nenhum conteúdo é corrigido: um run inválido decodifica
 * para null.
 */
class PlaylistMigrationSemanticValidationTest {

    // -------------------------------------------------------------------------
    // Journal: estados legítimos
    // -------------------------------------------------------------------------

    @Test
    fun validJournal_acceptsEveryLegitimateState() {
        val validRuns = listOf(
            // Run novo sem snapshot ainda capturado, todos os itens PENDING.
            MigrationRun(
                targetUserId = "u1",
                status = MigrationRunStatus.IN_PROGRESS,
                startedAtUtc = 1L,
                updatedAtUtc = 2L,
                preMigrationSnapshot = null,
                items = listOf(
                    item("l1", PENDING),
                    item("l2", PENDING)
                )
            ),
            // Run em andamento com snapshot vazio e todos os estados de item
            // que a recuperação pode produzir.
            MigrationRun(
                targetUserId = "u1",
                status = MigrationRunStatus.IN_PROGRESS,
                startedAtUtc = 1L,
                updatedAtUtc = 2L,
                preMigrationSnapshot = listOf(
                    RemotePlaylistSnapshot("initial", "Existente", 2)
                ),
                items = listOf(
                    item("l1", PENDING),
                    item("l2", SENT),
                    item("l3", AMBIGUOUS),
                    item("l4", FAILED, lastError = "create_rejected"),
                    item("l5", SKIPPED),
                    item(
                        "l6",
                        DONE,
                        remoteId = "remote-6",
                        lastError = "cover_mirror_failed"
                    )
                )
            ),
            // Falha de capa pendente mantém o run recuperável.
            MigrationRun(
                targetUserId = "u1",
                status = MigrationRunStatus.IN_PROGRESS,
                startedAtUtc = 1L,
                updatedAtUtc = 2L,
                preMigrationSnapshot = emptyList(),
                items = listOf(
                    item(
                        "l1",
                        DONE,
                        remoteId = "r1",
                        lastError = "cover_mirror_failed"
                    )
                )
            ),
            // Run concluído pode conter DONE, FAILED e SKIPPED resolvidos.
            MigrationRun(
                targetUserId = "u1",
                status = MigrationRunStatus.COMPLETED,
                startedAtUtc = 1L,
                updatedAtUtc = 2L,
                preMigrationSnapshot = emptyList(),
                items = listOf(
                    item("l1", DONE, remoteId = "r1"),
                    item("l2", FAILED, lastError = "create_rejected"),
                    item("l3", SKIPPED)
                )
            ),
            // Migração sem playlists locais também é um concluído legítimo.
            MigrationRun(
                targetUserId = "u1",
                status = MigrationRunStatus.COMPLETED,
                startedAtUtc = 1L,
                updatedAtUtc = 2L,
                preMigrationSnapshot = emptyList(),
                items = emptyList()
            )
        )

        validRuns.forEachIndexed { index, run ->
            val decoded = PlaylistMigrationCodec.decode(
                PlaylistMigrationCodec.encode(run)
            )
            assertNotNull("Estado legítimo $index foi rejeitado", decoded)
            assertEquals(run, decoded)
        }
    }

    // -------------------------------------------------------------------------
    // Journal: COMPLETED com itens não resolvidos
    // -------------------------------------------------------------------------

    @Test
    fun completedWithPending_rejected() {
        assertNull(decode(completedRun(item("l1", PENDING))))
    }

    @Test
    fun completedWithSent_rejected() {
        assertNull(decode(completedRun(item("l1", SENT))))
    }

    @Test
    fun completedWithAmbiguous_rejected() {
        assertNull(decode(completedRun(item("l1", AMBIGUOUS))))
    }

    @Test
    fun completedWithDoneCoverFailure_rejected() {
        assertNull(
            decode(
                completedRun(
                    item(
                        "l1",
                        DONE,
                        remoteId = "r1",
                        lastError = "cover_mirror_failed"
                    )
                )
            )
        )
    }

    // -------------------------------------------------------------------------
    // Journal: identidade e referências
    // -------------------------------------------------------------------------

    @Test
    fun doneWithoutValidRemoteId_rejected() {
        listOf(null, "", "   ").forEach { remoteId ->
            assertNull(
                "DONE com remoteId='$remoteId' deveria ser inválido",
                decode(inProgressRun(item("l1", DONE, remoteId = remoteId)))
            )
        }
    }

    @Test
    fun duplicateLocalIds_rejected() {
        assertNull(
            decode(
                inProgressRun(
                    item("dup", PENDING),
                    item("dup", SENT)
                )
            )
        )
    }

    @Test
    fun duplicateRemoteIds_rejected() {
        assertNull(
            decode(
                inProgressRun(
                    item("l1", DONE, remoteId = "same"),
                    item("l2", DONE, remoteId = "same")
                )
            )
        )
    }

    @Test
    fun initialSnapshotMissingWhenRequired_rejected() {
        listOf(
            item("l1", SENT),
            item("l2", DONE, remoteId = "r2"),
            item("l3", AMBIGUOUS),
            item("l4", FAILED),
            item("l5", SKIPPED)
        ).forEach { nonPendingItem ->
            assertNull(
                "Snapshot ausente com ${nonPendingItem.status} deveria ser inválido",
                decode(
                    MigrationRun(
                        targetUserId = "u1",
                        status = MigrationRunStatus.IN_PROGRESS,
                        startedAtUtc = 1L,
                        updatedAtUtc = 2L,
                        preMigrationSnapshot = null,
                        items = listOf(nonPendingItem)
                    )
                )
            )
        }

        assertNull(
            decode(
                MigrationRun(
                    targetUserId = "u1",
                    status = MigrationRunStatus.COMPLETED,
                    startedAtUtc = 1L,
                    updatedAtUtc = 2L,
                    preMigrationSnapshot = null,
                    items = emptyList()
                )
            )
        )
    }

    @Test
    fun invalidExecutionAndUserIds_rejected() {
        assertNull(decode(inProgressRun().copy(targetUserId = "")))
        assertNull(decode(inProgressRun().copy(targetUserId = "   ")))
        assertNull(decode(inProgressRun(item("", PENDING))))
        assertNull(decode(inProgressRun(item("   ", PENDING))))
        assertNull(
            decode(
                inProgressRun(item("l1", PENDING)).copy(
                    preMigrationSnapshot = listOf(
                        RemotePlaylistSnapshot("", "Existente", 0)
                    )
                )
            )
        )
        assertNull(
            decode(
                inProgressRun(item("l1", PENDING)).copy(
                    preMigrationSnapshot = listOf(
                        RemotePlaylistSnapshot("   ", "Existente", 0)
                    )
                )
            )
        )
    }

    @Test
    fun doneRemoteIdCollidingWithInitialSnapshot_rejected() {
        assertNull(
            decode(
                inProgressRun(item("l1", DONE, remoteId = "initial")).copy(
                    preMigrationSnapshot = listOf(
                        RemotePlaylistSnapshot("initial", "Existente", 0)
                    )
                )
            )
        )
    }

    @Test
    fun duplicateOrInvalidInitialSnapshotEntries_rejected() {
        assertNull(
            decode(
                inProgressRun(item("l1", PENDING)).copy(
                    preMigrationSnapshot = listOf(
                        RemotePlaylistSnapshot("r1", "A", 0),
                        RemotePlaylistSnapshot("r1", "B", 0)
                    )
                )
            )
        )
        assertNull(
            decode(
                inProgressRun(item("l1", PENDING)).copy(
                    preMigrationSnapshot = listOf(
                        RemotePlaylistSnapshot("r1", " ", 0)
                    )
                )
            )
        )
        assertNull(
            decode(
                inProgressRun(item("l1", PENDING)).copy(
                    preMigrationSnapshot = listOf(
                        RemotePlaylistSnapshot("r1", "A", -1)
                    )
                )
            )
        )
    }

    @Test
    fun impossibleStatusFields_rejected() {
        assertNull(decode(inProgressRun(item("l1", PENDING, remoteId = "r1"))))
        assertNull(decode(inProgressRun(item("l1", SENT, remoteId = "r1"))))
        assertNull(decode(inProgressRun(item("l1", AMBIGUOUS, remoteId = "r1"))))
        assertNull(decode(inProgressRun(item("l1", FAILED, remoteId = "r1"))))
        assertNull(decode(inProgressRun(item("l1", SKIPPED, remoteId = "r1"))))

        assertNull(
            decode(
                inProgressRun(
                    item("l1", DONE, remoteId = "r1", lastError = "create_rejected")
                )
            )
        )
        assertNull(
            decode(
                inProgressRun(
                    item("l1", FAILED, lastError = "cover_mirror_failed")
                )
            )
        )
        assertNull(decode(inProgressRun(item("l1", PENDING).copy(name = "   "))))
    }

    @Test
    fun structurallyValidButSemanticallyInvalidJournal_returnsNull() {
        val raw = PlaylistMigrationCodec.encode(
            inProgressRun(
                item("dup", DONE, remoteId = "r1"),
                item("dup", PENDING)
            )
        )

        assertNotNull(raw)
        assertNull(PlaylistMigrationCodec.decode(raw))
    }

    // -------------------------------------------------------------------------
    // Snapshot local de playlists
    // -------------------------------------------------------------------------

    @Test
    fun localSnapshot_validCollection_isDecodedWithoutDiscardingEntries() {
        val decoded = LocalPlaylistSnapshotCodec.decode(
            """[{"id":"l1","name":"Playlist A","createdAt":1,"coverId":"sunset","isPublic":true},""" +
                """{"id":"l2","name":"  Playlist B  ","createdAt":2,"coverId":null,"isPublic":false}]"""
        )

        assertNotNull(decoded)
        assertEquals(listOf("l1", "l2"), decoded!!.map { it.id })
        assertEquals("  Playlist B  ", decoded[1].name)
        assertEquals("sunset", decoded[0].coverId)
        assertNull(decoded[1].coverId)
        assertEquals(false, decoded[1].isPublic)
    }

    @Test
    fun localSnapshot_emptyIdOrDuplicateId_rejected() {
        listOf(
            """[{"id":"","name":"Playlist A","createdAt":1,"coverId":null,"isPublic":true}]""",
            """[{"id":"   ","name":"Playlist A","createdAt":1,"coverId":null,"isPublic":true}]""",
            """[{"id":"dup","name":"A","createdAt":1,"coverId":null,"isPublic":true},""" +
                """{"id":"dup","name":"B","createdAt":2,"coverId":null,"isPublic":true}]"""
        ).forEach { raw ->
            assertNull("Snapshot inválido aceito: $raw", LocalPlaylistSnapshotCodec.decode(raw))
        }
    }

    @Test
    fun localSnapshot_emptyOrWhitespaceName_rejected() {
        listOf("", "   ").forEach { name ->
            val raw =
                """[{"id":"l1","name":"$name","createdAt":1,"coverId":null,"isPublic":true}]"""
            assertNull(
                "Nome inválido aceito: '$name'",
                LocalPlaylistSnapshotCodec.decode(raw)
            )
        }
    }

    @Test
    fun localSnapshot_invalidStructure_rejected() {
        listOf(
            "{not json",
            "",
            "{}",
            """{"id":"l1","name":"Playlist A","createdAt":1}""",
            """[{"name":"Sem id","createdAt":1}]""",
            """[{"id":"l1","createdAt":1}]""",
            """[{"id":"l1","name":"Sem createdAt"}]""",
            """[{"id":"l1","name":"Tipo errado","createdAt":"1"}]""",
            """[{"id":123,"name":"Tipo errado","createdAt":1}]""",
            """[{"id":"l1","name":"A","createdAt":1,"isPublic":"true"}]""",
            """[{"id":"l1","name":"A","createdAt":1,"coverId":123}]""",
            """[{"id":"l1","name":"A","createdAt":1},{"broken":true}]"""
        ).forEach { raw ->
            assertNull("Estrutura inválida aceita: $raw", LocalPlaylistSnapshotCodec.decode(raw))
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun decode(run: MigrationRun): MigrationRun? =
        PlaylistMigrationCodec.decode(PlaylistMigrationCodec.encode(run))

    private fun inProgressRun(vararg items: MigrationItem) = MigrationRun(
        targetUserId = "u1",
        status = MigrationRunStatus.IN_PROGRESS,
        startedAtUtc = 1L,
        updatedAtUtc = 2L,
        preMigrationSnapshot = emptyList(),
        items = items.toList()
    )

    private fun completedRun(vararg items: MigrationItem) = MigrationRun(
        targetUserId = "u1",
        status = MigrationRunStatus.COMPLETED,
        startedAtUtc = 1L,
        updatedAtUtc = 2L,
        preMigrationSnapshot = emptyList(),
        items = items.toList()
    )

    private fun item(
        localId: String,
        status: MigrationItemStatus,
        remoteId: String? = null,
        lastError: String? = null
    ) = MigrationItem(
        localId = localId,
        name = "Playlist $localId",
        coverId = null,
        isPublic = true,
        status = status,
        remoteId = remoteId,
        lastError = lastError
    )

    private companion object {
        val PENDING = MigrationItemStatus.PENDING
        val SENT = MigrationItemStatus.SENT
        val DONE = MigrationItemStatus.DONE
        val FAILED = MigrationItemStatus.FAILED
        val SKIPPED = MigrationItemStatus.SKIPPED
        val AMBIGUOUS = MigrationItemStatus.AMBIGUOUS
    }
}
