package com.paulolevill.listen.mobile.ui.components

import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.PublicUserResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.data.search.RecentSearchEntry
import com.paulolevill.listen.mobile.ui.home.components.RecommendedAlbumUi

/**
 * Gera chaves estáveis e únicas para listas Lazy.
 * - Itens únicos mantêm exatamente sua chave semântica, independentemente da posição.
 * - Apenas se uma mesma chave base se repetir na lista, ocorrências subsequentes recebem
 *   um sufixo determinístico ("#2", "#3", ...) para evitar colisão sem descartar dados.
 */
internal fun <T> List<T>.stableUniqueKeys(
    baseKey: (T) -> String
): List<String> {
    val seen = HashMap<String, Int>(size)
    return map { item ->
        val base = baseKey(item)
        val count = (seen[base] ?: 0) + 1
        seen[base] = count
        if (count == 1) base else "$base#$count"
    }
}

internal fun stableTrackKey(track: YouTubeCatalogTrack): String {
    val provider = track.provider.trim().lowercase()
    val externalId = track.externalId.trim()
    return if (provider.isNotEmpty() && externalId.isNotEmpty()) {
        "track:$provider:$externalId"
    } else {
        "track:${track.title.trim().lowercase()}:${track.artist.trim().lowercase()}:${track.durationSeconds}"
    }
}

internal fun stableAlbumKey(
    id: String,
    sourceProvider: String?,
    sourceAlbumId: String?,
    title: String,
    artist: String
): String {
    val provider = sourceProvider?.trim()?.lowercase().orEmpty()
    val extId = sourceAlbumId?.trim().orEmpty()
    return when {
        provider.isNotEmpty() && extId.isNotEmpty() -> "album:$provider:$extId"
        id.trim().isNotEmpty() -> "album:id:${id.trim()}"
        else -> "album:${title.trim().lowercase()}:${artist.trim().lowercase()}"
    }
}

internal fun stableAlbumKey(album: RecommendedAlbumUi): String =
    stableAlbumKey(album.id, album.sourceProvider, album.sourceAlbumId, album.title, album.artist)

internal fun stableAlbumKey(album: RecommendedAlbumResponse): String =
    stableAlbumKey(album.id, album.sourceProvider, album.sourceAlbumId, album.title, album.artist)

internal fun stableArtistKey(artist: ArtistCardDto): String {
    val id = artist.id.trim()
    return if (id.isNotEmpty()) {
        "artist:$id"
    } else {
        "artist:${artist.name.trim().lowercase()}"
    }
}

internal fun stableUserKey(user: PublicUserResponse, prefix: String = "user"): String =
    "$prefix:${user.username.trim().lowercase()}"

internal fun stableRecentSearchKey(entry: RecentSearchEntry): String =
    "recent:${entry.canonicalKey() ?: "${entry.type.trim().lowercase()}:${entry.provider.trim().lowercase()}:${entry.externalId.trim()}"}"
