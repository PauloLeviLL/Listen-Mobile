package com.paulolevill.listen.mobile.data.search

import android.content.Context
import com.paulolevill.listen.mobile.data.likes.trackLikeKey
import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.Locale

internal const val MAX_RECENT_SEARCH_TRACKS = 20
private const val LOCK_STRIPE_COUNT = 16
private const val PREFS_NAME = "listen_recent_search_tracks"
private const val LEGACY_KEY_PREFIX = "recent_tracks_"
private const val ITEMS_KEY_PREFIX = "recent_items_"

@Serializable
data class RecentSearchEntry(
    val type: String,
    val provider: String,
    val externalId: String,
    val track: YouTubeCatalogTrack? = null,
    val artist: ArtistCardDto? = null,
    val album: RecommendedAlbumResponse? = null
) {
    fun canonicalKey(): String? = recentSearchKey(type, provider, externalId)

    companion object {
        const val TYPE_TRACK = "track"
        const val TYPE_ARTIST = "artist"
        const val TYPE_ALBUM = "album"

        fun fromTrack(track: YouTubeCatalogTrack): RecentSearchEntry? {
            val key = trackLikeKey(track.provider, track.externalId) ?: return null
            val parts = key.split(':', limit = 2)
            val normalizedProvider = parts[0]
            val normalizedExternalId = parts[1]
            return RecentSearchEntry(
                type = TYPE_TRACK,
                provider = normalizedProvider,
                externalId = normalizedExternalId,
                track = track.copy(
                    provider = normalizedProvider,
                    externalId = normalizedExternalId
                )
            )
        }

        fun fromArtist(artist: ArtistCardDto): RecentSearchEntry? {
            val id = artist.id.trim()
            if (id.isEmpty()) return null
            return RecentSearchEntry(
                type = TYPE_ARTIST,
                provider = "listen",
                externalId = id,
                artist = artist.copy(id = id)
            )
        }

        fun fromAlbum(album: RecommendedAlbumResponse): RecentSearchEntry? {
            val provider = album.sourceProvider?.trim()?.lowercase(Locale.ROOT)
                ?.takeIf { it.isNotEmpty() } ?: "listen"
            val externalId = album.sourceAlbumId?.trim()?.takeIf { it.isNotEmpty() }
                ?: album.id.trim()
            if (externalId.isEmpty()) return null
            return RecentSearchEntry(
                type = TYPE_ALBUM,
                provider = provider,
                externalId = externalId,
                album = album
            )
        }
    }
}

internal fun recentSearchKey(type: String?, provider: String?, externalId: String?): String? {
    val normType = type?.trim()?.lowercase(Locale.ROOT).orEmpty()
    val normProvider = provider?.trim()?.lowercase(Locale.ROOT).orEmpty()
    val normExternalId = externalId?.trim().orEmpty()
    if (normType.isEmpty() || normProvider.isEmpty() || normExternalId.isEmpty()) {
        return null
    }
    return "$normType:$normProvider:$normExternalId"
}

interface RecentSearchKeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

class SharedPreferencesRecentSearchKeyValueStore(
    context: Context
) : RecentSearchKeyValueStore {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    override fun getString(key: String): String? = preferences.getString(key, null)

    override fun putString(key: String, value: String) {
        preferences.edit().putString(key, value).apply()
    }

    override fun remove(key: String) {
        preferences.edit().remove(key).apply()
    }
}

class RecentSearchTracksStore(
    private val storage: RecentSearchKeyValueStore,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val maxItems: Int = MAX_RECENT_SEARCH_TRACKS
) {
    private val legacyListSerializer = ListSerializer(YouTubeCatalogTrack.serializer())
    private val entryListSerializer = ListSerializer(RecentSearchEntry.serializer())
    private val ownerLockStripes = Array(LOCK_STRIPE_COUNT) { Any() }

    private inline fun <T> withOwnerLock(userKey: String, block: () -> T): T {
        val normalizedOwner = ownerKey(userKey)
        val stripeIndex = (normalizedOwner.hashCode() and Int.MAX_VALUE) % ownerLockStripes.size
        return synchronized(ownerLockStripes[stripeIndex]) {
            block()
        }
    }

    fun ownerKey(userId: String?): String =
        userId?.trim()?.takeIf { it.isNotEmpty() } ?: "guest"

    fun loadItems(userKey: String): List<RecentSearchEntry> =
        withOwnerLock(userKey) {
            loadItemsLocked(userKey)
        }

    private fun loadItemsLocked(userKey: String): List<RecentSearchEntry> {
        val rawItems = storage.getString(itemsStorageKey(userKey))
        if (rawItems != null) {
            return try {
                deduplicateAndBoundEntries(json.decodeFromString(entryListSerializer, rawItems))
            } catch (_: SerializationException) {
                emptyList()
            } catch (_: IllegalArgumentException) {
                emptyList()
            }
        }

        // Migrate legacy track-only entries when present.
        val rawLegacy = storage.getString(legacyStorageKey(userKey)) ?: return emptyList()
        return try {
            val legacyTracks = json.decodeFromString(legacyListSerializer, rawLegacy)
            val migrated = deduplicateAndBoundEntries(
                legacyTracks.mapNotNull { RecentSearchEntry.fromTrack(it) }
            )
            saveItems(userKey, migrated)
            storage.remove(legacyStorageKey(userKey))
            migrated
        } catch (_: SerializationException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    fun addItem(userKey: String, entry: RecentSearchEntry): List<RecentSearchEntry> =
        withOwnerLock(userKey) {
            val current = loadItemsLocked(userKey)
            val key = entry.canonicalKey() ?: return@withOwnerLock current
            val updated = (listOf(entry) + current.filterNot {
                it.canonicalKey() == key
            }).take(maxItems)
            saveItems(userKey, updated)
            updated
        }

    fun addTrack(userKey: String, track: YouTubeCatalogTrack): List<RecentSearchEntry> {
        val entry = RecentSearchEntry.fromTrack(track) ?: return loadItems(userKey)
        return addItem(userKey, entry)
    }

    fun addArtist(userKey: String, artist: ArtistCardDto): List<RecentSearchEntry> {
        val entry = RecentSearchEntry.fromArtist(artist) ?: return loadItems(userKey)
        return addItem(userKey, entry)
    }

    fun addAlbum(userKey: String, album: RecommendedAlbumResponse): List<RecentSearchEntry> {
        val entry = RecentSearchEntry.fromAlbum(album) ?: return loadItems(userKey)
        return addItem(userKey, entry)
    }

    fun removeItem(userKey: String, entry: RecentSearchEntry): List<RecentSearchEntry> =
        withOwnerLock(userKey) {
            val current = loadItemsLocked(userKey)
            val key = entry.canonicalKey() ?: return@withOwnerLock current
            val updated = current.filterNot { it.canonicalKey() == key }
            saveItems(userKey, updated)
            updated
        }

    fun load(userKey: String): List<YouTubeCatalogTrack> =
        loadItems(userKey).mapNotNull { it.track }

    fun add(userKey: String, track: YouTubeCatalogTrack): List<YouTubeCatalogTrack> =
        addTrack(userKey, track).mapNotNull { it.track }

    fun remove(userKey: String, track: YouTubeCatalogTrack): List<YouTubeCatalogTrack> {
        val entry = RecentSearchEntry.fromTrack(track) ?: return load(userKey)
        return removeItem(userKey, entry).mapNotNull { it.track }
    }

    fun clear(userKey: String) {
        withOwnerLock(userKey) {
            storage.remove(itemsStorageKey(userKey))
            storage.remove(legacyStorageKey(userKey))
        }
    }

    private fun saveItems(userKey: String, entries: List<RecentSearchEntry>) {
        if (entries.isEmpty()) {
            storage.remove(itemsStorageKey(userKey))
            return
        }
        storage.putString(itemsStorageKey(userKey), json.encodeToString(entryListSerializer, entries))
    }

    private fun deduplicateAndBoundEntries(entries: List<RecentSearchEntry>): List<RecentSearchEntry> {
        val seen = HashSet<String>(entries.size)
        val result = ArrayList<RecentSearchEntry>(minOf(entries.size, maxItems))
        for (entry in entries) {
            val key = entry.canonicalKey() ?: continue
            val hasPayload = when (entry.type) {
                RecentSearchEntry.TYPE_TRACK -> entry.track != null
                RecentSearchEntry.TYPE_ARTIST -> entry.artist != null
                RecentSearchEntry.TYPE_ALBUM -> entry.album != null
                else -> false
            }
            if (!hasPayload) continue
            if (seen.add(key)) {
                result.add(entry)
                if (result.size >= maxItems) break
            }
        }
        return result
    }

    private fun itemsStorageKey(userKey: String): String = "$ITEMS_KEY_PREFIX${ownerKey(userKey)}"

    private fun legacyStorageKey(userKey: String): String = "$LEGACY_KEY_PREFIX${ownerKey(userKey)}"
}
