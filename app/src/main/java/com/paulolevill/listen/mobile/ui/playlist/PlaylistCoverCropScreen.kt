package com.paulolevill.listen.mobile.ui.playlist

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Tela de enquadramento quadrado para capa personalizada de playlist.
 *
 * - Suporta arrastar (pan) e pinça (zoom 1x..4x).
 * - Restringe o deslocamento para que a imagem preencha sempre toda a moldura.
 * - Emite o [CoverCropRect] exato em pixels da imagem original ao confirmar.
 */
@Composable
fun PlaylistCoverCropScreen(
    bitmap: Bitmap,
    playlistName: String,
    isUploading: Boolean,
    errorMessage: String?,
    onCancel: () -> Unit,
    onConfirm: (CoverCropRect) -> Unit,
    modifier: Modifier = Modifier
) {
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val density = LocalDensity.current

    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offsetX by remember(bitmap) { mutableFloatStateOf(0f) }
    var offsetY by remember(bitmap) { mutableFloatStateOf(0f) }
    var currentFramePx by remember { mutableFloatStateOf(0f) }

    BackHandler(enabled = !isUploading, onBack = onCancel)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0C))
            .statusBarsPadding()
            .padding(bottom = 24.dp)
    ) {
        // Barra superior
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onCancel,
                enabled = !isUploading
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Cancelar",
                    tint = Color.White
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
            ) {
                Text(
                    text = "Enquadrar capa",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (playlistName.isNotBlank()) {
                    Text(
                        text = playlistName,
                        color = Color(0xFFA1A1AA),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Button(
                onClick = {
                    val frameSize = if (currentFramePx > 0f) currentFramePx else 1000f
                    val cropRect = computeSourceCropRect(
                        imageWidth = bitmap.width,
                        imageHeight = bitmap.height,
                        frameSizePx = frameSize,
                        scale = scale,
                        offsetX = offsetX,
                        offsetY = offsetY
                    )
                    onConfirm(cropRect)
                },
                enabled = !isUploading,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Color(0xFF121212),
                    disabledContainerColor = Color(0xFF3F3F46),
                    disabledContentColor = Color(0xFFA1A1AA)
                )
            ) {
                if (isUploading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Salvando", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                } else {
                    Text("Salvar", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Área principal de edição com moldura quadrada
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            val frameDp = minOf(maxWidth, maxHeight)
            val framePx = with(density) { frameDp.toPx() }
            currentFramePx = framePx

            val baseScale = computeBaseFillScale(bitmap.width, bitmap.height, framePx)
            val displayedWidthDp = with(density) { (bitmap.width * baseScale).toDp() }
            val displayedHeightDp = with(density) { (bitmap.height * baseScale).toDp() }

            Box(
                modifier = Modifier
                    .size(frameDp)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF141416))
                    .border(
                        width = 1.5.dp,
                        color = Color.White.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .pointerInput(bitmap, framePx, isUploading) {
                        if (isUploading) return@pointerInput
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 4f)
                            val (clampedX, clampedY) = clampCropOffsets(
                                imageWidth = bitmap.width,
                                imageHeight = bitmap.height,
                                frameSizePx = framePx,
                                scale = nextScale,
                                offsetX = offsetX + pan.x,
                                offsetY = offsetY + pan.y
                            )
                            scale = nextScale
                            offsetX = clampedX
                            offsetY = clampedY
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = "Prévia do enquadramento da capa",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .requiredSize(width = displayedWidthDp, height = displayedHeightDp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY
                        }
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Arraste e faça pinça para ajustar a região da capa.",
            color = Color(0xFFA1A1AA),
            fontSize = 12.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Controles discretos de zoom e reset
        Row(
            modifier = Modifier.align(Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IconButton(
                onClick = {
                    val nextScale = (scale - 0.25f).coerceIn(1f, 4f)
                    val (cx, cy) = clampCropOffsets(
                        bitmap.width, bitmap.height, currentFramePx, nextScale, offsetX, offsetY
                    )
                    scale = nextScale
                    offsetX = cx
                    offsetY = cy
                },
                enabled = !isUploading && scale > 1f,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1C1C20))
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = "Reduzir zoom",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }

            TextButton(
                onClick = {
                    scale = 1f
                    offsetX = 0f
                    offsetY = 0f
                },
                enabled = !isUploading && (scale != 1f || offsetX != 0f || offsetY != 0f)
            ) {
                Text(
                    text = "Redefinir",
                    color = Color.White,
                    fontSize = 12.sp
                )
            }

            IconButton(
                onClick = {
                    val nextScale = (scale + 0.25f).coerceIn(1f, 4f)
                    val (cx, cy) = clampCropOffsets(
                        bitmap.width, bitmap.height, currentFramePx, nextScale, offsetX, offsetY
                    )
                    scale = nextScale
                    offsetX = cx
                    offsetY = cy
                },
                enabled = !isUploading && scale < 4f,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1C1C20))
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Aumentar zoom",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = errorMessage,
                color = Color(0xFFFCA5A5),
                fontSize = 12.sp,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 24.dp)
            )
        }
    }
}
