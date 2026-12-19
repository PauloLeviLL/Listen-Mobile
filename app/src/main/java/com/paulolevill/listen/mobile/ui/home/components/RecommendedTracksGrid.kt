
package com.paulolevill.listen.mobile.ui.home.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.dp

data class RecommendedTrackUi(
    val id: String,
    val title: String,
    val artist: String,
    val cover: Painter? = null
)

@Composable
fun RecommendedTracksGrid(
    tracks: List<RecommendedTrackUi>,
    onTrackClick: (RecommendedTrackUi) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        tracks.chunked(2).forEach { rowTracks ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                rowTracks.forEach { track ->
                    RecommendedTrackCard(
                        title = track.title,
                        artist = track.artist,
                        cover = track.cover,
                        onClick = {
                            onTrackClick(track)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (rowTracks.size == 1) {
                    androidx.compose.foundation.layout.Spacer(
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
