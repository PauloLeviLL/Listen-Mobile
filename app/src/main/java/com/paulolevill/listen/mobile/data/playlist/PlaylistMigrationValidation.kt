package com.paulolevill.listen.mobile.data.playlist

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.longOrNull

/**
 * Validação semântica do journal de migração.
 *
 * Decodificar um JSON estruturalmente válido não é suficiente: o
 * coordinator depende de invariantes entre o run, o snapshot remoto
 * inicial e os itens para nunca repetir POSTs nem associar IDs ambíguos.
 * Um run que viole qualquer invariante é tratado como journal inválido e
 * nunca é corrigido, apagado ou reinterpretado como ausência.
 */
internal object PlaylistMigrationValidator {

    const val CREATE_REJECTED = "create_rejected"
    const val COVER_MIRROR_FAILED = "cover_mirror_failed"

    fun isValidRun(run: MigrationRun): Boolean {
        if (run.targetUserId.isBlank()) return false

        val snapshotIds = when (val snapshot = run.preMigrationSnapshot) {
            null -> {
                // A captura inicial só pode estar pendente enquanto o run
                // está em andamento e nenhum item saiu de PENDING.
                if (run.status != MigrationRunStatus.IN_PROGRESS) return false
                if (run.items.any { it.status != MigrationItemStatus.PENDING }) {
                    return false
                }
                emptySet()
            }
            else -> {
                val ids = HashSet<String>(snapshot.size)
                for (entry in snapshot) {
                    if (entry.id.isBlank()) return false
                    if (entry.name.isBlank()) return false
                    if (entry.trackCount < 0) return false
                    if (!ids.add(entry.id)) return false
                }
                ids
            }
        }

        val localIds = HashSet<String>(run.items.size)
        val remoteIds = HashSet<String>()
        for (item in run.items) {
            if (item.localId.isBlank()) return false
            if (item.name.isBlank()) return false
            if (!localIds.add(item.localId)) return false

            val remoteId = item.remoteId
            when (item.status) {
                MigrationItemStatus.DONE -> {
                    if (remoteId.isNullOrBlank()) return false
                    if (remoteId in snapshotIds) return false
                    if (!remoteIds.add(remoteId)) return false
                }
                MigrationItemStatus.PENDING,
                MigrationItemStatus.SENT,
                MigrationItemStatus.AMBIGUOUS,
                MigrationItemStatus.FAILED,
                MigrationItemStatus.SKIPPED -> {
                    if (remoteId != null) return false
                }
            }

            if (item.lastError == CREATE_REJECTED &&
                item.status != MigrationItemStatus.FAILED
            ) {
                return false
            }
            if (item.lastError == COVER_MIRROR_FAILED &&
                item.status != MigrationItemStatus.DONE
            ) {
                return false
            }
        }

        if (run.status == MigrationRunStatus.COMPLETED) {
            if (run.items.any {
                    it.status != MigrationItemStatus.DONE &&
                        it.status != MigrationItemStatus.FAILED &&
                        it.status != MigrationItemStatus.SKIPPED
                }
            ) {
                return false
            }
            if (run.items.any {
                    it.status == MigrationItemStatus.DONE &&
                        it.lastError == COVER_MIRROR_FAILED
                }
            ) {
                return false
            }
        }

        return true
    }
}

/**
 * Snapshot local das playlists, no mesmo formato bruto gravado por
 * `PlaylistRepository` em `listen_playlists/playlists`.
 *
 * `createdAt`, `id` e `name` são obrigatórios (como na leitura do
 * repositório local); `coverId` e `isPublic` preservam os defaults da
 * leitura local. Qualquer entrada inválida invalida a coleção inteira —
 * nenhuma entrada é descartada e nenhuma migração parcial é permitida.
 */
@Serializable
internal data class LocalMigrationPlaylist(
    val id: String,
    val name: String,
    val createdAt: Long,
    val coverId: String? = null,
    val isPublic: Boolean = true
)

internal object LocalPlaylistSnapshotCodec {

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Decodifica e valida o snapshot local; retorna null para JSON
     * malformado, estrutura inválida, IDs vazios/duplicados ou nomes
     * vazios/somente espaços.
     */
    fun decode(raw: String): List<LocalMigrationPlaylist>? {
        val element = try {
            json.parseToJsonElement(raw)
        } catch (_: SerializationException) {
            return null
        }
        val array = element as? JsonArray ?: return null

        val ids = HashSet<String>(array.size)
        for (entry in array) {
            val obj = entry as? JsonObject ?: return null

            val id = obj["id"] as? JsonPrimitive ?: return null
            if (!id.isString || id.content.isBlank()) return null
            if (!ids.add(id.content)) return null

            val name = obj["name"] as? JsonPrimitive ?: return null
            if (!name.isString || name.content.isBlank()) return null

            val createdAt = obj["createdAt"] as? JsonPrimitive ?: return null
            if (createdAt.isString || createdAt.longOrNull == null) return null

            obj["coverId"]?.let { cover ->
                if (cover !is JsonNull) {
                    val primitive = cover as? JsonPrimitive ?: return null
                    if (!primitive.isString) return null
                }
            }

            obj["isPublic"]?.let { visibility ->
                val primitive = visibility as? JsonPrimitive ?: return null
                if (primitive.isString || primitive.booleanOrNull == null) return null
            }
        }

        val decoded = try {
            json.decodeFromJsonElement<List<LocalMigrationPlaylist>>(element)
        } catch (_: SerializationException) {
            return null
        }

        return decoded.map {
            it.copy(
                coverId = it.coverId?.takeIf { cover ->
                    cover.isNotBlank() && cover != "null"
                }
            )
        }
    }
}
