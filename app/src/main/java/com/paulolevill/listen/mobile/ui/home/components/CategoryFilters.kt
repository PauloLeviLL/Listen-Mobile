
package com.paulolevill.listen.mobile.ui.home.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.hypot
import kotlin.math.max

private val ButtonBackground = Color(0xFF141416)
private val ButtonBorder = Color(0xFF333338)
private val ButtonForeground = Color.White
private val ButtonFill = Color.White
private val ButtonActiveForeground = Color(0xFF09090B)

@Composable
fun CategoryFilters(
    categories: List<String>,
    selectedCategory: String,
    onCategorySelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        categories.forEach { category ->
            OriginFilterButton(
                text = category,
                selected = category == selectedCategory,
                onClick = { onCategorySelected(category) }
            )
        }
    }
}

@Composable
private fun OriginFilterButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val progress = remember { Animatable(0f) }

    var touchOrigin by remember { mutableStateOf(Offset.Zero) }
    var isPressed by remember { mutableStateOf(false) }

    LaunchedEffect(isPressed, selected) {
        progress.animateTo(
            targetValue = if (isPressed || selected) 1f else 0f,
            animationSpec = tween(
                durationMillis = 500,
                easing = FastOutSlowInEasing
            )
        )
    }

    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(ButtonBackground)
            .border(
                width = 0.8.dp,
                color = if (selected) {
                    Color.White
                } else {
                    ButtonBorder
                },
                shape = CircleShape
            )
            .pointerInput(onClick) {
                detectTapGestures(
                    onPress = { offset ->
                        touchOrigin = offset
                        isPressed = true

                        val released = tryAwaitRelease()

                        isPressed = false

                        if (released) {
                            onClick()
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            if (progress.value > 0f) {
                val width = size.width
                val height = size.height

                val diameter = 2f * max(
                    max(
                        hypot(touchOrigin.x, touchOrigin.y),
                        hypot(width - touchOrigin.x, touchOrigin.y)
                    ),
                    max(
                        hypot(touchOrigin.x, height - touchOrigin.y),
                        hypot(width - touchOrigin.x, height - touchOrigin.y)
                    )
                )

                drawCircle(
                    color = ButtonFill,
                    radius = diameter / 2f * progress.value,
                    center = touchOrigin
                )
            }
        }

        Text(
            text = text,
            modifier = Modifier.padding(
                horizontal = 15.dp,
                vertical = 8.dp
            ),
            color = if (selected || progress.value > 0.5f) {
                ButtonActiveForeground
            } else {
                ButtonForeground
            },
            fontSize = 11.sp,
            fontWeight = if (selected) {
                FontWeight.SemiBold
            } else {
                FontWeight.Medium
            }
        )
    }
}
