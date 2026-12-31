@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sconance.cugschedule.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clipToBounds
import com.sconance.cugschedule.contract.Term
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import com.sconance.cugschedule.importer.*
import java.time.LocalDate
import java.time.DayOfWeek

@Composable
internal fun MainPage(exams: Boolean, switch: () -> Unit, content: @Composable () -> Unit) {
    val glass = LocalGlass.current
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Keep the stationary ridges separate from moving weeks and the navigation bar.
        if (glass) Spacer(Modifier.matchParentSize().graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
        }.mountains())
        MainPageContent(exams, switch, content)
    }
}

@Composable
private fun MainPageContent(exams: Boolean, switch: () -> Unit, content: @Composable () -> Unit) {
    val glass = LocalGlass.current
    Column(Modifier.fillMaxSize().navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally) {
        PageMotion(Modifier.weight(1f).fillMaxWidth()) { content() }
        Surface(Modifier.fillMaxWidth(if (glass) .76f else 1f).padding(start = 10.dp, end = 10.dp, bottom = 5.dp),
            shape = RoundedCornerShape(if (glass) 36.dp else 24.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = if (glass) .84f else 1f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        NavigationBar(windowInsets = WindowInsets(0), containerColor = Color.Transparent,
            modifier = Modifier.height(64.dp), tonalElevation = 0.dp) {
            listOf("课表", "考试表").forEachIndexed { index, label ->
                val selected = exams == (index == 1)
                NavigationBarItem(selected, { if (!selected) switch() }, label = { Text(label) }, icon = {
                    val ink = LocalContentColor.current
                    Canvas(Modifier.size(24.dp)) {
                        val u = size.width / 24
                        fun line(a: Int,b: Int,c: Int,d: Int) =
                            drawLine(ink, Offset(a*u,b*u),Offset(c*u,d*u),1.7f*u)
                        drawRoundRect(ink, Offset(3*u,3*u), Size(18*u,18*u), CornerRadius(3*u), style = Stroke(1.7f*u))
                        if (index == 0) {
                            line(3,9,21,9); line(3,15,21,15); line(9,9,9,21); line(15,9,15,21)
                        } else {
                            line(7,8,17,8); line(7,12,10,12); line(10,15,13,18); line(13,18,18,12)
                        }
                    }
                })
            }
        }
    }
    }
}

internal val examColumnOrder = listOf("kcmc","kssj","cdmc","cdxqmc","zwh","ksfs","ksmc","ksbz") +
    (examFields.keys - setOf("kcmc","kssj","cdmc","cdxqmc","zwh","ksfs","ksmc","ksbz"))
internal val essentialExamColumns = setOf("kcmc","kssj","cdmc","zwh")
internal fun selectedExamColumns(selected: Set<String>?): List<String> =
    examColumnOrder.filter { it in (selected ?: essentialExamColumns) }
        .ifEmpty { examColumnOrder.filter { it in essentialExamColumns } }
private fun widthOf(id: String, compact: Boolean) = if (compact) when (id) {
    "kcmc" -> 102; "kssj" -> 130; "cdmc" -> 104; "zwh" -> 68
    "ksbz","jxbmc","jxbzc" -> 155
    else -> 100
} else when (id) {
    "kssj","kcmc","ksbz","jxbmc","jxbzc" -> 168
    "zwh","xqmmc","cxbj" -> 76
    else -> 112
}

@Composable
internal fun ExamColumnFilter(initial: Set<String>, close: () -> Unit, save: (Set<String>) -> Unit) {
    var selected by remember { mutableStateOf(initial) }
    var discard by remember { mutableStateOf(false) }
    val cancel = { if (selected != initial) discard = true else close() }
    FormPageDialog(onDismissRequest = cancel, title = { Text("选择显示字段") },
        confirmButton = { Button({ save(selected) }, modifier = Modifier.widthIn(min = 112.dp).heightIn(min = 48.dp), enabled = selected.isNotEmpty()) { Text("应用筛选") } },
        dismissButton = { TextButton(cancel) { Text("取消") } },
        text = {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("只影响列表显示，完整考试信息仍可点开查看。", style = MaterialTheme.typography.bodyMedium)
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton({ selected = essentialExamColumns }) { Text("仅常用") }
                    TextButton({ selected = examColumnOrder.toSet() }) { Text("全选") }
                    TextButton({ selected = emptySet() }) { Text("清空") }
                }
                Text("已选 ${selected.size} / ${examColumnOrder.size}", style = MaterialTheme.typography.labelMedium)
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(examColumnOrder) { _, id ->
                        val checked = id in selected
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.small).clickable {
                            selected = if (checked) selected - id else selected + id
                        }.padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked, { value -> selected = if (value) selected + id else selected - id })
                            Text(examFields.getValue(id), Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        })
    ExitConfirmation(discard, { discard = false }, close)
}

@Composable
internal fun ExamRows(rows: List<Exam>, visibleColumns: List<String> = selectedExamColumns(null), now:java.time.LocalDateTime=java.time.LocalDateTime.now(), inspect: (List<Exam>) -> Unit) {
    fun Modifier.examStatus(e:Exam):Modifier = if(e.timed()?.let { it.date.atTime(it.end)<=now }==true) this.then(Modifier.graphicsLayer { alpha=.62f }) else this
    val columns = selectedExamColumns(visibleColumns.toSet())
    if (LocalGlass.current) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(rows) { _, exam ->
                val scheme = MaterialTheme.colorScheme
                Surface(Modifier.fillMaxWidth().examStatus(exam).clickable { inspect(listOf(exam)) },
                    shape = RoundedCornerShape(20.dp), color = scheme.surface.copy(alpha = .84f),
                    border = BorderStroke(1.dp, scheme.surface)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        val date = exam.timed()?.date
                        if ("kssj" in columns) {
                            Column(Modifier.padding(end = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(date?.let { it.monthValue.toString() + "月" } ?: "待定", color = scheme.primary)
                                if (date != null) Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.headlineSmall)
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            columns.forEach { id ->
                                val value = exam.fields[id].orEmpty().ifBlank { "—" }
                                if (id == "kcmc") Text(value, fontWeight = FontWeight.Bold)
                                else Text(examFields.getValue(id) + "  " + value, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = columns.size <= 4
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val minWidth = columns.sumOf { widthOf(it, compact) }.dp * scale
        val extra = if (maxWidth > minWidth) (maxWidth - minWidth) / columns.size.toFloat() else 0.dp
        fun colWidth(id: String) = widthOf(id, compact).dp * scale + extra
        val total = maxOf(minWidth, maxWidth)
        key(columns) {
            Column(Modifier.fillMaxHeight().horizontalScroll(rememberScrollState()).width(total)) {
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer)) {
                    columns.forEach { id ->
                        Text(examFields.getValue(id), Modifier.width(colWidth(id)).padding(horizontal = 6.dp, vertical = 8.dp),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 15.sp)
                    }
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    itemsIndexed(rows) { index, exam ->
                        Row(Modifier.fillMaxWidth().examStatus(exam).background(if (index % 2 == 0) MaterialTheme.colorScheme.surface
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .55f))
                            .clickable { inspect(listOf(exam)) }, verticalAlignment = Alignment.CenterVertically) {
                            columns.forEach { id ->
                                val value = exam.fields[id].orEmpty().ifBlank { "—" }
                                Text(if (id == "kssj") value.replace("(", "\n(") else value,
                                    Modifier.width(colWidth(id)).padding(horizontal = 6.dp, vertical = 9.dp),
                                    maxLines = 4, overflow = TextOverflow.Ellipsis,
                                    fontSize = 12.sp, lineHeight = 16.sp,
                                    fontWeight = if (id == "kcmc") FontWeight.SemiBold else FontWeight.Normal)
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .6f))
                    }
                }
            }
        }
    }
}

internal fun examWeeks(rows: List<Exam>) = rows.mapNotNull { it.timed() }
    .sortedWith(compareBy({ it.date }, { it.start })).groupBy { it.date.with(DayOfWeek.MONDAY) }

internal data class ExamWeekRange(val first: LocalDate, val last: LocalDate) {
    fun initial(today: LocalDate) = today.with(DayOfWeek.MONDAY).coerceIn(first, last)
    fun firstUseful(today: LocalDate, scheduled: Set<LocalDate>): LocalDate {
        val current = initial(today)
        if (current in scheduled) return current
        return scheduled.filter { it >= current }.minOrNull()
            ?: scheduled.filter { it < current }.maxOrNull() ?: current
    }
}
internal fun examWeekRange(rows: List<Exam>, term: Term?, today: LocalDate): ExamWeekRange {
    val mondays = examWeeks(rows).keys + listOfNotNull(term?.firstMonday, term?.endsOn?.with(DayOfWeek.MONDAY))
    val current = today.with(DayOfWeek.MONDAY)
    return ExamWeekRange(mondays.minOrNull() ?: current, mondays.maxOrNull() ?: current)
}
internal data class ExamAxis(val firstHour: Int, val lastHour: Int) {
    val hours get() = lastHour - firstHour
    fun offset(time: java.time.LocalTime) = time.toSecondOfDay() / 3600f - firstHour
}
internal fun examAxis(rows: List<TimedExam>): ExamAxis =
    ExamAxis(minOf(8, rows.minOfOrNull { it.start.hour } ?: 8),
        maxOf(22, rows.maxOfOrNull { (it.end.toSecondOfDay() + 3599) / 3600 } ?: 22))

internal fun overlappingExamGroups(day: List<TimedExam>): List<List<TimedExam>> {
    val groups = mutableListOf<MutableList<TimedExam>>()
    var end: java.time.LocalTime? = null
    for (exam in day.sortedBy { it.start }) {
        if (end == null || exam.start >= end) {
            groups.add(mutableListOf())
            end = exam.end
        } else if (exam.end > end) end = exam.end
        groups.last().add(exam)
    }
    return groups
}

@Composable
internal fun ExamWeek(rows: List<Exam>, showRows: () -> Unit, inspect: (List<Exam>) -> Unit,
                      term: Term? = null) {
    val today = LocalDate.now()
    val groups = remember(rows) { examWeeks(rows) }
    val range = remember(rows, term, today) {
        val base = examWeekRange(rows, term, today)
        val anchor = today.with(DayOfWeek.MONDAY)
        ExamWeekRange(minOf(base.first, anchor.minusWeeks(52000)), maxOf(base.last, anchor.plusWeeks(52000)))
    }
    var mondayText by rememberSaveable(range.first.toString(), range.last.toString()) {
        mutableStateOf(range.firstUseful(today, groups.keys).toString())
    }
    val monday = LocalDate.parse(mondayText).coerceIn(range.first, range.last)
    val timed = groups[monday].orEmpty()
    val unknown = rows.size - groups.values.sumOf { it.size }
    val scheme = MaterialTheme.colorScheme
    val teachingWeek = term?.weekOn(monday.plusDays(6)) ?: term?.weekOn(monday)
    val nextExamWeek = groups.keys.firstOrNull { it > monday }
    var showJump by remember { mutableStateOf(false) }
    if (showJump) AlertDialog(onDismissRequest = { showJump = false }, title = { Text("跳转考试周") },
        confirmButton = { TextButton({ mondayText = range.initial(today).toString(); showJump = false }) { Text("回到本周") } },
        dismissButton = { TextButton({ showJump = false }) { Text("关闭") } }, text = {
            LazyColumn(Modifier.heightIn(max = 350.dp)) {
                if (groups.isEmpty()) item { Text("暂无已确定时间的考试") }
                itemsIndexed(groups.keys.toList()) { _, date ->
                    TextButton({ mondayText = date.toString(); showJump = false }, Modifier.fillMaxWidth()) {
                        Text("$date · ${groups.getValue(date).size} 场考试")
                    }
                }
            }
        })
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ mondayText = monday.minusWeeks(1).toString() }, enabled = monday > range.first,
                modifier = Modifier.size(48.dp), contentPadding = PaddingValues(0.dp)) { Text("‹", fontSize = 22.sp) }
            Column(Modifier.weight(1f).clickable { showJump = true }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${monday.monthValue}/${monday.dayOfMonth}–${monday.plusDays(6).monthValue}/${monday.plusDays(6).dayOfMonth}  ▾",
                    fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 16.sp)
                Text((teachingWeek?.let { "第 $it 周 · " } ?: "") + "${timed.size} 场考试",
                    fontSize = 11.sp, lineHeight = 13.sp, color = scheme.onSurfaceVariant)
            }
            if (nextExamWeek != null && timed.isEmpty()) TextButton({
                mondayText = nextExamWeek.toString()
            }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("下场考试", fontSize = 12.sp) }
            TextButton({ mondayText = monday.plusWeeks(1).toString() }, enabled = monday < range.last,
                modifier = Modifier.size(48.dp), contentPadding = PaddingValues(0.dp)) { Text("›", fontSize = 22.sp) }
        }
        if (unknown > 0) Text("$unknown 场时间待定 · 查看表格", Modifier.fillMaxWidth().clickable(onClick = showRows)
            .padding(horizontal = 6.dp, vertical = 2.dp), color = scheme.primary, fontSize = 11.sp)
        val count = (java.time.temporal.ChronoUnit.WEEKS.between(range.first, range.last) + 1).toInt()
        val selectedPage = java.time.temporal.ChronoUnit.WEEKS.between(range.first, monday).toInt()
        WeekPager(count, selectedPage, { mondayText = range.first.plusWeeks(it.toLong()).toString() },
            Modifier.weight(1f).fillMaxWidth()) { page ->
            val date = range.first.plusWeeks(page.toLong())
            ExamWeekGrid(date, today, groups[date].orEmpty(), inspect)
        }
    }
}

@Composable
private fun ExamWeekGrid(monday: LocalDate, today: LocalDate, timed: List<TimedExam>, inspect: (List<Exam>) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val axis = remember(timed) { examAxis(timed) }
    val side = 35.dp
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${monday.monthValue}月", Modifier.width(side), fontSize = 10.sp)
            repeat(7) { d ->
                val date = monday.plusDays(d.toLong())
                val active = date == today
                Column(Modifier.weight(1f).background(if (active) scheme.primaryContainer else Color.Transparent,
                    RoundedCornerShape(7.dp)).padding(vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val ink = if (active) scheme.onPrimaryContainer else scheme.onSurfaceVariant
                    Text("一二三四五六日"[d].toString(), fontSize = 11.sp, lineHeight = 13.sp, color = ink)
                    Text("${date.monthValue}/${date.dayOfMonth}", fontSize = 11.sp, lineHeight = 14.sp,
                        color = ink, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        key(monday) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val hour = ((maxHeight - 13.dp) / axis.hours.toFloat()).coerceAtLeast(25.dp)
                val height = hour * axis.hours
                Row(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).height(height + 13.dp)) {
                    Box(Modifier.width(side).fillMaxHeight()) {
                        (axis.firstHour..axis.lastHour).forEach { h ->
                            Text("%02d:00".format(h), Modifier.offset(y = (hour * (h-axis.firstHour) - 3.dp).coerceAtLeast(0.dp)),
                                fontSize = 9.sp, lineHeight = 11.sp, color = scheme.onSurfaceVariant)
                        }
                    }
                    repeat(7) { d ->
                        val date = monday.plusDays(d.toLong())
                        val day = timed.filter { it.date == date }
                        val accent = if (scheme.surface.luminance() < .4f) Color(0xFFFF9889) else Color(0xFFB94A39)
                        val fill = androidx.compose.ui.graphics.lerp(accent, scheme.surface, .54f)
                        val ink = if (fill.luminance() > .18f) Color.Black else Color.White
                        Box(Modifier.weight(1f).height(height).border(.5.dp, scheme.outlineVariant)
                            .background(if (date == today) scheme.primaryContainer.copy(alpha = .20f) else scheme.surface.copy(alpha = .25f))
                            .clipToBounds()) {
                            (0..axis.hours).forEach { index ->
                                Box(Modifier.offset(y = hour * index).fillMaxWidth().height(.5.dp).background(scheme.outlineVariant))
                            }
                            overlappingExamGroups(day).forEach { cluster ->
                                val first = cluster.first()
                                val start = axis.offset(first.start)
                                val end = axis.offset(cluster.maxOf { it.end })
                                Column(Modifier.offset(y = hour * start).height(hour * (end-start)).fillMaxWidth()
                                    .padding(1.dp).background(fill, RoundedCornerShape(6.dp))
                                    .border(1.dp, accent.copy(alpha = .7f), RoundedCornerShape(6.dp))
                                    .clickable { inspect(cluster.map { it.exam }) }.padding(2.dp)) {
                                    Text(if (cluster.size > 1) "${cluster.size} 场重叠" else first.start.toString(),
                                        color = ink, fontSize = 9.sp, lineHeight = 11.sp, maxLines = 1)
                                    Text(first.exam.name, Modifier.weight(1f, fill = false), color = ink,
                                        fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 13.sp,
                                        overflow = TextOverflow.Ellipsis)
                                    if (cluster.size == 1) Text(listOfNotNull(first.exam.fields["cdmc"]?.takeIf { it.isNotBlank() },
                                        first.exam.fields["zwh"]?.takeIf { it.isNotBlank() }?.let { "座$it" }).joinToString("\n"),
                                        color = ink, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                if (timed.isEmpty()) Text("本周无考试", Modifier.align(Alignment.Center),
                    color = scheme.onSurfaceVariant, fontSize = 12.sp)
            }
        }
    }
}
@Composable
internal fun ExamDetail(rows: List<Exam>, close: () -> Unit, edit: (Exam) -> Unit, remove: (Exam) -> Unit) {
    FormPageDialog(onDismissRequest = close, title = { Text("考试详情") },
        confirmButton = {
            if (rows.size == 1) Button({ edit(rows.single()) }, Modifier.widthIn(min = 112.dp).heightIn(min = 48.dp)) { Text("编辑考试") }
            else TextButton(close) { Text("关闭") }
        }, dismissButton = { if (rows.size == 1) TextButton(close) { Text("关闭") } }, text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { exam ->
                    Text(exam.name, style = MaterialTheme.typography.titleMedium)
                    examColumnOrder.filter { it != "kcmc" }.forEach { id ->
                        exam.fields[id]?.takeIf { it.isNotBlank() }?.let { value ->
                            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.small).padding(12.dp)) {
                                Text(examFields.getValue(id), style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(value, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (rows.size > 1) TextButton({ edit(exam) }) { Text("编辑") }
                        TextButton({ remove(exam) }) { Text("删除本场", color = MaterialTheme.colorScheme.error) }
                    }
                    HorizontalDivider()
                }
            }
        })
}
