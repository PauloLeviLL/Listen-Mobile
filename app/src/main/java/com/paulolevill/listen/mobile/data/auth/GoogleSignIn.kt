package com.paulolevill.listen.mobile.data.auth

import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

sealed interface GoogleSignInResult {

    data class Success(val idToken: String) : GoogleSignInResult

    data object Cancelled : GoogleSignInResult

    data class Failure(val message: String) : GoogleSignInResult
}

interface GoogleIdTokenSource {
    suspend fun requestIdToken(): GoogleSignInResult
}

class GoogleSignInCoordinator(
    private val source: GoogleIdTokenSource
) {
    private val inFlight = AtomicBoolean(false)

    suspend fun signIn(): GoogleSignInResult {
        if (!inFlight.compareAndSet(false, true)) {
            return GoogleSignInResult.Failure(
                "Já há uma autenticação com Google em andamento."
            )
        }

        return try {
            source.requestIdToken()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            GoogleSignInResult.Failure(
                "Não foi possível concluir o login com Google."
            )
        } finally {
            inFlight.set(false)
        }
    }
}