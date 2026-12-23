package com.paulolevill.listen.mobile.data.playlist

/**
 * Fake de [PlaylistMigrationBackup] para testes JVM do coordinator de
 * migração (Fase 3): permite configurar os resultados de [ensureBackup] e
 * [readVerifiedBackup] e contar as chamadas, simulando backup criado,
 * reutilizado, falho, inconsistente ou lido sem disco nem Android.
 */
class FakePlaylistMigrationBackup(
    var result: MigrationBackupResult = MigrationBackupResult.Created,
    var readResult: MigrationBackupReadResult = MigrationBackupReadResult.Verified(
        VerifiedPlaylistMigrationBackup("[]")
    )
) : PlaylistMigrationBackup {

    var ensureBackupCalls = 0
        private set

    var readVerifiedBackupCalls = 0
        private set

    val ensureThreads = mutableListOf<String>()

    val readThreads = mutableListOf<String>()

    override fun ensureBackup(): MigrationBackupResult {
        ensureBackupCalls++
        ensureThreads += Thread.currentThread().name
        return result
    }

    override fun readVerifiedBackup(): MigrationBackupReadResult {
        readVerifiedBackupCalls++
        readThreads += Thread.currentThread().name
        return readResult
    }
}