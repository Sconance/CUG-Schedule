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
import com.sconance.cugschedule.importer.Exam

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
                   exams: (WeekSchedule) -> List<Exam> = { emptyList() },
                   manageExams: () -> Unit = {},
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
    var editor by remember(state.activeTableId) { mutableStateOf<Editor?>(null) }
    fun open(page: Editor?) {
        onAction(ScheduleAction.ClearCourseResult)
        editor = page
    }
    val ready = (state.content as? WeekContent.Ready)?.schedule
    LaunchedEffect(state.courseResult) {
        if (state.courseResult is CourseResult.Saved) open(null)
    }
    editor?.let { page ->
        if (ready != null) key(page) {
            CourseEditor(page, ready, state.courseResult, ::open) { onAction(ScheduleAction.EditCourse(it)) }
        }
    }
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
                    DropdownMenu(menu, { menu = false }, modifier = Modifier.heightIn(max = 480.dp)) {
                        DropdownMenuItem({ Text("添加课程") }, { menu = false; open(Editor.Form(null)) }, enabled = ready != null)
                        DropdownMenuItem({ Text("课程管理与调课记录") }, { menu = false; open(Editor.All) }, enabled = ready != null)
                        DropdownMenuItem({ Text("显示设置") }, { menu = false; settings = true },
                            enabled = state.activeTableId != null)
                        imports { menu = false }
                    }
                }
            }
            when (val content = state.content) {
                WeekContent.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                WeekContent.NoTerms -> Text("请从「更多 → 课表管理」新建课表，或直接导入课表。")
                WeekContent.Error -> Button({ onAction(ScheduleAction.Retry) }) { Text("加载失败，重试") }
                is WeekContent.Ready -> Box(Modifier.fillMaxSize().pointerInput(state.week, count) {
                    var dx = 0f
                    detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
                        if (kotlin.math.abs(dx) > 56.dp.toPx()) move(if (dx < 0) 1 else -1)
                    }) { _, amount -> dx += amount }
                }) {
                    key(content.schedule) { WeekGrid(content.schedule, state.today, options, if (options.showExams) exams(content.schedule) else emptyList(), manageExams, ::open) }
                }
            }
        }
    }
}

@Composable
private fun WeekGrid(week: WeekSchedule, today: LocalDate, options: DisplayOptions, exams: List<Exam>, manage: () -> Unit, open: (Editor) -> Unit) {
    val dates = options.dates(week)
    val grid = remember(exams, dates) { ExamGrid(week, exams, dates) }
    var selectedExams by remember { mutableStateOf<List<Exam>>(emptyList()) }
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
        if (grid.fallback.isNotEmpty()) ExamStrip(grid.fallback, manage)
        if (week.extended || visible.any { it.campus != null && it.campus != week.campus })
            Text("左侧为${week.campus.label()}作息，跨校区课程以卡片时间为准" + if (week.extended) "，11–12 节为未来城" else "",
                Modifier.padding(horizontal = 6.dp), fontSize = 12.sp)
        if (week.isMixed) Text("本周作息切换 · 左侧为周${days[axis.dayOfWeek.value - 1]}时间，点日期切换",
            Modifier.padding(6.dp), fontSize = 12.sp)
        Box(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                Column(Modifier.width(side), horizontalAlignment = Alignment.CenterHorizontally) {
                    week.gridPeriods(axis).forEachIndexed { index, period ->
                        if (grid.gap(index)) GapLabel(index, week.periods.size, slot)
                        Column(Modifier.height(slot), verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(period.number.toString(), fontWeight = FontWeight.Medium)
                            for (time in listOf(period.start, period.end))
                                Text(time.toString(), fontSize = 10.sp, lineHeight = 14.sp, color = Color(0xFF536078))
                        }
                    }
                    if (grid.gap(week.periods.size)) GapLabel(week.periods.size, week.periods.size, slot)
                }
                dates.forEach { date ->
                    val blocks = grid.blocks.filter { it.item.date == date }
                    Box(Modifier.weight(1f).height(slot * grid.height)
                        .background(if (date == axis) Color.White.copy(alpha = .22f) else Color.Transparent)) {
                        week.periods.indices.forEach { index ->
                            Box(Modifier.offset(y = slot * grid.top(index)).fillMaxWidth().height(slot)
                                .clickable(onClickLabel = "添加周${days[date.dayOfWeek.value-1]}第${index+1}节课程") {
                                    open(Editor.Form(null, Meeting(date.dayOfWeek, index+1, index+1, setOf(week.week),
                                        campus = Campus.FUTURE_CITY.takeIf { week.extended && index >= 10 })))
                                })
                        }
                        val groups = remember(date, visible) { lessonGroups(visible.filter { it.date == date }) }
                        groups.forEach { group ->
                            val first = group.first()
                            val top = grid.top(first.firstPeriod - 1)
                            val bottom = grid.top(group.maxOf { it.lastPeriod } - 1) + 1
                            val overlap = blocks.any { it.overlaps(top, bottom) }
                            val ghost = first in inactive
                            val color = if (ghost) Color(0xFFD3D8E0) else options.color(first.courseId, first.name)
                            val ink = if (color.luminance() > .18f) Color.Black else Color.White
                            Column(Modifier.offset(y = slot * top).fillMaxWidth(if (overlap) .4f else 1f)
                                .height(slot * (bottom - top)).padding(1.dp).background(color, RoundedCornerShape(7.dp))
                                .combinedClickable(
                                    onClick = { selected = group },
                                    onLongClickLabel = "编辑课程",
                                    onLongClick = {
                                        val course = week.courses.find { it.id == first.courseId }
                                        if (group.size == 1 && course != null) open(Editor.Form(course))
                                        else selected = group
                                    }
                                ).padding(horizontal = 3.dp, vertical = 4.dp)) {
                                val title = (if (ghost) "非本周\n" else "") +
                                    (if (group.size > 1) "${group.size}门重叠\n" else "") +
                                    (first.campus?.takeIf { it != week.campus }?.let { "${it.label()}\n" } ?: "") + options.label(first)
                                Text(title, Modifier.weight(1f, fill = false), color = ink,
                                    fontSize = options.font.sp, lineHeight = (options.font + 3).sp,
                                    fontWeight = FontWeight.Medium, overflow = TextOverflow.Ellipsis)
                                if (options.time && !ghost) week.timeOf(first)?.let {
                                    Text(it.start.toString(), color = ink, fontSize = minOf(options.font, 11).sp,
                                        lineHeight = 14.sp, maxLines = 1)
                                }
                            }
                        }
                        blocks.forEach { block ->
                            val same = blocks.filter { it.overlaps(block.top, block.bottom) }
                            val alongside = groups.any { group ->
                                block.overlaps(grid.top(group.first().firstPeriod - 1),
                                    grid.top(group.maxOf { it.lastPeriod } - 1) + 1)
                            }
                            ExamCard(block, options, same.size, Modifier.align(Alignment.TopEnd)
                                .offset(y = slot * block.top).fillMaxWidth(if (alongside) .6f else 1f)
                                .height(slot * (block.bottom - block.top))) {
                                selectedExams = same.map { it.item.exam }
                                selected = groups.filter { group ->
                                    block.overlaps(grid.top(group.first().firstPeriod - 1),
                                        grid.top(group.maxOf { it.lastPeriod } - 1) + 1)
                                }.flatten()
                            }
                        }
                    }
                }
            }
            if (visible.isEmpty() && exams.isEmpty()) Text(if (week.lessons.isEmpty()) "本周无课 · 点空白格添加" else "周末课程已隐藏", Modifier.align(Alignment.Center))
        }
    }
    fun dismiss() { selected = emptyList(); selectedExams = emptyList() }
    if (selected.isNotEmpty() || selectedExams.isNotEmpty()) AlertDialog(onDismissRequest = ::dismiss,
        confirmButton = { TextButton(::dismiss) { Text("关闭") } },
        title = { Text(if (selectedExams.isEmpty()) "课程详情" else "考试详情") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                selectedExams.forEach { exam ->
                    Text(exam.name, color = Color(0xFFB83218), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(exam.time)
                    Text("考场  " + listOf("cdxqmc", "cdmc").joinToString(" ") { exam.fields[it].orEmpty() })
                    Text("座号  " + exam.fields["zwh"].orEmpty().ifBlank { "待定" })
                    listOf("ksfs", "ksbz").forEach { key -> exam.fields[key]?.takeIf { it.isNotBlank() }?.let { Text(it) } }
                    Spacer(Modifier.height(12.dp))
                }
                if (selectedExams.isNotEmpty() && selected.isNotEmpty()) Text("同一时段的课程")
                selected.forEach { lesson ->
                    Text(lesson.name, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    if (lesson in inactive) Text("非本周 · 周${days[lesson.date.dayOfWeek.value - 1]} 第${lesson.firstPeriod}–${lesson.lastPeriod}节")
                    else Text("${lesson.date}  第${lesson.firstPeriod}–${lesson.lastPeriod}节")
                    if (lesson !in inactive) week.timeOf(lesson)?.let { Text("${it.start} – ${it.end}") }
                    Text("校区  " + (lesson.campus ?: week.campus).label())
                    lesson.room?.let { Text("教室  $it") }
                    lesson.teacher?.let { Text("教师  $it") }
                    week.courses.find { it.id == lesson.courseId }?.let { course ->
                        CourseInfoText(course.details.info)
                        fun edit(page: Editor) { dismiss(); open(page) }
                        Row {
                            TextButton({ edit(Editor.Form(course)) }) { Text("编辑整门课") }
                            TextButton({ edit(Editor.Once(course, lesson.slot(), null)) }) { Text("补课") }
                        }
                        if (lesson !in inactive) Row {
                            TextButton({ edit(Editor.Once(course, lesson.slot(), lesson.occurrenceId)) }) { Text("单次调课") }
                            TextButton({ edit(Editor.Confirm("仅取消 ${lesson.date} 第${lesson.firstPeriod}–${lesson.lastPeriod}节的「${lesson.name}」？",
                                CourseEdit.Cancel(course.id, lesson.occurrenceId))) }) { Text("停课一次") }
                        }
                        TextButton({ edit(Editor.Confirm("删除「${lesson.name}」的全部课次及调课记录？", CourseEdit.Delete(course.id))) }) {
                            Text("删除整门课", color = MaterialTheme.colorScheme.error)
                        }
                    }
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


@Composable
private fun GapLabel(index: Int, count: Int, height: androidx.compose.ui.unit.Dp) {
    Box(Modifier.height(height), contentAlignment = Alignment.Center) {
        Text(when (index) { 0 -> "早间"; 4 -> "午间"; 8 -> "傍晚"; count -> "晚间"; else -> "课间" },
            color = Color(0xFF536078), fontSize = 11.sp)
    }
}

@Composable
private fun ExamCard(block: ExamBlock, options: DisplayOptions, count: Int, modifier: Modifier, open: () -> Unit) {
    val item = block.item
    val exam = item.exam
    Column(modifier.padding(1.dp).background(Color(0xFFC33819), RoundedCornerShape(7.dp))
        .clickable(onClick = open).padding(horizontal = 2.dp, vertical = 3.dp)) {
        Text(if (count > 1) "${count}考" else "考试", color = Color(0xFFFFE5AB), fontSize = 10.sp,
            fontWeight = FontWeight.Bold, lineHeight = 13.sp, maxLines = 1)
        val room = exam.fields["cdmc"].orEmpty()
        Text(exam.name + if (options.room && room.isNotBlank()) "\n@$room" else "",
            Modifier.weight(1f, fill = false), color = Color.White, fontSize = options.font.sp,
            fontWeight = FontWeight.Medium, lineHeight = (options.font + 3).sp, overflow = TextOverflow.Ellipsis)
        if (options.time) Text("${item.start}\n${item.end}", color = Color.White,
            fontSize = 10.sp, lineHeight = 12.sp, maxLines = 2)
    }
}
