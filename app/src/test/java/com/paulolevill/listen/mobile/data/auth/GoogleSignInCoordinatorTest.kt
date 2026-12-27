package com.paulolevill.listen.mobile.data.auth

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class GoogleSignInCoordinatorTest {

    @Test
    fun signIn_success_returnsIdToken() = runTest {
        val coordinator = GoogleSignInCoordinator(
            FakeGoogleIdTokenSource(GoogleSignInResult.Success("id-token"))
        )

        assertEquals(
            GoogleSignInResult.Success("id-token"),
            coordinator.signIn()
        )
    }

    @Test
    fun signIn_userCancellation_isReturnedAsCancelled() = runTest {
        val coordinator = GoogleSignInCoordinator(
            FakeGoogleIdTokenSource(GoogleSignInResult.Cancelled)
        )

        assertEquals(GoogleSignInResult.Cancelled, coordinator.signIn())
    }

    @Test
    fun signIn_sourceFailure_returnsFriendlyFailure() = runTest {
        val coordinator = GoogleSignInCoordinator(
            FakeGoogleIdTokenSource(
                GoogleSignInResult.Failure("Não foi possível concluir o login com Google.")
            )
        )

        val result = coordinator.signIn()

        assertTrue(result is GoogleSignInResult.Failure)
        assertEquals(
            "Não foi possível concluir o login com Google.",
            (result as GoogleSignInResult.Failure).message
        )
    }

    @Test
    fun signIn_sourceThrows_returnsFailure() = runTest {
        val coordinator = GoogleSignInCoordinator(
            object : GoogleIdTokenSource {
                override suspend fun requestIdToken(): GoogleSignInResult {
                    throw IllegalStateException("falha ao obter o token")
                }
            }
        )

        val result = coordinator.signIn()

        assertTrue(result is GoogleSignInResult.Failure)
    }

    @Test
    fun concurrentAttempts_rejectSecondAndReleaseGuardAfterCompletion() = runTest {
        val gate = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val coordinator = GoogleSignInCoordinator(
            object : GoogleIdTokenSource {
                override suspend fun requestIdToken(): GoogleSignInResult {
                    calls.incrementAndGet()
                    gate.await()
                    return GoogleSignInResult.Success("id-token")
                }
            }
        )

        val first = async { coordinator.signIn() }
        runCurrent()
        assertEquals(1, calls.get())

        val second = coordinator.signIn()
        assertTrue(second is GoogleSignInResult.Failure)
        assertEquals(1, calls.get())

        gate.complete(Unit)
        first.join()
        assertEquals(GoogleSignInResult.Success("id-token"), first.await())

        val third = coordinator.signIn()
        assertEquals(GoogleSignInResult.Success("id-token"), third)
        assertEquals(2, calls.get())
    }

    private class FakeGoogleIdTokenSource(
        private val result: GoogleSignInResult
    ) : GoogleIdTokenSource {
        override suspend fun requestIdToken(): GoogleSignInResult = result
    }
}