package com.paulolevill.listen.mobile.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.paulolevill.listen.mobile.playback.PlaybackQueueItem
import com.paulolevill.listen.mobile.ui.components.rememberSizedImageRequest
import com.paulolevill.listen.mobile.ui.components.stableUniqueKeys
import kotlinx.coroutines.launch

private val QueueSheetBackground = Color(0xFF17171A)
private val QueueCurrentCardBackground = Color(0xFF232327)
private val QueueDraggedCardBackground = Color(0xFF2C2C32)
private val QueueArtworkBackground = Color(0xFF2A2A2F)
private val QueueMutedText = Color(0xFFA1A1AA)
private val QueueHandleColor = Color.White.copy(alpha = 0.28f)

internal data class QueueDisplayItem(
    val key: String,
    val queueIndex: Int,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val isCurrent: Boolean
)

internal fun buildQueueDisplayItemsFromGlobal(
    items: List<PlaybackQueueItem>,
    activeIndex: Int
): List<QueueDisplayItem> {
    if (items.isEmpty()) return emptyList()
    val keys = items.stableUniqueKeys { "queue:${it.itemId}" }
    return items.mapIndexed { index, item ->
        QueueDisplayItem(
            key = keys[index],
            queueIndex = index,
            title = item.title.orEmpty().ifBlank { "Faixa sem título" },
            artist = item.artist.orEmpty(),
            artworkUrl = item.artworkUri?.trim()?.takeIf { it.isNotEmpty() },
            isCurrent = index == activeIndex
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QueueBottomSheet(
    items: List<QueueDisplayItem>,
    isPlaying: Boolean,
    onSelectIndex: (Int) -> Unit,
    onMoveItem: ((Int, Int) -> Unit)? = null,
    onTogglePlayPause: () -> Unit,
    onDismiss: () -> Unit,
    isShuffleEnabled: Boolean = false,
    showShuffleIndicator: Boolean = false
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val rowStepPx = remember(density) { with(density) { 66.dp.toPx() } }
    val autoScrollEdgePx = remember(density) { with(density) { 72.dp.toPx() } }

    val currentItem = remember(items) { items.firstOrNull { it.isCurrent } }
    val upcomingItems = remember(items, currentItem) {
        if (currentItem == null) {
            items
        } else {
            items.filter { it.queueIndex > currentItem.queueIndex }
        }
    }
    val latestUpcoming = rememberUpdatedState(upcomingItems)
    val latestOnMove = rememberUpdatedState(onMoveItem)

    var draggedKey by remember { mutableStateOf<String?>(null) }
    var dragDeltaY by remember { mutableFloatStateOf(0f) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = QueueSheetBackground,
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 6.dp)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(QueueHandleColor)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 260.dp)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Fila",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp
                )
                if (showShuffleIndicator) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (isShuffleEnabled) Color.White.copy(alpha = 0.16f)
                                else Color.White.copy(alpha = 0.06f)
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = if (isShuffleEnabled) {
                                "Ordem aleatória ativada"
                            } else {
                                "Ordem sequencial"
                            },
                            tint = if (isShuffleEnabled) Color.White else QueueMutedText,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (isShuffleEnabled) "Aleatório" else "Sequencial",
                            color = if (isShuffleEnabled) Color.White else QueueMutedText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = if (currentItem != null) {
                    "Tocando ${currentItem.title}"
                } else {
                    "Nenhuma música tocando"
                },
                color = QueueMutedText,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(14.dp))

            if (items.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "A fila está vazia",
                        color = QueueMutedText,
                        fontSize = 14.sp
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (currentItem != null) {
                        item(key = "queue_current:${currentItem.key}") {
                            QueueCurrentTrackCard(
                                item = currentItem,
                                isPlaying = isPlaying,
                                onSelect = { onSelectIndex(currentItem.queueIndex) },
                                onTogglePlayPause = onTogglePlayPause
                            )
                        }
                    }

                    if (upcomingItems.isNotEmpty()) {
                        item(key = "queue_upcoming_header") {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Próximas",
                                color = QueueMutedText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                            )
                        }

                        itemsIndexed(
                            items = upcomingItems,
                            key = { _, item -> item.key }
                        ) { _, item ->
                            val isDragged = draggedKey == item.key
                            val dragModifier = if (onMoveItem != null) {
                                Modifier.pointerInput(item.key) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            draggedKey = item.key
                                            dragDeltaY = 0f
                                        },
                                        onDragEnd = {
                                            draggedKey = null
                                            dragDeltaY = 0f
                                        },
                                        onDragCancel = {
                                            draggedKey = null
                                            dragDeltaY = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            val moveCallback = latestOnMove.value ?: return@detectDragGesturesAfterLongPress
                                            val list = latestUpcoming.value
                                            val activeIdx = list.indexOfFirst { it.key == item.key }
                                            if (activeIdx < 0) return@detectDragGesturesAfterLongPress

                                            dragDeltaY += dragAmount.y
                                            if (dragDeltaY >= rowStepPx && activeIdx < list.lastIndex) {
                                                val target = list[activeIdx + 1]
                                                moveCallback(list[activeIdx].queueIndex, target.queueIndex)
                                                dragDeltaY -= rowStepPx
                                            } else if (dragDeltaY <= -rowStepPx && activeIdx > 0) {
                                                val target = list[activeIdx - 1]
                                                moveCallback(list[activeIdx].queueIndex, target.queueIndex)
                                                dragDeltaY += rowStepPx
                                            }

                                            // Auto-scroll when dragging near viewport edges.
                                            val layoutInfo = listState.layoutInfo
                                            val itemInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.key == item.key }
                                            if (itemInfo != null) {
                                                val topEdge = itemInfo.offset + dragDeltaY
                                                val bottomEdge = topEdge + itemInfo.size
                                                when {
                                                    bottomEdge > layoutInfo.viewportEndOffset - autoScrollEdgePx ->
                                                        scope.launch { listState.scrollBy(18f) }
                                                    topEdge < layoutInfo.viewportStartOffset + autoScrollEdgePx ->
                                                        scope.launch { listState.scrollBy(-18f) }
                                                }
                                            }
                                        }
                                    )
                                }
                            } else {
                                Modifier
                            }

                            QueueUpcomingTrackRow(
                                item = item,
                                isDragged = isDragged,
                                dragOffsetY = if (isDragged) dragDeltaY else 0f,
                                showDragHandle = onMoveItem != null,
                                onClick = { onSelectIndex(item.queueIndex) },
                                modifier = dragModifier
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueCurrentTrackCard(
    item: QueueDisplayItem,
    isPlaying: Boolean,
    onSelect: () -> Unit,
    onTogglePlayPause: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(QueueCurrentCardBackground)
            .clickable(onClick = onSelect)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        QueueTrackArtwork(
            url = item.artworkUrl,
            title = item.title,
            sizeDp = 48
        )

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (isPlaying) Color.White else QueueMutedText)
                )
                Text(
                    text = item.title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (item.artist.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = item.artist,
                    color = QueueMutedText,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color.White)
                .clickable(onClick = onTogglePlayPause),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isPlaying) "Pausar" else "Reproduzir",
                tint = Color(0xFF111113),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun QueueUpcomingTrackRow(
    item: QueueDisplayItem,
    isDragged: Boolean,
    dragOffsetY: Float,
    showDragHandle: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (isDragged) 1f else 0f)
            .graphicsLayer {
                translationY = dragOffsetY
                shadowElevation = if (isDragged) 12f else 0f
            }
            .clip(RoundedCornerShape(10.dp))
            .background(if (isDragged) QueueDraggedCardBackground else Color.Transparent)
            .clickable(enabled = !isDragged, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        QueueTrackArtwork(
            url = item.artworkUrl,
            title = item.title,
            sizeDp = 46
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.artist.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = item.artist,
                    color = QueueMutedText,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (showDragHandle) {
            Icon(
                imageVector = Icons.Default.DragHandle,
                contentDescription = "Arrastar para reordenar",
                tint = if (isDragged) Color.White else QueueMutedText.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun QueueTrackArtwork(
    url: String?,
    title: String,
    sizeDp: Int
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(QueueArtworkBackground),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.MusicNote,
            contentDescription = null,
            tint = QueueMutedText,
            modifier = Modifier.size((sizeDp * 0.42f).dp)
        )
        if (url != null) {
            AsyncImage(
                model = rememberSizedImageRequest(url, sizeDp.dp),
                contentDescription = "Capa de $title",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}
