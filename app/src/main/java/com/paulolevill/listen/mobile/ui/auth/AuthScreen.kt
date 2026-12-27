package com.paulolevill.listen.mobile.ui.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.painterResource
import com.paulolevill.listen.mobile.BuildConfig
import com.paulolevill.listen.mobile.R
import com.paulolevill.listen.mobile.data.auth.AndroidGoogleIdTokenSource
import com.paulolevill.listen.mobile.data.auth.AuthResult
import com.paulolevill.listen.mobile.data.auth.AuthSession
import com.paulolevill.listen.mobile.data.auth.GoogleIdTokenSource
import com.paulolevill.listen.mobile.data.auth.GoogleSignInCoordinator
import com.paulolevill.listen.mobile.data.auth.GoogleSignInResult
import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.RegisterRequest
import kotlinx.coroutines.launch

enum class AuthMode { Login, Register }

private val AuthBackground = Color(0xFF0E0E0E)
private val AuthSurface = Color(0xFF141416)
private val AuthSurfaceElevated = Color(0xFF1C1C20)
private val AuthBorder = Color(0xFF2A2A2F)
private val AuthText = Color.White
private val AuthMuted = Color(0xFFA1A1AA)

/**
 * Tela de autenticação com alternância entre login e cadastro.
 *
 * Consome diretamente o [AuthSession] (fonte única de verdade): em
 * sucesso, o estado LoggedIn é publicado e [onAuthenticated] fecha a
 * tela. Erros da API usam o { message } real (D3) quando presente.
 * Nenhum dado sensível é registrado em log.
 */
@Composable
fun AuthScreen(
    mode: AuthMode,
    onBack: () -> Unit,
    onModeChange: (AuthMode) -> Unit,
    onAuthenticated: () -> Unit,
    modifier: Modifier = Modifier
) {
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }

    var isSubmitting by remember { mutableStateOf(false) }
    var isGoogleSigningIn by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Ao alternar entre login e cadastro, o erro da tentativa anterior sai de cena.
    LaunchedEffect(mode) { errorMessage = null }

    BackHandler(onBack = onBack)

    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val googleSignIn = remember(context) {
        val activity = context.findActivity()
        GoogleSignInCoordinator(
            if (activity != null) {
                AndroidGoogleIdTokenSource(
                    activity = activity,
                    webClientId = BuildConfig.GOOGLE_WEB_CLIENT_ID
                )
            } else {
                FallbackGoogleIdTokenSource
            }
        )
    }

    val isBusy = isSubmitting || isGoogleSigningIn

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AuthBackground)
            .imePadding()
    ) {
        // Topbar no padrão das demais telas.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(AuthSurface)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.ArrowBack,
                        contentDescription = "Voltar",
                        tint = AuthText,
                        modifier = Modifier.size(23.dp)
                    )
                }

                Text(
                    text = if (mode == AuthMode.Login) "Entrar" else "Criar conta",
                    color = AuthText,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )

                // Espaço espelho para centralizar o título.
                Spacer(modifier = Modifier.size(40.dp))
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(32.dp))

            Text(
                text = if (mode == AuthMode.Login) {
                    "Entre para continuar"
                } else {
                    "Crie sua conta no Listen"
                },
                color = AuthText,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = if (mode == AuthMode.Login) {
                    "Use seu e-mail e senha cadastrados."
                } else {
                    "Suas playlists locais continuarão neste dispositivo."
                },
                color = AuthMuted,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(28.dp))

            GoogleSignInButton(
                isSigningIn = isGoogleSigningIn,
                enabled = !isBusy,
                onClick = {
                    if (isBusy) return@GoogleSignInButton

                    errorMessage = null
                    isGoogleSigningIn = true

                    scope.launch {
                        try {
                            when (val result = googleSignIn.signIn()) {
                                is GoogleSignInResult.Success -> {
                                    when (
                                        val authResult = AuthSession.googleLogin(
                                            api = ApiClient.api,
                                            idToken = result.idToken
                                        )
                                    ) {
                                        is AuthResult.Success -> onAuthenticated()

                                        is AuthResult.RequestFailure ->
                                            errorMessage = googleErrorMessage(authResult.error)

                                        AuthResult.PersistenceFailure ->
                                            errorMessage = "Não foi possível salvar sua sessão com segurança. Tente novamente."
                                    }
                                }

                                GoogleSignInResult.Cancelled -> Unit

                                is GoogleSignInResult.Failure ->
                                    errorMessage = result.message
                            }
                        } finally {
                            isGoogleSigningIn = false
                        }
                    }
                }
            )

            Spacer(modifier = Modifier.height(20.dp))

            AuthDivider()

            Spacer(modifier = Modifier.height(24.dp))

            if (mode == AuthMode.Register) {
                AuthTextField(
                    label = "Nome",
                    value = name,
                    onValueChange = { name = it },
                    placeholder = "Seu nome",
                    enabled = !isBusy
                )

                Spacer(modifier = Modifier.height(16.dp))
            }

            AuthTextField(
                label = "E-mail",
                value = email,
                onValueChange = { email = it },
                placeholder = "seu@email.com",
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next
                ),
                enabled = !isBusy
            )

            Spacer(modifier = Modifier.height(16.dp))

            AuthTextField(
                label = "Senha",
                value = password,
                onValueChange = { password = it },
                placeholder = "Sua senha",
                isPassword = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                enabled = !isBusy
            )

            if (mode == AuthMode.Register) {
                Spacer(modifier = Modifier.height(16.dp))

                AuthTextField(
                    label = "Confirmar senha",
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    placeholder = "Repita a senha",
                    isPassword = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    enabled = !isBusy
                )
            }

            val error = errorMessage

            if (error != null) {
                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = AuthMuted,
                        modifier = Modifier.size(18.dp)
                    )

                    Text(
                        text = error,
                        color = AuthText,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            Button(
                onClick = {
                    if (!isBusy) {
                        val validationError = when (mode) {
                            AuthMode.Login -> AuthValidation.validateLogin(
                                email = email,
                                password = password
                            )

                            AuthMode.Register -> AuthValidation.validateRegister(
                                name = name,
                                email = email,
                                password = password,
                                confirmPassword = confirmPassword
                            )
                        }

                        if (validationError != null) {
                            errorMessage = validationError
                        } else {
                            isSubmitting = true
                            errorMessage = null

                            scope.launch {
                                val result = when (mode) {
                                    AuthMode.Login -> AuthSession.login(
                                        api = ApiClient.api,
                                        email = email,
                                        password = password
                                    )

                                    AuthMode.Register -> AuthSession.register(
                                        api = ApiClient.api,
                                        request = RegisterRequest(
                                            name = name.trim(),
                                            email = email.trim(),
                                            password = password
                                        )
                                    )
                                }

                                isSubmitting = false

                                when (result) {
                                    is AuthResult.Success -> onAuthenticated()

                                    is AuthResult.RequestFailure -> errorMessage =
                                        when (val error = result.error) {
                                            is ApiResult.HttpError ->
                                                error.apiMessage ?: fallbackMessage(mode)

                                            is ApiResult.NetworkError ->
                                                "Sem conexão com a internet. Verifique sua conexão e tente novamente."

                                            is ApiResult.Timeout ->
                                                "A conexão demorou demais. Tente novamente."

                                            is ApiResult.InvalidResponse ->
                                                "Resposta inválida do servidor."

                                            is ApiResult.Success ->
                                                "Resposta inválida do servidor."
                                        }

                                    AuthResult.PersistenceFailure -> errorMessage =
                                        "Não foi possível salvar sua sessão com segurança. Tente novamente."
                                }
                            }
                        }
                    }
                },
                enabled = !isBusy,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Color(0xFF0E0E0E),
                    disabledContainerColor = Color.White.copy(alpha = 0.5f),
                    disabledContentColor = Color(0xFF0E0E0E)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        color = Color(0xFF0E0E0E),
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Text(
                        text = if (mode == AuthMode.Login) "Entrar" else "Criar conta",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Alternância entre login e cadastro.
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (mode == AuthMode.Login) {
                        "Não tem uma conta?"
                    } else {
                        "Já tem uma conta?"
                    },
                    color = AuthMuted,
                    fontSize = 13.sp
                )

                TextButton(
                    onClick = {
                        onModeChange(
                            if (mode == AuthMode.Login) {
                                AuthMode.Register
                            } else {
                                AuthMode.Login
                            }
                        )
                    }
                ) {
                    Text(
                        text = if (mode == AuthMode.Login) "Criar conta" else "Entrar",
                        color = AuthText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

private fun fallbackMessage(mode: AuthMode): String = when (mode) {
    AuthMode.Login -> "Não foi possível entrar. Verifique seu e-mail e senha."
    AuthMode.Register -> "Não foi possível criar a conta. Verifique os dados informados."
}

private fun googleErrorMessage(error: ApiResult<Nothing>): String = when (error) {
    is ApiResult.HttpError ->
        error.apiMessage ?: "Não foi possível autenticar com Google. Tente novamente."

    is ApiResult.NetworkError ->
        "Sem conexão com a internet. Verifique sua conexão e tente novamente."

    is ApiResult.Timeout ->
        "A conexão demorou demais. Tente novamente."

    is ApiResult.InvalidResponse ->
        "Resposta inválida do servidor."

    is ApiResult.Success ->
        "Resposta inválida do servidor."
}

private object FallbackGoogleIdTokenSource : GoogleIdTokenSource {
    override suspend fun requestIdToken(): GoogleSignInResult =
        GoogleSignInResult.Failure("Não foi possível iniciar o login com Google.")
}

private tailrec fun Context.findActivity(): Activity? = this as? Activity
    ?: (this as? ContextWrapper)?.baseContext?.findActivity()

@Composable
private fun GoogleSignInButton(
    isSigningIn: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(
            containerColor = AuthSurfaceElevated,
            contentColor = AuthText,
            disabledContainerColor = AuthSurfaceElevated.copy(alpha = 0.5f),
            disabledContentColor = AuthMuted
        ),
        border = BorderStroke(1.dp, AuthBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
    ) {
        if (isSigningIn) {
            CircularProgressIndicator(
                color = AuthText,
                strokeWidth = 2.dp,
                modifier = Modifier.size(20.dp)
            )
        } else {
            Image(
                painter = painterResource(R.drawable.ic_google),
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = "Continuar com Google",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun AuthDivider() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = AuthBorder,
            thickness = 1.dp
        )

        Text(
            text = "OU",
            color = AuthMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp)
        )

        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = AuthBorder,
            thickness = 1.dp
        )
    }
}

@Composable
private fun AuthTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    isPassword: Boolean = false,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            color = AuthMuted,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(AuthSurfaceElevated)
                .border(1.dp, AuthBorder, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp)
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                singleLine = true,
                enabled = enabled,
                keyboardOptions = keyboardOptions,
                visualTransformation = if (isPassword) {
                    PasswordVisualTransformation()
                } else {
                    VisualTransformation.None
                },
                cursorBrush = SolidColor(AuthText),
                textStyle = TextStyle(
                    color = AuthText,
                    fontSize = 15.sp
                ),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(
                                text = placeholder,
                                color = AuthMuted,
                                fontSize = 14.sp
                            )
                        }

                        innerTextField()
                    }
                }
            )
        }
    }
}