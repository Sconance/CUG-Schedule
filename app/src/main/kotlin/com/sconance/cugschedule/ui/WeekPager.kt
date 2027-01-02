package com.sconance.cugschedule.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.flow.drop
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.launch

/** One settled week is committed for each gesture; let Pager prefetch in the drag direction. */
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
            if (kotlin.math.abs(pager.currentPage - index) > 2) pager.scrollToPage(index)
            else pager.animateScrollToPage(index, animationSpec = tween(240))
        }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { settled ->
            if (settled != latestIndex) latestChange(settled)
        }
    }
    HorizontalPager(state = pager, modifier = modifier.preferredFrameRate(FrameRateCategory.High),
        beyondViewportPageCount = 0,
        flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = tween(220)),
        key = { it }) { i ->
        Box(Modifier.fillMaxSize().graphicsLayer {
            clip = true
        }) { page(i) }
    }
}


internal val slideSpec = tween<Float>(260, easing = androidx.compose.animation.core.CubicBezierEasing(.2f, 0f, 0f, 1f))

internal class PageFrame(val content: GraphicsLayer, val background: GraphicsLayer) {
    var hasBackground = false
    var ready = false
    fun clear() {
        if (ready) content.record(androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr, IntSize(1, 1)) {}
        if (hasBackground) background.record(androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr, IntSize(1, 1)) {}
        ready = false
        hasBackground = false
    }
}

internal class NavigationMotion(
    private val first: PageFrame,
    private val second: PageFrame,
    private val scope: kotlinx.coroutines.CoroutineScope
) {
    var current by mutableStateOf(first)
        private set
    var previous by mutableStateOf<PageFrame?>(null)
        private set
    val covers = mutableStateListOf<() -> Float>()
    var backwards = false
    private var depth: Int? = null
    private var job: kotlinx.coroutines.Job? = null
    var progress = Animatable(1f)


    fun show(next: Int) {
        val old = depth
        depth = next
        if (old == null || !current.ready) return
        job?.cancel()
        previous?.clear()
        previous = current
        current = if (current === first) second else first
        backwards = next < old
        val value = Animatable(0f)
        progress = value
        job = scope.launch {
            value.animateTo(1f, slideSpec)
            previous?.clear()
            previous = null
        }
    }
}

internal val LocalNavigation = staticCompositionLocalOf<NavigationMotion?> { null }
internal val LocalReturningForm = staticCompositionLocalOf { false }

// Keep only display lists during navigation. The outgoing screen can stop its effects immediately.
@Composable
internal fun NavigationHost(content: @Composable () -> Unit) {
    val a = rememberGraphicsLayer()
    val b = rememberGraphicsLayer()
    val c = rememberGraphicsLayer()
    val d = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val nav = remember(a,b,c,d) { NavigationMotion(PageFrame(a,b), PageFrame(c,d), scope) }
    CompositionLocalProvider(LocalNavigation provides nav) {
        Box(Modifier.fillMaxSize().mountains().drawWithContent {
            val frame = nav.current
            frame.content.record { this@drawWithContent.drawContent() }
            frame.ready = true
            val old = nav.previous
            if (old == null || old.content.size != frame.content.size) {
                if (frame.hasBackground) drawLayer(frame.background)
                val cover = nav.covers.firstOrNull()?.invoke() ?: 0f
                translate(-size.width * .16f * cover) { drawLayer(frame.content) }
            } else {
                val p = nav.progress.value
                val front = if (nav.backwards) old else frame
                val behind = if (nav.backwards) frame else old
                val fraction = if (nav.backwards) p else 1f - p
                val edge = size.width * fraction
                clipRect(right = edge) {
                    if (behind.hasBackground) drawLayer(behind.background)
                    translate(-size.width * .18f * (1f - fraction)) { drawLayer(behind.content) }
                }
                clipRect(left = edge) {
                    if (front.hasBackground) drawLayer(front.background)
                    translate(edge) { drawLayer(front.content) }
                }
            }
        }) { content() }
    }
}

@Composable
internal fun Modifier.stationaryWallpaper(): Modifier {
    val nav = LocalNavigation.current ?: return this
    return drawWithContent {
        val frame = nav.current
        frame.background.record { this@drawWithContent.drawContent() }
        frame.hasBackground = true
    }
}

@Composable
internal fun Modifier.slidePage(depth: Int): Modifier {
    val history = LocalNavigation.current
    DisposableEffect(history, depth) {
        history?.show(depth)
        onDispose {}
    }
    return this
}

// Reveal a stationary opaque surface while only the form controls move.
internal fun Modifier.formWindow(motion: () -> Float): Modifier = drawWithContent {
    val edge = size.width * motion()
    clipRect(left = edge.coerceAtLeast(0f), right = size.width + edge.coerceAtMost(0f)) {
        this@drawWithContent.drawContent()
    }
}

@Composable
internal fun PageMotion(modifier: Modifier = Modifier, depth: Int = 2, content: @Composable () -> Unit) {
    Box(modifier.slidePage(depth)) { content() }
}
