package com.paulolevill.listen.mobile.data.auth

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AuthSessionEventsTest {

    private lateinit var store: FakeTokenStore
    private lateinit var api: FakeListenApi

    @Before
    fun setUp() {
        store = FakeTokenStore()
        api = FakeListenApi()
        AuthSession.initialize(store)
    }

    @Test
    fun eventBeforeCollector_isBufferedAndDeliveredExactlyOnce() = runTest {
        assertTrue(AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success)
        AuthSession.invalidate("Bearer jwt-123")

        val event = withTimeout(5_000) {
            AuthSession.events.first()
        }
        assertEquals(AuthEvent.SessionExpired, event)

        val second = withTimeoutOrNull(100) {
            AuthSession.events.first()
        }
        assertNull(second)
    }

    @Test
    fun eventAfterCollector_isDelivered() = runTest {
        val received = CompletableDeferred<AuthEvent>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.events.collect { received.complete(it) }
        }

        try {
            assertTrue(AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success)
            AuthSession.invalidate("Bearer jwt-123")

            assertEquals(
                AuthEvent.SessionExpired,
                withTimeout(5_000) { received.await() }
            )
        } finally {
            job.cancel()
        }
    }

    @Test
    fun singleEvent_isDeliveredToOnlyOneCollector() = runTest {
        val first = CompletableDeferred<AuthEvent>()
        val second = CompletableDeferred<AuthEvent>()
        val firstJob = launch(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.events.collect { first.complete(it) }
        }
        val secondJob = launch(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.events.collect { second.complete(it) }
        }

        try {
            assertTrue(AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success)
            AuthSession.invalidate("Bearer jwt-123")

            val winner = withTimeout(5_000) {
                select<AuthEvent> {
                    first.onAwait { it }
                    second.onAwait { it }
                }
            }
            assertEquals(AuthEvent.SessionExpired, winner)
            testScheduler.runCurrent()
            assertTrue(first.isCompleted xor second.isCompleted)
        } finally {
            firstJob.cancel()
            secondJob.cancel()
        }
    }

    @Test
    fun initialize_drainsEventsFromPreviousConfiguration() = runTest {
        assertTrue(AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success)
        AuthSession.invalidate("Bearer jwt-123")

        AuthSession.initialize(FakeTokenStore())

        assertEquals(AuthUiState.Unknown, AuthSession.state.value)
        val event = withTimeoutOrNull(100) {
            AuthSession.events.first()
        }
        assertNull(event)
    }

    @Test
    fun initializeDuringMemoryOnlyPublish_preventsStaleEvent() = runTest {
        store.failSave = true
        val clearStarted = CountDownLatch(1)
        val releaseClear = CountDownLatch(1)
        store.onClear = {
            clearStarted.countDown()
            releaseClear.await(5, TimeUnit.SECONDS)
        }

        val login = async(start = CoroutineStart.UNDISPATCHED) {
            try {
                AuthSession.login(api, "a@b.com", "senha123")
                null
            } catch (e: CancellationException) {
                e
            }
        }

        assertTrue(clearStarted.await(5, TimeUnit.SECONDS))
        val newStore = FakeTokenStore()
        AuthSession.initialize(newStore)
        releaseClear.countDown()

        assertTrue(login.await() is AuthTransitionCancelledException)
        assertEquals(AuthUiState.Unknown, AuthSession.state.value)
        assertEquals(0, newStore.loadCalls)
        assertEquals(0, newStore.clearCalls)

        val event = withTimeoutOrNull(100) {
            AuthSession.events.first()
        }
        assertNull(event)
    }
}
