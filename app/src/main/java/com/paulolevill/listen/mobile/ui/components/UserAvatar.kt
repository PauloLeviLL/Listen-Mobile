package com.paulolevill.listen.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse

/**
 * Nome de exibição resolvido a partir do perfil real da API:
 * displayName, depois name, depois username.
 */
fun profileDisplayName(user: UserProfileResponse): String =
    user.displayName
        .ifBlank { user.name }
        .ifBlank { user.username }
        .ifBlank { "Listen" }

/**
 * Avatar circular compartilhado entre ProfileDrawer e ProfileScreen.
 *
 * - Sem usuário (deslogado): ícone Person neutro, sem dados fictícios.
 * - Com usuário e avatarUrl disponível: imagem remota via Coil, com
 *   iniciais como placeholder durante o carregamento e como fallback
 *   em falha de carregamento.
 * - Com usuário sem avatarUrl: iniciais.
 */
@Composable
fun UserAvatar(
    user: UserProfileResponse?,
    size: Dp,
    modifier: Modifier = Modifier,
    background: Color = Color(0xFF3A3A40),
    initialColor: Color = Color.White,
    initialFontSize: TextUnit = 19.sp,
    iconTint: Color = Color(0xFFA1A1AA),
    iconSize: Dp = size * 0.46f,
    contentDescription: String? = null
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(background),
        contentAlignment = Alignment.Center
    ) {
        if (user == null) {
            Icon(
                imageVector = Icons.Default.Person,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier.size(iconSize)
            )
        } else if (user.avatarUrl.isNullOrBlank()) {
            InitialsLabel(
                initial = initialsOf(user),
                color = initialColor,
                fontSize = initialFontSize
            )
        } else {
            val initials = initialsOf(user)

            SubcomposeAsyncImage(
                model = user.avatarUrl,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                loading = {
                    InitialsLabel(
                        initial = initials,
                        color = initialColor,
                        fontSize = initialFontSize
                    )
                },
                error = {
                    InitialsLabel(
                        initial = initials,
                        color = initialColor,
                        fontSize = initialFontSize
                    )
                }
            )
        }
    }
}

private fun initialsOf(user: UserProfileResponse): String =
    profileDisplayName(user).firstOrNull()?.uppercase() ?: "?"

@Composable
private fun InitialsLabel(
    initial: String,
    color: Color,
    fontSize: TextUnit
) {
    Text(
        text = initial,
        color = color,
        fontSize = fontSize,
        fontWeight = FontWeight.Bold
    )
}