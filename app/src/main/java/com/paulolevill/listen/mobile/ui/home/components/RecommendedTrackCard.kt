package com.paulolevill.listen.mobile.ui.home.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage

internal fun recommendedTrackArtworkUrl(
    track: RecommendedTrackUi
): String? = track.artworkUrl.trim().takeIf(String::isNotEmpty)

@Composable
fun RecommendedTrackCard(
    title: String,
    artist: String,
    cover: Painter?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    artworkUrl: String? = null,
    isLiked: Boolean = false,
    onLikeClick: (() -> Unit)? = null
) {
    val artworkModel = artworkUrl
        ?.trim()
        ?.takeIf(String::isNotEmpty)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF1C1C20))
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF222226),
                ),
            contentAlignment = Alignment.Center
        ) {
            when {
                artworkModel != null -> {
                    SubcomposeAsyncImage(
                        model = artworkModel,
                        contentDescription = "Capa de $title",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        loading = {
                            RecommendedCoverFallback()
                        },
                        error = {
                            RecommendedCoverFallback()
                        }
                    )
                }

                cover != null -> {
                    Image(
                        painter = cover,
                        contentDescription = "Capa de $title",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }

                else -> {
                    RecommendedCoverFallback()
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = artist,
                color = Color(0xFFA1A1AA),
                fontSize = 11.sp,
                lineHeight = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (onLikeClick != null) {
            com.paulolevill.listen.mobile.ui.components.LikeHeartButton(
                isLiked = isLiked,
                onClick = onLikeClick,
                iconSize = 17.dp,
                touchSize = 30.dp
            )
        }
    }
}

@Composable
private fun RecommendedCoverFallback() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Listen",
            color = Color(0xFF52525B),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}