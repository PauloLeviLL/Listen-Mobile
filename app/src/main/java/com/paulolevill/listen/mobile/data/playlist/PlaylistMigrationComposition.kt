package com.paulolevill.listen.mobile.data.playlist

import android.content.Context
import com.paulolevill.listen.mobile.data.auth.AuthSession
import com.paulolevill.listen.mobile.data.auth.MigrationSessionProvider
import com.paulolevill.listen.mobile.data.remote.MigrationApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Composição de processo da infraestrutura de migração de playlists.
 *
 * A criação apenas conecta as dependências e inicia a observação de sessão
 * do controller. Nenhuma operação de migração é iniciada aqui.
 */
object PlaylistMigrationComposition {

    @Volatile
    private var cachedDependencies: Dependencies? = null

    /** Obtém o controller único da migração durante a vida do processo. */
    fun get(context: Context): PlaylistMigrationController =
        dependencies(context).controller

    internal fun dependencies(context: Context): Dependencies {
        cachedDependencies?.let { return it }

        return synchronized(this) {
            cachedDependencies ?: createDependencies(context.applicationContext)
                .also { cachedDependencies = it }
        }
    }

    private fun createDependencies(context: Context): Dependencies {
        val sessionProvider = MigrationSessionProvider()
        val apiClient = MigrationApiClient.create(sessionProvider)
        val remoteSource = MigrationRemotePlaylistSource(apiClient)
        val remoteRepository = MigrationRemotePlaylistRepository(remoteSource)
        val migrationStore = SharedPreferencesPlaylistMigrationStore(context)
        val migrationBackup = FilePlaylistMigrationBackup(context)
        val coverStore = SharedPreferencesPlaylistCoverStore(context)
        val coordinator = PlaylistMigrationCoordinator(
            store = migrationStore,
            backup = migrationBackup,
            remoteRepository = remoteRepository,
            sessionProvider = sessionProvider,
            coverStore = coverStore,
            authState = AuthSession.state
        )
        val localPlaylists = PlaylistRepository(context)
        val controller = PlaylistMigrationController(
            coordinator = coordinator,
            authState = AuthSession.state,
            localPlaylists = localPlaylists,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        )

        return Dependencies(
            controller = controller,
            sessionProvider = sessionProvider,
            apiClient = apiClient,
            remoteSource = remoteSource,
            remoteRepository = remoteRepository,
            migrationStore = migrationStore,
            migrationBackup = migrationBackup,
            coverStore = coverStore,
            coordinator = coordinator,
            localPlaylists = localPlaylists
        )
    }

    /**
     * Grafo mantido como uma unidade para tornar explícita a identidade das
     * dependências e impedir construções concorrentes por Activity/tela.
     */
    internal class Dependencies(
        val controller: PlaylistMigrationController,
        val sessionProvider: MigrationSessionProvider,
        val apiClient: MigrationApiClient,
        val remoteSource: MigrationRemotePlaylistSource,
        val remoteRepository: MigrationRemotePlaylistRepository,
        val migrationStore: SharedPreferencesPlaylistMigrationStore,
        val migrationBackup: FilePlaylistMigrationBackup,
        val coverStore: SharedPreferencesPlaylistCoverStore,
        val coordinator: PlaylistMigrationCoordinator,
        val localPlaylists: PlaylistRepository
    )
}
