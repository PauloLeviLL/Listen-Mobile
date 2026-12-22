package com.paulolevill.listen.mobile.ui.home.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import com.paulolevill.listen.mobile.ui.components.UserAvatar
import com.paulolevill.listen.mobile.ui.components.profileDisplayName

private val DrawerBackground = Color(0xFF1A1A1C)
private val DrawerSurface = Color(0xFF262629)
private val DrawerBorder = Color(0xFF333338)
private val DrawerMuted = Color(0xFFA1A1AA)

data class DrawerFriendItem(
    val id: String,
    val name: String,
    val initial: String,
    val subtitle: String = ""
)

@Composable
fun ProfileDrawer(
    visible: Boolean,
    onDismiss: () -> Unit,
    onRecentesClick: () -> Unit,
    authUser: UserProfileResponse? = null,
    onLoginClick: () -> Unit = {},
    onRegisterClick: () -> Unit = {},
    onLogoutClick: () -> Unit = {},
    friends: List<DrawerFriendItem> = emptyList(),
    onProfileClick: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onFriendClick: (DrawerFriendItem) -> Unit = {},
    onInviteFriendsClick: () -> Unit = {},
    reduceMotion: Boolean = false
) {
    if (visible) {
        BackHandler(onBack = onDismiss)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = if (reduceMotion) {
                EnterTransition.None
            } else {
                fadeIn(animationSpec = tween(220, easing = FastOutSlowInEasing))
            },
            exit = if (reduceMotion) {
                ExitTransition.None
            } else {
                fadeOut(animationSpec = tween(200, easing = FastOutSlowInEasing))
            }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.62f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = if (reduceMotion) {
                EnterTransition.None
            } else {
                slideInHorizontally(
                    initialOffsetX = { -it },
                    animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)
                ) + fadeIn(animationSpec = tween(180))
            },
            exit = if (reduceMotion) {
                ExitTransition.None
            } else {
                slideOutHorizontally(
                    targetOffsetX = { -it },
                    animationSpec = tween(durationMillis = 230, easing = FastOutSlowInEasing)
                ) + fadeOut(animationSpec = tween(180))
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.86f)
                    .clip(RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp))
                    .background(DrawerBackground)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 18.dp, bottom = 28.dp)
            ) {
                if (authUser != null) {
                    // Conta conectada: identidade real da sessão.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onProfileClick)
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        UserAvatar(
                            user = authUser,
                            size = 50.dp,
                            background = Color(0xFF3A3A40),
                            initialFontSize = 19.sp,
                            contentDescription = "Avatar do usuário"
                        )

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = profileDisplayName(authUser),
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Text(
                                text = authUser.username
                                    .takeIf { it.isNotBlank() }
                                    ?.let { "@$it" }
                                    ?: "Ver perfil",
                                color = DrawerMuted,
                                fontSize = 13.sp
                            )
                        }
                    }
                } else {
                    // Sem conta conectada: identidade neutra, sem dados fictícios.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        UserAvatar(
                            user = null,
                            size = 50.dp,
                            background = Color(0xFF3A3A40),
                            iconTint = DrawerMuted,
                            iconSize = 23.dp,
                            contentDescription = null
                        )

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sua conta",
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Text(
                                text = "Entre ou crie uma conta",
                                color = DrawerMuted,
                                fontSize = 13.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = DrawerBorder, thickness = 1.dp)
                Spacer(modifier = Modifier.height(10.dp))

                if (authUser == null) {
                    DrawerMenuRow(
                        icon = Icons.Default.Login,
                        title = "Entrar",
                        onClick = {
                            onDismiss()
                            onLoginClick()
                        }
                    )

                    DrawerMenuRow(
                        icon = Icons.Default.PersonAdd,
                        title = "Criar conta",
                        onClick = {
                            onDismiss()
                            onRegisterClick()
                        }
                    )
                }

                DrawerMenuRow(
                    icon = Icons.Default.History,
                    title = "Recentes",
                    onClick = {
                        onDismiss()
                        onRecentesClick()
                    }
                )

                DrawerMenuRow(
                    icon = Icons.Default.Settings,
                    title = "Configurações",
                    onClick = onSettingsClick
                )

                if (authUser != null) {
                    DrawerMenuRow(
                        icon = Icons.Default.Logout,
                        title = "Sair",
                        onClick = {
                            onDismiss()
                            onLogoutClick()
                        }
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Seção dedicada às amizades + Convidar amigos
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    friends.forEach { friend ->
                        Column(
                            modifier = Modifier
                                .width(76.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onFriendClick(friend) }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF34343A)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = friend.initial,
                                    color = Color.White,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = friend.name,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            if (friend.subtitle.isNotBlank()) {
                                Text(
                                    text = friend.subtitle,
                                    color = DrawerMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .width(78.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onInviteFriendsClick)
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .background(DrawerSurface),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Convidar amigos",
                                tint = Color.White
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = "Convidar\namigos",
                            color = Color.White,
                            fontSize = 12.sp,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerMenuRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(23.dp)
        )

        Spacer(modifier = Modifier.width(18.dp))

        Text(
            text = title,
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}