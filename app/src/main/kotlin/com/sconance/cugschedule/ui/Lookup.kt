package com.sconance.cugschedule.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.importer.*
import java.time.*

internal fun String.roomLabel(short: Boolean): String {
    if (!short) return this
    val raw = trim()
    val campus = listOf("未来城", "南望山").firstOrNull { raw.startsWith(it + "校区") } ?: return this
    val room = raw.removePrefix(campus + "校区").trimStart(' ', '　','-','·')
    return room.removePrefix(campus).trim().ifBlank { room.ifBlank { this } }
}

private val spaces = Regex("\\s+")

internal fun String.courseMatch(query: String): Boolean {
    val text = lowercase()
    return query.trim().lowercase().split(spaces).all { word ->
        text.contains(word) || (word.length >= 2 && word.all { it in '一'..'龥' } &&
            text.substringBefore('\n').let { title ->
                var i = 0
                title.any { if (it == word[i]) i++; i == word.length }
            })
    }
}

private data class Entry(val start: LocalTime, val end: LocalTime, val name: String,
    val info: String, val lesson: Lesson? = null, val exam: Exam? = null)

@Composable
internal fun DayAgenda(date: LocalDate, week: WeekSchedule, exams: List<Exam>, close: () -> Unit,
                       lesson: (Lesson) -> Unit, exam: (Exam) -> Unit) {
    val entries = remember(date, week, exams) {
        val lessons = week.lessons.filter { it.date == date }.mapNotNull { l ->
            val t = week.timeOf(l) ?: return@mapNotNull null
            val change = week.courses.find { it.id == l.courseId }?.changes?.find { it.occurrenceId == l.occurrenceId }
            val tag = when { change == null -> null; change.originalWeek == null -> "补课"; else -> "调课" }
            Entry(t.start, t.end, l.name, listOfNotNull(tag, (l.campus ?: week.campus).label(), l.room, l.teacher)
                .joinToString(" · "), lesson = l)
        }
        val tests = exams.mapNotNull { it.timed() }.filter { it.date == date }.map {
            Entry(it.start, it.end, "考试 · " + it.exam.name, it.exam.fields["cdmc"].orEmpty(), exam = it.exam)
        }
        (lessons + tests).sortedBy { it.start }
    }
    val changes = remember(date, week) {
        week.weekChanges.filter { it.original?.date == date && it.change.target?.date != date }
    }
    FormPageDialog(onDismissRequest = close, sheet = true,
        title = { Text("${date.monthValue}月${date.dayOfMonth}日 · 周" + "一二三四五六日"[date.dayOfWeek.value - 1]) },
        confirmButton = { TextButton(close) { Text("关闭") } }, text = {
            LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (entries.isEmpty() && changes.isEmpty()) item { Text("当天没有安排") }
                items(changes) { record ->
                    val status = record.change.target?.let { "已调至 ${it.date}" } ?: "停课"
                    Text("${record.course.details.name} · $status", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(entries) { item ->
                    Card(onClick = { close(); item.lesson?.let(lesson); item.exam?.let(exam) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("${item.start} – ${item.end}", color = MaterialTheme.colorScheme.primary)
                            Text(item.name, style = MaterialTheme.typography.titleMedium)
                            if (item.info.isNotBlank()) Text(item.info, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        })
}
