package com.paulolevill.listen.mobile.data.playlist

import android.content.Context

/**
 * Implementação de [PlaylistCoverStore] em SharedPreferences.
 *
 * Arquivo "listen_playlist_covers" (convenção do projeto, mesma dos
 * repositórios locais). A chave é namespaced "userId:playlistId" —
 * ambos os ids são GUIDs, sem colisão entre contas. Metadado local
 * não sensível; nada é apagado em login/logout.
 */
class SharedPreferencesPlaylistCoverStore(context: Context) : PlaylistCoverStore {

    private val preferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    override fun getCoverId(userId: String, playlistId: String): String? =
        preferences.getString(coverKey(userId, playlistId), null)

    override fun setCoverId(userId: String, playlistId: String, coverId: String?) {
        preferences.edit()
            .apply {
                if (coverId.isNullOrBlank()) {
                    remove(coverKey(userId, playlistId))
                } else {
                    putString(coverKey(userId, playlistId), coverId)
                }
            }
            .apply()
    }

    private fun coverKey(userId: String, playlistId: String): String =
        "$userId:$playlistId"

    companion object {
        private const val PREFS_NAME = "listen_playlist_covers"
    }
}