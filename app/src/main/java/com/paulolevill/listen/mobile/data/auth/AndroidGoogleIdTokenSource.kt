package com.paulolevill.listen.mobile.data.auth

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.CustomCredential
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import kotlinx.coroutines.CancellationException

class AndroidGoogleIdTokenSource(
    private val activity: Activity,
    private val webClientId: String
) : GoogleIdTokenSource {

    override suspend fun requestIdToken(): GoogleSignInResult {
        if (webClientId.isBlank()) {
            return GoogleSignInResult.Failure(
                "Login com Google não está configurado."
            )
        }

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(
                GetGoogleIdOption.Builder()
                    .setServerClientId(webClientId)
                    .setFilterByAuthorizedAccounts(false)
                    .build()
            )
            .build()

        return try {
            val response = CredentialManager.create(activity).getCredential(
                request = request,
                context = activity
            )
            val credential = response.credential
            val googleCredential = when (credential) {
                is CustomCredential ->
                    if (credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                        GoogleIdTokenCredential.createFrom(credential.data)
                    } else {
                        null
                    }

                else -> null
            }
            val idToken = googleCredential?.idToken
            if (idToken.isNullOrBlank()) {
                GoogleSignInResult.Failure(
                    "O Google não retornou um token de identidade válido."
                )
            } else {
                GoogleSignInResult.Success(idToken)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (e: NoCredentialException) {
            GoogleSignInResult.Failure(
                "Nenhuma conta Google disponível. Adicione uma conta e tente novamente."
            )
        } catch (e: GoogleIdTokenParsingException) {
            GoogleSignInResult.Failure(
                "O Google retornou um token inválido."
            )
        } catch (e: GetCredentialException) {
            GoogleSignInResult.Failure(
                "Não foi possível concluir o login com Google. Tente novamente."
            )
        } catch (_: Exception) {
            GoogleSignInResult.Failure(
                "Não foi possível concluir o login com Google. Tente novamente."
            )
        }
    }
}