package com.paulolevill.listen.mobile.data.auth

import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AuthSessionTransitionTest {

    private lateinit var store: FakeTokenStore
    private lateinit var api: FakeListenApi

    @Before
    fun setUp() {
        store = FakeTokenStore()
        api = FakeListenApi()
        AuthSession.initialize(store)
    }

    @Test
    fun login_doesNotPublishUntilSaveIsConfirmed() = runTest {
        val saveStarted = CountDownLatch(1)
        val releaseSave = CountDownLatch(1)
        store.onSave = {
            saveStarted.countDown()
            releaseSave.await(5, TimeUnit.SECONDS)
        }

        val login = async(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.login(api, "a@b.com", "senha123")
        }

        try {
            assertTrue(saveStarted.await(5, TimeUnit.SECONDS))
            assertEquals(AuthUiState.Unknown, AuthSession.state.value)
            assertFalse(AuthSession.isLoggedIn)
            assertNull(AuthSession.currentTokenOrNull())
            assertNull(store.stored)
        } finally {
            releaseSave.countDown()
        }

        val result = login.await()
        assertTrue(result is AuthResult.Success)
        assertEquals(SessionPersistence.PERSISTED, (result as AuthResult.Success).persistence)
        assertTrue(AuthSession.isLoggedIn)
        assertEquals("jwt-123", AuthSession.currentTokenOrNull())
        assertEquals("jwt-123", store.stored?.token)
    }

    @Test
    fun logout_doesNotPublishLoggedOutBeforeRemovalCompletes() = runTest {
        val loginResult = AuthSession.login(api, "a@b.com", "senha123")
        assertTrue(loginResult is AuthResult.Success)

        val clearStarted = CountDownLatch(1)
        val releaseClear = CountDownLatch(1)
        store.onClear = {
            clearStarted.countDown()
            releaseClear.await(5, TimeUnit.SECONDS)
        }

        val logout = async(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.logoutAwaiting()
        }

        try {
            assertTrue(clearStarted.await(5, TimeUnit.SECONDS))
            assertTrue(AuthSession.state.value is AuthUiState.LoggedIn)
            assertTrue(AuthSession.isLoggedIn)
            assertNotNull(AuthSession.currentTokenOrNull())
        } finally {
            releaseClear.countDown()
        }

        logout.await()
        assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
        assertFalse(AuthSession.isLoggedIn)
        assertNull(store.stored)
        assertEquals(1, store.clearCalls)
    }

    @Test
    fun restore_keepsUnknownWhileLoadIsInProgress() = runTest {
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

        try {
            assertTrue(loadStarted.await(5, TimeUnit.SECONDS))
            assertEquals(AuthUiState.Unknown, AuthSession.state.value)
            assertFalse(AuthSession.isLoggedIn)
        } finally {
            releaseLoad.countDown()
        }

        restore.await()
        assertTrue(AuthSession.state.value is AuthUiState.LoggedIn)
        assertEquals("jwt-restored", AuthSession.currentTokenOrNull())
    }

    @Test
    fun restore_keepsUnknownWhileExpiredSessionRemovalCompletes() = runTest {
        store.save(
            validSession("jwt-expired").copy(expiresAtUtc = 1L)
        )
        val clearStarted = CountDownLatch(1)
        val releaseClear = CountDownLatch(1)
        store.onClear = {
            clearStarted.countDown()
            releaseClear.await(5, TimeUnit.SECONDS)
        }

        val restore = async(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.restoreAwaiting()
        }

        try {
            assertTrue(clearStarted.await(5, TimeUnit.SECONDS))
            assertEquals(AuthUiState.Unknown, AuthSession.state.value)
        } finally {
            releaseClear.countDown()
        }

        restore.await()
        assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
        assertNull(store.stored)
        assertEquals(1, store.clearCalls)
    }

    @Test
    fun restoreAndLogout_areSerializedInSubmissionOrder() = runTest {
        store.save(validSession("jwt-serialized"))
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

        val logout = async(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.logoutAwaiting()
        }
        // Enquanto o restore está em execução, o logout fica enfileirado:
        // ainda não pode ter chamado clear() no TokenStore.
        assertEquals(0, store.clearCalls)

        releaseLoad.countDown()
        restore.await()
        logout.await()

        assertEquals(1, store.loadCalls)
        assertEquals(1, store.clearCalls)
        assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
        assertNull(store.stored)
    }

    @Test
    fun initializeDuringRestore_preventsStalePublicationAndEvents() = runTest {
        store.save(validSession("jwt-old"))
        val loadStarted = CountDownLatch(1)
        val releaseLoad = CountDownLatch(1)
        store.onLoad = {
            loadStarted.countDown()
            releaseLoad.await(5, TimeUnit.SECONDS)
        }

        val restore = async(start = CoroutineStart.UNDISPATCHED) {
            try {
                AuthSession.restoreAwaiting()
                null
            } catch (e: CancellationException) {
                e
            }
        }
        assertTrue(loadStarted.await(5, TimeUnit.SECONDS))

        val newStore = FakeTokenStore()
        AuthSession.initialize(newStore)
        releaseLoad.countDown()

        val failure = restore.await()
        assertTrue(failure is AuthTransitionCancelledException)
        assertEquals(AuthUiState.Unknown, AuthSession.state.value)
        assertFalse(AuthSession.isLoggedIn)
        assertNull(AuthSession.currentTokenOrNull())
        assertEquals(0, newStore.loadCalls)
        assertEquals(0, newStore.clearCalls)
        assertEquals(0, newStore.saveCalls)
    }

    @Test
    fun initializeSupersedesQueuedTransitionWithoutTouchingStore() = runTest {
        store.save(validSession("jwt-old"))
        val loadStarted = CountDownLatch(1)
        val releaseLoad = CountDownLatch(1)
        store.onLoad = {
            loadStarted.countDown()
            releaseLoad.await(5, TimeUnit.SECONDS)
        }

        val restore = async(start = CoroutineStart.UNDISPATCHED) {
            try {
                AuthSession.restoreAwaiting()
                null
            } catch (e: CancellationException) {
                e
            }
        }
        assertTrue(loadStarted.await(5, TimeUnit.SECONDS))

        val queuedLogout = async(start = CoroutineStart.UNDISPATCHED) {
            try {
                AuthSession.logoutAwaiting()
                null
            } catch (e: CancellationException) {
                e
            }
        }

        val newStore = FakeTokenStore()
        AuthSession.initialize(newStore)
        releaseLoad.countDown()

        assertTrue(restore.await() is AuthTransitionCancelledException)
        assertTrue(queuedLogout.await() is AuthTransitionCancelledException)
        assertEquals(0, store.clearCalls)
        assertEquals(0, newStore.clearCalls)
        assertEquals(0, newStore.loadCalls)
        assertEquals(AuthUiState.Unknown, AuthSession.state.value)
    }

    @Test
    fun concurrentInitialize_doesNoIoAndLeavesSingleActiveConfig() = runTest {
        val stores = List(8) { FakeTokenStore() }
        val ready = CountDownLatch(stores.size)
        val start = CountDownLatch(1)
        val threads = stores.map { candidate ->
            Thread {
                ready.countDown()
                start.await(5, TimeUnit.SECONDS)
                AuthSession.initialize(candidate)
            }
        }

        threads.forEach { it.start() }
        assertTrue(ready.await(5, TimeUnit.SECONDS))
        start.countDown()
        threads.forEach {
            it.join(5_000)
            assertFalse(it.isAlive)
        }

        assertEquals(AuthUiState.Unknown, AuthSession.state.value)
        assertTrue(stores.all { it.loadCalls == 0 && it.saveCalls == 0 && it.clearCalls == 0 })

        AuthSession.restoreAwaiting()

        assertEquals(1, stores.sumOf { it.loadCalls })
        assertEquals(0, stores.sumOf { it.clearCalls })
    }

    @Test
    fun concurrentInvalidate_isSerializedAndEmitsSessionExpiredOnce() = runTest {
        store.save(validSession("jwt-concurrent"))
        AuthSession.restoreAwaiting()
        assertTrue(AuthSession.isLoggedIn)

        val threadCount = 6
        val ready = CountDownLatch(threadCount)
        val start = CountDownLatch(1)
        val errors = AtomicReference<Throwable?>()
        val threads = List(threadCount) {
            Thread {
                ready.countDown()
                start.await(5, TimeUnit.SECONDS)
                try {
                    AuthSession.invalidate("Bearer jwt-concurrent")
                } catch (error: Throwable) {
                    errors.compareAndSet(null, error)
                }
            }
        }

        threads.forEach { it.start() }
        assertTrue(ready.await(5, TimeUnit.SECONDS))
        start.countDown()
        threads.forEach {
            it.join(5_000)
            assertFalse(it.isAlive)
        }

        assertNull(errors.get())
        assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
        assertFalse(AuthSession.isLoggedIn)
        assertNull(store.stored)
        assertEquals(AuthEvent.SessionExpired, AuthSession.events.first())

        val secondEvent = withTimeoutOrNull(100) {
            AuthSession.events.first()
        }
        assertNull(secondEvent)
    }

    @Test
    fun invalidateWithOldAuthorization_afterNewSessionPublished_keepsNewSession() = runTest {
        assertTrue(AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success)
        api.loginResponse = testAuthResponse(token = "jwt-new")
        assertTrue(AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success)
        assertEquals("jwt-new", AuthSession.currentTokenOrNull())

        AuthSession.invalidate("Bearer jwt-123")

        assertTrue(AuthSession.isLoggedIn)
        assertEquals("jwt-new", AuthSession.currentTokenOrNull())
        assertEquals("jwt-new", store.stored?.token)
        assertEquals(0, store.clearCalls)
        assertEquals(
            null,
            withTimeoutOrNull(100) {
                AuthSession.events.first()
            }
        )
    }

    @Test
    fun invalidateWithMissingOrInvalidAuthorization_keepsSessionAndDoesNotClearStore() = runTest {
        assertTrue(AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success)

        AuthSession.invalidate(null)
        AuthSession.invalidate("")
        AuthSession.invalidate("Basic abc")
        AuthSession.invalidate("Bearer outro-token")

        assertTrue(AuthSession.isLoggedIn)
        assertEquals("jwt-123", AuthSession.currentTokenOrNull())
        assertEquals("jwt-123", store.stored?.token)
        assertEquals(0, store.clearCalls)
        assertEquals(
            null,
            withTimeoutOrNull(100) {
                AuthSession.events.first()
            }
        )

        AuthSession.invalidate("Bearer jwt-123")
        assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
        assertEquals(1, store.clearCalls)
        assertEquals(
            AuthEvent.SessionExpired,
            AuthSession.events.first()
        )
    }

    @Test
    fun oldInvalidationInProgress_doesNotClearNewLoginQueuedBehindIt() = runTest {
        assertTrue(AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success)
        val clearStarted = CountDownLatch(1)
        val releaseClear = CountDownLatch(1)
        store.onClear = {
            clearStarted.countDown()
            releaseClear.await(5, TimeUnit.SECONDS)
        }
        val errors = AtomicReference<Throwable?>()
        val invalidateThread = Thread {
            try {
                AuthSession.invalidate("Bearer jwt-123")
            } catch (error: Throwable) {
                errors.compareAndSet(null, error)
            }
        }
        invalidateThread.start()

        var login: Deferred<AuthResult>? = null
        try {
            assertTrue(clearStarted.await(5, TimeUnit.SECONDS))
            api.loginResponse = testAuthResponse(token = "jwt-new-after-401")
            login = async(start = CoroutineStart.UNDISPATCHED) {
                AuthSession.login(api, "a@b.com", "senha123")
            }
        } finally {
            releaseClear.countDown()
        }

        invalidateThread.join(5_000)
        assertFalse(invalidateThread.isAlive)
        assertNull(errors.get())

        val result = login!!.await()
        assertTrue(result is AuthResult.Success)
        assertTrue(AuthSession.isLoggedIn)
        assertEquals("jwt-new-after-401", AuthSession.currentTokenOrNull())
        assertEquals("jwt-new-after-401", store.stored?.token)
        assertEquals(1, store.clearCalls)
        assertEquals(2, store.saveCalls)
        assertEquals(AuthEvent.SessionExpired, AuthSession.events.first())
    }

    @Test
    fun tokenStoreIo_runsOnDedicatedWorkerThreadNotCallerMainThread() = runTest {
        val callerThread = Thread.currentThread()

        assertEquals(0, store.saveCalls)
        assertEquals(0, store.loadCalls)
        assertEquals(0, store.clearCalls)

        val loginResult = AuthSession.login(api, "a@b.com", "senha123")
        assertTrue(loginResult is AuthResult.Success)
        assertNotNull(store.lastSaveThread)
        assertNotEquals(callerThread, store.lastSaveThread)
        assertEquals("listen-auth-transition", store.lastSaveThread?.name)

        AuthSession.logoutAwaiting()
        assertNotNull(store.lastClearThread)
        assertNotEquals(callerThread, store.lastClearThread)
        assertEquals("listen-auth-transition", store.lastClearThread?.name)

        val restoreStore = FakeTokenStore()
        AuthSession.initialize(restoreStore)
        assertEquals(0, restoreStore.loadCalls)
        assertEquals(0, restoreStore.saveCalls)
        assertEquals(0, restoreStore.clearCalls)

        AuthSession.restoreAwaiting()
        assertNotNull(restoreStore.lastLoadThread)
        assertNotEquals(callerThread, restoreStore.lastLoadThread)
        assertEquals("listen-auth-transition", restoreStore.lastLoadThread?.name)
    }

    @Test
    fun unexpectedStoreException_propagatesAndWorkerSurvivesForNextLogin() = runTest {
        store.saveFailure = IllegalStateException("unexpected persistence failure")

        var caught: Throwable? = null
        try {
            AuthSession.login(api, "a@b.com", "senha123")
        } catch (error: Throwable) {
            caught = error
        }

        assertTrue(caught is IllegalStateException)
        assertEquals("unexpected persistence failure", caught?.message)
        assertEquals(AuthUiState.Unknown, AuthSession.state.value)
        assertFalse(AuthSession.isLoggedIn)

        store.saveFailure = null
        val next = AuthSession.login(api, "a@b.com", "senha123")
        assertTrue(next is AuthResult.Success)
        assertTrue(AuthSession.isLoggedIn)
        assertEquals("jwt-123", AuthSession.currentTokenOrNull())
    }

    @Test
    fun reentrantInitializeFromWorkerStoreCallback_isRejectedAndWorkerSurvives() = runTest {
        store.onSave = {
            AuthSession.initialize(FakeTokenStore())
        }

        var caught: Throwable? = null
        try {
            AuthSession.login(api, "a@b.com", "senha123")
        } catch (error: Throwable) {
            caught = error
        }

        assertTrue(caught is AuthReentrancyException)
        assertEquals(AuthUiState.Unknown, AuthSession.state.value)
        assertFalse(AuthSession.isLoggedIn)

        store.onSave = null
        val next = AuthSession.login(api, "a@b.com", "senha123")
        assertTrue(next is AuthResult.Success)
        assertTrue(AuthSession.isLoggedIn)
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
