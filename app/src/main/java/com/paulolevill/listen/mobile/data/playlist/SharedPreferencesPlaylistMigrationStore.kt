package com.paulolevill.listen.mobile.data.playlist

import android.content.Context
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Implementação de [PlaylistMigrationStore] em SharedPreferences.
 *
 * Arquivo "listen_playlist_migration" (convenção do projeto, mesma dos
 * demais repositórios locais). O run é persistido como um único valor
 * JSON, de modo que a substituição do estado completo é atômica e a
 * consistência entre o estado geral e os itens individuais não depende
 * de coordenar várias chaves.
 *
 * Durabilidade do journal: a gravação usa commit() — síncrono, com
 * confirmação em disco — em vez de apply(). [saveRun] só reporta
 * [MigrationSaveResult.Saved] quando commit() retorna true; é isso que
 * autoriza o chamador a tratar uma intenção `SENT` como durável antes de
 * qualquer POST remoto. O payload é pequeno (metadados de migração), o
 * custo do commit é compatível com um journal de recuperação.
 *
 * Falha de gravação: quando commit() retorna false, o estado em memória
 * pode ou não ter sido atualizado (o Android não garante a preservação
 * do valor anterior) e o disco pode não ter recebido nada. A instância
 * passa a reportar [MigrationSaveResult.Failed] e
 * [MigrationLoadResult.Unavailable] — bloqueando novas leituras e
 * gravações — para que nenhuma leitura posterior seja confundida com
 * confirmação de durabilidade. Nada é apagado ou sobrescrito pela falha;
 * a recuperação é controlada (recriação do store), nunca um retry
 * automático. Atenção: o cache de SharedPreferences é por processo — uma
 * instância recriada no mesmo processo pode ler pela memória um valor não
 * confirmado; a recuperação segura plena é a recriação em processo novo.
 *
 * Falhas de leitura são controladas: payload corrompido ou incompatível
 * resulta em [MigrationLoadResult.Corrupted], sem derrubar o app e sem
 * apagar o registro; corrupção nunca é tratada como ausência.
 *
 * Nenhum token, credencial ou dado sensível é armazenado: apenas
 * metadados de migração (ids, nomes, status). O arquivo permanece
 * incluído no backup Android por padrão (diferente do token), mantendo
 * playlists locais e progresso da migração consistentes em um restore.
 */
class SharedPreferencesPlaylistMigrationStore internal constructor(
    private val storage: MigrationRunStorage
) : PlaylistMigrationStore {

    constructor(context: Context) : this(
        SharedPreferencesMigrationRunStorage(context)
    )

    @Volatile
    private var persistenceFailed = false

    override fun loadRun(): MigrationLoadResult {
        // Gravação anterior não confirmada: memória e disco podem ter
        // divergido; nenhuma leitura desta instância é confiável.
        if (persistenceFailed) return MigrationLoadResult.Unavailable

        val stored = storage.read() ?: return MigrationLoadResult.NotFound

        val run = PlaylistMigrationCodec.decode(stored)
            ?: return MigrationLoadResult.Corrupted

        return MigrationLoadResult.Found(run)
    }

    override fun saveRun(run: MigrationRun): MigrationSaveResult {
        if (persistenceFailed) return MigrationSaveResult.Failed

        val payload = PlaylistMigrationCodec.encode(run)

        if (!storage.write(payload)) {
            // commit() não confirmou a gravação em disco. A instância não
            // pode mais servir leituras/escritas confiáveis; a memória
            // pode ou não conter o novo valor e o disco pode ou não
            // conter o anterior — nenhum dos dois é evidência.
            persistenceFailed = true
            return MigrationSaveResult.Failed
        }

        return MigrationSaveResult.Saved
    }
}

/**
 * Seam mínima de persistência do journal: permite testar na JVM o
 * comportamento do store — inclusive commit() não confirmado e a
 * divergência memória×disco do Android — sem dispositivo.
 */
internal interface MigrationRunStorage {

    /** Conteúdo persistido, ou null quando a chave não existe. */
    fun read(): String?

    /**
     * Grava o payload e informa se a escrita foi confirmada em disco
     * (true = commit concluído com sucesso).
     */
    fun write(payload: String): Boolean
}

/**
 * Persistência opaca do journal em SharedPreferences.
 *
 * commit() é síncrono e devolve se a gravação em disco foi confirmada —
 * diferente de apply(), cujo resultado não permite confirmar durabilidade
 * antes do POST remoto que a migração exige.
 */
internal class SharedPreferencesMigrationRunStorage(
    context: Context
) : MigrationRunStorage {

    private val preferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    override fun read(): String? = preferences.getString(KEY_RUN, null)

    override fun write(payload: String): Boolean =
        preferences.edit()
            .putString(KEY_RUN, payload)
            .commit()

    companion object {
        private const val PREFS_NAME = "listen_playlist_migration"
        private const val KEY_RUN = "run"
    }
}

/**
 * Serialização do run de migração.
 *
 * Seam interna (testável na JVM, sem Android) que concentra o round-trip
 * e o tratamento de payloads corrompidos usados pelo store de produção.
 *
 * `ignoreUnknownKeys` mantém compatibilidade forward (campos futuros não
 * quebram leituras antigas); campos ausentes usam os defaults do modelo.
 * Um payload ilegível, com tipo/enum inesperado ou semanticamente
 * inconsistente vira null — nunca lança e nunca corrige o conteúdo.
 */
internal object PlaylistMigrationCodec {

    private val json = Json { ignoreUnknownKeys = true }

    fun encode(run: MigrationRun): String =
        json.encodeToString(MigrationRun.serializer(), run)

    /**
     * Decodifica; retorna null para payload corrompido, incompatível ou
     * estruturalmente válido mas semanticamente inválido.
     */
    fun decode(raw: String): MigrationRun? {
        val decoded = try {
            json.decodeFromString(MigrationRun.serializer(), raw)
        } catch (_: SerializationException) {
            return null
        }
        return decoded.takeIf(PlaylistMigrationValidator::isValidRun)
    }
}