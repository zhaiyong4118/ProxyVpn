package com.sam.andy.proxyvpn.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity

/**
 * Consumes leftover upward scroll/fling (`available.y < 0`) after a scrollable child inside
 * Material 3's `ModalBottomSheet` reaches the bottom. This prevents negative post-fling velocity
 * from bubbling into `SheetState.settle()` and triggering the bouncy spring overshoot jitter,
 * while keeping downward pull-to-dismiss (`available.y > 0`) intact.
 */
internal fun createConsumeUpwardSheetOverscrollConnection(): NestedScrollConnection =
    object : NestedScrollConnection {
        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource,
        ): Offset {
            return if (available.y < 0f) Offset(0f, available.y) else Offset.Zero
        }

        override suspend fun onPostFling(
            consumed: Velocity,
            available: Velocity,
        ): Velocity {
            return if (available.y < 0f) Velocity(0f, available.y) else Velocity.Zero
        }
    }

@Composable
internal fun Modifier.consumeUpwardSheetOverscroll(): Modifier {
    val connection = remember { createConsumeUpwardSheetOverscrollConnection() }
    return this.nestedScroll(connection)
}
