package com.sconance.cugschedule.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sconance.cugschedule.importer.*
import java.time.LocalDate
import java.time.DayOfWeek

@Composable
internal fun MainPage(exams: Boolean, switch: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        Box(Modifier.weight(1f)) { content() }
        NavigationBar(windowInsets = WindowInsets(0), containerColor = MaterialTheme.colorScheme.surface) {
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

private val columns = listOf("kcmc","kssj","cdmc","cdxqmc","zwh","ksfs","ksmc","ksbz") +
    (examFields.keys - setOf("kcmc","kssj","cdmc","cdxqmc","zwh","ksfs","ksmc","ksbz"))
private fun widthOf(id: String) = when (id) {
    "kssj","kcmc","ksbz","jxbmc","jxbzc" -> 188
    "zwh","xqmmc","cxbj" -> 88
    else -> 130
}

@Composable
internal fun ExamRows(rows: List<Exam>, inspect: (List<Exam>) -> Unit) {
    val width = columns.sumOf(::widthOf).dp
    Column(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).width(width)) {
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer)) {
            columns.forEach { id ->
                Text(examFields.getValue(id), Modifier.width(widthOf(id).dp).padding(10.dp),
                    fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            itemsIndexed(rows) { index, exam ->
                Row(Modifier.fillMaxWidth().background(if (index % 2 == 0) Color.White else Color(0xfff3f5fb))
                    .clickable { inspect(listOf(exam)) }, verticalAlignment = Alignment.CenterVertically) {
                    columns.forEach { id ->
                        val value = exam.fields[id].orEmpty().ifBlank { "—" }
                        Text(if (id == "kssj") value.replace("(", "\n(") else value,
                            Modifier.width(widthOf(id).dp).padding(10.dp), maxLines = 3,
                            overflow = TextOverflow.Ellipsis, fontSize = 14.sp,
                            fontWeight = if (id == "kcmc") FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}

internal fun examWeeks(rows: List<Exam>) = rows.mapNotNull { it.timed() }
    .sortedWith(compareBy({ it.date }, { it.start })).groupBy { it.date.with(DayOfWeek.MONDAY) }

@Composable
internal fun ExamWeek(rows: List<Exam>, showRows: () -> Unit, inspect: (List<Exam>) -> Unit) {
    val groups = remember(rows) { examWeeks(rows) }
    val weeks = groups.keys.toList()
    val today = LocalDate.now()
    var index by remember(rows) {
        mutableIntStateOf(weeks.indexOfFirst { it.plusDays(6) >= today }.let { if (it < 0) weeks.lastIndex else it })
    }
    Column {
        val unknown = rows.size - groups.values.sumOf { it.size }
        if (unknown > 0) TextButton(showRows) { Text("$unknown 场时间未确定，查看表格") }
        if (weeks.isEmpty()) return@Column
        val monday = weeks[index]
        val timed = groups.getValue(monday)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ index-- }, enabled = index > 0) { Text("上一考周") }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$monday 起", fontWeight = FontWeight.SemiBold)
                Text("考试周 ${index+1}/${weeks.size} · ${timed.size} 场", fontSize = 12.sp)
            }
            TextButton({ index++ }, enabled = index < weeks.lastIndex) { Text("下一考周") }
        }
        Row {
            Spacer(Modifier.width(39.dp))
            repeat(7) { d ->
                val date = monday.plusDays(d.toLong())
                Column(Modifier.weight(1f).background(if (date == today) Color(0xffe4e8ff) else Color.Transparent),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("一二三四五六日"[d].toString(), fontSize = 13.sp)
                    Text("${date.monthValue}/${date.dayOfMonth}", fontSize = 12.sp)
                }
            }
        }
        val first = timed.minOf { it.start.hour }
        val last = timed.maxOf { it.end.hour + 1 }
        val hour = 88.dp
        val height = hour * (last-first) + 54.dp
        key(monday) {
            Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 10.dp)) {
                for (h in first until last) Row(Modifier.offset(y = hour * (h-first))) {
                    Text("%02d:00".format(h), Modifier.width(39.dp), fontSize = 11.sp)
                    HorizontalDivider(Modifier.padding(top = 10.dp))
                }
                Row(Modifier.height(height).padding(start = 39.dp, top = 10.dp)) {
                    repeat(7) { d ->
                        val day = timed.filter { it.date == monday.plusDays(d.toLong()) }
                        Box(Modifier.weight(1f).fillMaxHeight().border(.5.dp, Color(0xffe8ebf3))) {
                            fun top(e: TimedExam) = (e.start.toSecondOfDay()/60-first*60)*88f/60
                            fun bottom(e: TimedExam) = maxOf(top(e)+48f, (e.end.toSecondOfDay()/60-first*60)*88f/60)
                            day.forEach { e ->
                                val clashes = day.filter { top(it) < bottom(e) && bottom(it) > top(e) }
                                Column(Modifier.offset(y = top(e).dp).height((bottom(e)-top(e)).dp).fillMaxWidth()
                                    .padding(1.dp).background(Color(0xffb93620), RoundedCornerShape(7.dp))
                                    .clickable { inspect(clashes.map { it.exam }) }.padding(3.dp)) {
                                    Text(if (clashes.size > 1) "${clashes.size}场" else e.start.toString(),
                                        color = Color.White, fontSize = 11.sp, lineHeight = 14.sp)
                                    Text(e.exam.name, Modifier.weight(1f, fill = false), color = Color.White,
                                        fontWeight = FontWeight.Bold, fontSize = 12.sp, lineHeight = 15.sp, overflow = TextOverflow.Ellipsis)
                                    Text(listOfNotNull(e.exam.fields["cdmc"], e.exam.fields["zwh"]?.takeIf { it.isNotBlank() }?.let { "${it}号" }).joinToString("\n"), color = Color.White, fontSize = 11.sp,
                                        lineHeight = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ExamDetail(rows: List<Exam>, close: () -> Unit, edit: (Exam) -> Unit, remove: (Exam) -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text("考试详情") },
        confirmButton = { TextButton(close) { Text("关闭") } }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                rows.forEach { exam ->
                    Text(exam.name, style = MaterialTheme.typography.titleMedium)
                    columns.drop(1).forEach { id ->
                        exam.fields[id]?.takeIf { it.isNotBlank() }?.let { Text("${examFields[id]}  $it") }
                    }
                    Row {
                        TextButton({ edit(exam) }) { Text("编辑") }
                        TextButton({ remove(exam) }) { Text("删除本场", color = MaterialTheme.colorScheme.error) }
                    }
                    HorizontalDivider()
                }
            }
        })
}
