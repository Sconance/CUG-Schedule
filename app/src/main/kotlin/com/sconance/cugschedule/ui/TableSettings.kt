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
internal fun TableSettings(state: ScheduleUiState, table: Timetable,
                           close: () -> Unit, openTable: () -> Unit,
                           copyTable: () -> Unit, deleteTable: () -> Unit,
                           saved: Boolean, save: (TableEdit.Configure) -> Unit) {
    val t = table.term
    var name by rememberSaveable { mutableStateOf(table.name) }
    var start by rememberSaveable { mutableStateOf(t.startDate) }
    var count by rememberSaveable { mutableStateOf(t.weekCount.toString()) }
    var campus by rememberSaveable { mutableStateOf(table.campus) }
    val default = state.catalog.defaultId == table.id
    var makeDefault by rememberSaveable { mutableStateOf(default) }
    val originalWeek = t.weekOn(state.today)
    var manual by rememberSaveable { mutableStateOf(t.calibratedMonday != null && originalWeek != null) }
    var number by rememberSaveable { mutableStateOf(originalWeek?.toString().orEmpty()) }
    var calibrationEdited by rememberSaveable { mutableStateOf(false) }
    val weeks = count.toIntOrNull()
    val correction = number.toIntOrNull()
    val keepAnchor = !calibrationEdited && start == t.startDate && t.calibratedMonday != null
    val valid = name.isNotBlank() && weeks != null && weeks > 0 && (!manual || correction != null && correction in 1..weeks)
    val base = t.copy(startDate = start, weekCount = weeks?.takeIf { it > 0 } ?: 1, calibratedMonday = null)
    val term = if (keepAnchor) base.copy(calibratedMonday = t.calibratedMonday)
        else if (manual && valid) base.calibrate(state.today, correction!!) else base
    val saving = state.tableResult == TableResult.Saving
    val dirty = name.trim() != table.name || start != t.startDate || weeks != t.weekCount ||
        campus != table.campus || makeDefault != default || calibrationEdited
    var discard by remember { mutableStateOf(false) }
    fun requestClose() { if (!saving) { if (dirty) discard = true else close() } }
    BackHandler { requestClose() }
    if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text("放弃未保存的修改？") },
        confirmButton = { TextButton(close) { Text("放弃修改") } },
        dismissButton = { TextButton({ discard = false }) { Text("继续编辑") } })
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(::requestClose, enabled = !saving) { Text("‹ 课表管理") }
            Spacer(Modifier.weight(1f))
            TextButton(openTable, enabled = !saving && !dirty) { Text("打开课表") }
        }
        Text("课表详情", style = MaterialTheme.typography.headlineMedium)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("基本信息", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("课表名称") }, singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(makeDefault, { makeDefault = it }, enabled = !default && !saving)
                Text(if (default) "当前默认课表" else "设为启动默认课表")
            }
            HorizontalDivider()
            Text("学期与教学周", style = MaterialTheme.typography.titleMedium)
            DateButton(start) { start = it; manual = false; calibrationEdited = true }
            OutlinedTextField(count, { count = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth(),
                label = { Text("学期总周数") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("手动校准当前周", Modifier.weight(1f))
                Switch(manual, { manual = it; calibrationEdited = true })
            }
            if (manual) OutlinedTextField(number, { number = it.filter(Char::isDigit).take(3); calibrationEdited = true },
                label = { Text("今天是第几周") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            if (keepAnchor && !manual) TextButton({ calibrationEdited = true }) { Text("恢复按开学日计算") }
            if (valid) {
                Text("第一周周一 ${term.firstMonday} · 结束 ${term.endsOn}")
                Text(term.weekOn(state.today)?.let { "今天是第 $it 周" }
                    ?: if (state.today < term.startsOn) "尚未开学" else "学期已结束",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else Text("请填写有效名称和周数", color = MaterialTheme.colorScheme.error)
            HorizontalDivider()
            Text("校区与作息", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Campus.entries.forEach { c -> FilterChip(campus == c, { campus = c }, { Text(c.label()) }) }
            }
            val periods = campus.scheduleOn(state.today).periods
            Text(if (campus == Campus.FUTURE_CITY) "全年固定作息" else "每年自 5 月 1 日、10 月 1 日起调整作息时间")
            Text("今日作息 · 共 ${periods.size} 节")
            var expand by remember { mutableStateOf(false) }
            TextButton({ expand = !expand }) { Text(if (expand) "收起节次时间" else "查看完整节次时间") }
            if (expand) periods.forEach { p -> Text("第 ${p.number} 节   ${p.start}–${p.end}") }
            Text("常规课程跟随教学周，调课、补课和考试保留实际日期。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider()
            Text("课表操作", style = MaterialTheme.typography.titleMedium)
            if (dirty) Text("先保存当前设置，再复制或打开课表。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(copyTable, Modifier.fillMaxWidth(), enabled = !saving && !dirty) { Text("复制课表") }
            TextButton(deleteTable, Modifier.fillMaxWidth(), enabled = !saving && !dirty) {
                Text("删除课表", color = MaterialTheme.colorScheme.error)
            }
        }
        (state.tableResult as? TableResult.Failed)?.let {
            Text(when (it.issue) {
                TableIssue.DUPLICATE_NAME -> "已存在同名课表，请更换名称"
                TableIssue.EMPTY_NAME -> "请填写课表名称"
                TableIssue.PERIOD_LIMIT -> "有第 11 或 12 节课程，请先调整节次再切换校区"
                TableIssue.OUTSIDE_TERM -> "已有课程超出学期，请核对开学日及总周数"
                TableIssue.ADJUSTMENT -> "调补课超出范围或与原课重叠，请先核对安排"
                else -> "未保存，请检查设置后重试"
            }, color = MaterialTheme.colorScheme.error)
        }
        if (saved && !dirty) Text("设置已保存", color = MaterialTheme.colorScheme.primary)
        Button({
            save(TableEdit.Configure(table.id, start, weeks!!, campus,
                correction.takeIf { manual && !keepAnchor }, state.today, makeDefault,
                name = name, preserveCalibration = keepAnchor))
        }, Modifier.fillMaxWidth(), enabled = valid && !saving && dirty) { Text(if (saving) "保存中" else "保存设置") }
    }
}
