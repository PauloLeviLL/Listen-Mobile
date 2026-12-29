package com.paulolevill.listen.mobile.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Port fiel de `Listen-Desktop/src/utils/albumArtworkTheme.ts`.
 * Todas as constantes, filtros, conversões de espaço de cor (sRGB, Oklab, OKLCH, HSL)
 * e fórmulas de pontuação são idênticos ao Desktop.
 */
data class AlbumArtworkTheme(
    val base: String,
    val middle: String,
    val lyricsAccent: String,
    val lyricsText: String
) {
    val baseColor: Color get() = parseHexColor(base)
    val middleColor: Color get() = parseHexColor(middle)
    val lyricsAccentColor: Color get() = parseHexColor(lyricsAccent)
    val lyricsTextColor: Color get() = parseHexColor(lyricsText)
}

data class ArtworkColorSample(
    val red: Int,
    val green: Int,
    val blue: Int,
    val population: Int,
    val totalPopulation: Int? = null
)

data class OklchColor(
    val lightness: Double,
    val chroma: Double,
    val hue: Double
)

val DEFAULT_ALBUM_ARTWORK_THEME = AlbumArtworkTheme(
    base = "#1f2933",
    middle = "#12171d",
    lyricsAccent = "#26323e",
    lyricsText = "#ffffff"
)

private const val TARGET_VIBRANT_CHROMA = 0.16
private const val VIBRANT_CHROMA_RANGE = 0.18
private const val SELECTED_BASE_LIGHTNESS_SCALE = 0.762
private const val SELECTED_BASE_CHROMA_SCALE = 0.944
private const val SELECTED_BASE_HUE_SHIFT_DEGREES = -4.18
private const val MIDDLE_LIGHTNESS_SCALE = 0.74972
private const val MIDDLE_CHROMA_SCALE = 0.592
private const val MIDDLE_HUE_SHIFT_DEGREES = 4.4146
private const val ACCENT_HUE_SHIFT_DEGREES = -20.0
private const val ACCENT_LIGHTNESS_SCALE = 0.775
private const val ACCENT_SATURATION_SCALE = 1.5
private const val MAXIMUM_ACCENT_SATURATION = 1.0

private fun clamp(value: Double, minValue: Double, maxValue: Double): Double =
    min(maxValue, max(minValue, value))

private fun clampInt(value: Int, minValue: Int, maxValue: Int): Int =
    min(maxValue, max(minValue, value))

private fun srgbToLinear(value: Int): Double {
    val normalized = value / 255.0
    return if (normalized <= 0.04045) {
        normalized / 12.92
    } else {
        ((normalized + 0.055) / 1.055).pow(2.4)
    }
}

private fun linearToSrgb(value: Double): Int {
    val normalized = if (value <= 0.0031308) {
        value * 12.92
    } else {
        1.055 * value.pow(1.0 / 2.4) - 0.055
    }
    return clampInt((normalized * 255.0).roundToInt(), 0, 255)
}

private fun rgbToOklab(sample: ArtworkColorSample): DoubleArray {
    val r = srgbToLinear(sample.red)
    val g = srgbToLinear(sample.green)
    val b = srgbToLinear(sample.blue)
    val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
    val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
    val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
    return doubleArrayOf(
        0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s,
        1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s,
        0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s
    )
}

private fun oklchToLinearRgb(lightness: Double, chroma: Double, hue: Double): DoubleArray {
    val radians = (hue * Math.PI) / 180.0
    val a = chroma * cos(radians)
    val b = chroma * sin(radians)
    val l = (lightness + 0.3963377774 * a + 0.2158037573 * b).pow(3.0)
    val m = (lightness - 0.1055613458 * a - 0.0638541728 * b).pow(3.0)
    val s = (lightness - 0.0894841775 * a - 1.291485548 * b).pow(3.0)
    return doubleArrayOf(
        4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
        -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
        -0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s
    )
}

private fun oklchToHex(lightness: Double, initialChroma: Double, hue: Double): String {
    var chroma = initialChroma
    var linearRgb = oklchToLinearRgb(lightness, chroma, hue)
    var attempt = 0
    while (attempt < 12 && linearRgb.any { channel -> channel < 0.0 || channel > 1.0 }) {
        chroma *= 0.82
        linearRgb = oklchToLinearRgb(lightness, chroma, hue)
        attempt += 1
    }
    return rgbToHex(
        linearToSrgb(linearRgb[0]),
        linearToSrgb(linearRgb[1]),
        linearToSrgb(linearRgb[2])
    )
}

private fun rgbToHex(red: Int, green: Int, blue: Int): String {
    return "#" +
        red.toString(16).padStart(2, '0') +
        green.toString(16).padStart(2, '0') +
        blue.toString(16).padStart(2, '0')
}

private fun hexToRgb(hex: String): IntArray {
    val value = hex.removePrefix("#").toInt(16)
    return intArrayOf((value shr 16) and 255, (value shr 8) and 255, value and 255)
}

fun parseHexColor(hex: String): Color {
    val rgb = hexToRgb(hex)
    return Color(red = rgb[0], green = rgb[1], blue = rgb[2])
}

fun getOklchColor(hex: String): OklchColor {
    val rgb = hexToRgb(hex)
    val lab = rgbToOklab(ArtworkColorSample(rgb[0], rgb[1], rgb[2], population = 1))
    return OklchColor(
        lightness = lab[0],
        chroma = hypot(lab[1], lab[2]),
        hue = (atan2(lab[2], lab[1]) * 180.0) / Math.PI
    )
}

fun scoreChromaVibrancy(chroma: Double): Double {
    val distance = (chroma - TARGET_VIBRANT_CHROMA) / VIBRANT_CHROMA_RANGE
    return clamp(1.0 - distance * distance, 0.0, 1.0)
}

fun getRelativeLuminance(red: Int, green: Int, blue: Int): Double {
    return 0.2126 * srgbToLinear(red) +
        0.7152 * srgbToLinear(green) +
        0.0722 * srgbToLinear(blue)
}

fun getContrastRatio(foreground: String, background: String): Double {
    val fg = hexToRgb(foreground)
    val bg = hexToRgb(background)
    val fgLum = getRelativeLuminance(fg[0], fg[1], fg[2])
    val bgLum = getRelativeLuminance(bg[0], bg[1], bg[2])
    val lighter = max(fgLum, bgLum)
    val darker = min(fgLum, bgLum)
    return (lighter + 0.05) / (darker + 0.05)
}

private data class VibrantCandidate(
    val sample: ArtworkColorSample,
    val lab: DoubleArray,
    val lightness: Double,
    val chroma: Double,
    val hue: Double
)

fun selectVibrantColor(samples: List<ArtworkColorSample>): String? {
    var totalPopulation = samples.sumOf { it.population }
    for (sample in samples) {
        val sampleTotal = sample.totalPopulation ?: 0
        if (sampleTotal > totalPopulation) totalPopulation = sampleTotal
    }
    val minimumPopulation = max(2, floor(totalPopulation * 0.003).toInt())

    val candidates = samples
        .filter { it.population >= minimumPopulation }
        .map { sample ->
            val lab = rgbToOklab(sample)
            VibrantCandidate(
                sample = sample,
                lab = lab,
                lightness = lab[0],
                chroma = hypot(lab[1], lab[2]),
                hue = (atan2(lab[2], lab[1]) * 180.0) / Math.PI
            )
        }
        .filter { candidate ->
            candidate.chroma >= 0.055 &&
                candidate.lightness >= 0.25 &&
                candidate.lightness <= 0.8 &&
                getRelativeLuminance(
                    candidate.sample.red,
                    candidate.sample.green,
                    candidate.sample.blue
                ) <= 0.17
        }
        .sortedByDescending { it.sample.population }

    val distinct = mutableListOf<VibrantCandidate>()
    for (candidate in candidates) {
        val isSimilar = distinct.any { selected ->
            oklabDistance(candidate.lab, selected.lab) < 0.045
        }
        if (!isSimilar) distinct.add(candidate)
    }

    if (distinct.isEmpty()) return null

    var bestCandidate = distinct[0]
    var bestScore = Double.NEGATIVE_INFINITY
    val safeTotal = max(1, totalPopulation).toDouble()
    for (candidate in distinct) {
        val vibrancy = scoreChromaVibrancy(candidate.chroma)
        val representativity = candidate.sample.population / safeTotal
        val lightnessFit = clamp(1.0 - abs(candidate.lightness - 0.48) / 0.48, 0.0, 1.0)
        val score = 0.7 * vibrancy + 0.2 * representativity + 0.1 * lightnessFit
        if (score > bestScore) {
            bestScore = score
            bestCandidate = candidate
        }
    }

    return oklchToHex(
        lightness = bestCandidate.lightness * SELECTED_BASE_LIGHTNESS_SCALE,
        initialChroma = bestCandidate.chroma * SELECTED_BASE_CHROMA_SCALE,
        hue = bestCandidate.hue + SELECTED_BASE_HUE_SHIFT_DEGREES
    )
}

private fun oklabDistance(a: DoubleArray, b: DoubleArray): Double {
    val dl = a[0] - b[0]
    val da = a[1] - b[1]
    val db = a[2] - b[2]
    return kotlin.math.sqrt(dl * dl + da * da + db * db)
}

private fun rgbToHsl(red: Int, green: Int, blue: Int): DoubleArray {
    val r = red / 255.0
    val g = green / 255.0
    val b = blue / 255.0
    val maxVal = max(r, max(g, b))
    val minVal = min(r, min(g, b))
    val delta = maxVal - minVal
    val lightness = (maxVal + minVal) / 2.0
    var hue = 0.0
    var saturation = 0.0

    if (delta > 0.0) {
        saturation = delta / (1.0 - abs(2.0 * lightness - 1.0))
        hue = when (maxVal) {
            r -> ((g - b) / delta) % 6.0
            g -> (b - r) / delta + 2.0
            else -> (r - g) / delta + 4.0
        }
        hue *= 60.0
        if (hue < 0.0) hue += 360.0
    }
    return doubleArrayOf(hue, saturation, lightness)
}

private fun hslToHex(hue: Double, saturation: Double, lightness: Double): String {
    val chroma = (1.0 - abs(2.0 * lightness - 1.0)) * saturation
    val section = hue / 60.0
    val secondary = chroma * (1.0 - abs((section % 2.0) - 1.0))
    val (r, g, b) = when {
        section < 1.0 -> Triple(chroma, secondary, 0.0)
        section < 2.0 -> Triple(secondary, chroma, 0.0)
        section < 3.0 -> Triple(0.0, chroma, secondary)
        section < 4.0 -> Triple(0.0, secondary, chroma)
        section < 5.0 -> Triple(secondary, 0.0, chroma)
        else -> Triple(chroma, 0.0, secondary)
    }
    val offset = lightness - chroma / 2.0
    return rgbToHex(
        clampInt(((r + offset) * 255.0).roundToInt(), 0, 255),
        clampInt(((g + offset) * 255.0).roundToInt(), 0, 255),
        clampInt(((b + offset) * 255.0).roundToInt(), 0, 255)
    )
}

fun createAlbumArtworkTheme(base: String?): AlbumArtworkTheme {
    if (base == null) return DEFAULT_ALBUM_ARTWORK_THEME
    val rgb = hexToRgb(base)
    val lab = rgbToOklab(ArtworkColorSample(rgb[0], rgb[1], rgb[2], population = 1))
    val lightness = lab[0]
    val chroma = hypot(lab[1], lab[2])
    val hue = (atan2(lab[2], lab[1]) * 180.0) / Math.PI
    val middle = oklchToHex(
        lightness = lightness * MIDDLE_LIGHTNESS_SCALE,
        initialChroma = chroma * MIDDLE_CHROMA_SCALE,
        hue = hue + MIDDLE_HUE_SHIFT_DEGREES
    )
    val hsl = rgbToHsl(rgb[0], rgb[1], rgb[2])
    val accentSaturation = min(hsl[1] * ACCENT_SATURATION_SCALE, MAXIMUM_ACCENT_SATURATION)
    val lyricsAccent = hslToHex(
        hue = (hsl[0] + ACCENT_HUE_SHIFT_DEGREES + 360.0) % 360.0,
        saturation = accentSaturation,
        lightness = hsl[2] * ACCENT_LIGHTNESS_SCALE
    )
    return AlbumArtworkTheme(
        base = base,
        middle = middle,
        lyricsAccent = lyricsAccent,
        lyricsText = "#ffffff"
    )
}

/**
 * Pontos do gradiente vertical idêntico ao Listen Desktop:
 * 0% base, 50% middle, 100% #000000.
 */
fun getLyricsGradientStops(theme: AlbumArtworkTheme): List<Pair<Float, Color>> = listOf(
    0.0f to theme.baseColor,
    0.5f to theme.middleColor,
    1.0f to Color.Black
)

fun createArtworkPanelBrush(
    baseColor: Color,
    middleColor: Color
): Brush = Brush.verticalGradient(
    0.0f to baseColor,
    0.5f to middleColor,
    1.0f to Color.Black
)

private class ColorBucket {
    var red: Int = 0
    var green: Int = 0
    var blue: Int = 0
    var population: Int = 0
}

/**
 * Extrai até 12 amostras distintas de pixels ARGB packed (`IntArray`),
 * reproduzindo exatamente `extractArtworkColorSamples` do Listen Desktop
 * (bucketing 5-bit, alpha >= 200, população mínima 0.3%, deduplicação Oklab < 0.045).
 */
fun extractArtworkColorSamples(argbPixels: IntArray): List<ArtworkColorSample> {
    val buckets = HashMap<Int, ColorBucket>()
    var opaquePixels = 0

    for (pixel in argbPixels) {
        val alpha = (pixel ushr 24) and 0xFF
        if (alpha < 200) continue
        opaquePixels += 1
        val red = (pixel ushr 16) and 0xFF
        val green = (pixel ushr 8) and 0xFF
        val blue = pixel and 0xFF
        val bucketKey = ((red shr 3) shl 10) or ((green shr 3) shl 5) or (blue shr 3)
        val bucket = buckets.getOrPut(bucketKey) { ColorBucket() }
        bucket.red += red
        bucket.green += green
        bucket.blue += blue
        bucket.population += 1
    }

    val minimumPopulation = max(2, floor(opaquePixels * 0.003).toInt())
    val candidates = buckets.values
        .filter { it.population >= minimumPopulation }
        .sortedByDescending { it.population }
        .take(48)
        .map { bucket ->
            ArtworkColorSample(
                red = (bucket.red.toDouble() / bucket.population).roundToInt(),
                green = (bucket.green.toDouble() / bucket.population).roundToInt(),
                blue = (bucket.blue.toDouble() / bucket.population).roundToInt(),
                population = bucket.population,
                totalPopulation = opaquePixels
            )
        }

    val distinct = mutableListOf<ArtworkColorSample>()
    val distinctLabs = mutableListOf<DoubleArray>()
    for (candidate in candidates) {
        val candidateLab = rgbToOklab(candidate)
        val isSimilar = distinctLabs.any { selectedLab ->
            oklabDistance(candidateLab, selectedLab) < 0.045
        }
        if (!isSimilar) {
            distinct.add(candidate)
            distinctLabs.add(candidateLab)
        }
        if (distinct.size == 12) break
    }
    return distinct
}

/**
 * Resolve o tema completo a partir de pixels ARGB 48x48.
 */
fun resolveAlbumArtworkThemeFromPixels(argbPixels: IntArray): AlbumArtworkTheme {
    val base = selectVibrantColor(extractArtworkColorSamples(argbPixels))
    return if (base != null) createAlbumArtworkTheme(base) else DEFAULT_ALBUM_ARTWORK_THEME
}

/**
 * Guarda de versão para evitar que resultados antigos de extração
 * sobrescrevam a faixa mais recente (port direto de `AlbumArtworkThemeRequestGuard`).
 */
class AlbumArtworkThemeRequestGuard {
    private var version = 0

    fun start(): Int {
        version += 1
        return version
    }

    fun isCurrent(version: Int): Boolean = this.version == version

    fun cancel(version: Int) {
        if (isCurrent(version)) this.version += 1
    }
}
