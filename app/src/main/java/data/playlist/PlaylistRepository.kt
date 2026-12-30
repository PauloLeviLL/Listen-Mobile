
package com.paulolevill.listen.mobile.data.playlist

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Playlist(
    val id: String,
    val name: String,
    val createdAt: Long,
    val coverId: String? = null,
    val isPublic: Boolean = true,
    // Campos usados pela integração remota (Etapa 7, Fase A).
    // Não são persistidos pelo PlaylistRepository local.
    val description: String? = null,
    val trackCount: Int = 0,
    val coverUrl: String? = null,
    val customCoverUrl: String? = null,
    val updatedAtUtc: Long? = null,
    val isRemote: Boolean = false
)

class PlaylistRepository(context: Context) : LocalPlaylistSource {

    private val preferences = context.applicationContext.getSharedPreferences(
        "listen_playlists",
        Context.MODE_PRIVATE
    )

    override fun getPlaylists(): List<Playlist> {
        val storedPlaylists = preferences.getString(KEY_PLAYLISTS, "[]")
            ?: "[]"

        return try {
            val jsonArray = JSONArray(storedPlaylists)

            List(jsonArray.length()) { index ->
                val item = jsonArray.getJSONObject(index)

                Playlist(
                    id = item.getString("id"),
                    name = item.getString("name"),
                    createdAt = item.getLong("createdAt"),
                    coverId = item.optString("coverId")
                        .takeIf { it.isNotBlank() && it != "null" },
                    isPublic = item.optBoolean("isPublic", true)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    override fun createPlaylist(name: String): Playlist {
        val playlist = Playlist(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            createdAt = System.currentTimeMillis()
        )

        savePlaylists(getPlaylists() + playlist)

        return playlist
    }

    override fun renamePlaylist(id: String, newName: String): Playlist? {
        val trimmedName = newName.trim()

        if (trimmedName.isBlank()) return null

        return updatePlaylist(id) {
            it.copy(name = trimmedName)
        }
    }

    override fun updateCover(id: String, coverId: String?): Playlist? {
        return updatePlaylist(id) {
            it.copy(coverId = coverId)
        }
    }

    override fun updateVisibility(id: String, isPublic: Boolean): Playlist? {
        return updatePlaylist(id) {
            it.copy(isPublic = isPublic)
        }
    }

    fun getNextPlaylistNumber(): Int {
        return getPlaylists().size + 1
    }

    private fun updatePlaylist(
        id: String,
        transform: (Playlist) -> Playlist
    ): Playlist? {
        val playlists = getPlaylists()
        val index = playlists.indexOfFirst { it.id == id }

        if (index == -1) return null

        val updatedPlaylist = transform(playlists[index])
        val updatedPlaylists = playlists.toMutableList()

        updatedPlaylists[index] = updatedPlaylist

        savePlaylists(updatedPlaylists)

        return updatedPlaylist
    }

    private fun savePlaylists(playlists: List<Playlist>) {
        val jsonArray = JSONArray()

        playlists.forEach { playlist ->
            jsonArray.put(
                JSONObject().apply {
                    put("id", playlist.id)
                    put("name", playlist.name)
                    put("createdAt", playlist.createdAt)
                    put("coverId", playlist.coverId ?: JSONObject.NULL)
                    put("isPublic", playlist.isPublic)
                }
            )
        }

        preferences.edit()
            .putString(KEY_PLAYLISTS, jsonArray.toString())
            .apply()
    }

    companion object {
        private const val KEY_PLAYLISTS = "playlists"
    }
}
