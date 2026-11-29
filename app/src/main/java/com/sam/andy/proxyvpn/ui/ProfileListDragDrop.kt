package com.sam.andy.proxyvpn.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.sam.andy.proxyvpn.model.ProxyProfile

internal fun <T> List<T>.moveItem(fromIndex: Int, toIndex: Int): List<T> {
    if (fromIndex == toIndex) return this
    if (fromIndex !in indices || toIndex !in indices) return this
    val mutable = toMutableList()
    val item = mutable.removeAt(fromIndex)
    mutable.add(toIndex, item)
    return mutable
}

@Stable
internal class ProfileDragDropState(
    val lazyListState: LazyListState,
    private val hapticFeedback: HapticFeedback,
    private val onCommitOrder: (List<String>) -> Unit,
) {
    private var sourceItems: List<ProxyProfile> = emptyList()

    var displayItems by mutableStateOf<List<ProxyProfile>>(emptyList())
        private set

    var draggedItemId by mutableStateOf<String?>(null)
        private set

    private var initialItemOffset: Int = 0
    private var dragDistance by mutableFloatStateOf(0f)
    private var lastDragEndMs: Long = 0L

    val isDragging: Boolean
        get() = draggedItemId != null

    fun syncSourceItems(items: List<ProxyProfile>) {
        sourceItems = items
        if (!isDragging) {
            displayItems = items
        }
    }

    fun shouldSuppressClick(): Boolean {
        return isDragging || (System.currentTimeMillis() - lastDragEndMs < 150L)
    }

    fun translationYFor(itemId: String): Float {
        if (draggedItemId != itemId) return 0f
        val currentInfo = lazyListState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.key == itemId }
            ?: return 0f
        return (initialItemOffset + dragDistance) - currentInfo.offset
    }

    fun onDragStart(pointerY: Float): Boolean {
        if (displayItems.size <= 1) return false
        val layoutInfo = lazyListState.layoutInfo
        val contentY = pointerY + layoutInfo.viewportStartOffset
        val hitItem = layoutInfo.visibleItemsInfo.firstOrNull { item ->
            contentY >= item.offset && contentY <= item.offset + item.size
        } ?: return false
        val key = hitItem.key as? String ?: return false
        if (displayItems.none { it.id == key }) return false

        draggedItemId = key
        initialItemOffset = hitItem.offset
        dragDistance = 0f
        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
        return true
    }

    fun onDrag(deltaY: Float) {
        if (draggedItemId == null) return
        dragDistance += deltaY
        checkAndSwapIfNeeded()
    }

    fun onDragEnd() {
        val activeId = draggedItemId ?: return
        val finalIds = displayItems.map { it.id }
        val originalIds = sourceItems.map { it.id }
        draggedItemId = null
        dragDistance = 0f
        lastDragEndMs = System.currentTimeMillis()
        if (finalIds != originalIds && finalIds.contains(activeId)) {
            onCommitOrder(finalIds)
        } else {
            displayItems = sourceItems
        }
    }

    fun onDragCancel() {
        if (draggedItemId == null) return
        draggedItemId = null
        dragDistance = 0f
        lastDragEndMs = System.currentTimeMillis()
        displayItems = sourceItems
    }

    fun checkAndSwapIfNeeded() {
        val activeId = draggedItemId ?: return
        val layoutInfo = lazyListState.layoutInfo
        val currentInfo = layoutInfo.visibleItemsInfo
            .firstOrNull { it.key == activeId }
            ?: return
        val fromIndex = displayItems.indexOfFirst { it.id == activeId }
        if (fromIndex < 0) return

        val draggedTop = initialItemOffset + dragDistance
        val draggedBottom = draggedTop + currentInfo.size

        // Check downward swap against next item
        if (fromIndex + 1 < displayItems.size) {
            val nextId = displayItems[fromIndex + 1].id
            val nextInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.key == nextId }
            if (nextInfo != null && draggedBottom > nextInfo.offset + nextInfo.size / 2f) {
                performSwap(fromIndex, fromIndex + 1)
                return
            }
        }

        // Check upward swap against previous item
        if (fromIndex - 1 >= 0) {
            val prevId = displayItems[fromIndex - 1].id
            val prevInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.key == prevId }
            if (prevInfo != null && draggedTop < prevInfo.offset + prevInfo.size / 2f) {
                performSwap(fromIndex, fromIndex - 1)
            }
        }
    }

    private fun performSwap(fromIndex: Int, toIndex: Int) {
        val anchorIndex = lazyListState.firstVisibleItemIndex
        val anchorOffset = lazyListState.firstVisibleItemScrollOffset
        displayItems = displayItems.moveItem(fromIndex, toIndex)
        if (fromIndex == anchorIndex || toIndex == anchorIndex) {
            lazyListState.requestScrollToItem(anchorIndex, anchorOffset)
        }
    }

    fun computeAutoScrollStep(thresholdPx: Float, maxSpeedPx: Float): Float {
        val activeId = draggedItemId ?: return 0f
        val layoutInfo = lazyListState.layoutInfo
        val currentInfo = layoutInfo.visibleItemsInfo
            .firstOrNull { it.key == activeId }
            ?: return 0f
        val draggedTop = initialItemOffset + dragDistance
        val draggedBottom = draggedTop + currentInfo.size
        val viewportTop = layoutInfo.viewportStartOffset.toFloat()
        val viewportBottom = layoutInfo.viewportEndOffset.toFloat()

        return when {
            draggedBottom > viewportBottom - thresholdPx && lazyListState.canScrollForward -> {
                val ratio = ((draggedBottom - (viewportBottom - thresholdPx)) / thresholdPx)
                    .coerceIn(0f, 1f)
                ratio * maxSpeedPx
            }

            draggedTop < viewportTop + thresholdPx && lazyListState.canScrollBackward -> {
                val ratio = (((viewportTop + thresholdPx) - draggedTop) / thresholdPx)
                    .coerceIn(0f, 1f)
                -ratio * maxSpeedPx
            }

            else -> 0f
        }
    }
}

@Composable
internal fun rememberProfileDragDropState(
    lazyListState: LazyListState,
    items: List<ProxyProfile>,
    onCommitOrder: (List<String>) -> Unit,
): ProfileDragDropState {
    val haptic = LocalHapticFeedback.current
    val currentCommitOrder by rememberUpdatedState(onCommitOrder)
    val state = remember(lazyListState, haptic) {
        ProfileDragDropState(
            lazyListState = lazyListState,
            hapticFeedback = haptic,
            onCommitOrder = { currentCommitOrder(it) },
        )
    }
    state.syncSourceItems(items)

    val density = LocalDensity.current
    val edgeThresholdPx = with(density) { 56.dp.toPx() }
    val maxScrollStepPx = with(density) { 14.dp.toPx() }

    LaunchedEffect(state.draggedItemId) {
        while (state.draggedItemId != null) {
            withFrameMillis { }
            val step = state.computeAutoScrollStep(edgeThresholdPx, maxScrollStepPx)
            if (step != 0f) {
                state.lazyListState.scrollBy(step)
                state.checkAndSwapIfNeeded()
            }
        }
    }

    return state
}

internal fun Modifier.profileListDragToReorder(
    dragDropState: ProfileDragDropState,
): Modifier = pointerInput(dragDropState) {
    detectDragGesturesAfterLongPress(
        onDragStart = { offset ->
            dragDropState.onDragStart(offset.y)
        },
        onDrag = { change, dragAmount ->
            if (dragDropState.isDragging) {
                change.consume()
                dragDropState.onDrag(dragAmount.y)
            }
        },
        onDragEnd = {
            dragDropState.onDragEnd()
        },
        onDragCancel = {
            dragDropState.onDragCancel()
        },
    )
}
