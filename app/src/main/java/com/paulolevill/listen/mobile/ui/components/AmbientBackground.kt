
package com.paulolevill.listen.mobile.ui.components

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity

private const val SHADER = """
uniform float2 resolution;
uniform float density;
uniform float time;

float hash(float2 cell) {
    return fract(sin(dot(cell, float2(41.37, 289.13))) * 17853.217);
}

float lean(float2 cell, float2 offset) {
    float angle = 6.2831853 * hash(cell);
    return dot(float2(cos(angle), sin(angle)), offset);
}

float noise(float2 p) {
    float2 cell = floor(p);
    float2 f = p - cell;

    float2 fade = f * f * f * (
        f * (f * 6.0 - 15.0) + 10.0
    );

    float bottom = mix(
        lean(cell, f),
        lean(cell + float2(1.0, 0.0), f - float2(1.0, 0.0)),
        fade.x
    );

    float top = mix(
        lean(cell + float2(0.0, 1.0), f - float2(0.0, 1.0)),
        lean(cell + float2(1.0, 1.0), f - float2(1.0, 1.0)),
        fade.x
    );

    return mix(bottom, top, fade.y);
}

float layered(float2 p) {
    float sum = 0.0;
    float weight = 0.55;

    for (int i = 0; i < 2; i++) {
        sum += weight * noise(p);

        p = float2(
            0.8776 * p.x - 0.4794 * p.y,
            0.4794 * p.x + 0.8776 * p.y
        ) * 1.97 + float2(3.7, -1.9);

        weight *= 0.5;
    }

    return sum;
}

half4 main(float2 fragCoord) {
    const float scale = 0.6;
    const float rotation = -20.0;
    const float densityValue = 0.4;
    const float warp = 0.8;
    const float speed = 0.5;

    float2 p = (
        fragCoord - 0.5 * resolution
    ) / density * mix(0.0065, 0.0012, scale);

    float angle = rotation * 0.01745329252;
    float c = cos(angle);
    float s = sin(angle);

    p = float2(
        c * p.x - s * p.y,
        s * p.x + c * p.y
    );

    float t = 0.15 * time * speed;
    float2 drift = float2(t, -0.6 * t);

    float2 q = 0.6 * p;

    float2 first = float2(
        layered(q + drift),
        layered(q + float2(5.3, -2.1) - drift)
    );

    float2 second = float2(
        layered(q + 1.8 * first + float2(-4.6, 7.2) + drift.yx),
        layered(q + 1.8 * first + float2(8.1, 1.4) - 0.5 * drift)
    );

    float2 w = p + 1.8 * warp * second;

    float frequency = mix(0.5, 3.5, densityValue);

    float field = 0.5 + 0.5 * sin(
        3.14159265 * frequency * w.y
    );

    // Paleta Listen: preto predominante e cinzas discretos.
    half3 color0 = half3(0.0353, 0.0353, 0.0431); // #09090B
    half3 color1 = half3(0.1020, 0.1020, 0.1137); // #1A1A1D
    half3 color2 = half3(0.2039, 0.2039, 0.2235); // #34343A

    // A maior parte da imagem permanece no preto.
    // O cinza aparece gradualmente em regiões menores.
    float darkTransition = smoothstep(0.62, 0.90, field);
    float lightTransition = smoothstep(0.94, 0.995, field);

    half3 color = mix(
        color0,
        color1,
        half(darkTransition)
    );

    color = mix(
        color,
        color2,
        half(lightTransition)
    );

    // Granulação mais discreta.
    float grain = (hash(floor(fragCoord * 0.5)) - 0.5) * 0.008;
    color += half3(grain);

    return half4(color, 1.0);
}
"""

@Composable
fun AmbientBackground(
    modifier: Modifier = Modifier,
    reduceMotion: Boolean = false
) {
    val time = remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current.density

    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            time.floatValue = 0f
            return@LaunchedEffect
        }

        var start = 0L

        while (true) {
            withFrameNanos { frame ->
                if (start == 0L) start = frame
                time.floatValue = (frame - start) / 1_000_000_000f
            }
        }
    }

    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            RuntimeShader(SHADER)
        } else {
            null
        }
    }

    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG)
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        if (shader != null) {
            shader.setFloatUniform(
                "resolution",
                size.width,
                size.height
            )
            shader.setFloatUniform("density", density)
            shader.setFloatUniform("time", time.floatValue)

            paint.shader = shader

            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(
                    0f,
                    0f,
                    size.width,
                    size.height,
                    paint
                )
            }
        } else {
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xFF09090B),
                        0.20f to Color(0xFF09090B),
                        0.40f to Color(0xFF101013),
                        0.60f to Color(0xFF09090B),
                        0.78f to Color(0xFF1A1A1D),
                        0.88f to Color(0xFF34343A),
                        1.0f to Color(0xFF09090B)
                    )
                )
            )
        }
    }
}
