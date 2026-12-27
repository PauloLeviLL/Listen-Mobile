package com.paulolevill.listen.mobile.ui.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import kotlin.math.ceil

enum class AuthMode { Login, Register }

private val AuthHeaderBg = Color(0xFF09090B)
private val AuthPatternTint = Color(0xFF1A1A1F)
private val AuthSheetBg = Color(0xFF111113)
private val AuthFieldBg = Color(0xFF161619)
private val AuthFieldBorder = Color(0xFF26262C)
private val AuthPrimaryCta = Color(0xFFF4F4F5)
private val AuthText = Color(0xFFFAFAFA)
private val AuthMuted = Color(0xFF8E8E98)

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
    val isRegister = mode == AuthMode.Register

    // Só o recorte geométrico superior sobe suavemente ao ir para Criar conta.
    val targetHeaderHeight = if (isRegister) 156.dp else 210.dp
    val animatedHeaderHeight by animateDpAsState(
        targetValue = targetHeaderHeight,
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "header_height_rise"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AuthSheetBg)
            .imePadding()
            .verticalScroll(rememberScrollState())
    ) {
        AuthCurvedHeader(
            mode = mode,
            height = animatedHeaderHeight,
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AnimatedContent(
                targetState = isRegister,
                label = "auth_header_copy",
                transitionSpec = {
                    fadeIn(tween(220, easing = FastOutSlowInEasing)) togetherWith
                            fadeOut(tween(160, easing = FastOutSlowInEasing))
                }
            ) { registerMode ->
                if (!registerMode) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Entrar",
                            color = AuthText,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.5).sp
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = "Use seu e-mail e senha cadastrados.",
                            color = AuthMuted,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(22.dp))
                    }
                } else {
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }

            if (isRegister) {
                AuthFieldCard(
                    label = "Nome",
                    value = name,
                    onValueChange = { name = it },
                    placeholder = "Seu nome",
                    enabled = !isBusy,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Next
                    )
                )

                Spacer(modifier = Modifier.height(12.dp))
            }

            AuthFieldCard(
                label = "E-mail",
                value = email,
                onValueChange = { email = it },
                placeholder = "seu@email.com",
                enabled = !isBusy,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            AuthFieldCard(
                label = "Senha",
                value = password,
                onValueChange = { password = it },
                placeholder = "••••••••",
                isPassword = true,
                enabled = !isBusy,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = if (isRegister) ImeAction.Next else ImeAction.Done
                )
            )

            if (isRegister) {
                Spacer(modifier = Modifier.height(12.dp))

                AuthFieldCard(
                    label = "Confirmar senha",
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    placeholder = "••••••••",
                    isPassword = true,
                    enabled = !isBusy,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    )
                )
            }

            val error = errorMessage
            if (error != null) {
                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = AuthMuted,
                        modifier = Modifier.size(16.dp)
                    )

                    Text(
                        text = error,
                        color = AuthText,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = {
                    if (isBusy) return@Button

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
                                    when (val apiErr = result.error) {
                                        is ApiResult.HttpError ->
                                            apiErr.apiMessage ?: fallbackMessage(mode)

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
                },
                enabled = !isBusy,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AuthPrimaryCta,
                    contentColor = AuthHeaderBg,
                    disabledContainerColor = AuthPrimaryCta.copy(alpha = 0.45f),
                    disabledContentColor = AuthHeaderBg
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        color = AuthHeaderBg,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(19.dp)
                    )
                } else {
                    Text(
                        text = if (isRegister) "Criar conta" else "Entrar",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            AuthCompactDivider()

            Spacer(modifier = Modifier.height(14.dp))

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

            Spacer(modifier = Modifier.height(18.dp))

            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isRegister) "Já tem uma conta?" else "Não tem uma conta?",
                    color = AuthMuted,
                    fontSize = 13.sp
                )

                TextButton(
                    onClick = {
                        onModeChange(if (isRegister) AuthMode.Login else AuthMode.Register)
                    }
                ) {
                    Text(
                        text = if (isRegister) "Entrar" else "Criar conta",
                        color = AuthText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}


@Composable
private fun AuthCurvedHeader(
    mode: AuthMode,
    height: Dp,
    onBack: () -> Unit
) {
    val isRegister = mode == AuthMode.Register

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .background(AuthSheetBg)
    ) {
        // Fundo preto e formas geométricas.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .background(AuthHeaderBg)
        ) {
            SubtleGeometricDrift(
                modifier = Modifier.fillMaxSize()
            )

            // Recorte curvo inferior.
            Canvas(
                modifier = Modifier.fillMaxSize()
            ) {
                val w = size.width
                val h = size.height

                val curveDepth = 34.dp.toPx()

                val path = Path().apply {
                    moveTo(0f, h - curveDepth * 0.25f)

                    cubicTo(
                        x1 = w * 0.24f,
                        y1 = h - curveDepth * 0.05f,
                        x2 = w * 0.70f,
                        y2 = h + curveDepth * 0.65f,
                        x3 = w,
                        y3 = h - curveDepth * 0.55f
                    )

                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                }

                drawPath(
                    path = path,
                    color = AuthSheetBg
                )
            }
        }

        // Cabeçalho e botão de voltar.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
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
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Voltar",
                        tint = AuthText,
                        modifier = Modifier.size(22.dp)
                    )
                }

                if (isRegister) {
                    Text(
                        text = "Criar conta",
                        color = AuthText,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )

                    Spacer(modifier = Modifier.size(40.dp))
                }
            }
        }
    }
}


@Composable
private fun SubtleGeometricDrift(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "auth_bg_drift")
    val driftProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 36_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "drift_progress"
    )

    Canvas(modifier = modifier) {
        val tile = 72.dp.toPx()
        val shiftX = driftProgress * tile
        val shiftY = driftProgress * tile * 0.5f

        val cols = ceil(size.width / tile).toInt() + 2
        val rows = ceil(size.height / tile).toInt() + 2

        for (row in -1 until rows) {
            for (col in -1 until cols) {
                val x = col * tile + shiftX
                val y = row * tile + shiftY
                val variant = ((row * 3 + col * 5).mod(4))

                when (variant) {
                    0 -> drawArc(
                        color = AuthPatternTint.copy(alpha = 0.55f),
                        startAngle = 0f,
                        sweepAngle = 90f,
                        useCenter = true,
                        topLeft = Offset(x, y),
                        size = Size(tile, tile)
                    )

                    1 -> drawArc(
                        color = AuthPatternTint.copy(alpha = 0.35f),
                        startAngle = 180f,
                        sweepAngle = 90f,
                        useCenter = true,
                        topLeft = Offset(x, y),
                        size = Size(tile, tile)
                    )

                    2 -> drawCircle(
                        color = AuthPatternTint.copy(alpha = 0.25f),
                        radius = tile * 0.32f,
                        center = Offset(x + tile * 0.5f, y + tile * 0.5f)
                    )

                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun AuthFieldCard(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    isPassword: Boolean = false,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AuthFieldBg)
            .border(1.dp, AuthFieldBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            text = label,
            color = AuthMuted,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium
        )

        Spacer(modifier = Modifier.height(3.dp))

        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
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
                            color = AuthMuted.copy(alpha = 0.65f),
                            fontSize = 14.sp
                        )
                    }
                    innerTextField()
                }
            }
        )
    }
}

@Composable
private fun AuthCompactDivider() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = AuthFieldBorder,
            thickness = 1.dp
        )
        Text(
            text = "ou",
            color = AuthMuted,
            fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 10.dp)
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = AuthFieldBorder,
            thickness = 1.dp
        )
    }
}

@Composable
private fun GoogleSignInButton(
    isSigningIn: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = AuthFieldBg,
            contentColor = AuthText,
            disabledContainerColor = AuthFieldBg.copy(alpha = 0.5f),
            disabledContentColor = AuthMuted
        ),
        border = BorderStroke(1.dp, AuthFieldBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
    ) {
        if (isSigningIn) {
            CircularProgressIndicator(
                color = AuthText,
                strokeWidth = 2.dp,
                modifier = Modifier.size(19.dp)
            )
        } else {
            Image(
                painter = painterResource(R.drawable.ic_google),
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "Continuar com Google",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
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