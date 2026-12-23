package com.paulolevill.listen.mobile.data.auth

import com.paulolevill.listen.mobile.data.remote.dto.RegisterRequest
import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AuthSessionAuthIsolationTest {

    private lateinit var store: FakeTokenStore
    private lateinit var api: FakeListenApi

    @Before
    fun setUp() {
        store = FakeTokenStore()
        api = FakeListenApi()
        AuthSession.initialize(store)
    }

    @Test
    fun loginStartedInConfigA_afterInitializeB_doesNotPersistOrPublishInB() = runTest {
        val storeA = FakeTokenStore()
        val storeB = FakeTokenStore()
        AuthSession.initialize(storeA)
        val requestStarted = CompletableDeferred<Unit>()
        val releaseResponse = CompletableDeferred<Unit>()
        api.loginHandler = {
            requestStarted.complete(Unit)
            releaseResponse.await()
            testAuthResponse(token = "jwt-config-a")
        }

        val login = async(start = CoroutineStart.UNDISPATCHED) {
            try {
                AuthSession.login(api, "a@b.com", "senha123")
                null
            } catch (e: CancellationException) {
                e
            }
        }
        requestStarted.await()

        AuthSession.initialize(storeB)
        releaseResponse.complete(Unit)

        val outcome = login.await()
        assertTrue(outcome is AuthTransitionCancelledException)
        assertEquals(0, storeA.saveCalls)
        assertEquals(0, storeB.saveCalls)
        assertEquals(0, storeB.clearCalls)
        assertNull(storeB.stored)
        assertEquals(AuthUiState.Unknown, AuthSession.state.value)
        assertFalse(AuthSession.isLoggedIn)
        assertNull(AuthSession.currentTokenOrNull())
    }

    @Test
    fun registerStartedInConfigA_afterInitializeB_doesNotPersistOrPublishInB() = runTest {
        val storeA = FakeTokenStore()
        val storeB = FakeTokenStore()
        AuthSession.initialize(storeA)
        val requestStarted = CompletableDeferred<Unit>()
        val releaseResponse = CompletableDeferred<Unit>()
        api.registerHandler = {
            requestStarted.complete(Unit)
            releaseResponse.await()
            testAuthResponse(token = "jwt-register-a")
        }

        val register = async(start = CoroutineStart.UNDISPATCHED) {
            try {
                AuthSession.register(
                    api,
                    RegisterRequest(
                        name = "Paulo Levi",
                        email = "a@b.com",
                        password = "senha123"
                    )
                )
                null
            } catch (e: CancellationException) {
                e
            }
        }
        requestStarted.await()

        AuthSession.initialize(storeB)
        releaseResponse.complete(Unit)

        val outcome = register.await()
        assertTrue(outcome is AuthTransitionCancelledException)
        assertEquals(0, storeA.saveCalls)
        assertEquals(0, storeB.saveCalls)
        assertEquals(0, storeB.clearCalls)
        assertNull(storeB.stored)
        assertEquals(AuthUiState.Unknown, AuthSession.state.value)
        assertFalse(AuthSession.isLoggedIn)
    }

    @Test
    fun concurrentLogins_outOfOrder_onlyNewestStartedPublishes() = runTest {
        val oldStarted = CompletableDeferred<Unit>()
        val oldRelease = CompletableDeferred<Unit>()
        val newStarted = CompletableDeferred<Unit>()
        val newRelease = CompletableDeferred<Unit>()
        api.loginHandler = { request ->
            when (request.email) {
                "old@listen.com" -> {
                    oldStarted.complete(Unit)
                    oldRelease.await()
                    testAuthResponse(token = "jwt-old")
                }

                "new@listen.com" -> {
                    newStarted.complete(Unit)
                    newRelease.await()
                    testAuthResponse(token = "jwt-new")
                }

                else -> error("e-mail inesperado")
            }
        }

        val oldLogin = async(start = CoroutineStart.UNDISPATCHED) {
            try {
                AuthSession.login(api, "old@listen.com", "senha123")
                null
            } catch (e: CancellationException) {
                e
            }
        }
        oldStarted.await()

        val newLogin = async(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.login(api, "new@listen.com", "senha123")
        }
        newStarted.await()

        newRelease.complete(Unit)
        val newResult = newLogin.await()
        assertTrue(newResult is AuthResult.Success)
        assertEquals("jwt-new", store.stored?.token)
        assertEquals("jwt-new", AuthSession.currentTokenOrNull())
        assertEquals(1, store.saveCalls)

        oldRelease.complete(Unit)
        val oldOutcome = oldLogin.await()
        assertTrue(oldOutcome is AuthTransitionCancelledException)
        assertTrue(AuthSession.isLoggedIn)
        assertEquals("jwt-new", AuthSession.currentTokenOrNull())
        assertEquals("jwt-new", store.stored?.token)
        assertEquals(1, store.saveCalls)
        assertEquals(0, store.clearCalls)
    }

    @Test
    fun obsoleteLogin_cannotSaveOrClearStore() = runTest {
        store.failSave = true
        val oldStarted = CompletableDeferred<Unit>()
        val oldRelease = CompletableDeferred<Unit>()
        val newStarted = CompletableDeferred<Unit>()
        val newRelease = CompletableDeferred<Unit>()
        api.loginHandler = { request ->
            when (request.email) {
                "old@listen.com" -> {
                    oldStarted.complete(Unit)
                    oldRelease.await()
                    testAuthResponse(token = "jwt-old")
                }

                "new@listen.com" -> {
                    newStarted.complete(Unit)
                    newRelease.await()
                    testAuthResponse(token = "jwt-new")
                }

                else -> error("e-mail inesperado")
            }
        }

        val oldLogin = async(start = CoroutineStart.UNDISPATCHED) {
            try {
                AuthSession.login(api, "old@listen.com", "senha123")
                null
            } catch (e: CancellationException) {
                e
            }
        }
        oldStarted.await()
        val newLogin = async(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.login(api, "new@listen.com", "senha123")
        }
        newStarted.await()

        oldRelease.complete(Unit)
        val oldOutcome = oldLogin.await()
        assertTrue(oldOutcome is AuthTransitionCancelledException)
        assertEquals(0, store.saveCalls)
        assertEquals(0, store.clearCalls)
        assertNull(store.stored)
        assertEquals(AuthUiState.Unknown, AuthSession.state.value)

        store.failSave = false
        newRelease.complete(Unit)
        assertTrue(newLogin.await() is AuthResult.Success)
        assertEquals("jwt-new", store.stored?.token)
        assertEquals(1, store.saveCalls)
        assertEquals(0, store.clearCalls)
    }

    @Test
    fun loginPendingThenLogout_oldResponseCannotReauthenticate() = runTest {
        store.save(validSession("jwt-old"))
        AuthSession.restoreAwaiting()
        assertTrue(AuthSession.isLoggedIn)
        val savesBefore = store.saveCalls

        val requestStarted = CompletableDeferred<Unit>()
        val releaseResponse = CompletableDeferred<Unit>()
        api.loginHandler = {
            requestStarted.complete(Unit)
            releaseResponse.await()
            testAuthResponse(token = "jwt-new")
        }

        val login = async(start = CoroutineStart.UNDISPATCHED) {
            try {
                AuthSession.login(api, "a@b.com", "senha123")
                null
            } catch (e: CancellationException) {
                e
            }
        }
        requestStarted.await()

        AuthSession.logoutAwaiting()
        assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
        assertFalse(AuthSession.isLoggedIn)
        assertNull(store.stored)
        assertEquals(1, store.clearCalls)

        releaseResponse.complete(Unit)
        val outcome = login.await()
        assertTrue(outcome is AuthTransitionCancelledException)
        assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
        assertFalse(AuthSession.isLoggedIn)
        assertNull(store.stored)
        assertNull(AuthSession.currentTokenOrNull())
        assertEquals(savesBefore, store.saveCalls)
        assertEquals(1, store.clearCalls)
    }

    @Test
    fun loginPendingThenRestore_oldResponseCannotOverwriteRestoredSession() = runTest {
        store.save(validSession("jwt-restored"))
        val savesBefore = store.saveCalls
        val requestStarted = CompletableDeferred<Unit>()
        val releaseResponse = CompletableDeferred<Unit>()
        api.loginHandler = {
            requestStarted.complete(Unit)
            releaseResponse.await()
            testAuthResponse(token = "jwt-new")
        }

        val login = async(start = CoroutineStart.UNDISPATCHED) {
            try {
                AuthSession.login(api, "a@b.com", "senha123")
                null
            } catch (e: CancellationException) {
                e
            }
        }
        requestStarted.await()

        AuthSession.restoreAwaiting()
        assertTrue(AuthSession.isLoggedIn)
        assertEquals("jwt-restored", AuthSession.currentTokenOrNull())

        releaseResponse.complete(Unit)
        val outcome = login.await()
        assertTrue(outcome is AuthTransitionCancelledException)
        assertTrue(AuthSession.isLoggedIn)
        assertEquals("jwt-restored", AuthSession.currentTokenOrNull())
        assertEquals("jwt-restored", store.stored?.token)
        assertEquals(savesBefore, store.saveCalls)
        assertEquals(0, store.clearCalls)
    }

    @Test
    fun loginStartedDuringRestoreLoad_publishesAfterRestoreAndWins() = runTest {
        store.save(validSession("jwt-restored"))
        val loadStarted = CountDownLatch(1)
        val releaseLoad = CountDownLatch(1)
        store.onLoad = {
            loadStarted.countDown()
            releaseLoad.await(5, TimeUnit.SECONDS)
        }

        val restore = async(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.restoreAwaiting()
        }
        assertTrue(loadStarted.await(5, TimeUnit.SECONDS))

        val login = async(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.login(api, "new@listen.com", "senha123")
        }

        releaseLoad.countDown()
        restore.await()
        val result = login.await()
        assertTrue(result is AuthResult.Success)
        assertTrue(AuthSession.isLoggedIn)
        assertEquals("jwt-123", AuthSession.currentTokenOrNull())
        assertEquals("jwt-123", store.stored?.token)
    }

    private fun validSession(token: String) = StoredAuthSession(
        token = token,
        expiresAtUtc = Long.MAX_VALUE / 2,
        user = UserProfileResponse(
            id = "user-1",
            username = "paulo",
            name = "Paulo Levi",
            email = "paulo@listen.com",
            hasPassword = true
        )
    )
}
