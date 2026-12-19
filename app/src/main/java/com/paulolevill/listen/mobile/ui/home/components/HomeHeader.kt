
package com.paulolevill.listen.mobile.ui.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.Canvas

@Composable
fun HomeHeader(
    onSearchClick: () -> Unit = {},
    onNotificationsClick: () -> Unit = {},
    onHistoryClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(Color(0xFFE4E4E7), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "L",
                color = Color(0xFF18181B),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Text(
            text = "Listen",
            modifier = Modifier
                .weight(1f)
                .padding(start = 10.dp),
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )

        HeaderAction(
            onClick = onSearchClick,
            icon = HeaderIcon.Search
        )

        HeaderAction(
            onClick = onNotificationsClick,
            icon = HeaderIcon.Notifications
        )

        HeaderAction(
            onClick = onHistoryClick,
            icon = HeaderIcon.History
        )
    }
}

@Composable
private fun HeaderAction(
    onClick: () -> Unit,
    icon: HeaderIcon
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(40.dp)
    ) {
        Canvas(
            modifier = Modifier.size(22.dp)
        ) {
            val stroke = Stroke(width = 1.7.dp.toPx())

            when (icon) {
                HeaderIcon.Search -> {
                    drawCircle(
                        color = Color(0xFFA1A1AA),
                        radius = size.width * 0.30f,
                        center = androidx.compose.ui.geometry.Offset(
                            size.width * 0.42f,
                            size.height * 0.42f
                        ),
                        style = stroke
                    )

                    drawLine(
                        color = Color(0xFFA1A1AA),
                        start = androidx.compose.ui.geometry.Offset(
                            size.width * 0.64f,
                            size.height * 0.64f
                        ),
                        end = androidx.compose.ui.geometry.Offset(
                            size.width * 0.88f,
                            size.height * 0.88f
                        ),
                        strokeWidth = stroke.width
                    )
                }

                HeaderIcon.Notifications -> {
                    val path = Path().apply {
                        moveTo(size.width * 0.5f, size.height * 0.12f)
                        cubicTo(
                            size.width * 0.28f, size.height * 0.12f,
                            size.width * 0.24f, size.height * 0.35f,
                            size.width * 0.24f, size.height * 0.55f
                        )
                        lineTo(size.width * 0.16f, size.height * 0.78f)
                        lineTo(size.width * 0.84f, size.height * 0.78f)
                        lineTo(size.width * 0.76f, size.height * 0.55f)
                        cubicTo(
                            size.width * 0.76f, size.height * 0.35f,
                            size.width * 0.72f, size.height * 0.12f,
                            size.width * 0.5f, size.height * 0.12f
                        )
                        close()
                    }

                    drawPath(
                        path = path,
                        color = Color(0xFFA1A1AA),
                        style = stroke
                    )

                    drawArc(
                        color = Color(0xFFA1A1AA),
                        startAngle = 0f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = androidx.compose.ui.geometry.Offset(
                            size.width * 0.38f,
                            size.height * 0.72f
                        ),
                        size = androidx.compose.ui.geometry.Size(
                            size.width * 0.24f,
                            size.height * 0.20f
                        ),
                        style = stroke
                    )
                }

                HeaderIcon.History -> {
                    drawArc(
                        color = Color(0xFFA1A1AA),
                        startAngle = -45f,
                        sweepAngle = 300f,
                        useCenter = false,
                        topLeft = androidx.compose.ui.geometry.Offset(
                            size.width * 0.14f,
                            size.height * 0.14f
                        ),
                        size = androidx.compose.ui.geometry.Size(
                            size.width * 0.72f,
                            size.height * 0.72f
                        ),
                        style = stroke
                    )

                    drawLine(
                        color = Color(0xFFA1A1AA),
                        start = androidx.compose.ui.geometry.Offset(
                            size.width * 0.5f,
                            size.height * 0.28f
                        ),
                        end = androidx.compose.ui.geometry.Offset(
                            size.width * 0.5f,
                            size.height * 0.5f
                        ),
                        strokeWidth = stroke.width
                    )

                    drawLine(
                        color = Color(0xFFA1A1AA),
                        start = androidx.compose.ui.geometry.Offset(
                            size.width * 0.5f,
                            size.height * 0.5f
                        ),
                        end = androidx.compose.ui.geometry.Offset(
                            size.width * 0.68f,
                            size.height * 0.61f
                        ),
                        strokeWidth = stroke.width
                    )
                }
            }
        }
    }
}

private enum class HeaderIcon {
    Search,
    Notifications,
    History
}
