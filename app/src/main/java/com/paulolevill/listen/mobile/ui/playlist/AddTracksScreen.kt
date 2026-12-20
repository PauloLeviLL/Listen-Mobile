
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
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val AddTracksBackground = Color(0xFF0E0E0E)
private val AddTracksSurface = Color(0xFF141416)
private val AddTracksSurfaceHigh = Color(0xFF1F1F22)
private val AddTracksBorder = Color(0xFF2E2E33)
private val AddTracksText = Color.White
private val AddTracksMuted = Color(0xFFA1A1AA)

private val AddTracksFilters = listOf(
    "Músicas",
    "Das suas curtidas",
    "Tocados recentemente"
)

data class AddTrackCandidate(
    val id: String,
    val title: String,
    val artist: String,
    val category: String = "Músicas",
    val coverColors: List<Color> = listOf(
        Color(0xFF3A3A3D),
        Color(0xFF1B1B1E)
    )
)

@Composable
fun AddTracksScreen(
    playlistName: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    tracks: List<AddTrackCandidate> = emptyList(),
    onTrackAdded: (AddTrackCandidate) -> Unit = {}
) {
    var selectedFilter by remember {
        mutableStateOf("Músicas")
    }

    var query by remember {
        mutableStateOf("")
    }

    val addedTrackIds = remember {
        mutableStateListOf<String>()
    }

    val normalizedQuery = query.trim().lowercase()

    val filteredTracks = remember(
        tracks,
        selectedFilter,
        normalizedQuery
    ) {
        tracks.filter { track ->
            val matchesFilter = when (selectedFilter) {
                "Músicas" -> true
                else -> track.category.equals(
                    selectedFilter,
                    ignoreCase = true
                )
            }

            val matchesQuery = normalizedQuery.isBlank() ||
                    track.title.lowercase().contains(normalizedQuery) ||
                    track.artist.lowercase().contains(normalizedQuery)

            matchesFilter && matchesQuery
        }
    }

    BackHandler(onBack = onBack)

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
                    .padding(
                        horizontal = 16.dp,
                        vertical = 10.dp
                    )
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
                    if (addedTrackIds.isNotEmpty()) {
                        Text(
                            text = "+${addedTrackIds.size}",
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
                    .padding(
                        top = 14.dp,
                        bottom = 12.dp
                    ),
                contentPadding = PaddingValues(
                    horizontal = 18.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(AddTracksFilters) { filter ->
                    val selected = selectedFilter == filter

                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (selected) {
                                    Color.White
                                } else {
                                    AddTracksSurfaceHigh
                                }
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) {
                                    Color.White
                                } else {
                                    AddTracksBorder
                                },
                                shape = CircleShape
                            )
                            .clickable {
                                selectedFilter = filter
                            }
                            .padding(
                                horizontal = 16.dp,
                                vertical = 9.dp
                            )
                    ) {
                        Text(
                            text = filter,
                            color = if (selected) {
                                Color(0xFF111111)
                            } else {
                                AddTracksText
                            },
                            fontSize = 13.sp,
                            fontWeight = if (selected) {
                                FontWeight.SemiBold
                            } else {
                                FontWeight.Medium
                            },
                            maxLines = 1
                        )
                    }
                }
            }

            // Lista ou estado vazio
            if (filteredTracks.isNotEmpty()) {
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
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(
                        filteredTracks,
                        key = { it.id }
                    ) { track ->
                        val isAdded = addedTrackIds.contains(track.id)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    if (!isAdded) {
                                        addedTrackIds.add(track.id)
                                        onTrackAdded(track)
                                    }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        Brush.linearGradient(track.coverColors)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = "Prévia",
                                    tint = Color.White.copy(alpha = 0.92f),
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            Spacer(modifier = Modifier.width(14.dp))

                            Column(
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = track.title,
                                    color = AddTracksText,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Spacer(modifier = Modifier.height(3.dp))

                                Text(
                                    text = track.artist,
                                    color = AddTracksMuted,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(modifier = Modifier.width(10.dp))

                            Icon(
                                imageVector = if (isAdded) {
                                    Icons.Default.CheckCircle
                                } else {
                                    Icons.Default.AddCircleOutline
                                },
                                contentDescription = if (isAdded) {
                                    "Adicionada"
                                } else {
                                    "Adicionar música"
                                },
                                tint = if (isAdded) {
                                    Color.White
                                } else {
                                    AddTracksMuted
                                },
                                modifier = Modifier.size(25.dp)
                            )
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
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
                            text = if (query.isBlank()) {
                                "Suas músicas aparecerão aqui"
                            } else {
                                "Nenhum resultado encontrado"
                            },
                            color = AddTracksText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(7.dp))

                        Text(
                            text = if (query.isBlank()) {
                                "Quando o catálogo estiver conectado, você poderá escolher músicas para adicionar a esta playlist."
                            } else {
                                "O catálogo de músicas ainda não está conectado."
                            },
                            color = AddTracksMuted,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // Barra de pesquisa inferior
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AddTracksBackground)
                    .padding(horizontal = 18.dp)
                    .padding(
                        top = 6.dp,
                        bottom = 12.dp
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(25.dp))
                        .background(Color(0xFF1D1D1F))
                        .border(
                            width = 1.dp,
                            color = AddTracksBorder,
                            shape = RoundedCornerShape(25.dp)
                        )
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
                                .clickable {
                                    query = ""
                                },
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
private fun AddTracksSearchIcon(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val stroke = 1.8.dp.toPx()

        drawCircle(
            color = color,
            radius = size.width * 0.29f,
            center = Offset(
                size.width * 0.42f,
                size.height * 0.42f
            ),
            style = Stroke(width = stroke)
        )

        drawLine(
            color = color,
            start = Offset(
                size.width * 0.63f,
                size.height * 0.63f
            ),
            end = Offset(
                size.width * 0.88f,
                size.height * 0.88f
            ),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}
