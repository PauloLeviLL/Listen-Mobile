package com.paulolevill.listen.mobile.ui.playlist

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import com.paulolevill.listen.mobile.data.likes.likeKey
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.CatalogHomeRepository
import com.paulolevill.listen.mobile.data.remote.CatalogSearchRepository
import com.paulolevill.listen.mobile.data.remote.HomeFeedRepository
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.ui.home.HomeFeedLoadState
import kotlinx.coroutines.delay

private val AddTracksBackground = Color(0xFF0E0E0E)
private val AddTracksSurface = Color(0xFF141416)
private val AddTracksSurfaceHigh = Color(0xFF1F1F22)
private val AddTracksBorder = Color(0xFF2E2E33)
private val AddTracksText = Color.White
private val AddTracksMuted = Color(0xFFA1A1AA)

internal const val FILTER_CATALOG = "Músicas"
internal const val FILTER_LIKED = "Das suas curtidas"
internal const val FILTER_RECENT = "Tocados recentemente"

private val AddTracksFilters = listOf(
    FILTER_CATALOG,
    FILTER_LIKED,
    FILTER_RECENT
)

data class AddTracksSubmitResult(
    val addedCount: Int,
    val duplicateCount: Int,
    val failedKeys: Set<String> = emptySet(),
    val errorMessage: String? = null
)

internal fun addTrackCandidateKey(track: YouTubeCatalogTrack): String =
    track.likeKey() ?: "${track.provider.trim()}:${track.externalId.trim()}"

internal fun filterAddTrackCandidates(
    tracks: List<YouTubeCatalogTrack>,
    query: String
): List<YouTubeCatalogTrack> {
    val normalized = query.trim()
    if (normalized.isEmpty()) return tracks
    return tracks.filter { track ->
        track.title.contains(normalized, ignoreCase = true) ||
            track.artist.contains(normalized, ignoreCase = true)
    }
}

internal fun toggleOrderedTrackSelection(
    current: List<YouTubeCatalogTrack>,
    track: YouTubeCatalogTrack
): List<YouTubeCatalogTrack> {
    val key = addTrackCandidateKey(track)
    val exists = current.any { addTrackCandidateKey(it) == key }
    return if (exists) {
        current.filterNot { addTrackCandidateKey(it) == key }
    } else {
        current + track
    }
}

@Composable
fun AddTracksScreen(
    playlistName: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    existingTrackKeys: Set<String> = emptySet(),
    likedTracks: List<YouTubeCatalogTrack> = emptyList(),
    likedLoadState: HomeFeedLoadState = HomeFeedLoadState.Idle,
    onRetryLikes: () -> Unit = {},
    onConfirmAddTracks: suspend (List<YouTubeCatalogTrack>) -> AddTracksSubmitResult = {
        AddTracksSubmitResult(addedCount = 0, duplicateCount = 0)
    }
) {
    var selectedFilter by remember { mutableStateOf(FILTER_CATALOG) }
    var query by remember { mutableStateOf("") }
    var retryNonce by remember { mutableIntStateOf(0) }

    val catalogSearchRepository = remember { CatalogSearchRepository() }
    val catalogHomeRepository = remember { CatalogHomeRepository() }
    val homeFeedRepository = remember { HomeFeedRepository() }

    var trendingTracks by remember { mutableStateOf<List<YouTubeCatalogTrack>>(emptyList()) }
    var trendingLoading by remember { mutableStateOf(false) }
    var trendingError by remember { mutableStateOf<String?>(null) }

    var searchResults by remember { mutableStateOf<List<YouTubeCatalogTrack>>(emptyList()) }
    var searchLoading by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }

    var recentTracks by remember { mutableStateOf<List<YouTubeCatalogTrack>>(emptyList()) }
    var recentLoading by remember { mutableStateOf(false) }
    var recentError by remember { mutableStateOf<String?>(null) }

    var selectedTracks by remember { mutableStateOf<List<YouTubeCatalogTrack>>(emptyList()) }
    val selectedKeys = remember(selectedTracks) {
        selectedTracks.map { addTrackCandidateKey(it) }.toSet()
    }
    var isSubmitting by remember { mutableStateOf(false) }
    var submitError by remember { mutableStateOf<String?>(null) }
    var submitTrigger by remember { mutableIntStateOf(0) }

    val normalizedQuery = query.trim()

    // Carrega tendências reais para o filtro inicial "Músicas" sem consulta.
    LaunchedEffect(retryNonce) {
        if (trendingTracks.isNotEmpty() && trendingError == null) return@LaunchedEffect
        trendingLoading = true
        trendingError = null
        when (val result = catalogHomeRepository.getTrending()) {
            is ApiResult.Success -> trendingTracks = result.data
            is ApiResult.NetworkError -> trendingError = "Sem conexão com a internet."
            is ApiResult.Timeout -> trendingError = "O carregamento demorou demais."
            else -> trendingError = "Não foi possível carregar as músicas."
        }
        trendingLoading = false
    }

    // Recarrega o histórico ao entrar no filtro "Tocados recentemente", preservando
    // pesquisa e seleção e mantendo itens já exibidos durante a atualização.
    LaunchedEffect(selectedFilter, retryNonce) {
        if (selectedFilter != FILTER_RECENT) return@LaunchedEffect
        recentLoading = recentTracks.isEmpty()
        recentError = null
        when (val result = homeFeedRepository.loadListeningHistory()) {
            is ApiResult.Success -> {
                recentTracks = result.data
                recentError = null
            }
            is ApiResult.NetworkError -> recentError = "Sem conexão com a internet."
            is ApiResult.Timeout -> recentError = "O carregamento demorou demais."
            is ApiResult.HttpError -> recentError = if (result.code == 401) {
                "Entre novamente para ver seu histórico."
            } else {
                "Não foi possível carregar os tocados recentemente."
            }
            else -> recentError = "Não foi possível carregar os tocados recentemente."
        }
        recentLoading = false
    }

    // Pesquisa remota com debounce apenas na aba "Músicas" e >= 2 caracteres.
    LaunchedEffect(selectedFilter, normalizedQuery, retryNonce) {
        if (selectedFilter != FILTER_CATALOG || normalizedQuery.length < 2) {
            searchResults = emptyList()
            searchError = null
            searchLoading = false
            return@LaunchedEffect
        }
        delay(350)
        searchLoading = true
        searchError = null
        when (val result = catalogSearchRepository.searchOverview(normalizedQuery)) {
            is ApiResult.Success -> searchResults = result.data.tracks
            is ApiResult.NetworkError -> searchError = "Sem conexão com a internet."
            is ApiResult.Timeout -> searchError = "A busca demorou demais. Tente novamente."
            else -> searchError = "Não foi possível buscar músicas agora."
        }
        searchLoading = false
    }

    // Submissão em lote preservando exatamente a ordem de seleção do usuário.
    LaunchedEffect(submitTrigger) {
        if (submitTrigger == 0) return@LaunchedEffect
        val batch = selectedTracks
        if (batch.isEmpty()) return@LaunchedEffect

        isSubmitting = true
        submitError = null
        val result = onConfirmAddTracks(batch)
        isSubmitting = false

        if (result.failedKeys.isEmpty() && result.errorMessage == null) {
            selectedTracks = emptyList()
            onBack()
        } else {
            // Mantém apenas as faixas que falharam, na ordem original.
            selectedTracks = selectedTracks.filter { addTrackCandidateKey(it) in result.failedKeys }
            submitError = result.errorMessage ?: "Algumas músicas não puderam ser adicionadas."
        }
    }

    val visibleTracks = remember(
        selectedFilter,
        normalizedQuery,
        trendingTracks,
        searchResults,
        likedTracks,
        recentTracks
    ) {
        when (selectedFilter) {
            FILTER_LIKED -> filterAddTrackCandidates(likedTracks, normalizedQuery)
            FILTER_RECENT -> filterAddTrackCandidates(recentTracks, normalizedQuery)
            else -> if (normalizedQuery.length >= 2) {
                searchResults
            } else {
                filterAddTrackCandidates(trendingTracks, normalizedQuery)
            }
        }
    }

    val isLoading = when (selectedFilter) {
        FILTER_RECENT -> recentLoading
        FILTER_LIKED -> likedLoadState is HomeFeedLoadState.Loading && likedTracks.isEmpty()
        else -> if (normalizedQuery.length >= 2) searchLoading else trendingLoading
    }

    val currentError = when (selectedFilter) {
        FILTER_RECENT -> recentError
        FILTER_LIKED -> (likedLoadState as? HomeFeedLoadState.Error)?.message
        else -> if (normalizedQuery.length >= 2) searchError else trendingError
    }

    BackHandler(enabled = !isSubmitting, onBack = onBack)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AddTracksBackground)
    ) {
        // TopBar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(AddTracksSurface)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !isSubmitting, onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Voltar",
                        tint = AddTracksText,
                        modifier = Modifier.size(23.dp)
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Adicionar a esta playlist",
                        color = AddTracksText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (playlistName.isNotBlank()) {
                        Text(
                            text = playlistName,
                            color = AddTracksMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Box(
                    modifier = Modifier.width(44.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    if (selectedTracks.isNotEmpty()) {
                        Text(
                            text = "+${selectedTracks.size}",
                            color = AddTracksText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Conteúdo principal
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            // Filtros
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp, bottom = 12.dp),
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(AddTracksFilters) { filter ->
                    val selected = selectedFilter == filter

                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (selected) Color.White else AddTracksSurfaceHigh
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) Color.White else AddTracksBorder,
                                shape = CircleShape
                            )
                            .clickable(enabled = !isSubmitting) {
                                selectedFilter = if (selected && filter != FILTER_CATALOG) {
                                    FILTER_CATALOG
                                } else {
                                    filter
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = filter,
                            color = if (selected) Color(0xFF111111) else AddTracksText,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }

            if (!submitError.isNullOrBlank()) {
                Text(
                    text = submitError.orEmpty(),
                    color = Color(0xFFFCA5A5),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
                )
            }

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            color = AddTracksText,
                            strokeWidth = 2.dp
                        )
                    }
                }

                currentError != null -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = currentError,
                                color = AddTracksMuted,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            TextButton(
                                onClick = {
                                    if (selectedFilter == FILTER_LIKED) {
                                        onRetryLikes()
                                    } else {
                                        retryNonce++
                                    }
                                }
                            ) {
                                Text(
                                    text = "Tentar novamente",
                                    color = AddTracksText,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                visibleTracks.isNotEmpty() -> {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(
                            start = 18.dp,
                            end = 18.dp,
                            top = 4.dp,
                            bottom = 16.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(
                            items = visibleTracks,
                            key = { addTrackCandidateKey(it) }
                        ) { track ->
                            val key = addTrackCandidateKey(track)
                            val alreadyInPlaylist = key in existingTrackKeys
                            val isSelected = key in selectedKeys

                            AddTrackResultRow(
                                track = track,
                                alreadyInPlaylist = alreadyInPlaylist,
                                isSelected = isSelected,
                                enabled = !isSubmitting && !alreadyInPlaylist,
                                onToggle = {
                                    selectedTracks = toggleOrderedTrackSelection(selectedTracks, track)
                                }
                            )
                        }
                    }
                }

                else -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(62.dp)
                                    .clip(CircleShape)
                                    .background(AddTracksSurfaceHigh),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = AddTracksMuted,
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            Spacer(modifier = Modifier.height(18.dp))

                            Text(
                                text = when {
                                    normalizedQuery.isNotEmpty() -> "Nenhum resultado encontrado"
                                    selectedFilter == FILTER_LIKED -> "Você ainda não curtiu músicas"
                                    selectedFilter == FILTER_RECENT -> "Nenhuma música tocada recentemente"
                                    else -> "Nenhuma música disponível"
                                },
                                color = AddTracksText,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )

                            Spacer(modifier = Modifier.height(7.dp))

                            Text(
                                text = if (normalizedQuery.isNotEmpty()) {
                                    "Tente buscar por outro título ou artista."
                                } else {
                                    "Use a barra de pesquisa abaixo para encontrar músicas."
                                },
                                color = AddTracksMuted,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            if (selectedTracks.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AddTracksBackground)
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                ) {
                    Button(
                        onClick = {
                            if (!isSubmitting) submitTrigger++
                        },
                        enabled = !isSubmitting,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = Color(0xFF121212),
                            disabledContainerColor = Color(0xFF3F3F46),
                            disabledContentColor = AddTracksMuted
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        if (isSubmitting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = AddTracksText,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Adicionando...", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        } else {
                            val label = if (selectedTracks.size == 1) {
                                "Adicionar 1 música"
                            } else {
                                "Adicionar ${selectedTracks.size} músicas"
                            }
                            Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Barra de pesquisa inferior
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AddTracksBackground)
                    .padding(horizontal = 18.dp)
                    .padding(top = 6.dp, bottom = 12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(25.dp))
                        .background(Color(0xFF1D1D1F))
                        .border(1.dp, AddTracksBorder, RoundedCornerShape(25.dp))
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AddTracksSearchIcon(
                        color = AddTracksMuted,
                        modifier = Modifier.size(20.dp)
                    )

                    Spacer(modifier = Modifier.width(12.dp))

                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        cursorBrush = SolidColor(AddTracksText),
                        textStyle = TextStyle(
                            color = AddTracksText,
                            fontSize = 14.sp
                        ),
                        decorationBox = { innerTextField ->
                            Box {
                                if (query.isEmpty()) {
                                    Text(
                                        text = "O que você gostaria de adicionar?",
                                        color = AddTracksMuted,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                innerTextField()
                            }
                        }
                    )

                    if (query.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .clickable { query = "" },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "×",
                                color = AddTracksMuted,
                                fontSize = 20.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddTrackResultRow(
    track: YouTubeCatalogTrack,
    alreadyInPlaylist: Boolean,
    isSelected: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit
) {
    val artworkUrl = track.artworkUrl.trim().takeIf { it.isNotEmpty() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onToggle)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(AddTracksSurfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            if (artworkUrl != null) {
                SubcomposeAsyncImage(
                    model = artworkUrl,
                    contentDescription = "Capa de ${track.title}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    loading = { AddTrackFallbackIcon() },
                    error = { AddTrackFallbackIcon() }
                )
            } else {
                AddTrackFallbackIcon()
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title.ifBlank { "Música sem título" },
                color = if (alreadyInPlaylist) AddTracksMuted else AddTracksText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = if (alreadyInPlaylist) {
                    "${track.artist.ifBlank { "Artista desconhecido" }} • Já na playlist"
                } else {
                    track.artist.ifBlank { "Artista desconhecido" }
                },
                color = AddTracksMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Icon(
            imageVector = if (isSelected || alreadyInPlaylist) {
                Icons.Default.CheckCircle
            } else {
                Icons.Default.AddCircleOutline
            },
            contentDescription = when {
                alreadyInPlaylist -> "Já na playlist"
                isSelected -> "Selecionada"
                else -> "Selecionar música"
            },
            tint = when {
                alreadyInPlaylist -> AddTracksMuted.copy(alpha = 0.6f)
                isSelected -> Color.White
                else -> AddTracksMuted
            },
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
private fun AddTrackFallbackIcon() {
    Icon(
        imageVector = Icons.Default.MusicNote,
        contentDescription = null,
        tint = AddTracksMuted,
        modifier = Modifier.size(22.dp)
    )
}

@Composable
private fun AddTracksSearchIcon(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val stroke = 1.8.dp.toPx()

        drawCircle(
            color = color,
            radius = size.width * 0.29f,
            center = Offset(size.width * 0.42f, size.height * 0.42f),
            style = Stroke(width = stroke)
        )

        drawLine(
            color = color,
            start = Offset(size.width * 0.63f, size.height * 0.63f),
            end = Offset(size.width * 0.88f, size.height * 0.88f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}
