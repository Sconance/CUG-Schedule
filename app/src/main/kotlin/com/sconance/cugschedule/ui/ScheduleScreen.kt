package com.sconance.cugschedule.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.presentation.*
import java.time.LocalDate

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.lerp

internal fun DisplayOptions.color(id: String, name: String) =
    colors[id]?.let { Color(it) } ?: palette[Math.floorMod(name.hashCode(), palette.size)]

internal val palette = listOf(0xFFAD476C, 0xFF367DA6, 0xFF487C70, 0xFF8062AB,
    0xFFB06332, 0xFF526BB0, 0xFF9C5150, 0xFF297D89).map { Color(it) }
private const val days = "一二三四五六日"

@Composable
fun ScheduleScreen(state: ScheduleUiState, onAction: (ScheduleAction) -> Unit,
                   examStrip: @Composable (WeekSchedule) -> Unit = {},
                   imports: @Composable (() -> Unit) -> Unit = {}) {
    val context = LocalContext.current
    val prefs = remember(state.activeTableId) {
        context.getSharedPreferences("display-${state.activeTableId}", 0)
    }
    var options by remember(prefs) { mutableStateOf(prefs.options()) }
    var settings by remember(prefs) { mutableStateOf(false) }
    if (settings) DisplaySettings(options, (state.content as? WeekContent.Ready)?.schedule?.courses.orEmpty(),
        { settings = false }) { it.save(prefs); options = it; settings = false }
    var menu by remember { mutableStateOf(false) }
    val count = state.term?.weekCount ?: 0
    fun move(delta: Int) {
        val next = state.week + delta
        if (next in 1..count) onAction(ScheduleAction.SelectWeek(next))
    }
    val tint = options.background?.let { Color(it) }
    val base = if (tint != null && tint.luminance() < .6f) lerp(tint, Color.White, .7f) else tint
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
        listOf(base ?: Color(0xFFF5F5FE), base ?: Color(0xFFD5E3F4))))) {
        options.photo?.let { Wallpaper(it) }
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text("第${state.week}周" + if (state.currentWeek == state.week)
                        "  周${days[state.today.dayOfWeek.value - 1]}" else "",
                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(state.catalog.tables.find { it.id == state.activeTableId }?.name ?: "课程表",
                        fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton({ move(-1) }, Modifier.width(52.dp), contentPadding = PaddingValues(0.dp), enabled = state.week > 1) { Text("上周") }
                TextButton({ onAction(ScheduleAction.GoToToday) }) { Text("今天") }
                TextButton({ move(1) }, Modifier.width(52.dp), contentPadding = PaddingValues(0.dp), enabled = state.week < count) { Text("下周") }
                Box {
                    TextButton({ menu = true }) { Text("更多") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("显示设置") }, { menu = false; settings = true },
                            enabled = state.activeTableId != null)
                        imports { menu = false }
                    }
                }
            }
            (state.content as? WeekContent.Ready)?.let { examStrip(it.schedule) }
            when (val content = state.content) {
                WeekContent.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                WeekContent.NoTerms -> Text("尚未添加学期")
                WeekContent.Error -> Button({ onAction(ScheduleAction.Retry) }) { Text("加载失败，重试") }
                is WeekContent.Ready -> Box(Modifier.fillMaxSize().pointerInput(state.week, count) {
                    var dx = 0f
                    detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
                        if (kotlin.math.abs(dx) > 56.dp.toPx()) move(if (dx < 0) 1 else -1)
                    }) { _, amount -> dx += amount }
                }) {
                    key(content.schedule) { WeekGrid(content.schedule, state.today, options) }
                }
            }
        }
    }
}

@Composable
private fun WeekGrid(week: WeekSchedule, today: LocalDate, options: DisplayOptions) {
    val dates = options.dates(week)
    val inactive = remember(options.inactive) { if (options.inactive) week.placeholders() else emptyList() }
    val visible = remember(options.inactive, options.weekends) {
        (week.lessons + inactive).filter { it.date in dates }
    }
    var axis by remember(today, options.weekends) { mutableStateOf(today.takeIf { it in dates } ?: week.monday) }
    var selected by remember { mutableStateOf<List<Lesson>>(emptyList()) }
    val slot = options.height.dp
    val side = 40.dp
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${axis.monthValue}月", Modifier.width(side), fontSize = 12.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            dates.forEachIndexed { i, date ->
                val active = date == axis
                Column(Modifier.weight(1f).background(
                    if (active) Color(0xFF344567) else Color.Transparent, RoundedCornerShape(10.dp))
                    .clickable { axis = date }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    val ink = if (active) Color.White else if (date == today) Color(0xFF305AB5) else Color(0xFF535F76)
                    Text(days[i].toString(), color = ink, fontSize = 12.sp)
                    Text(if (date.dayOfMonth == 1) "${date.monthValue}/1" else date.dayOfMonth.toString(),
                        color = ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }
        if (week.isMixed) Text("本周作息切换 · 左侧为周${days[axis.dayOfWeek.value - 1]}时间，点日期切换",
            Modifier.padding(6.dp), fontSize = 12.sp)
        Box(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                Column(Modifier.width(side), horizontalAlignment = Alignment.CenterHorizontally) {
                    week.periodsOn(axis).forEach { period ->
                        Column(Modifier.height(slot), verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(period.number.toString(), fontWeight = FontWeight.Medium)
                            for (time in listOf(period.start, period.end))
                                Text(time.toString(), fontSize = 10.sp, lineHeight = 14.sp, color = Color(0xFF536078))
                        }
                    }
                }
                dates.forEach { date ->
                    Box(Modifier.weight(1f).height(slot * week.periods.size)
                        .background(if (date == axis) Color.White.copy(alpha = .22f) else Color.Transparent)) {
                        val groups = remember(date, visible) { lessonGroups(visible.filter { it.date == date }) }
                        groups.forEach { group ->
                            val first = group.first()
                            val span = group.maxOf { it.lastPeriod } - first.firstPeriod + 1
                            val ghost = first in inactive
                            val color = if (ghost) Color(0xFFD3D8E0) else options.color(first.courseId, first.name)
                            val ink = if (color.luminance() > .18f) Color.Black else Color.White
                            Column(Modifier.offset(y = slot * (first.firstPeriod - 1)).fillMaxWidth()
                                .height(slot * span).padding(1.dp).background(color, RoundedCornerShape(7.dp))
                                .clickable { selected = group }.padding(horizontal = 3.dp, vertical = 4.dp)) {
                                val title = (if (ghost) "非本周\n" else "") +
                                    (if (group.size > 1) "${group.size}门重叠\n" else "") + options.label(first)
                                Text(title, Modifier.weight(1f, fill = false), color = ink,
                                    fontSize = options.font.sp, lineHeight = (options.font + 3).sp,
                                    fontWeight = FontWeight.Medium, overflow = TextOverflow.Ellipsis)
                                if (options.time && !ghost) week.timeOf(first)?.let {
                                    Text(it.start.toString(), color = ink, fontSize = minOf(options.font, 11).sp,
                                        lineHeight = 14.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
            if (visible.isEmpty()) Text(if (week.lessons.isEmpty()) "本周无课" else "周末课程已隐藏", Modifier.align(Alignment.Center))
        }
    }
    if (selected.isNotEmpty()) AlertDialog(onDismissRequest = { selected = emptyList() },
        confirmButton = { TextButton({ selected = emptyList() }) { Text("关闭") } },
        title = { Text("课程详情") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                selected.forEach { lesson ->
                    Text(lesson.name, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    if (lesson in inactive) Text("非本周 · 周${days[lesson.date.dayOfWeek.value - 1]} 第${lesson.firstPeriod}–${lesson.lastPeriod}节")
                    else Text("${lesson.date}  第${lesson.firstPeriod}–${lesson.lastPeriod}节")
                    if (lesson !in inactive) week.timeOf(lesson)?.let { Text("${it.start} – ${it.end}") }
                    lesson.room?.let { Text("教室  $it") }
                    lesson.teacher?.let { Text("教师  $it") }
                    Spacer(Modifier.height(12.dp))
                }
            }
        })
}

internal fun lessonGroups(day: List<Lesson>): List<List<Lesson>> {
    val groups = mutableListOf<MutableList<Lesson>>()
    var end = 0
    for (lesson in day.sortedBy { it.firstPeriod }) {
        if (lesson.firstPeriod > end) groups.add(mutableListOf())
        groups.last().add(lesson)
        end = maxOf(end, lesson.lastPeriod)
    }
    return groups
}
