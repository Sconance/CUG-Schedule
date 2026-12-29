@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sconance.cugschedule.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.importer.CalendarFile
import com.sconance.cugschedule.importer.CugSource
import com.sconance.cugschedule.importer.Exam
import com.sconance.cugschedule.presentation.ScheduleAction
import com.sconance.cugschedule.presentation.ScheduleUiState
import java.time.LocalDate
import com.sconance.cugschedule.data.ExamBook
import com.sconance.cugschedule.data.forWeek
import com.sconance.cugschedule.data.courseConflicts
import com.sconance.cugschedule.presentation.WeekContent

@Composable
fun ImportHost(state: ScheduleUiState, send: (ScheduleAction) -> Unit, loadWeek: suspend (String, Int) -> WeekSchedule) {
    val resolver = LocalContext.current.applicationContext.contentResolver
    var exams by rememberSaveable { mutableStateOf(false) }
    val active = state.catalog.tables.find { it.id == state.activeTableId }
    val context = LocalContext.current.applicationContext
    val book = remember { ExamBook(context) }
    var revision by remember { mutableIntStateOf(0) }
    val lists = remember(state.catalog, revision) { runCatching { book.read(state.catalog.tables) } }
    var manage by rememberSaveable { mutableStateOf(false) }
    var initialDetail by rememberSaveable { mutableStateOf<String?>(null) }
    var initialExam by remember { mutableStateOf<Exam?>(null) }
    var tablesFromSettings by rememberSaveable { mutableStateOf(false) }
    var hubFromSettings by rememberSaveable { mutableStateOf(false) }
    var shareFromSettings by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var hub by rememberSaveable { mutableStateOf(false) }
    var examImport by rememberSaveable { mutableStateOf(false) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    var browser by remember { mutableStateOf(false) }
    var source by remember { mutableStateOf<ScheduleSource?>(null) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) source = CalendarFile(resolver, it)
    }
    fun openTables(detail: String? = null, fromSettings: Boolean = false) {
        send(ScheduleAction.ClearTableResult)
        initialDetail = detail; tablesFromSettings = fromSettings; manage = true; settings = false
    }
    if (manage) {
        PageMotion(Modifier.fillMaxSize()) { TableManager(state, send, initialDetail) { opened ->
            manage = false; initialDetail = null; settings = tablesFromSettings && !opened; tablesFromSettings = false
        } }
        return
    }
    if (exams) {
        if (lists.isFailure) {
            AlertDialog(onDismissRequest = { exams = false; examImport = false }, title = { Text("考试表读取失败，原数据已保留") },
                confirmButton = { TextButton({ revision++; exams = false; examImport = false }) { Text("返回") } })
        } else key(active?.id) {
            ExamScreen(active, state.catalog.tables, lists.getOrThrow(), loadWeek,
                { book.save(it); revision++ }, { book.remove(it); revision++ }, initialImport = examImport, initialExam = initialExam) {
                exams = false; examImport = false; initialExam = null
            }
        }
        return
    }
    if (settings) {
        PageMotion(Modifier.fillMaxSize()) { SettingsHub(state, { settings = false }, { openTables(fromSettings = true) },
            { settings = false; hubFromSettings = true; hub = true }, { settings = false; shareFromSettings = true; sharing = true }) }
        return
    }
    val forms = rememberSaveableStateHolder()
    val result = state.importState
    val close = {
        send(ScheduleAction.CloseImport)
        forms.removeState("target")
        source = null
        browser = false
        hub = result !is ImportState.Saved
        if (result is ImportState.Saved) hubFromSettings = false
    }
    when {
        result != null -> {
            val back = {
                if (result == ImportState.Saving) Unit
                else if (result is ImportState.Saved) close()
                else send(ScheduleAction.CloseImport)
            }
            BackHandler { back() }
            when (result) {
                is ImportState.Preview -> PreviewScreen(result.plan, back, send) { close(); hub = false; hubFromSettings = false }
                else -> Column(Modifier.safeDrawingPadding().padding(24.dp)) {
                    when (result) {
                        is ImportState.Saved -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("同步完成", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                            Text("新增 ${result.lessons} 次课 · 更新 ${result.choice.updates.size} 门 · 删除 ${result.choice.removals.size} 门 · 关联 ${result.choice.links.size} 门")
                        }
                        is ImportState.Failed -> Text(result.message)
                        else -> {
                            LinearProgressIndicator()
                            Text(if (result == ImportState.Saving) "正在保存" else "正在检查课表")
                        }
                    }
                    if (result is ImportState.Saved && active != null) {
                        Text("${active.name} · ${active.campus.label()} · 第一周周一 ${active.term.firstMonday} · 共 ${active.term.weekCount} 周")
                        Button({ close(); openTables(active.id) }) { Text("调整课表设置") }
                    }
                    if (result != ImportState.Saving) Button(onClick = back, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(if (result is ImportState.Saved) "查看课表" else "返回")
                    }
                }
            }
        }
        browser -> CugBrowser(close) { source = it; browser = false }
        source != null -> {
            BackHandler { close() }
            forms.SaveableStateProvider("target") {
                TargetScreen(state, close, source is CugSource) { target ->
                    source?.let { send(ScheduleAction.PreviewImport(it, target)) }
                }
            }
        }
        hub -> PageMotion(Modifier.fillMaxSize()) { ImportCenter(active, { hub = false; settings = hubFromSettings; hubFromSettings = false }, { browser = true },
            { file.launch(arrayOf("*/*")) }, { examImport = true; exams = true }) }
        else -> {
            val check = rememberConflictCheck()
            val ready = (state.content as? WeekContent.Ready)?.schedule
            if (sharing && active != null && ready != null) {
                val linked = remember(lists, active.id) {
                    lists.getOrNull()?.filter { active.id in it.targets }?.flatMap { it.rows }?.distinct()
                }
                PageMotion(Modifier.fillMaxSize()) { ShareScreen(active, ready, linked) { sharing = false; settings = shareFromSettings; shareFromSettings = false } }
                return
            }
            fun dispatch(action: ScheduleAction) {
                if (action !is ScheduleAction.EditCourse || active == null || ready == null ||
                    action.edit is CourseEdit.Cancel || action.edit is CourseEdit.Delete) {
                    send(action)
                    return
                }
                check.run({
                    courseConflicts(active, ready.courses, lists.getOrThrow(), action.edit)
                }) { confirmed ->
                    send(if (confirmed) ScheduleAction.EditCourse(CourseEdit.Confirmed(action.edit)) else action)
                }
            }
            MainPage(false, { exams = true }) {
                ScheduleScreen(state, ::dispatch, exams = { week ->
                    lists.getOrNull().orEmpty().forWeek(week.term.timetableId, week.monday)
                }, manageExams = { exams = true },
                    inspectExam = { initialExam = it; exams = true },
                    hasLinkedExams = lists.getOrNull().orEmpty().any { active?.id in it.targets && it.rows.isNotEmpty() },
                    quickImport = { hubFromSettings = false; hub = true },
                    quickTables = { openTables() },
                    quickSettings = { settings = true }) { dismiss ->
                    Column {
                        DropdownMenuItem({ Text("导入与同步") }, { dismiss(); hub = true })
                        DropdownMenuItem({ Text("分享课表") }, { dismiss(); sharing = true }, enabled = ready != null)
                        DropdownMenuItem({ Text("课表管理") }, { dismiss(); openTables() })
                    }
                }
            }
            ConflictDialog(check)
        }
    }
}

@Composable
private fun TargetScreen(state: ScheduleUiState, close: () -> Unit, school: Boolean, preview: (ImportTarget) -> Unit) {
    val tables = state.catalog.tables
    var id by rememberSaveable { mutableStateOf(state.activeTableId) }
    var name by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf((state.term?.startDate ?: state.today).toString()) }
    var count by rememberSaveable { mutableStateOf((state.term?.weekCount ?: 20).toString()) }
    var campus by rememberSaveable { mutableStateOf(tables.find { it.id == id }?.campus ?: Campus.NANWANGSHAN) }
    val start = runCatching { LocalDate.parse(date) }.getOrNull()
    val weeks = count.toIntOrNull()
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp)) {
        TextButton(onClick = close) { Text("‹ 取消导入") }
        Text("导入到哪张课表？", style = MaterialTheme.typography.headlineSmall)
        Text("选择已有课表会先比对课程，也可新建课表。",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(tables, key = { it.id }) { table ->
                Card(onClick = { id = table.id }, modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = if (id == table.id)
                        MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.padding(14.dp)) {
                        Text((if (id == table.id) "✓ " else "") + table.name, style = MaterialTheme.typography.titleMedium)
                        Text("${table.campus.label()} · ${table.term.startDate} · ${table.term.weekCount} 周")
                    }
                }
            }
            item {
                OutlinedButton(onClick = { id = null }, Modifier.fillMaxWidth()) {
                    Text(if (id == null) "✓ 新建课表" else "＋ 新建课表")
                }
            }
            if (id == null) item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FormSection("新建课表")
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("课表名称") }, singleLine = true)
                    DateButton(start ?: state.today) { date = it.toString() }
                    OutlinedTextField(count, { count = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth(),
                        label = { Text("学期总周数") }, singleLine = true, isError = weeks == null || weeks <= 0)
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Campus.entries.forEach { option ->
                            FilterChip(campus == option, { campus = option }, label = { Text(option.label()) })
                        }
                    }
                }
            }
        }
        Button(onClick = {
            val target = id?.let { ImportTarget.Existing(it) }
                ?: ImportTarget.New(TableEdit.Create(name, start!!, weeks!!, campus))
            preview(target)
        }, modifier = Modifier.fillMaxWidth(), enabled = id != null ||
            (start != null && weeks != null && weeks > 0 && name.isNotBlank())) {
            Text(if (school && id != null) "比对并预览同步" else "预览并检查冲突")
        }
    }
}

internal fun Campus.label() = if (this == Campus.FUTURE_CITY) "未来城" else "南望山"

private fun ImportedLesson.label() =
    "${slot.date} 第 ${slot.firstPeriod}–${slot.lastPeriod} 节 · " +
        listOfNotNull(name, teacher, slot.campus?.label() ?: "跟随课表", slot.room).joinToString(" · ") +
        info.summary().let { if (it.isBlank()) "" else "\n$it" }

@Composable
private fun PreviewScreen(plan: ImportPreview, back: () -> Unit, send: (ScheduleAction) -> Unit, done: () -> Unit) {
    var include by remember(plan) { mutableStateOf(false) }
    var choice by remember(plan) { mutableStateOf(SyncChoice()) }
    val flagged = remember(plan) { plan.revisions.filter { it.conflicts.isNotEmpty() }.map { it.before.id }.toSet() }
    val additions = remember(plan) { plan.courses(true).size }
    val conflicts = remember(plan) {
        flagged.size + plan.conflicting.distinctBy { it.name to it.teacher }.size
    }
    val count = remember(plan, include) { plan.selected(include).size }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
        TextButton(onClick = back) { Text("返回选择课表") }
        Text(plan.table.name + " · " + plan.table.campus.label(), style = MaterialTheme.typography.titleLarge)
        Text("待新增 $additions 门 · 可更新 ${plan.revisions.size} 门 · 可删除 ${plan.missing.size} 门")
        Text("冲突 $conflicts 门 · 重复跳过 ${plan.duplicates.size} 次")
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(plan.warnings) { Text(it, color = MaterialTheme.colorScheme.error) }
            items(plan.revisions) { change ->
                val id = change.before.id
                Pick("更新 · ${change.after.name}", id, choice.updates, include || id !in flagged) {
                    choice = choice.copy(updates = it)
                }
                Text("本地  " + change.before.details.name + " · " + change.before.details.summary())
                Text("教务  " + change.after.summary())
                change.conflicts.forEach {
                    Text("冲突 · " + it.incoming.label() + "\n与 " + it.other.label(),
                        color = MaterialTheme.colorScheme.error)
                }
            }
            if (plan.missing.isNotEmpty()) item {
                Text("以下课程未在本次教务结果中出现。请核对学期，确认退课后再勾选删除。", color = MaterialTheme.colorScheme.error)
            }
            items(plan.missing) { old ->
                Pick("删除 · ${old.details.name}  ${old.details.summary()}", old.id, choice.removals) {
                    choice = choice.copy(removals = it)
                }
            }
            if (plan.linkable.isNotEmpty()) item {
                Text("旧版课程与教务完全一致。仅勾选需要今后跟随教务更新的课程。")
            }
            items(plan.linkable) { old ->
                Pick("关联 · ${old.details.name}  ${old.details.summary()}", old.id, choice.links) {
                    choice = choice.copy(links = it)
                }
            }
            items(plan.conflicts) {
                Text("冲突 · " + it.incoming.label() + "\n" +
                    (if (it.otherIsExisting) "已有 " else "本批 ") + it.other.label(),
                    color = MaterialTheme.colorScheme.error)
            }
            items(plan.lessons) {
                Text((if (!include && it in plan.conflicting) "跳过 · " else "") + it.label())
            }
            items(plan.duplicates) { Text("重复，跳过 · " + it.label()) }
        }
        if (conflicts > 0) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Checkbox(include, {
                include = it
                if (!it) choice = choice.copy(updates = choice.updates - flagged)
            })
            Text("允许冲突课程并存，更新仍需勾选")
        }
        Text("将新增 $count 次课 · 更新 ${choice.updates.size} 门 · 删除 ${choice.removals.size} 门 · 关联 ${choice.links.size} 门")
        val noChanges = additions == 0 && plan.revisions.isEmpty() && plan.missing.isEmpty() && plan.linkable.isEmpty()
        if (noChanges) {
            Text("没有需要同步的课程。", color = MaterialTheme.colorScheme.primary)
            Button(done, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("返回课表") }
        } else Button(onClick = { send(ScheduleAction.ConfirmImport(include, choice)) },
            enabled = count > 0 || choice != SyncChoice(), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(if (choice.removals.isEmpty()) "确认导入" else "确认导入并删除 ${choice.removals.size} 门课")
        }
    }
}

private fun CourseDraft.summary() = listOfNotNull(teacher, info.summary().takeIf { it.isNotBlank() }, meetings.joinToString("；") {
    "周${"一二三四五六日"[it.day.value - 1]} ${it.firstPeriod}–${it.lastPeriod}节 " +
        "${it.weeks.sorted().joinToString(",")}周 ${it.campus?.label() ?: "跟随课表"} ${it.room.orEmpty()}"
}).joinToString(" · ")

@Composable
private fun Pick(label: String, id: String, selected: Set<String>, enabled: Boolean = true,
                 change: (Set<String>) -> Unit) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Checkbox(id in selected, { change(if (it) selected + id else selected - id) }, enabled = enabled)
        Text(label, style = MaterialTheme.typography.titleSmall)
    }
}
