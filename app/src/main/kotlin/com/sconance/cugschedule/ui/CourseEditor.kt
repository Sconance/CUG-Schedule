@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sconance.cugschedule.ui

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.lessons
import java.time.DayOfWeek
import java.time.LocalDate

internal sealed interface Editor : java.io.Serializable {
    data object Records : Editor
    data object ExtraPicker : Editor
    data object All : Editor
    data class Detail(val courseId: String) : Editor
    data class Form(val course: Course?, val seed: Meeting? = null) : Editor
    data class Once(val course: Course, val slot: LessonSlot, val occurrence: String?) : Editor
    data class Confirm(val message: String, val edit: CourseEdit) : Editor
}

private fun LessonSlot.description() = "$date ${fixed.label(firstPeriod, lastPeriod)} ${campus?.label() ?: "跟随课表"} ${room.orEmpty()}"

@Composable
internal fun CourseEditor(page: Editor, week: WeekSchedule, result: CourseResult?,
                         preferredDate: LocalDate, display: DisplayOptions, setColor: (Course, Int?) -> Unit,
                         open: (Editor?) -> Unit, jump: (LocalDate) -> Unit, exams: List<com.sconance.cugschedule.importer.Exam>,
                         inspect: (com.sconance.cugschedule.importer.Exam) -> Unit, undo: @Composable () -> Unit, submit: (CourseEdit) -> Unit) {
    val saving = result == CourseResult.Saving
    val close = { if (!saving) open(null) }
    val failed = result as? CourseResult.Failed
    val error = failed?.let {
        (it.meetingIndex?.let { i -> "时段 ${i+1} · " } ?: "") + when (it.issue) {
            CourseIssue.CREDITS -> "学分请填写非负数字，例如 2.5"
            CourseIssue.NAME -> "请填写课程名称"
            CourseIssue.PERIODS -> "节次超出校区作息范围"
            CourseIssue.WEEKS -> "请至少选择一周"
            CourseIssue.BEFORE_START -> "第一周的这一天尚未开学"
            CourseIssue.OVERLAP -> "同一门课的时段重叠，请修改时间或周次"
            CourseIssue.OUTSIDE_TERM -> "请选择本学期内的日期"
            CourseIssue.ACTIVE_CHANGE -> "请先在课程管理撤销对应的调停课记录"
            else -> "保存失败，请检查课程和存储空间"
        }
    }
    val days = "一二三四五六日"
    val all = 1..week.term.weekCount
    val seedDate = maxOf(week.axisDate(preferredDate), week.term.startsOn.takeIf { week.week == 1 } ?: week.monday)
    val seed = Meeting(seedDate.dayOfWeek, 1, 2, all.filter { week.term.firstMonday.plusWeeks(it-1L).with(seedDate.dayOfWeek)>=week.term.startsOn }.toSet())
    when (page) {
        Editor.Records, Editor.ExtraPicker -> {
            val extra = page == Editor.ExtraPicker
            val rows = remember(week.courses, week.term, extra) {
                week.courses.sortedBy { it.details.name }.flatMap { course ->
                    if (extra) listOfNotNull((course to null).takeIf { course.details.pendingWeeks == null }) else course.records(week.term).map { course to it }
                }
            }
            FormPageDialog(onDismissRequest = close, animateClose = !extra && !saving, title = { Text(if (extra) "选择补课课程" else "调停补课记录") },
                confirmButton = { TextButton(LocalFormClose.current) { Text("关闭") } }, text = {
                    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (rows.isEmpty()) item { Text(if (extra) "暂无已排课课程" else "暂无调整记录") }
                        items(rows) { (course, record) ->
                            val change = record?.change
                            val label = when (change?.kind) {
                                ChangeKind.MOVED -> "调课"
                                ChangeKind.CANCELLED -> "停课"
                                ChangeKind.EXTRA -> "补课"
                                null -> "补课"
                            }
                            val name = listOfNotNull(course.details.name, course.details.teacher,
                                course.details.info.teachingClass.ifBlank { null }).joinToString(" · ")
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(name, style = MaterialTheme.typography.titleMedium)
                                    if (change == null) {
                                        val date = seedDate
                                        TextButton({ open(Editor.Once(course, LessonSlot(date, 1, 2, null), null)) }) { Text("添加补课") }
                                    } else {
                                        val summary = listOfNotNull(record.original?.slot()?.description(), change.target?.description()).joinToString(" → ")
                                        Text("$label · $summary")
                                        TextButton({ open(Editor.Confirm("撤销「$name」的$label？\n$summary",
                                            CourseEdit.Undo(course.id, change.occurrenceId))) }) { Text("撤销$label") }
                                    }
                                }
                            }
                        }
                    }
                })
        }
        Editor.All -> {
            var query by rememberSaveable { mutableStateOf("") }
            var picking by remember { mutableStateOf<Course?>(null) }
            val index = remember(week.courses) {
                week.courses.sortedBy { it.details.name }.associateWith { course ->
                    val draft = course.details
                    (listOf(draft.name, draft.teacher.orEmpty(), draft.info.code, draft.info.teachingClass) +
                        draft.meetings.mapNotNull { it.room } + course.changes.mapNotNull { it.target?.room }).joinToString("\n")
                }
            }
            val courses = remember(index, query) {
                index.filterValues { it.courseMatch(query) }.keys.toList()
            }
            var expanded by rememberSaveable { mutableStateOf(false) }
            val (placed, pending) = remember(courses) { courses.partition { it.details.pendingWeeks == null } }
            FormPageDialog(onDismissRequest = close, animateClose = !saving, title = { Text("课程管理 · ${week.courses.size} 门") },
                confirmButton = { Button({ open(Editor.Form(null, seed)) }) { Text("＋ 添加课程") } },
                dismissButton = { TextButton(LocalFormClose.current) { Text("关闭") } }, text = {
                    Column(Modifier.fillMaxSize()) {
                        undo()
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
                            label = { Text("搜索课程、教师、教室或代码") }, singleLine = true)

                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (courses.isEmpty()) item { Text(if (query.isBlank()) "当前课表还没有课程" else "没有匹配课程") }
                            val shown = if (expanded || query.isNotBlank()) placed + pending else placed
                            items(shown.size + if (pending.isEmpty()) 0 else 1) { index ->
                                if (pending.isNotEmpty() && index == placed.size) {
                                    TextButton({ expanded = !expanded }, Modifier.fillMaxWidth(), enabled = query.isBlank()) {
                                        Text("未排课 · ${pending.size}  " + if (expanded || query.isNotBlank()) "▴" else "▾")
                                    }
                                    return@items
                                }
                                val course = shown[if (index > placed.size) index - 1 else index]
                                val draft = course.details
                                Card(onClick = { open(Editor.Detail(course.id)) }, modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(draft.name, style = MaterialTheme.typography.titleMedium)
                                            Text(listOfNotNull(draft.teacher, draft.pendingWeeks?.ifBlank { "未排课" } ?: "${draft.meetings.size} 个时段",
                                                if (course.changes.isNotEmpty()) "${course.changes.size} 条变动" else null).joinToString(" · "),
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                        TextButton({ picking = course }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                            Box(Modifier.size(22.dp).background(display.color(course.id, draft.name), CircleShape)
                                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
                                            Spacer(Modifier.width(6.dp))
                                            Text("配色")
                                        }
                                    }
                                    if (query.isNotBlank()) Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                                        val rooms = (draft.meetings.mapNotNull { it.room } +
                                            course.changes.mapNotNull { it.target?.room }).distinct()
                                        if (rooms.isNotEmpty()) Text(rooms.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                                        CourseProgress(course, week, exams, jump, inspect)
                                    }
                                }
                            }
                        }
                    }
                })
            picking?.let { course ->
                ColorChooser(course.details.name + " · 同名课程共用配色", display.color(course.id, course.details.name).toArgb(),
                    { picking = null }) { rgb ->
                    setColor(course, rgb)
                    picking = null
                }
            }
        }
        is Editor.Detail -> {
            val course = week.courses.find { it.id == page.courseId }
            if (course == null) {
                AlertDialog(onDismissRequest = close, title = { Text("课程不存在") },
                    confirmButton = { TextButton(close) { Text("返回") } })
            } else {
                var selectedWeek by rememberSaveable(course.id) { mutableIntStateOf(week.week.coerceIn(1, week.term.weekCount)) }
                val draft = course.details
                val records = remember(course, week.term) { course.records(week.term) }
                val occurrences = remember(course, selectedWeek, week.term) {
                    course.lessons(week.term, selectedWeek).sortedWith(compareBy({ it.date }, { it.slot().time(week.campus)?.start }))
                }
                FormPageDialog(onDismissRequest = close, title = { Text(draft.name) },
                    confirmButton = { Button({ open(Editor.Form(course)) }) { Text("编辑整门课") } },
                    dismissButton = { TextButton(close) { Text("返回") } }, text = {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            draft.teacher?.let { Text("教师 · $it") }
                            CourseInfoText(draft.info)
                            if (draft.pendingWeeks != null) {
                                Text(draft.pendingWeeks.ifBlank { "暂未排课" })
                            } else {
                                CourseProgress(course, week, exams, jump, inspect)
                                CourseReminder(week.term.timetableId,course.id)
                                FormSection("常规上课安排")
                                draft.meetings.forEach { m ->
                                    Text("周${days[m.day.value-1]} ${m.fixed.label(m.firstPeriod, m.lastPeriod)} · ${(m.campus ?: week.campus).label()}")
                                    m.room?.let { Text("教室 · $it") }
                                    Text("${m.weeks.compactWeeks()} 周", style = MaterialTheme.typography.bodySmall)
                                }
                                HorizontalDivider()
                                FormSection("单次课程调整")
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    TextButton({ selectedWeek-- }, enabled = selectedWeek > 1) { Text("‹ 上周") }
                                    Text("第 $selectedWeek 周", Modifier.padding(top = 12.dp))
                                    TextButton({ selectedWeek++ }, enabled = selectedWeek < week.term.weekCount) { Text("下周 ›") }
                                }
                                val scheduled = (draft.meetings.flatMap { it.weeks } +
                                    course.changes.mapNotNull { it.target?.date?.let(week.term::weekOn) }).distinct().sorted()
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    scheduled.forEach { n -> FilterChip(n == selectedWeek, { selectedWeek = n }, { Text("$n") }) }
                                }
                                if (occurrences.isEmpty()) Text("本周没有实际课次")
                                occurrences.forEach { lesson ->
                                    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                                        color = MaterialTheme.colorScheme.surfaceVariant) {
                                        Column(Modifier.padding(10.dp)) {
                                            val time = if (lesson.fixed == null) lesson.slot().time(week.campus) else null
                                            Text("${lesson.date} · ${lesson.fixed.label(lesson.firstPeriod, lesson.lastPeriod)}")
                                            Text(listOfNotNull(time?.let { "${it.start}–${it.end}" },
                                                (lesson.campus ?: week.campus).label(), lesson.room).joinToString(" · "),
                                                style = MaterialTheme.typography.bodySmall)
                                            Row {
                                                TextButton({ open(Editor.Once(course, lesson.slot(), lesson.occurrenceId)) }) { Text("调课") }
                                                TextButton({ open(Editor.Confirm("取消 ${lesson.date} 的这一次课程？",
                                                    CourseEdit.Cancel(course.id, lesson.occurrenceId))) }) { Text("停课") }
                                            }
                                        }
                                    }
                                }
                                OutlinedButton({ open(Editor.Once(course,
                                    LessonSlot(week.term.firstMonday.plusWeeks(selectedWeek-1L), 1, 2, null), null)) },
                                    Modifier.fillMaxWidth()) { Text("＋ 新增补课") }
                                HorizontalDivider()
                                Text("调停补课记录 · ${records.size}", style = MaterialTheme.typography.titleMedium)
                                if (records.isEmpty()) Text("暂无调整记录", style = MaterialTheme.typography.bodySmall)
                                records.forEach { record ->
                                    val change = record.change
                                    val label = when (change.kind) {
                                        ChangeKind.MOVED -> "调课"
                                        ChangeKind.CANCELLED -> "停课"
                                        ChangeKind.EXTRA -> "补课"
                                    }
                                    val summary = listOfNotNull(record.original?.slot()?.description(), change.target?.description()).joinToString(" → ")
                                    Text("$label · $summary")
                                    TextButton({ open(Editor.Confirm("撤销「${draft.name}」的$label？\n$summary",
                                        CourseEdit.Undo(course.id, change.occurrenceId))) }) { Text("撤销$label") }
                                }
                            }
                            HorizontalDivider()
                            TextButton({ open(Editor.Confirm("删除「${draft.name}」的全部课次及调课记录？", CourseEdit.Delete(course.id))) }) {
                                Text("删除整门课程", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    })
            }
        }
        is Editor.Confirm -> AlertDialog(onDismissRequest = close, title = { Text("确认操作") },
            text = { Text(error ?: page.message) },
            confirmButton = { TextButton({ submit(page.edit) }, enabled = !saving) { Text("确认") } },
            dismissButton = { TextButton(close) { Text("取消") } })
        is Editor.Once -> {
            var slot by rememberSaveable(page) { mutableStateOf(page.slot) }
            var discard by remember(page) { mutableStateOf(false) }
            val cancel = { if (!saving) { if (slot != page.slot) discard = true else close() } }
            if (discard) DiscardChanges({ discard = false }, close)
            val extra = page.occurrence == null
            FormPageDialog(onDismissRequest = cancel, title = { Text(if (extra) "新增补课" else "只修改这一次") },
                text = {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        FormSection("调整课程")
                        Text(page.course.details.name)
                        if (!extra) Text("原安排 · ${page.slot.description()}")
                        DateField(slot.date, "上课日期") { slot = slot.copy(date = it) }
                        Text(week.term.weekOn(slot.date)?.let { "第${it}周 周${days[slot.date.dayOfWeek.value-1]}" } ?: "日期超出学期")
                        val limit = campusChoice(slot.campus, week.campus, slot.date, slot.firstPeriod, slot.lastPeriod, slot.fixed) {
                            slot = slot.copy(campus = it)
                        }
                        SlotFields(slot.firstPeriod, slot.lastPeriod, slot.room, limit, slot.fixed,
                            slot.copy(fixed = null).time(week.campus), { slot = slot.copy(fixed = it) }) { a, b, room ->
                            slot = slot.copy(firstPeriod = a, lastPeriod = b, room = room)
                        }
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                }, confirmButton = {
                    Button({
                        submit(if (page.occurrence == null) CourseEdit.Extra(page.course.id, slot)
                            else CourseEdit.Move(page.course.id, page.occurrence, slot))
                    }, modifier = Modifier.widthIn(min = 112.dp).heightIn(min = 48.dp), enabled = !saving && week.term.weekOn(slot.date) != null && slot.fixed?.valid != false && (extra || slot != page.slot)) { Text(if (saving) "保存中…" else "保存调整") }
                }, dismissButton = { TextButton(cancel) { Text("取消") } })
        }
        is Editor.Form -> {
            val course = page.course
            val initial = rememberSaveable(page) { course?.details ?: CourseDraft("", listOf(page.seed ?: seed)) }
            var draft by rememberSaveable(page) { mutableStateOf(initial) }
            var discard by remember(page) { mutableStateOf(false) }
            val cancel = { if (!saving) { if (draft != initial) discard = true else close() } }
            if (discard) DiscardChanges({ discard = false }, close)
            FormPageDialog(onDismissRequest = cancel, title = { Text(if (course == null) "添加课程" else "编辑整门课") },
                text = {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {

                        OutlinedTextField(draft.name, { draft = draft.copy(name = it) }, Modifier.fillMaxWidth(), label = { Text("课程名称") }, singleLine = true)
                        OutlinedTextField(draft.teacher.orEmpty(), { draft = draft.copy(teacher = it) }, Modifier.fillMaxWidth(), label = { Text("老师") }, singleLine = true)
                        draft.meetings.forEachIndexed { i, m ->
                            fun update(value: Meeting) {
                                draft = draft.copy(meetings = draft.meetings.toMutableList().apply { set(i, value) })
                            }
                            HorizontalDivider()
                            FormSection("上课时段 ${i+1}")
                            ChoiceRow(days.map { "周$it" }, m.day.value) { val day = DayOfWeek.of(it)
                                update(m.copy(day = day, weeks = if (week.term.firstMonday.with(day) < week.term.startsOn) m.weeks - 1 else m.weeks)) }
                            val sample = m.weeks.firstOrNull { it == week.week } ?: m.weeks.minOrNull() ?: week.week
                            val date = week.term.firstMonday.plusWeeks(sample - 1L).with(m.day)
                            val limit = campusChoice(m.campus, week.campus, date, m.firstPeriod, m.lastPeriod, m.fixed) {
                                update(m.copy(campus = it))
                            }
                            SlotFields(m.firstPeriod, m.lastPeriod, m.room, limit, m.fixed,
                                LessonSlot(date, m.firstPeriod, m.lastPeriod, campus = m.campus).time(week.campus),
                                { update(m.copy(fixed = it)) }) { a, b, room ->
                                update(m.copy(firstPeriod = a, lastPeriod = b, room = room))
                            }
                            var customWeeks by remember(i) { mutableStateOf(false) }
                            val allowed = all.filter { n -> week.term.firstMonday.plusWeeks(n - 1L).with(m.day) >= week.term.startsOn }.toSet()
                            var showWeeks by remember(i) { mutableStateOf(false) }
                            TextButton({ showWeeks = !showWeeks }) {
                                Text("上课周次 · " + when {
                                m.weeks.isEmpty() -> "尚未选择"
                                m.weeks == allowed -> "全部教学周"
                                m.weeks == all.teachingWeeks(WeekPattern.ODD).intersect(allowed) -> "全部单周"
                                m.weeks == all.teachingWeeks(WeekPattern.EVEN).intersect(allowed) -> "全部双周"
                                else -> m.weeks.compactWeeks() + " 周"
                            } + if (showWeeks) " ▴" else " ▾")
                            }
                            if (showWeeks || m.weeks.isEmpty()) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                WeekPattern.entries.forEach { mode ->
                                    TextButton({ update(m.copy(weeks = all.teachingWeeks(mode).intersect(allowed))); customWeeks = false }) {
                                        Text(when (mode) { WeekPattern.ALL -> "全选"; WeekPattern.ODD -> "单周"; WeekPattern.EVEN -> "双周" })
                                    }
                                }
                                TextButton(enabled = week.week in 1..week.term.weekCount, onClick = { update(m.copy(weeks = setOf(week.week).intersect(allowed))); customWeeks = false }) { Text("仅第${week.week}周") }
                                TextButton({ customWeeks = !customWeeks }) { Text(if (customWeeks) "收起自定义" else "自定义周次") }
                            }
                            if (customWeeks && (showWeeks || m.weeks.isEmpty())) all.chunked(5).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    row.forEach { w ->
                                        val on = w in m.weeks
                                        Surface(onClick = { update(m.copy(weeks = if (on) m.weeks - w else m.weeks + w)) },
                                            enabled = on || w in allowed, modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.small,
                                            color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant) {
                                            Box(Modifier.heightIn(min = 48.dp), contentAlignment = androidx.compose.ui.Alignment.Center) { Text("$w") }
                                        }
                                    }
                                    repeat(5-row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                            if (draft.meetings.size > 1 || course?.changes.isNullOrEmpty()) TextButton({
                                draft = draft.copy(pendingWeeks = if (draft.meetings.size == 1) initial.pendingWeeks.orEmpty() else null, meetings = draft.meetings.filterIndexed { j, _ -> j != i })
                            }) { Text(if (draft.meetings.size == 1) "暂不排课" else "移除时段 ${i+1}") }
                        }
                        draft.pendingWeeks?.let { weeks ->
                            OutlinedTextField(weeks, { draft = draft.copy(pendingWeeks = it.take(100)) },
                                Modifier.fillMaxWidth(), label = { Text("未排课 · 周次（可选）") }, singleLine = true)
                        }
                        OutlinedButton({ draft = draft.copy(pendingWeeks = null, meetings = draft.meetings + seed) }, Modifier.fillMaxWidth()) { Text("＋ 添加上课时间") }
                        HorizontalDivider()
                        CourseInfoFields(draft.info) { draft = draft.copy(info = it) }
                        if (course?.schoolName != null) Text("同步时保留手动修改")
                    }
                }, confirmButton = {
                    Column {
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Button({ submit(if (course == null) CourseEdit.Add(draft) else CourseEdit.Update(course.id, draft)) },
                            modifier = Modifier.widthIn(min = 112.dp).heightIn(min = 48.dp),
                            enabled = !saving && draft != initial && draft.info.validCredits && draft.name.isNotBlank() && draft.meetings.all { it.fixed?.valid != false && it.weeks.isNotEmpty() }) { Text(if (saving) "保存中…" else "保存课程") }
                    }
                }, dismissButton = { TextButton(cancel) { Text("取消") } })
        }
    }
}

@Composable
private fun ChoiceRow(labels: List<String>, selected: Int, change: (Int) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        labels.forEachIndexed { i, label ->
            FilterChip(i + 1 == selected, { change(i+1) }, { Text(label) },
                modifier = Modifier.widthIn(min = 48.dp))
        }
    }
}

@Composable
private fun PeriodPicker(label: String, selected: Int, limit: Int, modifier: Modifier = Modifier,
                         change: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton({ expanded = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("第 $selected 节 ▾")
            }
            DropdownMenu(expanded, { expanded = false }, Modifier.heightIn(max = 320.dp)) {
                (1..limit).forEach { number ->
                    DropdownMenuItem({ Text((if (number == selected) "✓ " else "") + "第 $number 节") }, {
                        expanded = false
                        change(number)
                    })
                }
            }
        }
    }
}

@Composable
private fun SlotFields(first: Int, last: Int, room: String?, limit: Int,
                       fixed: ClassTime?, initial: ClassTime?, setTime: (ClassTime?) -> Unit,
                       change: (Int, Int, String) -> Unit) {
    var lastTime by rememberSaveable { mutableStateOf(fixed) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(fixed == null, { if (fixed != null) { lastTime = fixed; setTime(null) } }, { Text("按节次") })
        FilterChip(fixed != null, {
            if (fixed == null) setTime(lastTime ?: initial ?: ClassTime(java.time.LocalTime.of(8, 0), java.time.LocalTime.of(9, 35)))
        }, { Text("自定义时间") })
    }
    if (fixed != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ClockField(fixed.start, "开始", Modifier.weight(1f)) { setTime(fixed.copy(start = it, end = shiftedEnd(fixed.start, fixed.end, it))) }
            ClockField(fixed.end, "结束", Modifier.weight(1f)) { setTime(fixed.copy(end = it)) }
        }
        if (!fixed.valid) Text("结束时间需晚于开始时间", color = MaterialTheme.colorScheme.error)
    } else BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 280.dp || LocalDensity.current.fontScale > 1.4f) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PeriodPicker("开始节次", first, limit, Modifier.fillMaxWidth()) { change(it, maxOf(it, last), room.orEmpty()) }
                PeriodPicker("结束节次", last, limit, Modifier.fillMaxWidth()) { change(minOf(it, first), it, room.orEmpty()) }
            }
        } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PeriodPicker("开始节次", first, limit, Modifier.weight(1f)) { change(it, maxOf(it, last), room.orEmpty()) }
            PeriodPicker("结束节次", last, limit, Modifier.weight(1f)) { change(minOf(it, first), it, room.orEmpty()) }
        }
    }
    OutlinedTextField(room.orEmpty(), { change(first, last, it) }, Modifier.fillMaxWidth(), label = { Text("教室") }, singleLine = true)
}


@Composable
private fun campusChoice(selected: Campus?, default: Campus, date: LocalDate, first: Int, last: Int,
                         fixed: ClassTime?, select: (Campus?) -> Unit): Int {
    var showCampus by remember { mutableStateOf(false) }
    TextButton({ showCampus = !showCampus }) {
        Text("校区 · " + (selected?.label() ?: "跟随课表（${default.label()}）") + if (showCampus) " ▴" else " ▾")
    }
    if (showCampus) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected == null, { select(null) }, { Text("跟随课表（${default.label()}）") })
        Campus.entries.forEach { campus ->
            FilterChip(campus == selected, { select(campus) }, { Text(campus.label()) })
        }
    }
    val periods = (selected ?: default).scheduleOn(date).periods
    if (fixed != null) return periods.size
    if (last > periods.size) Text("该校区仅有 ${periods.size} 节，请重新选择结束节次", color = MaterialTheme.colorScheme.error)
    else Text("$date · ${periods[first-1].start}–${periods[last-1].end}", style = MaterialTheme.typography.bodySmall)
    return periods.size
}


internal fun CourseInfo.summary() = listOf(
    "学分" to credits, "课程代码" to code, "教学班" to teachingClass,
    "考核方式" to assessment, "备注" to notes
).filter { it.second.isNotBlank() }.joinToString("\n") { "${it.first}  ${it.second}" }

@Composable
internal fun CourseInfoText(info: CourseInfo) {
    val text = info.summary()
    if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun CourseInfoFields(info: CourseInfo, change: (CourseInfo) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    TextButton({ expanded = !expanded }, Modifier.fillMaxWidth()) { Text(if (expanded) "收起更多信息" else "更多信息") }
    if (!expanded) {
        CourseInfoText(info)
        return
    }
    OutlinedTextField(info.credits, { change(info.copy(credits = it)) }, Modifier.fillMaxWidth(), label = { Text("学分") },
        singleLine = true, isError = !info.validCredits, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
    if (!info.validCredits) Text("请填写非负数字，例如 2.5", color = MaterialTheme.colorScheme.error)
    OutlinedTextField(info.code, { change(info.copy(code = it)) }, Modifier.fillMaxWidth(), label = { Text("课程代码") }, singleLine = true)
    OutlinedTextField(info.teachingClass, { change(info.copy(teachingClass = it)) }, Modifier.fillMaxWidth(), label = { Text("教学班") }, singleLine = true)
    OutlinedTextField(info.assessment, { change(info.copy(assessment = it)) }, Modifier.fillMaxWidth(), label = { Text("考核方式") }, singleLine = true)
    OutlinedTextField(info.notes, { change(info.copy(notes = it)) }, Modifier.fillMaxWidth(), label = { Text("备注") }, minLines = 2, maxLines = 5)
}
