package com.paulolevill.listen.mobile.playback

/** Origem da ocorrência na fila: escolhida pelo usuário ou acrescentada pelo rádio de recomendações. */
enum class PlaybackQueueOrigin {
    MANUAL,
    RECOMMENDED
}

/** Contexto da fila ativa para isolar sequências e regras de reprodução aleatória. */
enum class PlaybackQueueContextType {
    MIX,
    DISCOVERY_RADAR,
    ALBUM,
    PLAYLIST,
    TRACK_RADIO,
    MANUAL
}

fun PlaybackQueueContextType.allowsRadioContinuation(): Boolean =
    this == PlaybackQueueContextType.MANUAL || this == PlaybackQueueContextType.TRACK_RADIO

const val RECOMMENDATION_SHELF_ID_DAILY_MIX = "daily-mix"
const val RECOMMENDATION_SHELF_ID_DISCOVERY_RADAR = "discovery-weekly"

fun resolveShelfContextType(shelfId: String): PlaybackQueueContextType? =
    when (shelfId.trim().lowercase()) {
        RECOMMENDATION_SHELF_ID_DISCOVERY_RADAR -> PlaybackQueueContextType.DISCOVERY_RADAR
        RECOMMENDATION_SHELF_ID_DAILY_MIX -> PlaybackQueueContextType.MIX
        else -> null
    }

/**
 * Resolve o ID estável do shelf rastreável a partir do contexto da fila.
 * Retorna somente `"daily-mix"` ou `"discovery-weekly"`, e `null` para
 * qualquer outro contexto, ID desconhecido ou incompatibilidade entre tipo e ID.
 */
fun resolveSourceShelfId(context: PlaybackQueueContext): String? {
    val type = context.type
    if (type != PlaybackQueueContextType.MIX &&
        type != PlaybackQueueContextType.DISCOVERY_RADAR
    ) {
        return null
    }
    val normalizedId = context.id?.trim()?.lowercase() ?: return null
    val resolvedType = resolveShelfContextType(normalizedId) ?: return null
    return if (resolvedType == type) normalizedId else null
}

data class PlaybackQueueContext(
    val type: PlaybackQueueContextType = PlaybackQueueContextType.MANUAL,
    val id: String? = null,
    val shuffleEnabled: Boolean = false
) {
    /** Reprodução aleatória só é permitida explicitamente em playlists. */
    val effectiveShuffleEnabled: Boolean
        get() = type == PlaybackQueueContextType.PLAYLIST && shuffleEnabled

    fun normalized(): PlaybackQueueContext = copy(
        id = id?.trim()?.takeIf { it.isNotEmpty() },
        shuffleEnabled = effectiveShuffleEnabled
    )
}

/**
 * Item da fila global do Listen.
 *
 * A identidade de conteúdo ([mediaId]) continua estável mesmo quando o mesmo conteúdo
 * aparece em mais de uma posição. A identidade de ocorrência ([itemId]) é única na fila
 * e não muda quando outros itens são inseridos ou removidos.
 *
 * Itens YouTube carregam [YouTubeEmbedTrack] e nunca são convertidos em `PlaybackMediaItem`.
 */
sealed interface PlaybackQueueItem {
    val itemId: String
    val mediaId: String
    val modality: PlaybackModality
    val origin: PlaybackQueueOrigin
    val sourcePlaylistId: String?
    val sourceShelfId: String?
    val title: String?
    val artist: String?
    val album: String?
    val artworkUri: String?
    val durationMs: Long?

    data class Media3(
        val media: PlaybackMediaItem,
        override val itemId: String = media.mediaId,
        override val origin: PlaybackQueueOrigin = PlaybackQueueOrigin.MANUAL,
        override val sourcePlaylistId: String? = null,
        override val sourceShelfId: String? = null
    ) : PlaybackQueueItem {
        init {
            require(itemId.isNotBlank()) { "A identidade da ocorrência na fila é obrigatória." }
            require(
                media.modality == PlaybackModality.LOCAL ||
                    media.modality == PlaybackModality.LICENSED_STREAM
            ) { "A fila aceita apenas itens Media3 LOCAL ou LICENSED_STREAM." }
            media.validateSourceUri()
        }

        override val mediaId: String get() = media.mediaId
        override val modality: PlaybackModality get() = media.modality
        override val title: String? get() = media.title
        override val artist: String? get() = media.artist
        override val album: String? get() = media.album
        override val artworkUri: String? get() = media.artworkUri
        override val durationMs: Long? get() = media.durationMs
    }

    data class YouTube(
        val track: YouTubeEmbedTrack,
        override val itemId: String = track.mediaId,
        override val origin: PlaybackQueueOrigin = PlaybackQueueOrigin.MANUAL,
        override val sourcePlaylistId: String? = null,
        override val sourceShelfId: String? = null
    ) : PlaybackQueueItem {
        init {
            require(itemId.isNotBlank()) { "A identidade da ocorrência na fila é obrigatória." }
            require(track.provider.isNotBlank() && track.externalId.isNotBlank()) {
                "Identidade de catálogo do YouTube é obrigatória."
            }
            require(track.videoId.matches(VIDEO_ID_PATTERN)) {
                "O identificador do vídeo do YouTube é inválido."
            }
        }

        override val mediaId: String get() = track.mediaId
        override val modality: PlaybackModality
            get() = PlaybackModality.YOUTUBE_EMBED
        override val title: String? get() = track.title
        override val artist: String? get() = track.artist
        override val album: String? get() = track.album
        override val artworkUri: String? get() = track.artworkUrl
        override val durationMs: Long? get() = track.durationMs

        companion object {
            private val VIDEO_ID_PATTERN = Regex("^[A-Za-z0-9_-]{11}$")
        }
    }
}

data class QueueRemoval(
    val removed: PlaybackQueueItem,
    val wasCurrent: Boolean,
    val currentChanged: Boolean
)

/**
 * Fila ordenada única do Listen. Não conhece players: apenas mantém ordem e identidade.
 */
class PlaybackQueue {
    private val backing = mutableListOf<PlaybackQueueItem>()
    private var sequentialOrderIds: List<String> = emptyList()
    private var manualInsertionOrderIds: List<String> = emptyList()

    var currentIndex: Int = INDEX_NONE
        private set

    var context: PlaybackQueueContext = PlaybackQueueContext()
        private set

    val items: List<PlaybackQueueItem>
        get() = backing.toList()

    val size: Int
        get() = backing.size

    val currentItem: PlaybackQueueItem?
        get() = backing.getOrNull(currentIndex)

    fun replace(
        items: List<PlaybackQueueItem>,
        startIndex: Int = 0,
        context: PlaybackQueueContext = PlaybackQueueContext()
    ): Boolean {
        if (items.isEmpty()) {
            if (startIndex != 0) return false
            backing.clear()
            currentIndex = INDEX_NONE
            this.context = context.normalized()
            return true
        }
        if (startIndex !in items.indices) return false

        val unique = mutableListOf<PlaybackQueueItem>()
        items.forEach { item ->
            unique += makeUniqueId(item, unique)
        }
        backing.clear()
        backing.addAll(unique)
        sequentialOrderIds = unique.map { it.itemId }
        manualInsertionOrderIds = emptyList()
        currentIndex = startIndex
        this.context = context.normalized()
        return true
    }

    fun setPlaylistShuffle(enabled: Boolean, shuffleTransform: (List<PlaybackQueueItem>) -> List<PlaybackQueueItem> = { it.shuffled() }): Boolean {
        if (context.type != PlaybackQueueContextType.PLAYLIST) return false
        if (context.shuffleEnabled == enabled) return true

        val currentId = currentItem?.itemId
        if (enabled) {
            if (sequentialOrderIds.isEmpty()) {
                sequentialOrderIds = backing.map { it.itemId }
            }
            if (backing.size > 1 && currentId != null) {
                val active = backing.first { it.itemId == currentId }
                val others = backing.filterNot { it.itemId == currentId }
                val shuffledOthers = shuffleTransform(others)
                backing.clear()
                backing.add(active)
                backing.addAll(shuffledOthers)
                currentIndex = 0
            }
        } else if (sequentialOrderIds.isNotEmpty()) {
            val byId = backing.associateBy { it.itemId }
            val restored = ArrayList<PlaybackQueueItem>(backing.size)
            val seen = HashSet<String>(backing.size)
            for (id in sequentialOrderIds) {
                val item = byId[id] ?: continue
                if (seen.add(id)) restored.add(item)
            }
            for (id in manualInsertionOrderIds) {
                val item = byId[id] ?: continue
                if (seen.add(id)) restored.add(item)
            }
            for (item in backing) {
                if (seen.add(item.itemId)) restored.add(item)
            }
            backing.clear()
            backing.addAll(restored)
            currentIndex = if (currentId != null) backing.indexOfFirst { it.itemId == currentId } else INDEX_NONE
        }

        context = context.copy(shuffleEnabled = enabled)
        return true
    }

    fun move(fromIndex: Int, toIndex: Int): Boolean {
        if (fromIndex !in backing.indices || toIndex !in backing.indices) return false
        if (fromIndex == toIndex) return true

        val moved = backing.removeAt(fromIndex)
        backing.add(toIndex, moved)

        currentIndex = when {
            currentIndex == fromIndex -> toIndex
            fromIndex < currentIndex && toIndex >= currentIndex -> currentIndex - 1
            fromIndex > currentIndex && toIndex <= currentIndex -> currentIndex + 1
            else -> currentIndex
        }
        // Quando o shuffle está desligado, a reordenação manual passa a ser a ordem sequencial.
        if (!context.effectiveShuffleEnabled) {
            sequentialOrderIds = backing.map { it.itemId }
            manualInsertionOrderIds = emptyList()
        }
        return true
    }

    fun insert(index: Int, item: PlaybackQueueItem): Boolean {
        if (index !in 0..backing.size) return false
        val wasEmpty = backing.isEmpty()
        val queued = makeUniqueId(item, backing)
        backing.add(index, queued)
        if (queued.itemId !in sequentialOrderIds) {
            manualInsertionOrderIds = manualInsertionOrderIds + queued.itemId
        }
        if (!wasEmpty && currentIndex != INDEX_NONE && index <= currentIndex) {
            currentIndex += 1
        }
        return true
    }

    fun select(index: Int): Boolean {
        if (index !in backing.indices) return false
        currentIndex = index
        return true
    }

    fun removeAt(index: Int): QueueRemoval? {
        if (index !in backing.indices) return null
        val wasCurrent = index == currentIndex
        val oldCurrentId = currentItem?.itemId
        val removed = backing.removeAt(index)
        sequentialOrderIds = sequentialOrderIds.filterNot { it == removed.itemId }
        manualInsertionOrderIds = manualInsertionOrderIds.filterNot { it == removed.itemId }

        if (backing.isEmpty()) {
            currentIndex = INDEX_NONE
        } else if (wasCurrent) {
            currentIndex = index.coerceAtMost(backing.lastIndex)
        } else if (currentIndex != INDEX_NONE && index < currentIndex) {
            currentIndex -= 1
        }

        return QueueRemoval(
            removed = removed,
            wasCurrent = wasCurrent,
            currentChanged = currentItem?.itemId != oldCurrentId
        )
    }

    fun indexOfItemId(itemId: String): Int =
        backing.indexOfFirst { it.itemId == itemId }

    fun clear() {
        backing.clear()
        sequentialOrderIds = emptyList()
        manualInsertionOrderIds = emptyList()
        currentIndex = INDEX_NONE
        context = PlaybackQueueContext()
    }

    private fun makeUniqueId(
        item: PlaybackQueueItem,
        existing: List<PlaybackQueueItem>
    ): PlaybackQueueItem {
        if (existing.none { it.itemId == item.itemId }) return item
        var suffix = 2
        var candidate: String
        do {
            candidate = "${item.itemId}#$suffix"
            suffix += 1
        } while (existing.any { it.itemId == candidate })
        return when (item) {
            is PlaybackQueueItem.Media3 -> item.copy(itemId = candidate)
            is PlaybackQueueItem.YouTube -> item.copy(itemId = candidate)
        }
    }

    companion object {
        const val INDEX_NONE = -1
    }
}
