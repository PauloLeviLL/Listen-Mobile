package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.auth.MigrationAuthContext
import com.paulolevill.listen.mobile.data.auth.MigrationAuthException
import com.paulolevill.listen.mobile.data.auth.MigrationAuthFailure
import com.paulolevill.listen.mobile.data.auth.MigrationOperationType
import com.paulolevill.listen.mobile.data.remote.MigrationApiClient
import com.paulolevill.listen.mobile.data.remote.MigrationListenApi
import com.paulolevill.listen.mobile.data.remote.dto.MigrationCreatePlaylistRequest
import com.paulolevill.listen.mobile.data.remote.dto.MigrationPlaylistDetailResponse
import com.paulolevill.listen.mobile.data.remote.dto.MigrationPlaylistSummaryResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.time.format.DateTimeParseException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.ResponseBody
import retrofit2.Response

/**
 * Fronteira de acesso remoto exclusiva da migração de playlists.
 *
 * Encaminha explicitamente o [MigrationAuthContext] recebido para
 * [MigrationListenApi], valida as respostas e converte códigos HTTP e
 * exceções em [MigrationRemotePlaylistResult].
 *
 * Não acessa [AuthSession][com.paulolevill.listen.mobile.data.auth.AuthSession],
 * não conhece journal/backup local, não usa [RemotePlaylistSource] como
 * fallback e nunca executa retry. `CancellationException` é sempre propagada.
 */
class MigrationRemotePlaylistSource(
    private val api: MigrationListenApi
) {

    constructor(client: MigrationApiClient) : this(
        client.createApi(MigrationListenApi::class.java)
    )

    suspend fun getPlaylists(
        context: MigrationAuthContext
    ): MigrationRemotePlaylistResult<List<MigrationPlaylistSummaryResponse>> {
        if (context.operationType != MigrationOperationType.FETCH_PLAYLISTS) {
            return invalidContext()
        }

        return executeRead(
            call = { api.getPlaylists(context) },
            validate = ::validateSummaryList
        )
    }

    suspend fun getPlaylistDetail(
        context: MigrationAuthContext,
        playlistId: String
    ): MigrationRemotePlaylistResult<MigrationPlaylistDetailResponse> {
        if (context.operationType != MigrationOperationType.GET_PLAYLIST_DETAIL) {
            return invalidContext()
        }

        return executeRead(
            call = { api.getPlaylistDetail(context, playlistId) },
            validate = ::validateDetail
        )
    }

    suspend fun createPlaylist(
        context: MigrationAuthContext,
        name: String
    ): MigrationRemotePlaylistResult<MigrationPlaylistSummaryResponse> {
        if (context.operationType != MigrationOperationType.CREATE_PLAYLIST) {
            return invalidContext()
        }

        return executeWrite(
            call = {
                api.createPlaylist(
                    context = context,
                    request = MigrationCreatePlaylistRequest(
                        name = name,
                        isPublic = false
                    )
                )
            },
            validate = ::validateSummary
        )
    }

    private suspend fun <T> executeRead(
        call: suspend () -> Response<T>,
        validate: (T) -> Boolean
    ): MigrationRemotePlaylistResult<T> = try {
        val response = call()
        val body = response.body()
        if (!response.isSuccessful) {
            mapHttpFailure(
                statusCode = response.code(),
                errorBody = response.errorBody(),
                isWrite = false
            )
        } else if (body == null) {
            MigrationRemotePlaylistResult.InvalidResponse(
                statusCode = response.code(),
                message = INVALID_RESPONSE_MESSAGE
            )
        } else if (!validate(body)) {
            MigrationRemotePlaylistResult.InvalidResponse(
                statusCode = response.code(),
                message = INVALID_RESPONSE_MESSAGE
            )
        } else {
            MigrationRemotePlaylistResult.Success(body)
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (authError: MigrationAuthException) {
        authRejected(authError)
    } catch (serializationError: SerializationException) {
        MigrationRemotePlaylistResult.InvalidResponse(
            statusCode = null,
            message = INVALID_RESPONSE_MESSAGE
        )
    } catch (timeout: SocketTimeoutException) {
        MigrationRemotePlaylistResult.Timeout(
            statusCode = null,
            message = TIMEOUT_MESSAGE
        )
    } catch (ioError: IOException) {
        MigrationRemotePlaylistResult.ConnectionFailure(
            message = CONNECTION_FAILURE_MESSAGE
        )
    }

    private suspend fun <T> executeWrite(
        call: suspend () -> Response<T>,
        validate: (T) -> Boolean
    ): MigrationRemotePlaylistResult<T> = try {
        val response = call()
        val body = response.body()
        if (!response.isSuccessful) {
            mapHttpFailure(
                statusCode = response.code(),
                errorBody = response.errorBody(),
                isWrite = true
            )
        } else if (body == null || !validate(body)) {
            MigrationRemotePlaylistResult.Ambiguous(
                cause = MigrationAmbiguousCause.INVALID_RESPONSE,
                statusCode = response.code(),
                message = INVALID_RESPONSE_MESSAGE
            )
        } else {
            MigrationRemotePlaylistResult.Success(body)
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (authError: MigrationAuthException) {
        authRejected(authError)
    } catch (serializationError: SerializationException) {
        MigrationRemotePlaylistResult.Ambiguous(
            cause = MigrationAmbiguousCause.INVALID_RESPONSE,
            statusCode = null,
            message = INVALID_RESPONSE_MESSAGE
        )
    } catch (timeout: SocketTimeoutException) {
        MigrationRemotePlaylistResult.Ambiguous(
            cause = MigrationAmbiguousCause.TIMEOUT,
            statusCode = null,
            message = TIMEOUT_MESSAGE
        )
    } catch (ioError: IOException) {
        if (isDefinitelyBeforeSend(ioError)) {
            MigrationRemotePlaylistResult.ConnectionFailure(
                message = CONNECTION_FAILURE_MESSAGE
            )
        } else {
            MigrationRemotePlaylistResult.Ambiguous(
                cause = MigrationAmbiguousCause.CONNECTION_FAILURE,
                statusCode = null,
                message = CONNECTION_FAILURE_MESSAGE
            )
        }
    }

    private fun mapHttpFailure(
        statusCode: Int,
        errorBody: ResponseBody?,
        isWrite: Boolean
    ): MigrationRemotePlaylistResult<Nothing> {
        val message = extractApiMessage(errorBody)
        return when (statusCode) {
            400 -> MigrationRemotePlaylistResult.ValidationError(
                statusCode = statusCode,
                message = message
            )
            401 -> MigrationRemotePlaylistResult.Unauthorized(
                statusCode = statusCode,
                message = message
            )
            403 -> MigrationRemotePlaylistResult.Forbidden(
                statusCode = statusCode,
                message = message
            )
            408 -> if (isWrite) {
                MigrationRemotePlaylistResult.Ambiguous(
                    cause = MigrationAmbiguousCause.TIMEOUT,
                    statusCode = statusCode,
                    message = message
                )
            } else {
                MigrationRemotePlaylistResult.Timeout(
                    statusCode = statusCode,
                    message = message
                )
            }
            429 -> MigrationRemotePlaylistResult.RateLimited(
                statusCode = statusCode,
                message = message
            )
            in 500..599 -> if (isWrite) {
                MigrationRemotePlaylistResult.Ambiguous(
                    cause = MigrationAmbiguousCause.SERVER_ERROR,
                    statusCode = statusCode,
                    message = message
                )
            } else {
                MigrationRemotePlaylistResult.ServerError(
                    statusCode = statusCode,
                    message = message
                )
            }
            else -> MigrationRemotePlaylistResult.HttpError(
                statusCode = statusCode,
                message = message
            )
        }
    }

    private fun validateSummaryList(
        summaries: List<MigrationPlaylistSummaryResponse>
    ): Boolean = summaries.all(::validateSummary)

    private fun validateSummary(
        summary: MigrationPlaylistSummaryResponse
    ): Boolean = summary.id.isNotBlank() &&
        summary.name.isNotBlank() &&
        summary.trackCount >= 0 &&
        isValidTimestamp(summary.updatedAtUtc)

    private fun validateDetail(
        detail: MigrationPlaylistDetailResponse
    ): Boolean {
        if (detail.id.isBlank() ||
            detail.name.isBlank() ||
            !isValidTimestamp(detail.updatedAtUtc)
        ) {
            return false
        }

        return detail.tracks.all(::validateTrack)
    }

    private fun validateTrack(track: YouTubeCatalogTrack): Boolean =
        track.provider.isNotBlank() &&
            track.externalId.isNotBlank() &&
            track.title.isNotBlank() &&
            track.artist.isNotBlank() &&
            track.durationSeconds >= 0

    private fun isValidTimestamp(value: String): Boolean = try {
        Instant.parse(value)
        true
    } catch (_: DateTimeParseException) {
        false
    }

    private fun isDefinitelyBeforeSend(error: IOException): Boolean =
        error is UnknownHostException ||
            error is ConnectException ||
            error is NoRouteToHostException ||
            error is PortUnreachableException ||
            error is SSLHandshakeException

    private fun extractApiMessage(errorBody: ResponseBody?): String? {
        val raw = try {
            errorBody?.string()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: IOException) {
            null
        } catch (_: IllegalStateException) {
            null
        } ?: return null

        return try {
            val element = JSON.parseToJsonElement(raw) as? JsonObject
            element?.get("message")?.jsonPrimitive?.contentOrNull
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun invalidContext(): MigrationRemotePlaylistResult.AuthRejected =
        authRejected(MigrationAuthException(MigrationAuthFailure.INVALID_CONTEXT))

    private fun authRejected(
        error: MigrationAuthException
    ): MigrationRemotePlaylistResult.AuthRejected =
        MigrationRemotePlaylistResult.AuthRejected(
            failure = error.failure,
            message = error.message
        )

    private companion object {
        const val INVALID_RESPONSE_MESSAGE = "Resposta inválida do servidor."
        const val TIMEOUT_MESSAGE = "A conexão demorou demais. Tente novamente."
        const val CONNECTION_FAILURE_MESSAGE =
            "Falha de conexão com o servidor. Tente novamente."

        val JSON = Json { ignoreUnknownKeys = true }
    }
}
