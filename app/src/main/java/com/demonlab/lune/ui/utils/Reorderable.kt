package com.demonlab.lune.ui.utils

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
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
    var draggedKey by mutableStateOf<Any?>(null)
        private set
    var draggedIndex by mutableStateOf<Int?>(null)
        private set

    var settlingKey by mutableStateOf<Any?>(null)
        private set
    var settlingIndex by mutableStateOf<Int?>(null)
        private set
    private var activeSettleAnim by mutableStateOf<Animatable<Float, AnimationVector1D>?>(null)

    private var initialItemOffset by mutableIntStateOf(0)
    private var totalDraggedDelta by mutableFloatStateOf(0f)
    private var expectedSwapIndex: Int? = null
    private var expectedSwapTimestampMs: Long = 0L
    private val handleBoundsInRoot = mutableMapOf<Any, Rect>()

    private var autoScrollJob: Job? = null
    private var settleJob: Job? = null

    fun registerHandleBounds(key: Any, rect: Rect) {
        handleBoundsInRoot[key] = rect
    }

    fun unregisterHandleBounds(key: Any) {
        handleBoundsInRoot.remove(key)
    }

    fun findHandleKey(
        localPos: Offset,
        rootPoint: Offset,
        listWidthPx: Float,
        fallbackZoneWidthPx: Float,
        padX: Float,
        padY: Float
    ): Any? {
        val localY = localPos.y + listState.layoutInfo.viewportStartOffset
        val canDrag = canDragOverProvider()
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
            localY >= info.offset - padY &&
                localY <= info.offset + info.size + padY &&
                (canDrag == null || canDrag(info.index))
        } ?: return null

        val rect = handleBoundsInRoot[item.key]
        val hitsHandleX = if (rect != null) {
            rootPoint.x >= rect.left - padX && rootPoint.x <= rect.right + padX
        } else {
            localPos.x >= listWidthPx - fallbackZoneWidthPx
        }
        return if (hitsHandleX) item.key else null
    }

    fun isItemDragged(key: Any, index: Int): Boolean =
        (draggedKey != null && draggedKey == key) || (draggedKey == null && draggedIndex == index)

    fun isItemDragged(index: Int): Boolean = draggedIndex == index

    fun isItemDraggedOrSettling(key: Any, index: Int): Boolean =
        isItemDragged(key, index) ||
            (settlingKey != null && settlingKey == key) ||
            (settlingKey == null && settlingIndex == index)

    fun isItemDraggedOrSettling(index: Int): Boolean =
        draggedIndex == index || settlingIndex == index

    fun computeTranslationY(key: Any?, index: Int): Float {
        val draggingThis = when {
            key != null && draggedKey != null -> draggedKey == key
            else -> draggedIndex == index
        }
        if (draggingThis) {
            val layoutInfo = listState.layoutInfo
            val visibleItems = layoutInfo.visibleItemsInfo
            val cur = visibleItems.firstOrNull {
                if (key != null && draggedKey != null) it.key == key else it.index == index
            } ?: return 0f

            val canDrag = canDragOverProvider()
            var minTop = layoutInfo.viewportStartOffset.toFloat()
            val firstDraggable = visibleItems.firstOrNull { canDrag == null || canDrag(it.index) }
            if (firstDraggable != null && firstDraggable.index > 0) {
                val headerAbove = visibleItems.lastOrNull { it.index < firstDraggable.index }
                if (headerAbove != null) {
                    minTop = maxOf(minTop, (headerAbove.offset + headerAbove.size).toFloat())
                }
            }
            var maxTop = (layoutInfo.viewportEndOffset - cur.size).toFloat().coerceAtLeast(minTop)
            if (!listState.canScrollForward) {
                val lastDraggable = visibleItems.lastOrNull { canDrag == null || canDrag(it.index) }
                if (lastDraggable != null) {
                    maxTop = minOf(maxTop, (lastDraggable.offset + lastDraggable.size - cur.size).toFloat()).coerceAtLeast(minTop)
                }
            }
            val desiredTop = (initialItemOffset + totalDraggedDelta).coerceIn(minTop, maxTop)
            return desiredTop - cur.offset
        }

        val settlingThis = when {
            key != null && settlingKey != null -> settlingKey == key
            else -> settlingIndex == index
        }
        return if (settlingThis) activeSettleAnim?.value ?: 0f else 0f
    }

    fun startDragByKey(key: Any) {
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        val canDrag = canDragOverProvider()
        if (canDrag != null && !canDrag(item.index)) return

        settleJob?.cancel()
        activeSettleAnim = null
        settlingKey = null
        settlingIndex = null
        draggedKey = key
        draggedIndex = item.index
        initialItemOffset = item.offset
        totalDraggedDelta = 0f
        expectedSwapIndex = null
        expectedSwapTimestampMs = 0L
        onDragStartProvider()?.invoke()
        startAutoScrollLoop()
    }

    fun onDragStart(offset: Offset) {
        val adjustedY = offset.y.toInt() + listState.layoutInfo.viewportStartOffset
        listState.layoutInfo.visibleItemsInfo
            .firstOrNull { item -> adjustedY in item.offset..(item.offset + item.size) }
            ?.let { item ->
                startDragByKey(item.key)
            }
    }

    fun onDragDelta(dy: Float) {
        if (draggedKey == null && draggedIndex == null) return
        totalDraggedDelta += dy
        checkForSwap()
    }

    fun onDrag(dragAmount: Offset) = onDragDelta(dragAmount.y)

    private fun checkForSwap() {
        val currentKey = draggedKey
        val currentIdx = draggedIndex ?: return
        val visibleItems = listState.layoutInfo.visibleItemsInfo
        val draggedItem = visibleItems.firstOrNull {
            if (currentKey != null) it.key == currentKey else it.index == currentIdx
        } ?: return

        // Wait until Compose applies the previous swap layout before checking again
        val expected = expectedSwapIndex
        if (expected != null) {
            if (draggedItem.index != expected) {
                if (System.currentTimeMillis() - expectedSwapTimestampMs < 180L) return
                expectedSwapIndex = null
            } else {
                expectedSwapIndex = null
            }
        }
        draggedIndex = draggedItem.index

        val canDrag = canDragOverProvider()
        val desiredTop = initialItemOffset + totalDraggedDelta
        val desiredCenter = desiredTop + draggedItem.size / 2f

        val nextItem = visibleItems.firstOrNull { it.index == draggedItem.index + 1 }
        val prevItem = visibleItems.firstOrNull { it.index == draggedItem.index - 1 }

        val targetItem = when {
            nextItem != null &&
                (canDrag == null || canDrag(nextItem.index)) &&
                desiredCenter > nextItem.offset + nextItem.size * 0.5f -> nextItem
            prevItem != null &&
                (canDrag == null || canDrag(prevItem.index)) &&
                desiredCenter < prevItem.offset + prevItem.size * 0.5f -> prevItem
            else -> null
        }

        if (targetItem != null) {
            val from = draggedItem.index
            val to = targetItem.index
            val anchorIndex = listState.firstVisibleItemIndex
            val anchorOffset = listState.firstVisibleItemScrollOffset
            val shouldPreserveAnchor = from == anchorIndex || to == anchorIndex

            expectedSwapIndex = to
            expectedSwapTimestampMs = System.currentTimeMillis()
            draggedIndex = to
            onMoveProvider()(from, to)
            if (shouldPreserveAnchor) {
                listState.requestScrollToItem(anchorIndex, anchorOffset)
            }
            onItemSwapProvider()?.invoke()
        }
    }

    private fun startAutoScrollLoop() {
        autoScrollJob?.cancel()
        autoScrollJob = scope.launch {
            while (isActive && (draggedKey != null || draggedIndex != null)) {
                val layoutInfo = listState.layoutInfo
                val currentKey = draggedKey
                val draggedItem = layoutInfo.visibleItemsInfo.firstOrNull {
                    if (currentKey != null) it.key == currentKey else it.index == draggedIndex
                }
                if (draggedItem != null) {
                    val desiredTop = initialItemOffset + totalDraggedDelta
                    val desiredBottom = desiredTop + draggedItem.size
                    val edgeZone = 140f

                    val scrollDelta = when {
                        desiredBottom > layoutInfo.viewportEndOffset - edgeZone && listState.canScrollForward -> {
                            val ratio = ((desiredBottom - (layoutInfo.viewportEndOffset - edgeZone)) / edgeZone).coerceIn(0f, 1f)
                            (ratio * 18f).coerceAtLeast(3f)
                        }
                        desiredTop < layoutInfo.viewportStartOffset + edgeZone && listState.canScrollBackward -> {
                            val ratio = (((layoutInfo.viewportStartOffset + edgeZone) - desiredTop) / edgeZone).coerceIn(0f, 1f)
                            -(ratio * 18f).coerceAtLeast(3f)
                        }
                        else -> 0f
                    }

                    if (scrollDelta != 0f) {
                        val consumed = listState.scrollBy(scrollDelta)
                        if (consumed != 0f) {
                            checkForSwap()
                        }
                    } else if (expectedSwapIndex != null) {
                        checkForSwap()
                    }
                }
                delay(16L)
            }
        }
    }

    fun onDragEnd() {
        autoScrollJob?.cancel()
        autoScrollJob = null
        if (draggedKey == null && draggedIndex == null) return

        val endKey = draggedKey
        val endIndex = draggedIndex
        val finalTransY = computeTranslationY(endKey, endIndex ?: -1)

        if (abs(finalTransY) > 1f) {
            settleJob?.cancel()
            val anim = Animatable(finalTransY)
            activeSettleAnim = anim
            settlingKey = endKey
            settlingIndex = endIndex
            draggedKey = null
            draggedIndex = null
            expectedSwapIndex = null
            expectedSwapTimestampMs = 0L
            totalDraggedDelta = 0f
            onDragEndProvider()?.invoke()
            settleJob = scope.launch {
                try {
                    anim.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = 0.85f,
                            stiffness = Spring.StiffnessMedium
                        )
                    )
                } finally {
                    if (activeSettleAnim === anim) {
                        activeSettleAnim = null
                        settlingKey = null
                        settlingIndex = null
                    }
                }
            }
        } else {
            draggedKey = null
            draggedIndex = null
            expectedSwapIndex = null
            expectedSwapTimestampMs = 0L
            totalDraggedDelta = 0f
            onDragEndProvider()?.invoke()
        }
    }
}

fun Modifier.reorderableItem(
    state: ReorderableState,
    index: Int
): Modifier = reorderableItem(state = state, itemKey = null, index = index)

fun Modifier.reorderableItem(
    state: ReorderableState,
    itemKey: Any?,
    index: Int
): Modifier = composed {
    val isDragged = if (itemKey != null) state.isItemDragged(itemKey, index) else state.isItemDragged(index)
    val isDraggedOrSettling = if (itemKey != null) state.isItemDraggedOrSettling(itemKey, index) else state.isItemDraggedOrSettling(index)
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
        .zIndex(if (isDraggedOrSettling) 2f else 0f)
        .graphicsLayer {
            translationY = state.computeTranslationY(itemKey, index)
            scaleX = scale
            scaleY = scale
            shadowElevation = shadowPx
        }
}

/**
 * Registers a drag handle's screen-space bounds with [ReorderableState] so the stationary
 * [LazyColumn] host can capture touches on the handle with zero coordinate feedback jitter.
 */
fun Modifier.reorderableHandleBounds(
    state: ReorderableState,
    key: Any
): Modifier = composed {
    DisposableEffect(state, key) {
        onDispose { state.unregisterHandleBounds(key) }
    }
    this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            state.registerHandleBounds(key, coords.boundsInRoot())
        }
    }
}

/**
 * Placed on the stationary [LazyColumn] containing drag handles marked with [reorderableHandleBounds].
 * Consumes handle touches immediately on [PointerEventPass.Initial] so clicks, list scroll,
 * [HorizontalPager], and player collapse gestures never interfere.
 */
fun Modifier.reorderableHandleHost(
    state: ReorderableState
): Modifier = composed {
    var listCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    this
        .onGloballyPositioned { listCoords = it }
        .pointerInput(state) {
            val padX = 8.dp.toPx()
            val padY = 4.dp.toPx()
            val fallbackZoneWidthPx = 56.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = PointerEventPass.Initial
                )
                val coords = listCoords?.takeIf { it.isAttached } ?: return@awaitEachGesture
                val downRoot = coords.localToRoot(down.position)
                val hitKey = state.findHandleKey(
                    localPos = down.position,
                    rootPoint = downRoot,
                    listWidthPx = size.width.toFloat(),
                    fallbackZoneWidthPx = fallbackZoneWidthPx,
                    padX = padX,
                    padY = padY
                ) ?: return@awaitEachGesture

                down.consume()
                state.startDragByKey(hitKey)
                val pointerId = down.id
                var lastY = down.position.y

                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        change.consume()
                        if (!change.pressed) {
                            break
                        }
                        val dy = change.position.y - lastY
                        lastY = change.position.y
                        if (dy != 0f) {
                            state.onDragDelta(dy)
                        }
                    }
                } finally {
                    state.onDragEnd()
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
