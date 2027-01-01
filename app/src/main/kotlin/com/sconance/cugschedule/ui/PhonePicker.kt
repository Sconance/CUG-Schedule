package com.sconance.cugschedule.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import java.time.*
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickerSheet(title: String, cancel: () -> Unit, done: () -> Unit, body: @Composable () -> Unit) {
    ModalBottomSheet(onDismissRequest = cancel,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                TextButton(cancel) { Text("取消") }
                Text(title, style = MaterialTheme.typography.titleMedium)
                TextButton(done) { Text("确定") }
            }
            Column(Modifier.verticalScroll(rememberScrollState())) { body() }
        }
    }
}

internal fun shiftedEnd(old: LocalTime, end: LocalTime, start: LocalTime): LocalTime {
    val duration = ChronoUnit.MINUTES.between(old, end)
    if (duration <= 0) return end
    return start.plusMinutes(duration).takeIf { it > start } ?: LocalTime.of(23, 59)
}

private val step = 44.dp
@Composable
private fun Wheel(state: LazyListState, count: Int, modifier: Modifier, label: (Int) -> String) {
    val scope = rememberCoroutineScope()
    val half = with(LocalDensity.current) { step.roundToPx() / 2 }
    val index by remember(state, half) { derivedStateOf { state.center(half) } }
    Box(modifier.height(step * 5), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(step).background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.medium))
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(vertical = step * 2),
            flingBehavior = rememberSnapFlingBehavior(lazyListState = state)) {
            items(count) { n ->
                Box(Modifier.fillMaxWidth().height(step).clickable { scope.launch { state.animateScrollToItem(n) } },
                    contentAlignment = Alignment.Center) {
                    Text(label(n), style = MaterialTheme.typography.titleMedium,
                        color = if (n == index) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun LazyListState.center(half: Int) = firstVisibleItemIndex + if (firstVisibleItemScrollOffset > half) 1 else 0

@Composable
internal fun ClockField(value: LocalTime, label: String, modifier: Modifier, select: (LocalTime) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, modifier, contentPadding = PaddingValues(6.dp)) { Text("$label $value") }
    if (!open) return
    val h = rememberLazyListState(value.hour)
    val m = rememberLazyListState(value.minute)
    val half = with(LocalDensity.current) { step.roundToPx() / 2 }
    PickerSheet(label + "时间", { open = false }, {
        select(LocalTime.of(h.center(half).coerceAtMost(23), m.center(half).coerceAtMost(59)))
        open = false
    }) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Wheel(h, 24, Modifier.weight(1f)) { it.toString().padStart(2, '0') + " 时" }
            Wheel(m, 60, Modifier.weight(1f)) { it.toString().padStart(2, '0') + " 分" }
        }
    }
}

@Composable
internal fun DateField(value: LocalDate, label: String, week: Boolean = false, lessons: Set<LocalDate> = emptySet(), tests: Set<LocalDate> = emptySet(), select: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, Modifier.fillMaxWidth()) { Text("$label   $value  ▾") }
    if (!open) return
    var chosen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(value) }
    val today = LocalDate.now()
    val base = YearMonth.of(minOf(value.year, today.year) - 100, 1)
    val years = maxOf(value.year, today.year) - base.year + 101
    fun page(d: LocalDate) = ChronoUnit.MONTHS.between(base, YearMonth.from(d)).toInt()
    val pager = rememberPagerState(page(value)) { years * 12 }
    val scope = rememberCoroutineScope()
    val month = base.plusMonths(pager.currentPage.toLong())
    var wheels by remember { mutableStateOf(false) }
    LaunchedEffect(pager.settledPage) {
        if (!pager.isScrollInProgress && page(chosen) != pager.settledPage) {
            val displayed = base.plusMonths(pager.settledPage.toLong())
            chosen = displayed.atDay(minOf(chosen.dayOfMonth, displayed.lengthOfMonth()))
        }
    }
    val year = rememberLazyListState(month.year - base.year)
    val number = rememberLazyListState(month.monthValue - 1)
    val half = with(LocalDensity.current) { step.roundToPx() / 2 }
    fun readDate(): LocalDate {
        val ym = base.plusMonths(year.center(half).coerceIn(0, years - 1) * 12L + number.center(half).coerceIn(0, 11))
        return ym.atDay(minOf(chosen.dayOfMonth, ym.lengthOfMonth()))
    }
    PickerSheet(label, { open = false }, { select(if (wheels) readDate() else chosen); open = false }) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            TextButton({ scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, enabled = !wheels && pager.canScrollBackward) { Text("‹") }
            TextButton({
                if (wheels) {
                    chosen = readDate()
                    scope.launch { pager.scrollToPage(page(chosen)) }
                } else {
                    year.requestScrollToItem(month.year - base.year)
                    number.requestScrollToItem(month.monthValue - 1)
                }
                wheels = !wheels
            }) { Text(if (wheels) "返回日历 ▴" else "${month.year}年${month.monthValue}月 ▾") }
            TextButton({ scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, enabled = !wheels && pager.canScrollForward) { Text("›") }
        }
        if (wheels) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Wheel(year, years, Modifier.weight(1f)) { "${base.year + it}年" }
            Wheel(number, 12, Modifier.weight(1f)) { "${it + 1}月" }
        } else {
            Row { "一二三四五六日".forEach {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text(it.toString()) }
            } }
            HorizontalPager(pager) { p ->
                val first = base.plusMonths(p.toLong()).atDay(1)
                val monday = first.with(DayOfWeek.MONDAY)
                Column {
                    repeat(6) { r ->
                        val start = monday.plusWeeks(r.toLong())
                        val scheme = MaterialTheme.colorScheme
                        val mark = week && chosen.with(DayOfWeek.MONDAY) == start
                        Row(Modifier.background(if (mark) scheme.secondaryContainer else scheme.surface.copy(alpha = 0f), CircleShape)) {
                            repeat(7) { i ->
                                val d = start.plusDays(i.toLong())
                                Box(Modifier.weight(1f).height(40.dp).clickable(enabled = page(d) in 0 until pager.pageCount) {
                                    chosen = d
                                    scope.launch { pager.animateScrollToPage(page(d)) }
                                }, contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(38.dp).then(if (d == chosen) Modifier.background(scheme.primary, CircleShape)
                                        else if (d == today) Modifier.border(1.dp, scheme.primary, CircleShape) else Modifier),
                                        contentAlignment = Alignment.Center) {
                                        if (d in lessons || d in tests) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp),
                                            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            if (d in lessons) Box(Modifier.size(4.dp).background(if (d == chosen) scheme.onPrimary else scheme.primary, CircleShape))
                                            if (d in tests) Box(Modifier.size(4.dp).background(scheme.error, CircleShape))
                                        }
                                        Text(d.dayOfMonth.toString(), modifier = Modifier.offset(y = if (d in lessons || d in tests) (-2).dp else 0.dp),
                                            maxLines = 1, color = when {
                                            d == chosen -> scheme.onPrimary
                                            d.month != first.month -> scheme.onSurface.copy(alpha = .45f)
                                            mark -> scheme.onSecondaryContainer
                                            else -> scheme.onSurface
                                        })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        TextButton({ chosen = today; wheels = false; scope.launch { pager.scrollToPage(page(today)) } }) { Text("今天") }
    }
}
