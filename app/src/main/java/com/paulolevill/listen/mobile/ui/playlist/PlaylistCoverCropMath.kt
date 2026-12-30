package com.paulolevill.listen.mobile.ui.playlist

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

const val MAX_PLAYLIST_COVER_BYTES = 5 * 1024 * 1024
const val TARGET_COVER_SIZE_PX = 1024

data class CoverCropRect(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int
)

/**
 * Escala base mínima para que a imagem preencha integralmente a moldura quadrada.
 */
fun computeBaseFillScale(
    imageWidth: Int,
    imageHeight: Int,
    frameSizePx: Float
): Float {
    if (imageWidth <= 0 || imageHeight <= 0 || frameSizePx <= 0f) return 1f
    return max(frameSizePx / imageWidth.toFloat(), frameSizePx / imageHeight.toFloat())
}

/**
 * Restringe o deslocamento (pan) para impedir que bordas vazias apareçam
 * dentro da moldura quadrada.
 */
fun clampCropOffsets(
    imageWidth: Int,
    imageHeight: Int,
    frameSizePx: Float,
    scale: Float,
    offsetX: Float,
    offsetY: Float
): Pair<Float, Float> {
    if (imageWidth <= 0 || imageHeight <= 0 || frameSizePx <= 0f) {
        return 0f to 0f
    }
    val safeScale = scale.coerceIn(1f, 4f)
    val effectiveScale = computeBaseFillScale(imageWidth, imageHeight, frameSizePx) * safeScale
    val displayedWidth = imageWidth * effectiveScale
    val displayedHeight = imageHeight * effectiveScale

    val maxOffsetX = max(0f, (displayedWidth - frameSizePx) / 2f)
    val maxOffsetY = max(0f, (displayedHeight - frameSizePx) / 2f)

    return offsetX.coerceIn(-maxOffsetX, maxOffsetX) to offsetY.coerceIn(-maxOffsetY, maxOffsetY)
}

/**
 * Converte o estado visual da moldura quadrada (escala + offset de pan em px da tela)
 * no retângulo exato de recorte em pixels da imagem original.
 */
fun computeSourceCropRect(
    imageWidth: Int,
    imageHeight: Int,
    frameSizePx: Float,
    scale: Float,
    offsetX: Float,
    offsetY: Float
): CoverCropRect {
    if (imageWidth <= 0 || imageHeight <= 0 || frameSizePx <= 0f) {
        return CoverCropRect(0, 0, max(1, imageWidth), max(1, imageHeight))
    }

    val safeScale = scale.coerceIn(1f, 4f)
    val (clampedX, clampedY) = clampCropOffsets(
        imageWidth = imageWidth,
        imageHeight = imageHeight,
        frameSizePx = frameSizePx,
        scale = safeScale,
        offsetX = offsetX,
        offsetY = offsetY
    )
    val effectiveScale = computeBaseFillScale(imageWidth, imageHeight, frameSizePx) * safeScale

    val cropSideFloat = frameSizePx / effectiveScale
    val cropSide = min(
        min(imageWidth, imageHeight),
        max(1, cropSideFloat.roundToInt())
    )

    val centerX = (imageWidth / 2f) - (clampedX / effectiveScale)
    val centerY = (imageHeight / 2f) - (clampedY / effectiveScale)

    val left = (centerX - cropSide / 2f).roundToInt().coerceIn(0, imageWidth - cropSide)
    val top = (centerY - cropSide / 2f).roundToInt().coerceIn(0, imageHeight - cropSide)

    return CoverCropRect(
        left = left,
        top = top,
        width = cropSide,
        height = cropSide
    )
}
