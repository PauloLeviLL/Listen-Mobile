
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

    // Preset tide: turbulence 0.2 = 2 layers.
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
    // Preset tide settings.
    const float scale = 0.6;
    const float rotation = -20.0;
    const float densityValue = 0.4;
    const float softness = 1.0;
    const float warp = 0.8;
    const float speed = 0.5;

    // Convert physical pixels to density-independent coordinates.
    float2 p = (
        fragCoord - 0.5 * resolution
    ) / density * mix(0.0065, 0.0012, scale);

    // Original rotation.
    float angle = rotation * 0.01745329252;
    float c = cos(angle);
    float s = sin(angle);

    p = float2(
        c * p.x - s * p.y,
        s * p.x + c * p.y
    );

    float t = 0.15 * time * speed;

    float2 drift = float2(t, -0.6 * t);

    // First domain-warp layer.
    float2 q = 0.6 * p;

    float2 first = float2(
        layered(q + drift),
        layered(q + float2(5.3, -2.1) - drift)
    );

    // Second domain-warp layer.
    float2 second = float2(
        layered(q + 1.8 * first + float2(-4.6, 7.2) + drift.yx),
        layered(q + 1.8 * first + float2(8.1, 1.4) - 0.5 * drift)
    );

    float2 w = p + 1.8 * warp * second;

    // Original bands pattern.
    float frequency = mix(0.5, 3.5, densityValue);

    float field = 0.5 + 0.5 * sin(
        3.14159265 * frequency * w.y
    );

    // Three monochromatic Listen colors.
    half3 color0 = half3(0.0353, 0.0353, 0.0431); // #09090B
    half3 color1 = half3(0.1412, 0.1412, 0.1569); // #242428
    half3 color2 = half3(0.3255, 0.3255, 0.3569); // #53535B

    float x = clamp(field, 0.0, 1.0) * 2.0;

    float blend = smoothstep(
        0.0,
        1.0,
        fract(x)
    );

    half3 color = x < 1.0
        ? mix(color0, color1, half(blend))
        : mix(color1, color2, half(blend));

    // Subtle film grain.
    float grain = (hash(floor(fragCoord * 0.5)) - 0.5) * 0.015;
    color += half3(grain);

    return half4(color, 1.0);
}
"""

@Composable
fun AmbientBackground(
    modifier: Modifier = Modifier
) {
    val time = remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current.density

    LaunchedEffect(Unit) {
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

    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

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
                    colors = listOf(
                        Color(0xFF09090B),
                        Color(0xFF242428),
                        Color(0xFF53535B),
                        Color(0xFF09090B)
                    )
                )
            )
        }
    }
}
