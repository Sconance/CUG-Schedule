package com.sconance.cugschedule.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.contract.*
import java.time.DayOfWeek
import java.time.LocalDate

internal sealed interface Editor {
    data object All : Editor
    data class Form(val course: Course?, val seed: Meeting? = null) : Editor
    data class Once(val course: Course, val slot: LessonSlot, val occurrence: String?) : Editor
    data class Confirm(val message: String, val edit: CourseEdit) : Editor
}

private fun LessonSlot.description() = "$date 第$firstPeriod–${lastPeriod}节 ${campus?.label() ?: "跟随课表"} ${room.orEmpty()}"

@Composable
internal fun CourseEditor(page: Editor, week: WeekSchedule, result: CourseResult?,
                         open: (Editor?) -> Unit, submit: (CourseEdit) -> Unit) {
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
    val seed = Meeting(DayOfWeek.MONDAY, 1, 2, setOf(week.week))
    when (page) {
        Editor.All -> AlertDialog(onDismissRequest = close, title = { Text("课程管理") },
            confirmButton = { TextButton({ open(Editor.Form(null, seed)) }) { Text("添加课程") } },
            dismissButton = { TextButton(close) { Text("关闭") } }, text = {
                LazyColumn {
                    if (week.courses.isEmpty()) item { Text("当前课表还没有课程") }
                    items(week.courses.sortedBy { it.details.name }, key = { it.id }) { course ->
                        val draft = course.details
                        Text(draft.name, style = MaterialTheme.typography.titleMedium)
                        draft.teacher?.let { Text(it) }
                        CourseInfoText(draft.info)
                        draft.meetings.forEach { m ->
                            Text("周${days[m.day.value-1]} 第${m.firstPeriod}–${m.lastPeriod}节 ${(m.campus ?: week.campus).label()} ${m.room.orEmpty()} · ${m.weeks.sorted().joinToString(",")}周")
                        }
                        Row {
                            TextButton({ open(Editor.Form(course)) }) { Text("编辑") }
                            TextButton({ open(Editor.Once(course, LessonSlot(week.monday, 1, 2, null), null)) }) { Text("补课") }
                            TextButton({ open(Editor.Confirm("删除「${draft.name}」的全部课次及调课记录？", CourseEdit.Delete(course.id))) }) { Text("删除") }
                        }
                        course.records(week.term).forEach { record ->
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
                        HorizontalDivider(Modifier.padding(vertical = 10.dp))
                    }
                }
            })
        is Editor.Confirm -> AlertDialog(onDismissRequest = close, title = { Text("确认操作") },
            text = { Text(error ?: page.message) },
            confirmButton = { TextButton({ submit(page.edit) }, enabled = !saving) { Text("确认") } },
            dismissButton = { TextButton(close) { Text("取消") } })
        is Editor.Once -> {
            val context = LocalContext.current
            var slot by remember(page) { mutableStateOf(page.slot) }
            val extra = page.occurrence == null
            AlertDialog(onDismissRequest = close, title = { Text(if (extra) "新增补课" else "只修改这一次") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(page.course.details.name)
                        if (!extra) Text("原安排 · ${page.slot.description()}")
                        OutlinedButton({
                            val d = slot.date
                            DatePickerDialog(context, { _, y, m, day -> slot = slot.copy(date = LocalDate.of(y, m + 1, day)) },
                                d.year, d.monthValue - 1, d.dayOfMonth).show()
                        }) { Text("${slot.date} · 修改日期") }
                        Text(week.term.weekOn(slot.date)?.let { "第${it}周 周${days[slot.date.dayOfWeek.value-1]}" } ?: "日期超出学期")
                        val limit = CampusChoice(slot.campus, week.campus, slot.date, slot.firstPeriod, slot.lastPeriod) {
                            slot = slot.copy(campus = it)
                        }
                        SlotFields(slot.firstPeriod, slot.lastPeriod, slot.room, limit) { a, b, room ->
                            slot = slot.copy(firstPeriod = a, lastPeriod = b, room = room)
                        }
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                }, confirmButton = {
                    TextButton({
                        submit(if (page.occurrence == null) CourseEdit.Extra(page.course.id, slot)
                            else CourseEdit.Move(page.course.id, page.occurrence, slot))
                    }, enabled = !saving && week.term.weekOn(slot.date) != null) { Text("保存") }
                }, dismissButton = { TextButton(close) { Text("取消") } })
        }
        is Editor.Form -> {
            val course = page.course
            var draft by remember(page) { mutableStateOf(course?.details ?: CourseDraft("", listOf(page.seed ?: seed))) }
            AlertDialog(onDismissRequest = close, title = { Text(if (course == null) "添加课程" else "编辑整门课") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(draft.name, { draft = draft.copy(name = it) }, label = { Text("课程名称") }, singleLine = true)
                        OutlinedTextField(draft.teacher.orEmpty(), { draft = draft.copy(teacher = it) }, label = { Text("老师") }, singleLine = true)
                        CourseInfoFields(draft.info) { draft = draft.copy(info = it) }
                        draft.meetings.forEachIndexed { i, m ->
                            fun update(value: Meeting) {
                                draft = draft.copy(meetings = draft.meetings.toMutableList().apply { set(i, value) })
                            }
                            HorizontalDivider()
                            Text("时段 ${i+1}", style = MaterialTheme.typography.titleMedium)
                            ChoiceRow(days.map { "周$it" }, m.day.value) { update(m.copy(day = DayOfWeek.of(it))) }
                            val sample = m.weeks.firstOrNull { it == week.week } ?: m.weeks.minOrNull() ?: week.week
                            val date = week.term.firstMonday.plusWeeks(sample - 1L).with(m.day)
                            val limit = CampusChoice(m.campus, week.campus, date, m.firstPeriod, m.lastPeriod) {
                                update(m.copy(campus = it))
                            }
                            SlotFields(m.firstPeriod, m.lastPeriod, m.room, limit) { a, b, room ->
                                update(m.copy(firstPeriod = a, lastPeriod = b, room = room))
                            }
                            Text("上课周次 · 可多选")
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                WeekPattern.entries.forEach { mode ->
                                    TextButton({ update(m.copy(weeks = all.teachingWeeks(mode))) }) {
                                        Text(when (mode) { WeekPattern.ALL -> "全选"; WeekPattern.ODD -> "单周"; WeekPattern.EVEN -> "双周" })
                                    }
                                }
                                TextButton({ update(m.copy(weeks = emptySet())) }) { Text("清空") }
                            }
                            all.chunked(5).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    row.forEach { w ->
                                        val on = w in m.weeks
                                        Surface(onClick = { update(m.copy(weeks = if (on) m.weeks - w else m.weeks + w)) },
                                            modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.small,
                                            color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant) {
                                            Box(Modifier.height(40.dp), contentAlignment = androidx.compose.ui.Alignment.Center) { Text("$w") }
                                        }
                                    }
                                    repeat(5-row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                            if (draft.meetings.size > 1) TextButton({
                                draft = draft.copy(meetings = draft.meetings.filterIndexed { j, _ -> j != i })
                            }) { Text("移除时段 ${i+1}") }
                        }
                        OutlinedButton({ draft = draft.copy(meetings = draft.meetings + seed) }) { Text("＋ 添加上课时间和地点") }
                        if (course?.schoolName != null) Text("保存修改后，教务同步会保留本地版本。")
                    }
                }, confirmButton = {
                    Column {
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        TextButton({ submit(if (course == null) CourseEdit.Add(draft) else CourseEdit.Update(course.id, draft)) },
                            enabled = !saving && draft.info.validCredits && draft.name.isNotBlank() && draft.meetings.all { it.weeks.isNotEmpty() }) { Text("保存") }
                    }
                }, dismissButton = { TextButton(close) { Text("取消") } })
        }
    }
}

@Composable
private fun ChoiceRow(labels: List<String>, selected: Int, change: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        labels.forEachIndexed { i, label -> FilterChip(i + 1 == selected, { change(i+1) }, { Text(label) }) }
    }
}

@Composable
private fun SlotFields(first: Int, last: Int, room: String?, limit: Int, change: (Int, Int, String) -> Unit) {
    val labels = (1..limit).map { "$it" }
    Text("开始 · 第 $first 节")
    ChoiceRow(labels, first) { change(it, maxOf(it, last), room.orEmpty()) }
    Text("结束 · 第 $last 节")
    ChoiceRow(labels, last) { change(minOf(it, first), it, room.orEmpty()) }
    OutlinedTextField(room.orEmpty(), { change(first, last, it) }, label = { Text("教室") }, singleLine = true)
}


@Composable
private fun CampusChoice(selected: Campus?, default: Campus, date: LocalDate, first: Int, last: Int,
                         select: (Campus?) -> Unit): Int {
    Text("上课校区")
    Column {
        FilterChip(selected == null, { select(null) }, { Text("跟随课表（${default.label()}）") })
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Campus.entries.forEach { campus ->
                FilterChip(campus == selected, { select(campus) }, { Text(campus.label()) })
            }
        }
    }
    val periods = (selected ?: default).scheduleOn(date).periods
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
    TextButton({ expanded = !expanded }) { Text(if (expanded) "收起课程信息" else "学分、课程代码、教学班、考核和备注 ▾") }
    if (!expanded) {
        CourseInfoText(info)
        return
    }
    OutlinedTextField(info.credits, { change(info.copy(credits = it)) }, label = { Text("学分") },
        singleLine = true, isError = !info.validCredits, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
    if (!info.validCredits) Text("请填写非负数字，例如 2.5", color = MaterialTheme.colorScheme.error)
    OutlinedTextField(info.code, { change(info.copy(code = it)) }, label = { Text("课程代码") }, singleLine = true)
    OutlinedTextField(info.teachingClass, { change(info.copy(teachingClass = it)) }, label = { Text("教学班") }, singleLine = true)
    OutlinedTextField(info.assessment, { change(info.copy(assessment = it)) }, label = { Text("考核方式") }, singleLine = true)
    OutlinedTextField(info.notes, { change(info.copy(notes = it)) }, label = { Text("备注") }, minLines = 2, maxLines = 5)
}
