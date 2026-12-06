package com.tunemate.app.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable

/**
 * A LazyListState whose scroll position survives process death on lists that load
 * asynchronously (QA nav D2). The stock state restores its saved index straight away, while the
 * list still shows a few skeleton rows, so the index is clamped and the real rows open near the
 * top. Here the saved position is kept aside and applied once [ready] (the first page is in);
 * when it lies beyond the loaded rows of a paged list ([canLoadMore]), the list is moved to its
 * end so the next page loads, and the position is applied when it arrives.
 */
@Composable
fun rememberRestoringLazyListState(ready: Boolean, itemCount: Int, canLoadMore: Boolean): LazyListState {
    val state = rememberLazyListState()
    val pending: MutableState<IntArray?> = rememberSaveable(
        saver = Saver(
            save = { intArrayOf(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset) },
            restore = { mutableStateOf(it) },
        ),
    ) { mutableStateOf(null) }
    LaunchedEffect(ready, itemCount, canLoadMore) {
        val target = pending.value ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        when (restoreStep(target[0], itemCount, canLoadMore)) {
            RestoreStep.Apply -> {
                pending.value = null
                if (target[0] > 0 || target[1] > 0) state.scrollToItem(target[0], target[1])
            }
            RestoreStep.LoadMore -> state.scrollToItem((itemCount - 1).coerceAtLeast(0))
        }
    }
    return state
}

internal enum class RestoreStep { Apply, LoadMore }

/** Apply the saved [index] now, or first load more rows (it lies beyond the [itemCount] loaded). */
internal fun restoreStep(index: Int, itemCount: Int, canLoadMore: Boolean): RestoreStep =
    if (index < itemCount || !canLoadMore) RestoreStep.Apply else RestoreStep.LoadMore
