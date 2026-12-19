
package com.paulolevill.listen.mobile.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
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

private val HomeCategories = listOf(
    "Tudo",
    "Recomendado",
    "Em Alta",
    "Curtidas",
    "Histórico"
)

@Composable
fun HomeScreen(
    tracks: List<RecommendedTrackUi>,
    albums: List<RecommendedAlbumUi>,
    playerTitle: String,
    playerArtist: String,
    isPlaying: Boolean,
    playerCover: Painter?,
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

    Column(
        modifier = modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                HomeHeader(
                    onSearchClick = onSearchClick,
                    onNotificationsClick = onNotificationsClick,
                    onHistoryClick = onHistoryClick
                )

                Spacer(modifier = Modifier.height(24.dp))

                CategoryFilters(
                    categories = HomeCategories,
                    selectedCategory = selectedCategory,
                    onCategorySelected = {
                        selectedCategory = it
                    }
                )

                Spacer(modifier = Modifier.height(28.dp))

                RecommendationsSection(
                    onQueueClick = onQueueClick,
                    onPlayClick = onPlayRecommendations
                )

                if (tracks.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(20.dp))

                    RecommendedTracksGrid(
                        tracks = tracks,
                        onTrackClick = onTrackClick
                    )
                }

                if (albums.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(32.dp))

                    RecommendedAlbumsSection(
                        title = "Álbuns recomendados",
                        albums = albums,
                        onAlbumClick = onAlbumClick
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }

        MiniPlayer(
            title = playerTitle,
            artist = playerArtist,
            isPlaying = isPlaying,
            cover = playerCover,
            onPlayPause = onPlayPause,
            onClick = onMiniPlayerClick
        )

        BottomNavigationBar(
            items = navigationItems,
            selectedItemId = selectedNavigationItem,
            onItemSelected = onNavigationItemSelected
        )
    }
}
