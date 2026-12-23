package com.paulolevill.listen.mobile.data.playlist

/**
 * Fake em memória de [PlaylistCoverStore] para testes JVM, replicando
 * o namespacing por usuário da implementação de produção.
 */
class InMemoryPlaylistCoverStore : PlaylistCoverStore {

    private val covers = mutableMapOf<String, String>()

    /** Quando true, [setCoverId] lança erro sem alterar o armazenamento. */
    var failSet = false

    var setCalls = 0
        private set

    val setThreads = mutableListOf<String>()

    override fun getCoverId(userId: String, playlistId: String): String? =
        covers[key(userId, playlistId)]

    override fun setCoverId(userId: String, playlistId: String, coverId: String?) {
        setCalls++
        setThreads += Thread.currentThread().name
        if (failSet) throw IllegalStateException("Falha simulada ao gravar capa.")

        if (coverId.isNullOrBlank()) {
            covers.remove(key(userId, playlistId))
        } else {
            covers[key(userId, playlistId)] = coverId
        }
    }

    private fun key(userId: String, playlistId: String): String =
        "$userId:$playlistId"
}