
package com.paulolevill.listen.mobile.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.paulolevill.listen.mobile.ui.home.components.BottomNavigationBar
import com.paulolevill.listen.mobile.ui.home.components.BottomNavigationItemUi
import com.paulolevill.listen.mobile.ui.home.components.CategoryFilters
import com.paulolevill.listen.mobile.ui.home.components.HomeHeader
import com.paulolevill.listen.mobile.ui.home.components.MiniPlayer
import com.paulolevill.listen.mobile.ui.home.components.RecommendedAlbumUi
import com.paulolevill.listen.mobile.ui.home.components.RecommendedAlbumsSection
import com.paulolevill.listen.mobile.ui.home.components.RecommendedTrackUi
import com.paulolevill.listen.mobile.ui.home.components.RecommendedTracksGrid
import com.paulolevill.listen.mobile.ui.home.components.RecommendationsSection
import com.paulolevill.listen.mobile.ui.library.LibraryScreen
import com.paulolevill.listen.mobile.ui.search.SearchScreen

private val HomeCategories = listOf(
    "Tudo",
    "Recomendado",
    "Em Alta",
    "Curtidas",
    "Histórico"
)

private val HomeTopBarBackground = Color(0xFF141416)

@Composable
fun HomeScreen(
    tracks: List<RecommendedTrackUi>,
    albums: List<RecommendedAlbumUi>,
    playerTitle: String,
    playerArtist: String,
    isPlaying: Boolean,
    playerCover: Painter?,
    playerProgress: Float,
    navigationItems: List<BottomNavigationItemUi>,
    selectedNavigationItem: String,
    onNavigationItemSelected: (String) -> Unit,
    onTrackClick: (RecommendedTrackUi) -> Unit,
    onAlbumClick: (RecommendedAlbumUi) -> Unit,
    onQueueClick: () -> Unit,
    onPlayRecommendations: () -> Unit,
    onPlayPause: () -> Unit,
    onMiniPlayerClick: () -> Unit,
    modifier: Modifier = Modifier,
    onSearchClick: () -> Unit = {},
    onNotificationsClick: () -> Unit = {},
    onHistoryClick: () -> Unit = {}
) {
    var selectedCategory by remember {
        mutableStateOf("Tudo")
    }

    val recentSearches = remember {
        mutableStateListOf<String>()
    }

    val density = LocalDensity.current

    val statusBarHeight = with(density) {
        WindowInsets.statusBars.getTop(this).toDp()
    }

    Column(
        modifier = modifier.fillMaxSize()
    ) {
        when (selectedNavigationItem) {

            // Busca
            "search" -> {
                SearchScreen(
                    recentSearches = recentSearches,
                    onBack = {
                        onNavigationItemSelected("home")
                    },
                    onSearchSubmitted = { search ->
                        recentSearches.remove(search)
                        recentSearches.add(0, search)

                        if (recentSearches.size > 20) {
                            recentSearches.removeAt(
                                recentSearches.lastIndex
                            )
                        }
                    },
                    onRemoveRecentSearch = { search ->
                        recentSearches.remove(search)
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            // Biblioteca
            "library" -> {
                LibraryScreen(
                    modifier = Modifier.weight(1f)
                )
            }

            // Início e demais destinos ainda não implementados
            else -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    // Topbar
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .offset(y = -statusBarHeight)
                            .background(HomeTopBarBackground)
                            .padding(top = statusBarHeight)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                                .padding(
                                    top = 8.dp,
                                    bottom = 12.dp
                                )
                                .height(48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            HomeHeader()

                            CategoryFilters(
                                categories = HomeCategories,
                                selectedCategory = selectedCategory,
                                onCategorySelected = { category ->
                                    selectedCategory = category
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Conteúdo principal da Home
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp)
                    ) {
                        Spacer(
                            modifier = Modifier.height(28.dp)
                        )

                        RecommendationsSection(
                            onQueueClick = onQueueClick,
                            onPlayClick = onPlayRecommendations
                        )

                        if (tracks.isNotEmpty()) {
                            Spacer(
                                modifier = Modifier.height(20.dp)
                            )

                            RecommendedTracksGrid(
                                tracks = tracks,
                                onTrackClick = onTrackClick
                            )
                        }

                        if (albums.isNotEmpty()) {
                            Spacer(
                                modifier = Modifier.height(32.dp)
                            )

                            RecommendedAlbumsSection(
                                title = "Álbuns recomendados",
                                albums = albums,
                                onAlbumClick = onAlbumClick
                            )
                        }

                        Spacer(
                            modifier = Modifier.height(24.dp)
                        )
                    }
                }
            }
        }

        // MiniPlayer permanece em todas as telas
        MiniPlayer(
            title = playerTitle,
            artist = playerArtist,
            isPlaying = isPlaying,
            cover = playerCover,
            progress = playerProgress,
            onPlayPause = onPlayPause,
            onClick = onMiniPlayerClick
        )

        // Navegação inferior permanece em todas as telas
        BottomNavigationBar(
            items = navigationItems,
            selectedItemId = selectedNavigationItem,
            onItemSelected = onNavigationItemSelected
        )
    }
}
