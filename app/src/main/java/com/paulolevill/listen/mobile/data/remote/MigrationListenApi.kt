package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.auth.MigrationAuthContext
import com.paulolevill.listen.mobile.data.remote.dto.MigrationCreatePlaylistRequest
import com.paulolevill.listen.mobile.data.remote.dto.MigrationPlaylistDetailResponse
import com.paulolevill.listen.mobile.data.remote.dto.MigrationPlaylistSummaryResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Tag

/**
 * API Retrofit exclusiva da migração de playlists.
 *
 * Todas as operações exigem explicitamente um [MigrationAuthContext] por
 * `@Tag`; o contexto é encaminhado ao OkHttp como tag, nunca como header ou
 * parâmetro de URL. Não existem overloads sem contexto.
 *
 * Contratos confirmados em `PlaylistEndpoints.cs`:
 * - `GET api/playlists`
 * - `POST api/playlists` (o backend cria com `isPublic = false` por padrão)
 * - `GET api/playlists/{id}`
 *
 * O backend atual não expõe endpoint de atualização de capa.
 */
interface MigrationListenApi {

    @GET("api/playlists")
    suspend fun getPlaylists(
        @Tag context: MigrationAuthContext
    ): Response<List<MigrationPlaylistSummaryResponse>>

    @POST("api/playlists")
    suspend fun createPlaylist(
        @Tag context: MigrationAuthContext,
        @Body request: MigrationCreatePlaylistRequest
    ): Response<MigrationPlaylistSummaryResponse>

    @GET("api/playlists/{id}")
    suspend fun getPlaylistDetail(
        @Tag context: MigrationAuthContext,
        @Path("id") id: String
    ): Response<MigrationPlaylistDetailResponse>
}
