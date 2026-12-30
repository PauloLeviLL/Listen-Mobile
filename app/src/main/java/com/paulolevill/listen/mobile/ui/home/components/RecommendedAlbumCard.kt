package com.paulolevill.listen.mobile.ui.home.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.paulolevill.listen.mobile.ui.components.rememberSizedImageRequest

data class RecommendedAlbumUi(
    val id: String,
    val title: String,
    val artist: String,
    val cover: Painter? = null,
    val artworkUrl: String = "",
    val trackCount: Int = 0,
    val tracks: List<YouTubeCatalogTrack> = emptyList(),
    val sourceProvider: String? = null,
    val sourceAlbumId: String? = null,
    val tracksLoaded: Boolean = false
)

@Composable
fun RecommendedAlbumCard(
    album: RecommendedAlbumUi,
    onClick: (RecommendedAlbumUi) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .width(148.dp)
            .clickable {
                onClick(album)
            },
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF222226)),
            contentAlignment = Alignment.Center
        ) {
            val artworkModel = album.artworkUrl.trim().takeIf { it.isNotEmpty() }
            if (artworkModel != null) {
                AsyncImage(
                    model = rememberSizedImageRequest(artworkModel, 148.dp),
                    contentDescription = "Capa do álbum ${album.title}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Text(
                    text = "Listen",
                    color = Color(0xFF52525B),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = album.title,
                color = Color.White,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = album.artist,
                color = Color(0xFFA1A1AA),
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
