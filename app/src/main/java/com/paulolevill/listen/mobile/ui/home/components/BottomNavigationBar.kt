
package com.paulolevill.listen.mobile.ui.home.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class BottomNavigationItemUi(
    val id: String,
    val label: String,
    val icon: Painter?
)

@Composable
fun BottomNavigationBar(
    items: List<BottomNavigationItemUi>,
    selectedItemId: String,
    onItemSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var isCreateExpanded by remember {
        mutableStateOf(false)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF09090B))
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = 12.dp,
                    vertical = 8.dp
                )
                .height(62.dp)
                .clip(CircleShape)
                .background(Color(0xFF141416))
                .border(
                    width = 1.dp,
                    color = Color.White.copy(alpha = 0.08f),
                    shape = CircleShape
                )
        ) {
            if (items.isNotEmpty()) {
                val selectedIndex = items
                    .indexOfFirst { it.id == selectedItemId }
                    .coerceAtLeast(0)

                val tabWidth = maxWidth / items.size

                val indicatorOffset by animateDpAsState(
                    targetValue = tabWidth * selectedIndex + 4.dp,
                    animationSpec = spring(
                        dampingRatio = 0.78f,
                        stiffness = 420f
                    ),
                    label = "navigationIndicator"
                )

                // Indicador animado
                Box(
                    modifier = Modifier
                        .offset(x = indicatorOffset)
                        .width(tabWidth - 8.dp)
                        .height(52.dp)
                        .align(Alignment.CenterStart)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.13f))
                        .border(
                            width = 1.dp,
                            color = Color.White.copy(alpha = 0.10f),
                            shape = CircleShape
                        )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEach { item ->
                        val isSelected = item.id == selectedItemId

                        val itemColor = if (isSelected) {
                            Color.White
                        } else {
                            Color(0xFFA1A1AA)
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = remember {
                                        MutableInteractionSource()
                                    },
                                    indication = null
                                ) {
                                    if (item.id == "create") {
                                        isCreateExpanded = !isCreateExpanded
                                    } else {
                                        isCreateExpanded = false
                                        onItemSelected(item.id)
                                    }
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            // Animação da altura do texto Criar
                            val createLabelHeight by animateDpAsState(
                                targetValue = if (isCreateExpanded) {
                                    0.dp
                                } else {
                                    13.dp
                                },
                                animationSpec = spring(
                                    dampingRatio = 0.85f,
                                    stiffness = 300f
                                ),
                                label = "createLabelHeight"
                            )

                            val createLabelAlpha by animateFloatAsState(
                                targetValue = if (isCreateExpanded) {
                                    0f
                                } else {
                                    1f
                                },
                                animationSpec = spring(
                                    dampingRatio = 0.85f,
                                    stiffness = 350f
                                ),
                                label = "createLabelAlpha"
                            )

                            // Área fixa para os ícones
                            Box(
                                modifier = Modifier.height(36.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (item.icon != null) {
                                    Icon(
                                        painter = item.icon,
                                        contentDescription = item.label,
                                        modifier = Modifier.size(28.dp),
                                        tint = itemColor
                                    )
                                } else {
                                    val rotation by animateFloatAsState(
                                        targetValue = if (isCreateExpanded) {
                                            45f
                                        } else {
                                            0f
                                        },
                                        animationSpec = spring(
                                            dampingRatio = 0.7f,
                                            stiffness = 350f
                                        ),
                                        label = "createIconRotation"
                                    )

                                    val circleColor by animateColorAsState(
                                        targetValue = if (isCreateExpanded) {
                                            Color.White
                                        } else {
                                            Color.Transparent
                                        },
                                        animationSpec = spring(
                                            dampingRatio = 0.8f,
                                            stiffness = 400f
                                        ),
                                        label = "createCircleColor"
                                    )

                                    val plusColor by animateColorAsState(
                                        targetValue = if (isCreateExpanded) {
                                            Color(0xFF09090B)
                                        } else {
                                            itemColor
                                        },
                                        label = "createPlusColor"
                                    )

                                    // Botão circular animado
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .background(
                                                color = circleColor,
                                                shape = CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Canvas(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .graphicsLayer {
                                                    rotationZ = rotation
                                                }
                                        ) {
                                            val strokeWidth = 2.5.dp.toPx()
                                            val lineLength = 22.dp.toPx()
                                            val centerX = size.width / 2
                                            val centerY = size.height / 2

                                            // Linha horizontal
                                            drawLine(
                                                color = plusColor,
                                                start = Offset(
                                                    centerX - lineLength / 2,
                                                    centerY
                                                ),
                                                end = Offset(
                                                    centerX + lineLength / 2,
                                                    centerY
                                                ),
                                                strokeWidth = strokeWidth,
                                                cap = StrokeCap.Round
                                            )

                                            // Linha vertical
                                            drawLine(
                                                color = plusColor,
                                                start = Offset(
                                                    centerX,
                                                    centerY - lineLength / 2
                                                ),
                                                end = Offset(
                                                    centerX,
                                                    centerY + lineLength / 2
                                                ),
                                                strokeWidth = strokeWidth,
                                                cap = StrokeCap.Round
                                            )
                                        }
                                    }
                                }
                            }

                            if (item.id == "create") {
                                Spacer(
                                    modifier = Modifier.height(3.dp)
                                )

                                // Texto desaparece e libera espaço gradualmente
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(createLabelHeight)
                                        .clipToBounds(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = item.label,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .graphicsLayer {
                                                alpha = createLabelAlpha
                                            }
                                            .padding(horizontal = 1.dp),
                                        color = itemColor,
                                        fontSize = 8.sp,
                                        lineHeight = 10.sp,
                                        fontWeight = if (isSelected) {
                                            FontWeight.SemiBold
                                        } else {
                                            FontWeight.Normal
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Clip,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            } else {
                                // Nome dos demais itens
                                Text(
                                    text = item.label,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 1.dp),
                                    color = itemColor,
                                    fontSize = 8.sp,
                                    lineHeight = 10.sp,
                                    fontWeight = if (isSelected) {
                                        FontWeight.SemiBold
                                    } else {
                                        FontWeight.Normal
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsBottomHeight(WindowInsets.navigationBars)
        )
    }
}
