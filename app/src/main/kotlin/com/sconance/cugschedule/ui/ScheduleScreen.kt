package com.sconance.cugschedule.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.presentation.ScheduleAction
import com.sconance.cugschedule.presentation.ScheduleUiState
import com.sconance.cugschedule.presentation.WeekContent

// Minimal integration screen. Replace the layout without changing the data source.
@Composable
fun ScheduleScreen(state: ScheduleUiState, onAction: (ScheduleAction) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().safeDrawingPadding(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Text(state.catalog.tables.find { it.id == state.activeTableId }?.name ?: "课程表", style = MaterialTheme.typography.headlineSmall) }
        state.term?.let { term ->
            item {
                Text("第 ${state.week} 周 / 共 ${term.weekCount} 周")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    OutlinedButton(
                        onClick = { onAction(ScheduleAction.SelectWeek(state.week - 1)) },
                        enabled = state.week > 1
                    ) { Text("上一周") }
                    OutlinedButton(
                        onClick = { onAction(ScheduleAction.SelectWeek(state.week + 1)) },
                        enabled = state.week < term.weekCount
                    ) { Text("下一周") }
                }
            }
        }
        when (val content = state.content) {
            WeekContent.Loading -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            WeekContent.NoTerms -> item { Text("尚未添加学期") }
            WeekContent.Error -> item {
                Text("课表加载失败")
                Button(onClick = { onAction(ScheduleAction.Retry) }) { Text("重试") }
            }
            is WeekContent.Ready -> {
                val week = content.schedule
                item { Text("${week.monday} 至 ${week.monday.plusDays(6)}") }
                if (week.lessons.isEmpty()) item { Text("本周无课") }
                items(week.lessons, key = { it.occurrenceId }) { lesson ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(lesson.name, style = MaterialTheme.typography.titleMedium)
                            Text("${lesson.date} · 第 ${lesson.firstPeriod}–${lesson.lastPeriod} 节")
                            lesson.room?.let { Text(it) }
                            lesson.teacher?.let { Text(it) }
                        }
                    }
                }
            }
        }
    }
}
