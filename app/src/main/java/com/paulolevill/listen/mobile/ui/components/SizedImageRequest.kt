package com.paulolevill.listen.mobile.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil3.request.ImageRequest

@Composable
fun rememberSizedImageRequest(
    url: String,
    sizeDp: Dp
): ImageRequest {
    val context = LocalContext.current
    val density = LocalDensity.current
    val sizePx = remember(density, sizeDp) {
        with(density) { sizeDp.roundToPx().coerceAtLeast(1) }
    }
    return remember(context, url, sizePx) {
        ImageRequest.Builder(context)
            .data(url)
            .size(sizePx, sizePx)
            .build()
    }
}
