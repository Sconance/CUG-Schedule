package com.sconance.cugschedule.ui

import android.app.DatePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.presentation.*
import java.time.LocalDate

@Composable
internal fun DateButton(date: LocalDate, select: (LocalDate) -> Unit) {
    val context = LocalContext.current
    OutlinedButton({
        DatePickerDialog(context, { _, year, month, day ->
            select(LocalDate.of(year, month + 1, day))
        }, date.year, date.monthValue - 1, date.dayOfMonth).show()
    }, Modifier.fillMaxWidth()) { Text("开学日期   $date   ·   修改") }
}

@Composable
internal fun TableSettings(state: ScheduleUiState, table: Timetable, send: (ScheduleAction) -> Unit, close: () -> Unit) {
    val t = table.term
    var start by rememberSaveable { mutableStateOf(t.startDate) }
    var count by rememberSaveable { mutableStateOf(t.weekCount.toString()) }
    var campus by rememberSaveable { mutableStateOf(table.campus) }
    val default = state.catalog.defaultId == table.id
    var makeDefault by rememberSaveable { mutableStateOf(default) }
    var manual by rememberSaveable { mutableStateOf(t.calibratedMonday != null && state.currentWeek != null) }
    var number by rememberSaveable { mutableStateOf(state.currentWeek?.toString().orEmpty()) }
    val weeks = count.toIntOrNull()
    val correction = number.toIntOrNull()
    val valid = weeks != null && weeks > 0 && (!manual || correction != null && correction in 1..weeks)
    val base = t.copy(startDate = start, weekCount = weeks?.takeIf { it > 0 } ?: 1, calibratedMonday = null)
    val term = if (manual && valid) base.calibrate(state.today, correction!!) else base
    val saving = state.tableResult == TableResult.Saving
    LaunchedEffect(state.tableResult) {
        if (state.tableResult is TableResult.Saved) { send(ScheduleAction.ClearTableResult); close() }
    }
    BackHandler { if (!saving) close() }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("课表设置", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            TextButton(close, enabled = !saving) { Text("取消") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("当前课表 · ${table.name}", style = MaterialTheme.typography.titleMedium)
            if (state.catalog.tables.size > 1) {
                Text("切换课表会放弃未保存的修改")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.catalog.tables.forEach { other ->
                        FilterChip(other.id == table.id, { send(ScheduleAction.SelectTable(other.id)) },
                            { Text(other.name) }, enabled = !saving && other.id != table.id)
                    }
                }
            }
            if (!default) Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(makeDefault, { makeDefault = it }); Text("启动时默认打开这张课表")
            }
            DateButton(start) { start = it; manual = false }
            OutlinedTextField(count, { count = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth(),
                label = { Text("学期总周数") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("手动校准当前周", Modifier.weight(1f))
                Switch(manual, { manual = it })
            }
            if (manual) OutlinedTextField(number, { number = it.filter(Char::isDigit).take(3) },
                label = { Text("今天是第几周") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            if (valid) {
                Text("第一周周一 ${term.firstMonday} · 结束 ${term.endsOn}")
                Text(term.weekOn(state.today)?.let { "今天是第 $it 周" }
                    ?: if (state.today < term.startsOn) "尚未开学" else "学期已结束")
            } else Text("请填写有效周数，当前周不能超过总周数", color = MaterialTheme.colorScheme.error)
            HorizontalDivider()
            Text("校区与作息", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Campus.entries.forEach { c -> FilterChip(campus == c, { campus = c }, { Text(c.label()) }) }
            }
            val periods = campus.scheduleOn(state.today).periods
            Text(if (campus == Campus.FUTURE_CITY) "全年固定作息" else "5–9 月夏季作息，其余月份冬季作息")
            Text("今日作息 · 第 1 节 ${periods.first().start} · 第 5 节 ${periods[4].start} · 共 ${periods.size} 节")
            Text("常规课程跟随教学周。调课、补课和考试保留实际日期。")
        }
        (state.tableResult as? TableResult.Failed)?.let {
            Text(when (it.issue) {
                TableIssue.PERIOD_LIMIT -> "有第 11 或 12 节课程，请先调整节次再切换校区"
                TableIssue.OUTSIDE_TERM -> "已有课程超出学期，请核对开学日及总周数"
                TableIssue.ADJUSTMENT -> "调补课超出范围或与原课重叠，请先核对安排"
                else -> "未保存，请检查设置后重试"
            }, color = MaterialTheme.colorScheme.error)
        }
        Button({
            send(ScheduleAction.EditTable(TableEdit.Configure(table.id, start, weeks!!, campus,
                correction.takeIf { manual }, state.today, makeDefault)))
        }, Modifier.fillMaxWidth(), enabled = valid && !saving) { Text(if (saving) "保存中" else "保存并查看课表") }
    }
}
