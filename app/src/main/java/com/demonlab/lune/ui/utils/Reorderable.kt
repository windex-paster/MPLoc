package com.demonlab.lune.ui.utils

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun rememberReorderableState(
    listState: LazyListState,
    canDragOver: ((Int) -> Boolean)? = null,
    onDragEnd: (() -> Unit)? = null,
    onDragStart: (() -> Unit)? = null,
    onItemSwap: (() -> Unit)? = null,
    onMove: (Int, Int) -> Unit
): ReorderableState {
    val scope = rememberCoroutineScope()
    val currentOnMove by rememberUpdatedState(onMove)
    val currentCanDragOver by rememberUpdatedState(canDragOver)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnItemSwap by rememberUpdatedState(onItemSwap)

    return remember(listState) {
        ReorderableState(
            listState = listState,
            scope = scope,
            onMoveProvider = { currentOnMove },
            canDragOverProvider = { currentCanDragOver },
            onDragEndProvider = { currentOnDragEnd },
            onDragStartProvider = { currentOnDragStart },
            onItemSwapProvider = { currentOnItemSwap }
        )
    }
}

class ReorderableState(
    val listState: LazyListState,
    private val scope: CoroutineScope,
    private val onMoveProvider: () -> ((Int, Int) -> Unit),
    private val canDragOverProvider: () -> (((Int) -> Boolean)?),
    private val onDragEndProvider: () -> ((() -> Unit)?),
    private val onDragStartProvider: () -> ((() -> Unit)?),
    private val onItemSwapProvider: () -> ((() -> Unit)?)
) {
    var draggedIndex by mutableStateOf<Int?>(null)
        private set
    var dragOffset by mutableFloatStateOf(0f)
        private set

    var settlingIndex by mutableStateOf<Int?>(null)
        private set
    val settlingOffset = Animatable(0f)

    private var autoScrollJob: Job? = null
    private var settleJob: Job? = null

    fun isItemDragged(index: Int): Boolean = draggedIndex == index

    fun isItemDraggedOrSettling(index: Int): Boolean =
        draggedIndex == index || settlingIndex == index

    fun startDragAt(index: Int) {
        val canDrag = canDragOverProvider()
        if (canDrag != null && !canDrag(index)) return
        settleJob?.cancel()
        settlingIndex = null
        draggedIndex = index
        dragOffset = 0f
        onDragStartProvider()?.invoke()
        startAutoScrollLoop()
    }

    fun onDragStart(offset: Offset) {
        val adjustedY = offset.y.toInt() + listState.layoutInfo.viewportStartOffset
        listState.layoutInfo.visibleItemsInfo
            .firstOrNull { item -> adjustedY in item.offset..(item.offset + item.size) }
            ?.let { item ->
                startDragAt(item.index)
            }
    }

    fun onDrag(dragAmount: Offset) {
        if (draggedIndex == null) return
        dragOffset += dragAmount.y
        checkForSwap()
    }

    private fun checkForSwap() {
        val index = draggedIndex ?: return
        val visibleItems = listState.layoutInfo.visibleItemsInfo
        val draggedItem = visibleItems.firstOrNull { it.index == index } ?: return
        val canDrag = canDragOverProvider()

        val draggedTop = draggedItem.offset + dragOffset
        val draggedBottom = draggedTop + draggedItem.size

        val targetItem = when {
            dragOffset > 0f -> visibleItems
                .filter { it.index > index && (canDrag == null || canDrag(it.index)) }
                .firstOrNull { item -> draggedBottom > item.offset + item.size * 0.55f }
            dragOffset < 0f -> visibleItems
                .filter { it.index < index && (canDrag == null || canDrag(it.index)) }
                .lastOrNull { item -> draggedTop < item.offset + item.size * 0.45f }
            else -> null
        }

        if (targetItem != null) {
            val anchorIndex = listState.firstVisibleItemIndex
            val anchorOffset = listState.firstVisibleItemScrollOffset
            val shouldPreserveAnchor = index == anchorIndex || targetItem.index == anchorIndex

            onMoveProvider()(index, targetItem.index)
            draggedIndex = targetItem.index
            dragOffset -= (targetItem.offset - draggedItem.offset)

            if (shouldPreserveAnchor) {
                listState.requestScrollToItem(anchorIndex, anchorOffset)
            }
            onItemSwapProvider()?.invoke()
        }
    }

    private fun startAutoScrollLoop() {
        autoScrollJob?.cancel()
        autoScrollJob = scope.launch {
            while (isActive && draggedIndex != null) {
                val index = draggedIndex ?: break
                val layoutInfo = listState.layoutInfo
                val draggedItem = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                if (draggedItem != null) {
                    val itemTop = draggedItem.offset + dragOffset
                    val itemBottom = itemTop + draggedItem.size
                    val edgeZone = 140f

                    val scrollDelta = when {
                        itemBottom > layoutInfo.viewportEndOffset - edgeZone && listState.canScrollForward -> {
                            val ratio = ((itemBottom - (layoutInfo.viewportEndOffset - edgeZone)) / edgeZone).coerceIn(0f, 1f)
                            (ratio * 18f).coerceAtLeast(3f)
                        }
                        itemTop < layoutInfo.viewportStartOffset + edgeZone && listState.canScrollBackward -> {
                            val ratio = (((layoutInfo.viewportStartOffset + edgeZone) - itemTop) / edgeZone).coerceIn(0f, 1f)
                            -(ratio * 18f).coerceAtLeast(3f)
                        }
                        else -> 0f
                    }

                    if (scrollDelta != 0f) {
                        val consumed = listState.scrollBy(scrollDelta)
                        if (consumed != 0f) {
                            dragOffset += consumed
                            checkForSwap()
                        }
                    }
                }
                delay(16L)
            }
        }
    }

    fun onDragEnd() {
        autoScrollJob?.cancel()
        autoScrollJob = null
        val finishedIndex = draggedIndex ?: return
        val remainingOffset = dragOffset
        draggedIndex = null
        dragOffset = 0f
        onDragEndProvider()?.invoke()

        if (abs(remainingOffset) > 1f) {
            settleJob?.cancel()
            settlingIndex = finishedIndex
            settleJob = scope.launch {
                try {
                    settlingOffset.snapTo(remainingOffset)
                    settlingOffset.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMedium
                        )
                    )
                } finally {
                    if (settlingIndex == finishedIndex) {
                        settlingIndex = null
                    }
                }
            }
        }
    }
}

fun Modifier.reorderableItem(
    state: ReorderableState,
    index: Int
): Modifier = composed {
    val isDragged = state.draggedIndex == index
    val isSettling = state.settlingIndex == index
    val scale by animateFloatAsState(
        targetValue = if (isDragged) 1.03f else 1f,
        animationSpec = spring(
            dampingRatio = 0.82f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "reorderScale"
    )
    val shadowPx by animateFloatAsState(
        targetValue = if (isDragged) with(LocalDensity.current) { 10.dp.toPx() } else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "reorderShadow"
    )

    this
        .zIndex(if (isDragged || isSettling) 2f else 0f)
        .graphicsLayer {
            translationY = when {
                isDragged -> state.dragOffset
                isSettling -> state.settlingOffset.value
                else -> 0f
            }
            scaleX = scale
            scaleY = scale
            shadowElevation = shadowPx
        }
}

/**
 * Attaches immediate vertical drag-to-reorder directly to a drag handle (such as the 4-bar icon),
 * tracking finger motion in root coordinates so swaps and placement animations never cause jitter.
 */
fun Modifier.reorderableDragHandle(
    state: ReorderableState,
    index: Int
): Modifier = composed {
    val currentIndex by rememberUpdatedState(index)
    var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    this
        .onGloballyPositioned { handleCoords = it }
        .pointerInput(state) {
            awaitEachGesture {
                val down = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = PointerEventPass.Initial
                )
                val pointerId = down.id
                val startRootY = handleCoords?.takeIf { it.isAttached }?.localToRoot(down.position)?.y
                    ?: down.position.y
                val startRootX = handleCoords?.takeIf { it.isAttached }?.localToRoot(down.position)?.x
                    ?: down.position.x
                var lastRootY = startRootY
                var dragStarted = false
                val startThreshold = viewConfiguration.touchSlop * 0.35f

                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) {
                            if (dragStarted) {
                                change.consume()
                            }
                            break
                        }

                        val rootPos = handleCoords?.takeIf { it.isAttached }?.localToRoot(change.position)
                            ?: change.position
                        val curRootY = rootPos.y
                        val curRootX = rootPos.x

                        if (!dragStarted) {
                            val totalDy = curRootY - startRootY
                            val totalDx = curRootX - startRootX
                            if (abs(totalDy) >= startThreshold && abs(totalDy) >= abs(totalDx) * 0.75f) {
                                dragStarted = true
                                change.consume()
                                state.startDragAt(currentIndex)
                                state.onDrag(Offset(0f, totalDy))
                                lastRootY = curRootY
                            } else if (abs(totalDx) > startThreshold * 2.5f && abs(totalDx) > abs(totalDy) * 1.4f) {
                                // Clearly horizontal swipe (e.g. switch pager tab)
                                break
                            }
                        } else {
                            change.consume()
                            val dy = curRootY - lastRootY
                            lastRootY = curRootY
                            if (dy != 0f) {
                                state.onDrag(Offset(0f, dy))
                            }
                        }
                    }
                } finally {
                    if (dragStarted) {
                        state.onDragEnd()
                    }
                }
            }
        }
}

fun Modifier.reorderable(
    state: ReorderableState
): Modifier = this.then(
    Modifier.pointerInput(state) {
        detectDragGesturesAfterLongPress(
            onDragStart = { offset -> state.onDragStart(offset) },
            onDrag = { change, dragAmount ->
                change.consume()
                state.onDrag(dragAmount)
            },
            onDragEnd = { state.onDragEnd() },
            onDragCancel = { state.onDragEnd() }
        )
    }
)
