package com.paulolevill.listen.mobile.data.playlist

/**
 * Fake em memória de [PlaylistMigrationStore] para testes JVM.
 *
 * Replica o contrato de produção, incluindo a indisponibilidade da
 * instância após falha de gravação: com [failSave] ativo, [saveRun]
 * devolve [MigrationSaveResult.Failed] e a instância passa a devolver
 * [MigrationLoadResult.Unavailable]/[MigrationSaveResult.Failed] em todas
 * as operações posteriores — a recuperação é a recriação (nova instância
 * do fake), nunca um retry automático. [corrupted] simula payload
 * ilegível ([MigrationLoadResult.Corrupted], sem apagar nada).
 *
 * Contadores registram tentativas de leitura/escrita (incluindo as
 * bloqueadas pela indisponibilidade).
 */
class FakePlaylistMigrationStore : PlaylistMigrationStore {

    var stored: MigrationRun? = null
        private set

    var loadCalls = 0
        private set

    var saveCalls = 0
        private set

    /** Simula commit() não confirmado: a próxima escrita falha e envenena a instância. */
    var failSave = false

    /** Simula payload persistido ilegível: a leitura devolve Corrupted. */
    var corrupted = false

    private var poisoned = false

    override fun loadRun(): MigrationLoadResult {
        loadCalls++

        if (poisoned) return MigrationLoadResult.Unavailable
        if (corrupted) return MigrationLoadResult.Corrupted

        val run = stored ?: return MigrationLoadResult.NotFound
        return MigrationLoadResult.Found(run)
    }

    override fun saveRun(run: MigrationRun): MigrationSaveResult {
        saveCalls++

        if (poisoned) return MigrationSaveResult.Failed

        if (failSave) {
            // Em produção a memória pode ou não ter recebido o novo valor
            // (o Android não garante); o fake não modela essa divergência
            // — o que vale é que a instância fica indisponível e o registro
            // anterior não é tocado.
            poisoned = true
            return MigrationSaveResult.Failed
        }

        stored = run
        return MigrationSaveResult.Saved
    }
}