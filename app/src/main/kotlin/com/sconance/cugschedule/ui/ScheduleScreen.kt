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

private val colors = listOf(0xFFAD476C, 0xFF367DA6, 0xFF487C70, 0xFF8062AB,
    0xFFB06332, 0xFF526BB0, 0xFF9C5150, 0xFF297D89).map { Color(it) }
private const val days = "一二三四五六日"

@Composable
fun ScheduleScreen(state: ScheduleUiState, onAction: (ScheduleAction) -> Unit,
                   imports: @Composable (() -> Unit) -> Unit = {}) {
    var menu by remember { mutableStateOf(false) }
    val count = state.term?.weekCount ?: 0
    fun move(delta: Int) {
        val next = state.week + delta
        if (next in 1..count) onAction(ScheduleAction.SelectWeek(next))
    }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(
        listOf(Color(0xFFF5F5FE), Color(0xFFD5E3F4)))).safeDrawingPadding()) {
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
                TextButton({ menu = true }) { Text("导入") }
                DropdownMenu(menu, { menu = false }) { imports { menu = false } }
            }
        }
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
                key(content.schedule) { WeekGrid(content.schedule, state.today) }
            }
        }
    }
}

@Composable
private fun WeekGrid(week: WeekSchedule, today: LocalDate) {
    var axis by remember(today) { mutableStateOf(week.axisDate(today)) }
    var selected by remember { mutableStateOf<List<Lesson>>(emptyList()) }
    val slot = 76.dp
    val side = 40.dp
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${axis.monthValue}月", Modifier.width(side), fontSize = 12.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            week.days.keys.forEachIndexed { i, date ->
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
                week.days.keys.forEach { date ->
                    Box(Modifier.weight(1f).height(slot * week.periods.size)
                        .background(if (date == axis) Color.White.copy(alpha = .22f) else Color.Transparent)) {
                        val groups = remember(date) { lessonGroups(week.lessons.filter { it.date == date }) }
                        groups.forEach { group ->
                            val first = group.first()
                            val span = group.maxOf { it.lastPeriod } - first.firstPeriod + 1
                            val color = colors[Math.floorMod(first.name.hashCode(), colors.size)]
                            Column(Modifier.offset(y = slot * (first.firstPeriod - 1)).fillMaxWidth()
                                .height(slot * span).padding(1.dp).background(color, RoundedCornerShape(7.dp))
                                .clickable { selected = group }.padding(horizontal = 3.dp, vertical = 4.dp)) {
                                val title = if (group.size > 1) "${group.size}门重叠\n${first.name}"
                                    else first.name + (first.room?.let { "\n@$it" } ?: "")
                                Text(title, Modifier.weight(1f, fill = false), color = Color.White,
                                    fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium,
                                    overflow = TextOverflow.Ellipsis)
                                week.timeOf(first)?.let { Text(it.start.toString(), color = Color.White,
                                    fontSize = 11.sp, lineHeight = 15.sp, maxLines = 1) }
                            }
                        }
                    }
                }
            }
            if (week.lessons.isEmpty()) Text("本周无课", Modifier.align(Alignment.Center))
        }
    }
    if (selected.isNotEmpty()) AlertDialog(onDismissRequest = { selected = emptyList() },
        confirmButton = { TextButton({ selected = emptyList() }) { Text("关闭") } },
        title = { Text("课程详情") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                selected.forEach { lesson ->
                    Text(lesson.name, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("${lesson.date}  第${lesson.firstPeriod}–${lesson.lastPeriod}节")
                    week.timeOf(lesson)?.let { Text("${it.start} – ${it.end}") }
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