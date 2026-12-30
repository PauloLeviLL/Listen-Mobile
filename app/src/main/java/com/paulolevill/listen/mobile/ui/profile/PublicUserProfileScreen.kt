package com.paulolevill.listen.mobile.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import com.paulolevill.listen.mobile.data.likes.LikedTracksState
import com.paulolevill.listen.mobile.data.playlist.Playlist
import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.PublicUserResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.data.social.applyFollowToggleCounts
import com.paulolevill.listen.mobile.data.social.isSameUser
import com.paulolevill.listen.mobile.ui.components.LikeHeartButton
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceHigh
import kotlinx.coroutines.launch

private val PublicBg = Color(0xFF0E0E0E)
private val PublicSurface = Color(0xFF141416)
private val PublicMuted = Color(0xFFA1A1AA)
private val PublicText = Color.White

private enum class PublicProfileSubView {
    MAIN,
    LIKES,
    FOLLOWERS,
    FOLLOWING
}

private const val SOCIAL_PAGE_LIMIT = 20

@Composable
fun PublicUserProfileScreen(
    username: String,
    currentUsername: String?,
    isAuthenticated: Boolean,
    likedTracksState: LikedTracksState,
    onToggleLike: (YouTubeCatalogTrack) -> Unit,
    onTrackClick: (YouTubeCatalogTrack) -> Unit,
    onPlaylistClick: (Playlist) -> Unit,
    onUserClick: (String) -> Unit,
    onFeedback: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var subView by remember(username) { mutableStateOf(PublicProfileSubView.MAIN) }
    var retryNonce by remember(username) { mutableIntStateOf(0) }

    var profile by remember(username) { mutableStateOf<PublicUserResponse?>(null) }
    var profileLoading by remember(username) { mutableStateOf(true) }
    var profileError by remember(username) { mutableStateOf<String?>(null) }

    var isFollowing by remember(username) { mutableStateOf(false) }
    var followBusy by remember(username) { mutableStateOf(false) }

    var playlists by remember(username) { mutableStateOf<List<Playlist>>(emptyList()) }
    var playlistsError by remember(username) { mutableStateOf<String?>(null) }

    var likedCollection by remember(username) { mutableStateOf<List<YouTubeCatalogTrack>>(emptyList()) }
    var likesTotalCount by remember(username) { mutableIntStateOf(0) }
    var likesLoading by remember(username) { mutableStateOf(false) }
    var likesError by remember(username) { mutableStateOf<String?>(null) }

    var socialUsers by remember(username, subView) { mutableStateOf<List<PublicUserResponse>>(emptyList()) }
    var socialTotalCount by remember(username, subView) { mutableIntStateOf(0) }
    var socialLoading by remember(username, subView) { mutableStateOf(false) }
    var socialError by remember(username, subView) { mutableStateOf<String?>(null) }

    val isSelf = isSameUser(username, currentUsername)

    BackHandler {
        if (subView != PublicProfileSubView.MAIN) {
            subView = PublicProfileSubView.MAIN
        } else {
            onBack()
        }
    }

    LaunchedEffect(username, isAuthenticated, retryNonce) {
        profileLoading = true
        profileError = null
        playlistsError = null

        when (val res = ApiClient.safeApiCall { ApiClient.api.getPublicUser(username) }) {
            is ApiResult.Success -> profile = res.data
            is ApiResult.HttpError -> profileError = if (res.code == 404) {
                "Usuário não encontrado."
            } else {
                res.apiMessage ?: "Não foi possível carregar o perfil."
            }
            is ApiResult.NetworkError -> profileError = "Sem conexão com a internet."
            is ApiResult.Timeout -> profileError = "A requisição demorou demais."
            else -> profileError = "Não foi possível carregar o perfil."
        }
        profileLoading = false

        when (val res = ApiClient.safeApiCall { ApiClient.api.getPublicUserPlaylists(username, 0, SOCIAL_PAGE_LIMIT) }) {
            is ApiResult.Success -> playlists = res.data.items.map { it.toPlaylist() }
            else -> playlistsError = "Não foi possível carregar as playlists públicas."
        }

        when (val res = ApiClient.safeApiCall { ApiClient.api.getPublicUserLikes(username, 0, SOCIAL_PAGE_LIMIT) }) {
            is ApiResult.Success -> {
                likedCollection = res.data.items.map { it.toYouTubeCatalogTrack() }
                likesTotalCount = res.data.totalCount
            }
            else -> likesError = "Não foi possível carregar as músicas curtidas."
        }

        if (isAuthenticated && !isSelf) {
            when (val res = ApiClient.safeApiCall { ApiClient.api.getUserFollowStatus(username) }) {
                is ApiResult.Success -> isFollowing = res.data.isFollowing
                else -> Unit
            }
        }
    }

    LaunchedEffect(username, subView) {
        if (subView != PublicProfileSubView.FOLLOWERS && subView != PublicProfileSubView.FOLLOWING) {
            return@LaunchedEffect
        }
        socialLoading = true
        socialError = null
        val res = if (subView == PublicProfileSubView.FOLLOWERS) {
            ApiClient.safeApiCall { ApiClient.api.getUserFollowers(username, 0, SOCIAL_PAGE_LIMIT) }
        } else {
            ApiClient.safeApiCall { ApiClient.api.getUserFollowing(username, 0, SOCIAL_PAGE_LIMIT) }
        }
        when (res) {
            is ApiResult.Success -> {
                socialUsers = res.data.users
                socialTotalCount = res.data.totalCount
            }
            is ApiResult.NetworkError -> socialError = "Sem conexão com a internet."
            else -> socialError = "Não foi possível carregar a lista."
        }
        socialLoading = false
    }

    fun toggleFollow() {
        val currentProfile = profile ?: return
        if (followBusy || isSelf) return
        if (!isAuthenticated) {
            onFeedback("Entre na sua conta para seguir usuários.")
            return
        }
        followBusy = true
        val targetFollowing = !isFollowing
        scope.launch {
            val result = if (targetFollowing) {
                ApiClient.safeApiCall { ApiClient.api.followUser(username) }
            } else {
                ApiClient.safeApiCall { ApiClient.api.unfollowUser(username) }
            }
            followBusy = false
            when (result) {
                is ApiResult.Success -> {
                    isFollowing = targetFollowing
                    profile = currentProfile.copy(
                        followersCount = applyFollowToggleCounts(currentProfile.followersCount, targetFollowing)
                    )
                }
                is ApiResult.NetworkError -> onFeedback("Sem conexão com a internet.")
                is ApiResult.HttpError -> onFeedback(result.apiMessage ?: "Não foi possível atualizar.")
                else -> onFeedback("Não foi possível atualizar.")
            }
        }
    }

    fun loadMoreLikes() {
        if (likesLoading || likedCollection.size >= likesTotalCount) return
        likesLoading = true
        scope.launch {
            when (val res = ApiClient.safeApiCall {
                ApiClient.api.getPublicUserLikes(username, likedCollection.size, SOCIAL_PAGE_LIMIT)
            }) {
                is ApiResult.Success -> {
                    likedCollection = likedCollection + res.data.items.map { it.toYouTubeCatalogTrack() }
                    likesTotalCount = res.data.totalCount
                }
                else -> onFeedback("Não foi possível carregar mais músicas.")
            }
            likesLoading = false
        }
    }

    fun loadMoreSocialUsers() {
        if (socialLoading || socialUsers.size >= socialTotalCount) return
        socialLoading = true
        scope.launch {
            val res = if (subView == PublicProfileSubView.FOLLOWERS) {
                ApiClient.safeApiCall { ApiClient.api.getUserFollowers(username, socialUsers.size, SOCIAL_PAGE_LIMIT) }
            } else {
                ApiClient.safeApiCall { ApiClient.api.getUserFollowing(username, socialUsers.size, SOCIAL_PAGE_LIMIT) }
            }
            when (res) {
                is ApiResult.Success -> {
                    socialUsers = socialUsers + res.data.users
                    socialTotalCount = res.data.totalCount
                }
                else -> onFeedback("Não foi possível carregar mais usuários.")
            }
            socialLoading = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(PublicBg)
    ) {
        // Barra superior
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(PublicBg)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable {
                        if (subView != PublicProfileSubView.MAIN) {
                            subView = PublicProfileSubView.MAIN
                        } else {
                            onBack()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Voltar",
                    tint = PublicText,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = when (subView) {
                    PublicProfileSubView.LIKES -> "Músicas curtidas"
                    PublicProfileSubView.FOLLOWERS -> "Seguidores"
                    PublicProfileSubView.FOLLOWING -> "Seguindo"
                    PublicProfileSubView.MAIN -> "@$username"
                },
                color = PublicText,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        when {
            profileLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = PublicText, strokeWidth = 2.dp)
                }
            }

            profileError != null || profile == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = profileError ?: "Perfil indisponível.",
                            color = PublicMuted,
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        TextButton(onClick = { retryNonce++ }) {
                            Text("Tentar novamente", color = PublicText, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            subView == PublicProfileSubView.LIKES -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (likesError != null) {
                        item {
                            Text(likesError.orEmpty(), color = PublicMuted, fontSize = 13.sp)
                        }
                    } else if (likedCollection.isEmpty()) {
                        item {
                            Text("Nenhuma música curtida.", color = PublicMuted, fontSize = 13.sp)
                        }
                    } else {
                        items(
                            items = likedCollection,
                            key = { "${it.provider}:${it.externalId}" }
                        ) { track ->
                            PublicLikedTrackRow(
                                track = track,
                                isLiked = likedTracksState.isLiked(track),
                                onToggleLike = { onToggleLike(track) },
                                onClick = { onTrackClick(track) }
                            )
                        }
                        if (likedCollection.size < likesTotalCount) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    TextButton(onClick = { loadMoreLikes() }, enabled = !likesLoading) {
                                        Text(
                                            if (likesLoading) "Carregando..." else "Carregar mais",
                                            color = PublicText
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            subView == PublicProfileSubView.FOLLOWERS || subView == PublicProfileSubView.FOLLOWING -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when {
                        socialLoading && socialUsers.isEmpty() -> item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = PublicText, strokeWidth = 2.dp)
                            }
                        }
                        socialError != null && socialUsers.isEmpty() -> item {
                            Text(socialError.orEmpty(), color = PublicMuted, fontSize = 13.sp)
                        }
                        socialUsers.isEmpty() -> item {
                            Text(
                                if (subView == PublicProfileSubView.FOLLOWERS) {
                                    "Nenhum seguidor ainda."
                                } else {
                                    "Não segue ninguém ainda."
                                },
                                color = PublicMuted,
                                fontSize = 13.sp
                            )
                        }
                        else -> {
                            items(items = socialUsers, key = { it.username }) { itemUser ->
                                PublicUserRow(
                                    user = itemUser,
                                    onClick = { onUserClick(itemUser.username) }
                                )
                            }
                            if (socialUsers.size < socialTotalCount) {
                                item {
                                    Box(
                                        modifier = Modifier.fillMaxWidth(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        TextButton(
                                            onClick = { loadMoreSocialUsers() },
                                            enabled = !socialLoading
                                        ) {
                                            Text(
                                                if (socialLoading) "Carregando..." else "Carregar mais",
                                                color = PublicText
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                val user = profile!!
                val displayName = user.displayName.ifBlank { user.username }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            PublicAvatar(
                                name = displayName,
                                avatarUrl = user.avatarUrl,
                                sizeDp = 82
                            )

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = displayName,
                                    color = PublicText,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "@${user.username}",
                                    color = PublicMuted,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    Text(
                                        text = "${user.followersCount} seguidores",
                                        color = PublicText,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.clickable {
                                            subView = PublicProfileSubView.FOLLOWERS
                                        }
                                    )
                                    Text(
                                        text = "${user.followingCount} seguindo",
                                        color = PublicText,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.clickable {
                                            subView = PublicProfileSubView.FOLLOWING
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (!isSelf) {
                        item {
                            if (isFollowing) {
                                OutlinedButton(
                                    onClick = { toggleFollow() },
                                    enabled = !followBusy,
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, Color(0xFF6B6B72)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PublicText),
                                    modifier = Modifier.height(38.dp)
                                ) {
                                    Text("Seguindo", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                            } else {
                                Button(
                                    onClick = { toggleFollow() },
                                    enabled = !followBusy,
                                    shape = RoundedCornerShape(50),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color.White,
                                        contentColor = Color(0xFF121212)
                                    ),
                                    modifier = Modifier.height(38.dp)
                                ) {
                                    Text("Seguir", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            text = "Músicas curtidas",
                            color = PublicText,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(PublicSurface)
                                .clickable { subView = PublicProfileSubView.LIKES }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(ListenSurfaceHigh),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Favorite,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Músicas Curtidas",
                                    color = PublicText,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "$likesTotalCount músicas",
                                    color = PublicMuted,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    item {
                        Text(
                            text = "Playlists",
                            color = PublicText,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (playlistsError != null) {
                        item {
                            Text(playlistsError.orEmpty(), color = PublicMuted, fontSize = 13.sp)
                        }
                    } else if (playlists.isEmpty()) {
                        item {
                            Text("Nenhuma playlist.", color = PublicMuted, fontSize = 13.sp)
                        }
                    } else {
                        items(items = playlists, key = { it.id }) { pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onPlaylistClick(pl) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(ListenSurfaceHigh),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val cover = pl.customCoverUrl?.trim()?.takeIf { it.isNotEmpty() }
                                        ?: pl.coverUrl?.trim()?.takeIf { it.isNotEmpty() }
                                    if (cover != null) {
                                        SubcomposeAsyncImage(
                                            model = cover,
                                            contentDescription = null,
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop,
                                            loading = {
                                                Icon(Icons.Default.MusicNote, null, tint = PublicMuted)
                                            },
                                            error = {
                                                Icon(Icons.Default.MusicNote, null, tint = PublicMuted)
                                            }
                                        )
                                    } else {
                                        Icon(Icons.Default.MusicNote, null, tint = PublicMuted)
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pl.name,
                                        color = PublicText,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${pl.trackCount} músicas",
                                        color = PublicMuted,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PublicUserRow(
    user: PublicUserResponse,
    onClick: () -> Unit
) {
    val name = user.displayName.ifBlank { user.username }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PublicAvatar(name = name, avatarUrl = user.avatarUrl, sizeDp = 46)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                color = PublicText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "@${user.username}",
                color = PublicMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PublicLikedTrackRow(
    track: YouTubeCatalogTrack,
    isLiked: Boolean,
    onToggleLike: () -> Unit,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(ListenSurfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            val url = track.artworkUrl.trim().takeIf { it.isNotEmpty() }
            if (url != null) {
                SubcomposeAsyncImage(
                    model = url,
                    contentDescription = "Capa de ${track.title}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    loading = { Icon(Icons.Default.MusicNote, null, tint = PublicMuted) },
                    error = { Icon(Icons.Default.MusicNote, null, tint = PublicMuted) }
                )
            } else {
                Icon(Icons.Default.MusicNote, null, tint = PublicMuted)
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title.ifBlank { "Música sem título" },
                color = PublicText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist.ifBlank { "Artista desconhecido" },
                color = PublicMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        LikeHeartButton(
            isLiked = isLiked,
            onClick = onToggleLike,
            inactiveTint = PublicMuted
        )
    }
}

@Composable
private fun PublicAvatar(
    name: String,
    avatarUrl: String?,
    sizeDp: Int
) {
    val cleanUrl = avatarUrl?.trim()?.takeIf { it.isNotEmpty() }
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(ListenSurfaceHigh),
        contentAlignment = Alignment.Center
    ) {
        if (cleanUrl != null) {
            SubcomposeAsyncImage(
                model = cleanUrl,
                contentDescription = "Foto de $name",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                loading = {
                    Text(
                        text = name.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                        color = PublicText,
                        fontSize = (sizeDp / 3).sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                error = {
                    Text(
                        text = name.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                        color = PublicText,
                        fontSize = (sizeDp / 3).sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            )
        } else {
            Text(
                text = name.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                color = PublicText,
                fontSize = (sizeDp / 3).sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
