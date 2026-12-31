@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sconance.cugschedule.ui
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.presentation.*

private enum class Operation(val label: String) {
    CREATE("新建课表"), COPY("复制课表"), DELETE("删除课表")
}
@Composable
internal fun TableManager(state: ScheduleUiState, send: (ScheduleAction) -> Unit,
                          initialDetailId: String? = null, close: (Boolean) -> Unit) {
    var detailId by rememberSaveable { mutableStateOf(initialDetailId) }
    var op by remember { mutableStateOf<Operation?>(null) }
    var pendingSave by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    val busy = state.tableResult == TableResult.Saving
    val detail = state.catalog.tables.find { it.id == detailId }
    fun back() {
        if (!busy) {
            send(ScheduleAction.ClearTableResult)
            if (detailId != null) { detailId = null; saved = false } else close(false)
        }
    }
    fun choose(action: Operation?) {
        if (!busy) { send(ScheduleAction.ClearTableResult); op = action }
    }
    LaunchedEffect(state.tableResult) {
        val result = state.tableResult as? TableResult.Saved ?: return@LaunchedEffect
        when {
            pendingSave -> { pendingSave = false; saved = true }
            op == Operation.CREATE || op == Operation.COPY -> { detailId = result.id; saved = false }
            op == Operation.DELETE -> { detailId = null; saved = false }
        }
        op = null
        send(ScheduleAction.ClearTableResult)
    }
    BackHandler { back() }
    if (detail != null) key(detail.id, detail.name, detail.term, detail.campus, state.catalog.defaultId) {
        TableSettings(state, detail, ::back,
            { send(ScheduleAction.SelectTable(detail.id)); close(true) },
            { choose(Operation.COPY) }, { choose(Operation.DELETE) }, saved) {
            pendingSave = true
            send(ScheduleAction.EditTable(it))
        }
    } else Column(Modifier.fillMaxSize().mountains().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageTitle("课表管理", { close(false) }, !busy) {
            FilledTonalButton({ choose(Operation.CREATE) }, enabled = !busy) { Text("＋ 新建") }
        }
        var expanded by rememberSaveable { mutableStateOf(false) }
        if (state.catalog.tables.isEmpty()) Text("暂无课表，请新建或从教务导入。")
        listOf(false,true).forEach { archived ->
        val group=state.catalog.tables.filter { it.archived==archived }
        if(archived && group.isNotEmpty()) TextButton({ expanded=!expanded }) {
            Text("历史课表 · ${group.size} "+if(expanded) "▴" else "▾")
        }
        if(!archived || expanded) group.forEachIndexed { i,table ->
            val selected = table.id == state.activeTableId
            val default = table.id == state.catalog.defaultId
            Card(onClick = { if(archived) expanded=true else { send(ScheduleAction.SelectTable(table.id)); close(true) } },
                modifier = Modifier.fillMaxWidth(), enabled = !busy,
                colors = CardDefaults.cardColors(containerColor = if (selected)
                    MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text((if (selected) "✓ " else "") + table.name, style = MaterialTheme.typography.titleLarge)
                        Text(listOf(table.campus.label(), "${table.term.weekCount} 周", if (default) "默认" else "",
                            if (selected) "当前" else "").filter { it.isNotBlank() }.joinToString(" · "))
                        Text("${table.term.startsOn} – ${table.term.endsOn}", style = MaterialTheme.typography.bodySmall)
                    }
                    if(!archived) TextButton({ send(ScheduleAction.ClearTableResult); detailId = table.id; saved = false }, enabled = !busy) { Text("编辑") }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal=10.dp),horizontalArrangement=Arrangement.End) {
                    if(group.size>1) {
                        TextButton({send(ScheduleAction.EditTable(TableEdit.Move(table.id,-1)))},enabled=!busy && i>0){Text("上移")}
                        TextButton({send(ScheduleAction.EditTable(TableEdit.Move(table.id,1)))},enabled=!busy && i<group.lastIndex){Text("下移")}
                    }
                    if(!default) TextButton({
                        send(ScheduleAction.EditTable(TableEdit.Archive(table.id,!archived)))
                    },enabled=!busy){Text(if(archived) "恢复归档" else "归档")}
                    else Text("更换默认课表后可归档",Modifier.padding(12.dp),style=MaterialTheme.typography.bodySmall)
                }
            }
        }
        }
    }
    op?.let { action ->
        val old = detail
        var name by remember(action, old?.id) { mutableStateOf(if (action == Operation.COPY) "${old?.name} 副本" else "") }
        var userDate by remember(action) { mutableStateOf<java.time.LocalDate?>(null) }
        val date = userDate ?: LocalUpdates.current.semester.start
        var weeks by remember(action) { mutableStateOf((state.term?.weekCount ?: 20).toString()) }
        val preferred = defaultCampus()
        var campus by remember(action) { mutableStateOf(preferred) }
        val initial = remember(action, old?.id) { listOf(name, weeks, campus) }
        var discard by remember { mutableStateOf(false) }
        val cancel = {
            if (!busy) {
                if (userDate != null || initial != listOf(name, weeks, campus)) discard = true else choose(null)
            }
        }
        FormPageDialog(onDismissRequest = cancel, title = { Text(action.label) }, fullPage = action == Operation.CREATE, text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (action == Operation.DELETE) Text("确认删除「${old?.name}」及其课程、调课记录和显示设置？考试表将解除关联并保留。此操作无法撤销。")
                else OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("课表名称") }, singleLine = true)
                if (action == Operation.COPY) Text("复制学期、校区、课程、调课记录和显示设置。副本可独立修改，考试表需另行关联。")
                if (action == Operation.CREATE) {
                    DateButton(date) { userDate = it }
                    OutlinedTextField(weeks, { weeks = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth(), label = { Text("总周数") }, singleLine = true)
                    CampusPair(campus, preferred) { campus = it }
                }
                (state.tableResult as? TableResult.Failed)?.let {
                    Text(if (it.issue == TableIssue.DUPLICATE_NAME) "已有同名课表" else "操作失败，请检查后重试",
                        color = MaterialTheme.colorScheme.error)
                }
            }
        }, confirmButton = {
            Button({
                pendingSave = false
                send(ScheduleAction.EditTable(when (action) {
                    Operation.CREATE -> TableEdit.Create(name, date, weeks.toInt(), campus)
                    Operation.COPY -> TableEdit.Copy(old!!.id, name)
                    Operation.DELETE -> TableEdit.Delete(old!!.id)
                }))
            }, enabled = !busy && (action == Operation.DELETE || name.isNotBlank()) &&
                (action != Operation.CREATE || (weeks.toIntOrNull() ?: 0) > 0)) {
                Text(if (action == Operation.DELETE) "确认删除" else "保存")
            }
        }, dismissButton = { TextButton(cancel, enabled = !busy) { Text("取消") } })
        ExitConfirmation(discard, { discard = false }) { choose(null) }
    }
}
