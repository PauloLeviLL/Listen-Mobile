package com.paulolevill.listen.mobile.data.auth

import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.ListenApi
import com.paulolevill.listen.mobile.data.remote.dto.AuthResponse
import com.paulolevill.listen.mobile.data.remote.dto.LoginRequest
import com.paulolevill.listen.mobile.data.remote.dto.RegisterRequest
import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.format.DateTimeParseException

sealed interface AuthUiState {

    /** Estado antes do restore no startup (Fase B4). */
    data object Unknown : AuthUiState

    data object LoggedOut : AuthUiState

    data class LoggedIn(val user: UserProfileResponse) : AuthUiState
}

sealed interface AuthEvent {

    /** Emitido quando uma requisição autenticada recebe 401 (sessão inválida/expirada). */
    data object SessionExpired : AuthEvent
}

/**
 * Fonte única de verdade da sessão de autenticação.
 *
 * O token da Listen-Api expira em 30 dias e não existe refresh token:
 * expirou, o usuário precisa entrar novamente. O logout é apenas local
 * (a API não tem endpoint de logout/revogação — decisão D6).
 *
 * [initialize] deve ser chamado uma vez no startup com o [TokenStore]
 * de produção; a UI observa [state] e [events].
 */
object AuthSession {

    @Volatile
    private var tokenStore: TokenStore? = null

    @Volatile
    private var currentSession: StoredAuthSession? = null

    private val _state = MutableStateFlow<AuthUiState>(AuthUiState.Unknown)
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<AuthEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<AuthEvent> = _events.asSharedFlow()

    fun initialize(store: TokenStore) {
        tokenStore = store
        currentSession = null
        _state.value = AuthUiState.Unknown
    }

    /**
     * Restaura a sessão persistida no startup (uma vez por criação de
     * activity, antes da composição).
     *
     * Regras:
     * - Sem sessão ou payload corrompido: LoggedOut (o SecureTokenStore
     *   já auto-limpa payload inválido ou falha de descriptografia).
     * - Sessão expirada ou com token inválido (em branco): limpa o
     *   armazenamento e passa a LoggedOut.
     * - Sessão válida: LoggedIn com o perfil armazenado.
     *
     * A restauração é puramente local, sem chamadas de rede: falha de
     * rede nunca declara a sessão expirada. A validação remota via
     * /api/auth/me foi descartada no startup porque a API não possui
     * revogação/refresh (D6) — um 401 real só ocorreria por rotação de
     * segredo no servidor e já é tratado pelo SessionExpiredInterceptor
     * na primeira requisição autenticada.
     */
    fun restore() {
        val session = try {
            tokenStore?.load()
        } catch (_: Exception) {
            null
        }

        if (session == null) {
            currentSession = null
            _state.value = AuthUiState.LoggedOut
            return
        }

        if (session.token.isBlank() || !session.expiresAfterNow()) {
            clearSession()
            _state.value = AuthUiState.LoggedOut
            return
        }

        currentSession = session
        _state.value = AuthUiState.LoggedIn(session.user)
    }

    val isLoggedIn: Boolean
        get() = _state.value is AuthUiState.LoggedIn

    /**
     * Token válido para anexar às requisições, ou null quando não há
     * sessão em memória ou ela já expirou.
     */
    fun currentTokenOrNull(): String? {
        val session = currentSession ?: return null

        if (!session.expiresAfterNow()) return null

        return session.token.takeIf { it.isNotBlank() }
    }

    suspend fun login(
        api: ListenApi,
        email: String,
        password: String
    ): ApiResult<UserProfileResponse> = authenticate {
        api.login(
            LoginRequest(
                email = email.trim(),
                password = password
            )
        )
    }

    suspend fun register(
        api: ListenApi,
        request: RegisterRequest
    ): ApiResult<UserProfileResponse> = authenticate {
        api.register(request)
    }

    /** Logout local: limpa store e memória. A API não invalida o token (D6). */
    fun logout() {
        clearSession()
        _state.value = AuthUiState.LoggedOut
    }

    /**
     * Invalida a sessão após 401 em requisição autenticada e emite
     * [AuthEvent.SessionExpired]. Não emite evento se já deslogado.
     */
    fun invalidate() {
        val wasLoggedIn = _state.value is AuthUiState.LoggedIn

        clearSession()
        _state.value = AuthUiState.LoggedOut

        if (wasLoggedIn) {
            _events.tryEmit(AuthEvent.SessionExpired)
        }
    }

    private suspend fun authenticate(
        call: suspend () -> AuthResponse
    ): ApiResult<UserProfileResponse> {
        val result = ApiClient.safeApiCall(call)

        return when (result) {
            is ApiResult.Success -> {
                val response = result.data
                val expiresAtUtc = parseExpiresAtUtc(response.expiresAtUtc)

                if (expiresAtUtc == null) {
                    ApiResult.InvalidResponse(
                        message = "Resposta de autenticação sem validade válida."
                    )
                } else {
                    persistAndPublish(response, expiresAtUtc)

                    ApiResult.Success(response.user)
                }
            }

            is ApiResult.HttpError -> result
            is ApiResult.NetworkError -> result
            is ApiResult.Timeout -> result
            is ApiResult.InvalidResponse -> result
        }
    }

    private fun persistAndPublish(
        response: AuthResponse,
        expiresAtUtc: Long
    ) {
        val session = StoredAuthSession(
            token = response.accessToken,
            expiresAtUtc = expiresAtUtc,
            user = response.user
        )

        currentSession = session

        try {
            tokenStore?.save(session)
        } catch (_: Exception) {
            // Se a persistência falhar, a sessão continua em memória
            // até o próximo restart (degradação graciosa documentada).
        }

        _state.value = AuthUiState.LoggedIn(response.user)
    }

    private fun clearSession() {
        currentSession = null

        try {
            tokenStore?.clear()
        } catch (_: Exception) {
            // O logout não pode falhar por problemas de armazenamento.
        }
    }

    private fun parseExpiresAtUtc(value: String): Long? = try {
        Instant.parse(value).toEpochMilli()
    } catch (_: DateTimeParseException) {
        null
    }

    private fun StoredAuthSession.expiresAfterNow(): Boolean =
        expiresAtUtc > System.currentTimeMillis()
}