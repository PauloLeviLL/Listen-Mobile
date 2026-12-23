package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.auth.MigrationAuthContext
import com.paulolevill.listen.mobile.data.remote.MigrationListenApi
import com.paulolevill.listen.mobile.data.remote.dto.MigrationCreatePlaylistRequest
import com.paulolevill.listen.mobile.data.remote.dto.MigrationPlaylistDetailResponse
import com.paulolevill.listen.mobile.data.remote.dto.MigrationPlaylistSummaryResponse
import retrofit2.Response

internal class FakeMigrationListenApi : MigrationListenApi {

    var getPlaylistsHandler:
        suspend (MigrationAuthContext) -> Response<List<MigrationPlaylistSummaryResponse>> =
        { error("getPlaylistsHandler não configurado") }

    var createPlaylistHandler:
        suspend (
            MigrationAuthContext,
            MigrationCreatePlaylistRequest
        ) -> Response<MigrationPlaylistSummaryResponse> =
        { _, _ -> error("createPlaylistHandler não configurado") }

    var getPlaylistDetailHandler:
        suspend (
            MigrationAuthContext,
            String
        ) -> Response<MigrationPlaylistDetailResponse> =
        { _, _ -> error("getPlaylistDetailHandler não configurado") }

    var getPlaylistsCalls = 0
        private set

    var createPlaylistCalls = 0
        private set

    var getPlaylistDetailCalls = 0
        private set

    override suspend fun getPlaylists(
        context: MigrationAuthContext
    ): Response<List<MigrationPlaylistSummaryResponse>> {
        getPlaylistsCalls++
        return getPlaylistsHandler(context)
    }

    override suspend fun createPlaylist(
        context: MigrationAuthContext,
        request: MigrationCreatePlaylistRequest
    ): Response<MigrationPlaylistSummaryResponse> {
        createPlaylistCalls++
        return createPlaylistHandler(context, request)
    }

    override suspend fun getPlaylistDetail(
        context: MigrationAuthContext,
        id: String
    ): Response<MigrationPlaylistDetailResponse> {
        getPlaylistDetailCalls++
        return getPlaylistDetailHandler(context, id)
    }
}
