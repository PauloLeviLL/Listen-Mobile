
package com.paulolevill.listen.mobile.ui.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.paulolevill.listen.mobile.ui.home.components.CategoryFilters
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween

private val LibraryBackground = Color(0xFF09090B)
private val LibrarySurface = Color(0xFF141416)
private val LibrarySurfaceHigh = Color(0xFF1C1C20)
private val LibraryText = Color.White
private val LibraryMuted = Color(0xFFA1A1AA)

private val LibraryFilters = listOf(
    "Playlists",
    "Artistas",
    "Álbuns",
    "Músicas"
)

@Composable
fun LibraryScreen(
    modifier: Modifier = Modifier
) {
    var selectedFilter by remember { mutableStateOf<String?>(null) }
    var selectedSort by remember { mutableStateOf("Recentes") }
    var isGridView by remember { mutableStateOf(false) }

    val density = LocalDensity.current
    val statusBarHeight = with(density) {
        WindowInsets.statusBars.getTop(this).toDp()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LibraryBackground)
    ) {
        // Topbar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = -statusBarHeight)
                .background(LibrarySurface)
                .padding(top = statusBarHeight)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 20.dp,
                        end = 20.dp,
                        top = 8.dp,
                        bottom = 12.dp
                    )
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Sua biblioteca",
                    color = LibraryText,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(LibrarySurfaceHigh)
                            .clickable { },
                        contentAlignment = Alignment.Center
                    ) {
                        LibrarySearchIcon()
                    }

                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(LibrarySurfaceHigh)
                            .clickable { },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "+",
                            color = LibraryText,
                            fontSize = 27.sp,
                            fontWeight = FontWeight.Light
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .offset(y = (-12).dp)
        ) {
            // Filtros
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = (-12).dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {

                AnimatedVisibility(
                    visible = selectedFilter != null,
                    enter = fadeIn(
                        animationSpec = tween(durationMillis = 200)
                    ) + expandHorizontally(
                        expandFrom = Alignment.Start,
                        animationSpec = tween(durationMillis = 250)
                    ),
                    exit = fadeOut(
                        animationSpec = tween(durationMillis = 150)
                    ) + shrinkHorizontally(
                        shrinkTowards = Alignment.Start,
                        animationSpec = tween(durationMillis = 200)
                    )
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable { selectedFilter = null },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "×",
                            color = LibraryMuted,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Light
                        )
                    }
                }


                CategoryFilters(
                    categories = LibraryFilters,
                    selectedCategory = selectedFilter.orEmpty(),
                    onCategorySelected = { category ->
                        selectedFilter = if (selectedFilter == category) {
                            null
                        } else {
                            category
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Ordenação e visualização
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            selectedSort = when (selectedSort) {
                                "Recentes" -> "Alfabética"
                                "Alfabética" -> "Adicionados"
                                else -> "Recentes"
                            }
                        }
                        .padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "↕",
                        color = LibraryMuted,
                        fontSize = 16.sp
                    )

                    Spacer(modifier = Modifier.width(7.dp))

                    Text(
                        text = selectedSort,
                        color = LibraryText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Text(
                    text = if (isGridView) "☷" else "▦",
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            isGridView = !isGridView
                        }
                        .padding(7.dp),
                    color = LibraryMuted,
                    fontSize = 20.sp
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Estado vazio
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(LibrarySurfaceHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "♫",
                            color = LibraryMuted,
                            fontSize = 30.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Text(
                        text = "Sua biblioteca está vazia",
                        color = LibraryText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(7.dp))

                    Text(
                        text = "Suas playlists, artistas e álbuns\naparecerão aqui.",
                        color = LibraryMuted,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun LibrarySearchIcon() {
    Canvas(
        modifier = Modifier.size(20.dp)
    ) {
        val strokeWidth = 1.8.dp.toPx()

        drawCircle(
            color = LibraryText,
            radius = size.width * 0.29f,
            center = androidx.compose.ui.geometry.Offset(
                size.width * 0.42f,
                size.height * 0.42f
            ),
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = strokeWidth
            )
        )

        drawLine(
            color = LibraryText,
            start = androidx.compose.ui.geometry.Offset(
                size.width * 0.63f,
                size.height * 0.63f
            ),
            end = androidx.compose.ui.geometry.Offset(
                size.width * 0.88f,
                size.height * 0.88f
            ),
            strokeWidth = strokeWidth,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
    }
}
