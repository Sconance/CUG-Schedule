package com.sconance.cugschedule.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.PagerDefaults
import kotlin.math.abs
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop

/** One settled week is committed for each gesture; adjacent pages are prepared before dragging. */
@Composable
internal fun WeekPager(
    count: Int, selected: Int, change: (Int) -> Unit,
    modifier: Modifier = Modifier, page: @Composable (Int) -> Unit
) {
    if (count <= 0) return
    val index = selected.coerceIn(0, count - 1)
    val pager = rememberPagerState(initialPage = index) { count }
    val latestIndex by rememberUpdatedState(index)
    val latestChange by rememberUpdatedState(change)
    LaunchedEffect(index, count) {
        if (pager.settledPage != index || pager.currentPage != index) {
            pager.animateScrollToPage(index, animationSpec = tween(280))
        }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { settled ->
            if (settled != latestIndex) latestChange(settled)
        }
    }
    HorizontalPager(state = pager, modifier = modifier, beyondViewportPageCount = 1,
        flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = tween(220)),
        key = { it }) { i ->
        // Read the drag offset in the layer, so the grid is not recomposed on every frame.
        Box(Modifier.fillMaxSize().graphicsLayer {
            val distance = abs(pager.getOffsetDistanceInPages(i)).coerceAtMost(1f)
            alpha = 1f - .16f * distance
            scaleX = 1f - .018f * distance
            scaleY = scaleX
        }) { page(i) }
    }
}

/** A small entrance transition, without delaying composition or intercepting interaction. */
@Composable
internal fun PageMotion(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(if (visible) 1f else 0f, tween(210, easing = androidx.compose.animation.core.LinearOutSlowInEasing), label = "page-enter")
    val distance = with(LocalDensity.current) { 8.dp.toPx() }
    LaunchedEffect(Unit) { visible = true }
    Box(modifier.graphicsLayer {
        alpha = .84f + .16f * progress
        translationY = distance * (1f - progress)
    }) { content() }
}
