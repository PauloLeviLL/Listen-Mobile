
package com.paulolevill.listen.mobile.ui.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class BottomNavigationItemUi(
    val id: String,
    val label: String,
    val icon: Painter
)

@Composable
fun BottomNavigationBar(
    items: List<BottomNavigationItemUi>,
    selectedItemId: String,
    onItemSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF09090B))
            .padding(
                horizontal = 8.dp,
                vertical = 10.dp
            ),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { item ->
            val isSelected = item.id == selectedItemId

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        onItemSelected(item.id)
                    }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    painter = item.icon,
                    contentDescription = item.label,
                    modifier = Modifier.size(22.dp),
                    tint = if (isSelected) {
                        Color.White
                    } else {
                        Color(0xFFA1A1AA)
                    }
                )

                Text(
                    text = item.label,
                    color = if (isSelected) {
                        Color.White
                    } else {
                        Color(0xFFA1A1AA)
                    },
                    fontSize = 10.sp,
                    fontWeight = if (isSelected) {
                        FontWeight.SemiBold
                    } else {
                        FontWeight.Normal
                    },
                    maxLines = 1
                )
            }
        }
    }
}