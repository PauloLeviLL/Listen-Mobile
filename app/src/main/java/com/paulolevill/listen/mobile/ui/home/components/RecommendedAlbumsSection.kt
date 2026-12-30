
package com.paulolevill.listen.mobile.ui.home.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.paulolevill.listen.mobile.ui.components.stableAlbumKey
import com.paulolevill.listen.mobile.ui.components.stableUniqueKeys

@Composable
fun RecommendedAlbumsSection(
    title: String,
    albums: List<RecommendedAlbumUi>,
    onAlbumClick: (RecommendedAlbumUi) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth()
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 21.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.3).sp
        )

        Spacer(modifier = Modifier.height(12.dp))

        val albumKeys = remember(albums) { albums.stableUniqueKeys(::stableAlbumKey) }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(end = 4.dp)
        ) {
            itemsIndexed(
                items = albums,
                key = { index, _ -> albumKeys[index] }
            ) { _, album ->
                RecommendedAlbumCard(
                    album = album,
                    onClick = onAlbumClick
                )
            }
        }
    }
}
