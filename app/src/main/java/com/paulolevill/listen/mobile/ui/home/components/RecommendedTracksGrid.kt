package com.paulolevill.listen.mobile.ui.home.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.dp

data class RecommendedTrackUi(
    val id: String,
    val title: String,
    val artist: String,
    val cover: Painter? = null,
    val provider: String? = null,
    val externalId: String = id,
    val album: String = "",
    val durationSeconds: Int = 0,
    val artworkUrl: String = ""
)

@Composable
fun RecommendedTracksGrid(
    tracks: List<RecommendedTrackUi>,
    onTrackClick: (RecommendedTrackUi) -> Unit,
    modifier: Modifier = Modifier,
    likedIds: Set<String> = emptySet(),
    onLikeClick: ((RecommendedTrackUi) -> Unit)? = null
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        tracks.chunked(2).forEach { rowTracks ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                rowTracks.forEach { track ->
                    RecommendedTrackCard(
                        title = track.title,
                        artist = track.artist,
                        cover = track.cover,
                        artworkUrl = recommendedTrackArtworkUrl(track),
                        onClick = {
                            onTrackClick(track)
                        },
                        modifier = Modifier.weight(1f),
                        isLiked = com.paulolevill.listen.mobile.data.likes.trackLikeKey(
                            track.provider,
                            track.externalId
                        )?.let { it in likedIds } ?: false,
                        onLikeClick = onLikeClick?.let { callback ->
                            {
                                callback(track)
                            }
                        }
                    )
                }

                if (rowTracks.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}