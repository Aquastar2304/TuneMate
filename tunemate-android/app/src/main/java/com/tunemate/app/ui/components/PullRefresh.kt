package com.tunemate.app.ui.components

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay

/** How long a pull keeps the indicator spinning at least, so it always gets a refreshing → done change. */
internal const val MIN_PULL_REFRESH_MS = 500L

/**
 * [PullToRefreshBox] that never leaves its indicator stuck (QA retest N4).
 *
 * Material's box animates to the threshold on release, calls [onRefresh], and only hides the
 * indicator when it later sees `isRefreshing` go from true to false. A refresh that fails at once
 * (offline: the API answers OFFLINE without touching the network) flips the flag true and back
 * within one frame, the box never sees the change, and the arrow stays parked over the screen.
 * Here a pull counts as refreshing for at least [MIN_PULL_REFRESH_MS], so the indicator always
 * spins briefly and then hides, whatever the call does.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TunePullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    state: PullToRefreshState = rememberPullToRefreshState(),
    contentAlignment: Alignment = Alignment.TopStart,
    indicator: @Composable BoxScope.(refreshing: Boolean) -> Unit = { refreshing ->
        PullToRefreshDefaults.Indicator(
            modifier = Modifier.align(Alignment.TopCenter),
            isRefreshing = refreshing,
            state = state,
        )
    },
    content: @Composable BoxScope.() -> Unit,
) {
    var pulls by remember { mutableIntStateOf(0) }
    var holding by remember { mutableStateOf(false) }
    val latestRefresh by rememberUpdatedState(onRefresh)
    LaunchedEffect(pulls) {
        if (pulls == 0) return@LaunchedEffect
        delay(MIN_PULL_REFRESH_MS)
        holding = false
    }
    val shown = isRefreshing || holding
    PullToRefreshBox(
        isRefreshing = shown,
        onRefresh = {
            holding = true
            pulls++
            latestRefresh()
        },
        modifier = modifier,
        state = state,
        contentAlignment = contentAlignment,
        indicator = { indicator(shown) },
        content = content,
    )
}
