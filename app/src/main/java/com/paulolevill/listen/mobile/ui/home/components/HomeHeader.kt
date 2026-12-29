
package com.paulolevill.listen.mobile.ui.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage

@Composable
fun HomeHeader(
    modifier: Modifier = Modifier,
    avatarUrl: String? = null,
    onClick: () -> Unit = {}
) {
    Box(
        modifier = modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(color = Color(0xFFE4E4E7))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (avatarUrl.isNullOrBlank()) {
            HomeHeaderFallback()
        } else {
            SubcomposeAsyncImage(
                model = avatarUrl,
                contentDescription = "Perfil do usuário",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                loading = { HomeHeaderFallback() },
                error = { HomeHeaderFallback() }
            )
        }
    }
}

@Composable
private fun HomeHeaderFallback() {
    Text(
        text = "L",
        color = Color(0xFF18181B),
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold
    )
}
