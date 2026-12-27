package com.paulolevill.listen.mobile.data.auth

import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.ListenApi
import com.paulolevill.listen.mobile.data.remote.dto.AuthResponse
import com.paulolevill.listen.mobile.data.remote.dto.GoogleLoginRequest
import com.paulolevill.listen.mobile.data.remote.dto.LoginRequest
import com.paulolevill.listen.mobile.data.remote.dto.RegisterRequest
import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import java.time.Instant
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow

sealed interface AuthUiState {

    /** Estado antes do restore no startup (Fase B4). */
    data object Unknown : AuthUiState

    data object LoggedOut : AuthUiState

    data class LoggedIn(val user: UserProfileResponse) : AuthUiState
}

sealed interface AuthEvent {

    /** Emitido quando uma requisição autenticada recebe 401 (sessão inválida/expirada). */
    data object SessionExpired : AuthEvent

    /**
     * Emitido quando a sessão nova foi autenticada apenas em memória porque
     * a persistência falhou, mas a sessão anterior teve invalidação confirmada.
     */
    data object SessionNotPersisted : AuthEvent
}

/**
 * Fonte única de verdade da sessão de autenticação.
 *
 * O token da Listen-Api expira em 30 dias e não existe refresh token:
 * expirou, o usuário precisa entrar novamente. O logout é apenas local
 * (a API não tem endpoint de logout/revogação — decisão D6).
 *
 * Todas as transições de armazenamento e publicação são serializadas em um
 * executor dedicado de thread única. [initialize] apenas configura a época
 * atual em memória; a UI deve chamar [restoreAwaiting] no startup.
 */
object AuthSession {

    private val sessionLock = Any()
    private val executor = AuthTransitionExecutor(gateLock = sessionLock)

    private var tokenStore: TokenStore? = null
    private var configEpoch = 0L
    private var authOperationGeneration = 0L
    private var sessionGeneration = 0L

    @Volatile
    private var currentSession: StoredAuthSession? = null

    private val _state = MutableStateFlow<AuthUiState>(AuthUiState.Unknown)
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    private val eventChannel = Channel<AuthEvent>(Channel.UNLIMITED)
    val events: Flow<AuthEvent> = eventChannel.receiveAsFlow()

    private data class ConfigSnapshot(
        val epoch: Long,
        val store: TokenStore
    )

    private data class AuthOperationSnapshot(
        val config: ConfigSnapshot,
        val operationGeneration: Long
    )

    /**
     * Configura o armazenamento atual sem I/O e sem esperar o executor.
     *
     * Incrementa a época para que transições de configurações anteriores não
     * publiquem estado nem entreguem eventos na nova configuração.
     */
    fun initialize(store: TokenStore) {
        executor.checkNotWorkerThread("initialize")

        synchronized(sessionLock) {
            configEpoch += 1
            authOperationGeneration += 1
            sessionGeneration += 1
            tokenStore = store
            currentSession = null
            _state.value = AuthUiState.Unknown
            drainPendingEventsLocked()
        }
    }

    /**
     * Restaura a sessão persistida no startup, fora da main thread.
     *
     * Mantém [AuthUiState.Unknown] até concluir a leitura e as decisões de
     * limpeza. Regras:
     * - Sem sessão ou payload corrompido: LoggedOut (o SecureTokenStore
     *   já auto-limpa payload inválido ou falha de descriptografia).
     * - Sessão expirada ou com token inválido (em branco): limpa o
     *   armazenamento e passa a LoggedOut.
     * - Sessão válida: LoggedIn com o perfil armazenado.
     *
     * A restauração é puramente local, sem chamadas de rede.
     */
    suspend fun restoreAwaiting() {
        executor.checkNotWorkerThread("restoreAwaiting")

        val task = submitTransition("restoreAwaiting") { config ->
            beginExclusiveTransition(config)
            restoreTransition(config)
        }
        executor.await(task)
    }

    val isLoggedIn: Boolean
        get() = _state.value is AuthUiState.LoggedIn

    /**
     * Token válido para anexar às requisições, ou null quando não há
     * sessão em memória ou ela já expirou.
     */
    fun currentTokenOrNull(): String? {
        val session = synchronized(sessionLock) { currentSession } ?: return null

        if (!session.expiresAfterNow()) return null

        return session.token.takeIf { it.isNotBlank() }
    }

    /**
     * Captura atomicamente um snapshot da sessão autenticada atual.
     *
     * Retorna null quando não há sessão publicada como [AuthUiState.LoggedIn],
     * quando o usuário/token estão inválidos ou quando a sessão já expirou no
     * instante informado. Usuário e token vêm sempre do mesmo
     * [StoredAuthSession] lido sob `sessionLock`.
     */
    fun captureSnapshot(
        nowMillis: Long = System.currentTimeMillis()
    ): AuthSessionSnapshot? = synchronized(sessionLock) {
        val session = currentSession ?: return@synchronized null
        if (_state.value !is AuthUiState.LoggedIn) return@synchronized null
        if (session.token.isBlank() ||
            session.user.id.isBlank() ||
            session.expiresAtUtc <= nowMillis
        ) {
            return@synchronized null
        }

        AuthSessionSnapshot(
            userId = session.user.id,
            sessionGeneration = sessionGeneration,
            configEpoch = configEpoch,
            capturedAtUtc = nowMillis,
            expiresAtUtc = session.expiresAtUtc,
            token = session.token
        )
    }

    internal fun isSnapshotCurrent(
        snapshot: AuthSessionSnapshot,
        nowMillis: Long
    ): Boolean = synchronized(sessionLock) {
        val session = currentSession ?: return@synchronized false
        _state.value is AuthUiState.LoggedIn &&
            sessionGeneration == snapshot.sessionGeneration &&
            configEpoch == snapshot.configEpoch &&
            session.user.id == snapshot.userId &&
            session.expiresAtUtc > nowMillis &&
            snapshot.expiresAtUtc == session.expiresAtUtc &&
            snapshot.matchesToken(session.token)
    }

    suspend fun login(
        api: ListenApi,
        email: String,
        password: String
    ): AuthResult {
        executor.checkNotWorkerThread("login")
        val operation = beginAuthOperation("login")

        return authenticate(operation) {
            api.login(
                LoginRequest(
                    email = email.trim(),
                    password = password
                )
            )
        }
    }

    suspend fun register(
        api: ListenApi,
        request: RegisterRequest
    ): AuthResult {
        executor.checkNotWorkerThread("register")
        val operation = beginAuthOperation("register")

        return authenticate(operation) {
            api.register(request)
        }
    }

    suspend fun googleLogin(
        api: ListenApi,
        idToken: String
    ): AuthResult {
        executor.checkNotWorkerThread("googleLogin")

        if (idToken.isBlank()) {
            return AuthResult.RequestFailure(
                ApiResult.InvalidResponse("Token do Google não informado.")
            )
        }

        val operation = beginAuthOperation("googleLogin")

        return authenticate(operation) {
            api.loginWithGoogle(
                GoogleLoginRequest(idToken = idToken)
            )
        }
    }

    /** Logout local serializado: limpa o store e depois publica LoggedOut. */
    suspend fun logoutAwaiting() {
        executor.checkNotWorkerThread("logoutAwaiting")

        val task = submitTransition("logoutAwaiting") { config ->
            beginExclusiveTransition(config)
            clearStore(config.store)
            publishLoggedOutOrThrow(config, emitSessionExpired = false)
        }
        executor.await(task)
    }

    /**
     * Invalida a sessão após 401 em requisição autenticada e emite
     * [AuthEvent.SessionExpired] se a sessão ainda estava LoggedIn no ponto
     * de linearização. Só atua quando o header `Authorization` informado
     * corresponde à credencial da sessão atual.
     *
     * Chamada síncrona destinada à thread de trabalho do OkHttp; nunca deve
     * ser usada na main thread.
     */
    fun invalidate(expectedAuthorization: String?) {
        executor.checkNotWorkerThread("invalidate")
        if (expectedAuthorization.isNullOrBlank()) {
            return
        }

        val task = submitTransition("invalidate") { config ->
            invalidateTransition(config, expectedAuthorization)
        }

        try {
            executor.awaitBlocking(task)
        } catch (_: AuthTransitionCancelledException) {
            // A configuração foi substituída por initialize antes de publicar.
        }
    }

    private suspend fun authenticate(
        operation: AuthOperationSnapshot,
        call: suspend () -> AuthResponse
    ): AuthResult {
        val result = ApiClient.safeApiCall(call)

        return when (result) {
            is ApiResult.Success -> {
                val response = result.data
                val expiresAtUtc = parseExpiresAtUtc(response.expiresAtUtc)

                if (expiresAtUtc == null) {
                    AuthResult.RequestFailure(
                        ApiResult.InvalidResponse(
                            message = "Resposta de autenticação sem validade válida."
                        )
                    )
                } else {
                    val session = StoredAuthSession(
                        token = response.accessToken,
                        expiresAtUtc = expiresAtUtc,
                        user = response.user
                    )

                    val task = submitAuthOperation(operation, session)
                    executor.await(task)
                }
            }

            is ApiResult.HttpError -> AuthResult.RequestFailure(result)
            is ApiResult.NetworkError -> AuthResult.RequestFailure(result)
            is ApiResult.Timeout -> AuthResult.RequestFailure(result)
            is ApiResult.InvalidResponse -> AuthResult.RequestFailure(result)
        }
    }

    private fun beginAuthOperation(operation: String): AuthOperationSnapshot =
        synchronized(sessionLock) {
            val store = checkNotNull(tokenStore) {
                "AuthSession.initialize deve ser chamado antes de $operation."
            }
            authOperationGeneration += 1
            AuthOperationSnapshot(
                config = ConfigSnapshot(
                    epoch = configEpoch,
                    store = store
                ),
                operationGeneration = authOperationGeneration
            )
        }

    private fun submitAuthOperation(
        operation: AuthOperationSnapshot,
        session: StoredAuthSession
    ): AuthTask<AuthResult> = executor.submit(
        canStart = { isAuthOperationCurrentLocked(operation) },
        action = { persistAndPublish(operation, session) }
    )

    private fun persistAndPublish(
        operation: AuthOperationSnapshot,
        session: StoredAuthSession
    ): AuthResult {
        val config = operation.config
        ensureAuthOperationCurrent(operation)

        val saveConfirmed = try {
            config.store.save(session)
            true
        } catch (_: TokenPersistenceException) {
            false
        }

        if (saveConfirmed) {
            publishLoggedInOrThrow(
                config = config,
                session = session,
                emitNotPersisted = false,
                expectedAuthOperationGeneration = operation.operationGeneration
            )
            return AuthResult.Success(
                user = session.user,
                persistence = SessionPersistence.PERSISTED
            )
        }

        ensureAuthOperationCurrent(operation)
        val removalResult = clearStore(config.store)

        if (removalResult == RemovalResult.CONFIRMED) {
            publishLoggedInOrThrow(
                config = config,
                session = session,
                emitNotPersisted = true,
                expectedAuthOperationGeneration = operation.operationGeneration
            )
            return AuthResult.Success(
                user = session.user,
                persistence = SessionPersistence.MEMORY_ONLY
            )
        }

        ensureAuthOperationCurrent(operation)
        return AuthResult.PersistenceFailure
    }

    private fun invalidateTransition(
        config: ConfigSnapshot,
        expectedAuthorization: String
    ) {
        val expectedSessionGeneration = synchronized(sessionLock) {
            if (!isConfigCurrentLocked(config)) {
                throw AuthTransitionCancelledException(
                    "Invalidação superada por uma nova configuração de sessão."
                )
            }

            val session = currentSession
            if (session == null || _state.value !is AuthUiState.LoggedIn) {
                return
            }
            if (!authorizationMatchesSession(expectedAuthorization, session)) {
                return
            }

            authOperationGeneration += 1
            sessionGeneration
        }

        clearStore(config.store)
        publishLoggedOutOrThrow(
            config = config,
            emitSessionExpired = true,
            expectedSessionGeneration = expectedSessionGeneration
        )
    }

    private fun restoreTransition(config: ConfigSnapshot) {
        val session = try {
            config.store.load()
        } catch (e: AuthReentrancyException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        if (session == null) {
            publishLoggedOutOrThrow(config, emitSessionExpired = false)
            return
        }

        if (session.token.isBlank() || !session.expiresAfterNow()) {
            clearStore(config.store)
            publishLoggedOutOrThrow(config, emitSessionExpired = false)
            return
        }

        publishLoggedInOrThrow(
            config = config,
            session = session,
            emitNotPersisted = false
        )
    }

    private fun <T> submitTransition(
        operation: String,
        action: (ConfigSnapshot) -> T
    ): AuthTask<T> {
        executor.checkNotWorkerThread(operation)

        val config = synchronized(sessionLock) {
            val store = checkNotNull(tokenStore) {
                "AuthSession.initialize deve ser chamado antes de $operation."
            }
            ConfigSnapshot(epoch = configEpoch, store = store)
        }

        return executor.submit(
            canStart = {
                isConfigCurrentLocked(config)
            },
            action = { action(config) }
        )
    }

    private fun clearStore(store: TokenStore): RemovalResult = store.clear()

    private fun beginExclusiveTransition(config: ConfigSnapshot) {
        synchronized(sessionLock) {
            if (!isConfigCurrentLocked(config)) {
                throw AuthTransitionCancelledException(
                    "Transição superada por uma nova configuração de sessão."
                )
            }
            authOperationGeneration += 1
        }
    }

    private fun ensureAuthOperationCurrent(operation: AuthOperationSnapshot) {
        val current = synchronized(sessionLock) {
            isAuthOperationCurrentLocked(operation)
        }
        if (!current) {
            throw AuthTransitionCancelledException(
                "Operação de autenticação superada por uma operação mais recente."
            )
        }
    }

    private fun authorizationMatchesSession(
        expectedAuthorization: String,
        session: StoredAuthSession
    ): Boolean = session.token.isNotBlank() &&
        expectedAuthorization == "Bearer ${session.token}"

    private fun publishLoggedInOrThrow(
        config: ConfigSnapshot,
        session: StoredAuthSession,
        emitNotPersisted: Boolean,
        expectedAuthOperationGeneration: Long? = null
    ) {
        val published = synchronized(sessionLock) {
            if (!isConfigCurrentLocked(config)) {
                return@synchronized false
            }
            if (expectedAuthOperationGeneration != null &&
                authOperationGeneration != expectedAuthOperationGeneration
            ) {
                return@synchronized false
            }

            currentSession = session
            sessionGeneration += 1
            _state.value = AuthUiState.LoggedIn(session.user)

            if (emitNotPersisted) {
                eventChannel.trySend(AuthEvent.SessionNotPersisted)
            }
            true
        }

        if (!published) {
            throw AuthTransitionCancelledException(
                "Publicação superada por uma nova configuração ou operação de autenticação."
            )
        }
    }

    private fun publishLoggedOutOrThrow(
        config: ConfigSnapshot,
        emitSessionExpired: Boolean,
        expectedSessionGeneration: Long? = null
    ) {
        val published = synchronized(sessionLock) {
            if (!isConfigCurrentLocked(config)) {
                return@synchronized false
            }
            if (expectedSessionGeneration != null &&
                sessionGeneration != expectedSessionGeneration
            ) {
                return@synchronized false
            }

            val wasLoggedIn = _state.value is AuthUiState.LoggedIn

            currentSession = null
            sessionGeneration += 1
            _state.value = AuthUiState.LoggedOut

            if (emitSessionExpired && wasLoggedIn) {
                eventChannel.trySend(AuthEvent.SessionExpired)
            }
            true
        }

        if (!published) {
            throw AuthTransitionCancelledException(
                "Publicação superada por uma nova configuração de sessão."
            )
        }
    }

    private fun isConfigCurrentLocked(config: ConfigSnapshot): Boolean =
        configEpoch == config.epoch && tokenStore === config.store

    private fun isAuthOperationCurrentLocked(operation: AuthOperationSnapshot): Boolean =
        isConfigCurrentLocked(operation.config) &&
            authOperationGeneration == operation.operationGeneration

    private fun drainPendingEventsLocked() {
        while (eventChannel.tryReceive().isSuccess) {
            // Descarta eventos pendentes pertencentes à configuração anterior.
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
