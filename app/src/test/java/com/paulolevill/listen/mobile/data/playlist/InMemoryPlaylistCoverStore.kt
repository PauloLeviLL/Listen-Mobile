package com.paulolevill.listen.mobile.data.playlist

/**
 * Fake em memória de [PlaylistCoverStore] para testes JVM, replicando
 * o namespacing por usuário da implementação de produção.
 */
class InMemoryPlaylistCoverStore : PlaylistCoverStore {

    private val covers = mutableMapOf<String, String>()

    override fun getCoverId(userId: String, playlistId: String): String? =
        covers[key(userId, playlistId)]

    override fun setCoverId(userId: String, playlistId: String, coverId: String?) {
        if (coverId.isNullOrBlank()) {
            covers.remove(key(userId, playlistId))
        } else {
            covers[key(userId, playlistId)] = coverId
        }
    }

    private fun key(userId: String, playlistId: String): String =
        "$userId:$playlistId"
}