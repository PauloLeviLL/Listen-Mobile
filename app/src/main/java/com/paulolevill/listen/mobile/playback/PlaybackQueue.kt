package com.paulolevill.listen.mobile.playback

/** Origem da ocorrência na fila: escolhida pelo usuário ou acrescentada pelo rádio de recomendações. */
enum class PlaybackQueueOrigin {
    MANUAL,
    RECOMMENDED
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
    val title: String?
    val artist: String?
    val album: String?
    val artworkUri: String?
    val durationMs: Long?

    data class Media3(
        val media: PlaybackMediaItem,
        override val itemId: String = media.mediaId,
        override val origin: PlaybackQueueOrigin = PlaybackQueueOrigin.MANUAL,
        override val sourcePlaylistId: String? = null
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
        override val sourcePlaylistId: String? = null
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

    var currentIndex: Int = INDEX_NONE
        private set

    val items: List<PlaybackQueueItem>
        get() = backing.toList()

    val size: Int
        get() = backing.size

    val currentItem: PlaybackQueueItem?
        get() = backing.getOrNull(currentIndex)

    fun replace(items: List<PlaybackQueueItem>, startIndex: Int = 0): Boolean {
        if (items.isEmpty()) {
            if (startIndex != 0) return false
            backing.clear()
            currentIndex = INDEX_NONE
            return true
        }
        if (startIndex !in items.indices) return false

        val unique = mutableListOf<PlaybackQueueItem>()
        items.forEach { item ->
            unique += makeUniqueId(item, unique)
        }
        backing.clear()
        backing.addAll(unique)
        currentIndex = startIndex
        return true
    }

    fun insert(index: Int, item: PlaybackQueueItem): Boolean {
        if (index !in 0..backing.size) return false
        val wasEmpty = backing.isEmpty()
        val queued = makeUniqueId(item, backing)
        backing.add(index, queued)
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
        currentIndex = INDEX_NONE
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
