package com.paulolevill.listen.mobile.ui.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.paulolevill.listen.mobile.ui.components.rememberSizedImageRequest
import com.paulolevill.listen.mobile.ui.components.stableArtistKey
import com.paulolevill.listen.mobile.ui.components.stableUniqueKeys
import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto

@Composable
fun RecommendedArtistsSection(
    title: String,
    artists: List<ArtistCardDto>,
    onArtistClick: (ArtistCardDto) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 21.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.3).sp
        )

        Spacer(modifier = Modifier.height(12.dp))

        val artistKeys = remember(artists) { artists.stableUniqueKeys(::stableArtistKey) }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(end = 4.dp)
        ) {
            itemsIndexed(
                items = artists,
                key = { index, _ -> artistKeys[index] }
            ) { _, artist ->
                Column(
                    modifier = Modifier
                        .width(96.dp)
                        .clickable { onArtistClick(artist) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF222226)),
                        contentAlignment = Alignment.Center
                    ) {
                        val avatar = artist.avatarUrl.trim().takeIf { it.isNotEmpty() }
                        if (avatar != null) {
                            AsyncImage(
                                model = rememberSizedImageRequest(avatar, 84.dp),
                                contentDescription = "Foto de ${artist.name}",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Text(
                                text = artist.name.take(1).uppercase(),
                                color = Color(0xFFA1A1AA),
                                fontSize = 28.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Text(
                        text = artist.name,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
