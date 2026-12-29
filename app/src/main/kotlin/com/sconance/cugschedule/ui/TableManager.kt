package com.sconance.cugschedule.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.presentation.*

private enum class Operation(val label: String) {
    CREATE("新建课表"), COPY("复制"), RENAME("重命名"), DELETE("删除")
}

@Composable
internal fun TableManager(state: ScheduleUiState, send: (ScheduleAction) -> Unit, close: () -> Unit) {
    var op by remember { mutableStateOf<Operation?>(null) }
    var source by remember { mutableStateOf<Timetable?>(null) }
    val busy = state.tableResult == TableResult.Saving
    fun choose(action: Operation?, table: Timetable? = null) {
        if (busy) return
        send(ScheduleAction.ClearTableResult)
        source = table
        op = action
    }
    LaunchedEffect(state.tableResult) {
        if (state.tableResult is TableResult.Saved) {
            val leave = op == Operation.CREATE || op == Operation.COPY
            choose(null)
            if (leave) close()
        }
    }
    BackHandler { if (!busy) close() }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row {
            TextButton(close, enabled = !busy) { Text("返回") }
            TextButton({ choose(Operation.CREATE) }, enabled = !busy) { Text("＋ 新建课表") }
        }
        Text("课表管理", style = MaterialTheme.typography.headlineMedium)
        state.catalog.tables.forEach { table ->
            val default = table.id == state.catalog.defaultId
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text(table.name + if (table.id == state.activeTableId) " · 当前" else "", style = MaterialTheme.typography.titleMedium)
            Text("${table.campus.label()} · ${table.term.startDate} · ${table.term.weekCount}周" + if (default) " · 默认" else "")
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton({ send(ScheduleAction.SelectTable(table.id)); close() }, enabled = !busy) { Text("打开") }
                if (!default) TextButton({ send(ScheduleAction.EditTable(TableEdit.SetDefault(table.id))) }, enabled = !busy) { Text("设为默认") }
                for (action in listOf(Operation.RENAME, Operation.COPY, Operation.DELETE)) {
                    TextButton({ choose(action, table) }, enabled = !busy) { Text(action.label) }
                }
            }
        }
        if (op == null && state.tableResult is TableResult.Failed) Text("操作失败，请重试")
    }
    op?.let { action ->
        val old = source
        var name by remember(action) { mutableStateOf(when (action) {
            Operation.RENAME -> old!!.name
            Operation.COPY -> "${old!!.name} 副本"
            else -> ""
        }) }
        var date by remember { mutableStateOf(state.term?.startDate ?: state.today.minusDays(state.today.dayOfWeek.value - 1L)) }
        var weeks by remember { mutableStateOf((state.term?.weekCount ?: 20).toString()) }
        var campus by remember { mutableStateOf(state.catalog.tables.find { it.id == state.activeTableId }?.campus ?: Campus.NANWANGSHAN) }
        AlertDialog(onDismissRequest = { choose(null) }, title = { Text(action.label) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (action == Operation.DELETE) Text("确认删除「${old!!.name}」及全部课程和调课记录？此操作无法撤销。独立考试表仍会保留。")
                else OutlinedTextField(name, { name = it }, label = { Text("课表名称") }, singleLine = true)
                if (action == Operation.COPY) Text("复制学期、校区、课程和调课记录。显示偏好和考试关联可单独设置。")
                if (action == Operation.CREATE) {
                    DateButton(date) { date = it }
                    OutlinedTextField(weeks, { weeks = it.filter(Char::isDigit).take(3) }, label = { Text("总周数") }, singleLine = true)
                    Row { Campus.entries.forEach { c -> FilterChip(campus == c, { campus = c }, { Text(c.label()) }) } }
                }
                (state.tableResult as? TableResult.Failed)?.let {
                    Text(if (it.issue == TableIssue.DUPLICATE_NAME) "已有同名课表" else "操作失败，请检查后重试",
                        color = MaterialTheme.colorScheme.error)
                }
            }
        }, confirmButton = {
            TextButton({
                send(ScheduleAction.EditTable(when (action) {
                    Operation.CREATE -> TableEdit.Create(name, date, weeks.toInt(), campus)
                    Operation.COPY -> TableEdit.Copy(old!!.id, name)
                    Operation.RENAME -> TableEdit.Rename(old!!.id, name)
                    Operation.DELETE -> TableEdit.Delete(old!!.id)
                }))
            }, enabled = !busy && (action == Operation.DELETE || name.isNotBlank()) &&
                (action != Operation.CREATE || (weeks.toIntOrNull() ?: 0) > 0)) {
                Text(if (action == Operation.DELETE) "确认删除" else "保存")
            }
        }, dismissButton = { TextButton({ choose(null) }, enabled = !busy) { Text("取消") } })
    }
}
