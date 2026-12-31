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
import com.sconance.cugschedule.events
import com.sconance.cugschedule.scheduleNotices
import com.sconance.cugschedule.widgetRefresh
import com.sconance.cugschedule.presentation.ScheduleAction
import com.sconance.cugschedule.presentation.ScheduleUiState
import java.time.LocalDate
import com.sconance.cugschedule.data.ExamBook
import com.sconance.cugschedule.data.ExamTable
import com.sconance.cugschedule.data.indexByMonday
import com.sconance.cugschedule.data.courseConflicts
import com.sconance.cugschedule.data.importExamConflicts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import androidx.compose.foundation.rememberScrollState
import kotlinx.coroutines.withContext
import com.sconance.cugschedule.presentation.WeekContent

@Composable
fun ImportHost(state: ScheduleUiState, send: (ScheduleAction) -> Unit, loadWeek: suspend (String, Int) -> WeekSchedule, shortcut: String? = null, link: android.content.Intent? = null) {
    val resolver = LocalContext.current.applicationContext.contentResolver
    var exams by rememberSaveable { mutableStateOf(shortcut=="exams") }
    val active = state.catalog.tables.find { it.id == state.activeTableId }
    val context = LocalContext.current.applicationContext
    val book = remember { ExamBook(context) }
    var revision by remember { mutableIntStateOf(0) }
    var loaded by remember(state.catalog, revision) { mutableStateOf<Result<List<ExamTable>>?>(null) }
    val scope = rememberCoroutineScope()
    val catalog = state.catalog
    val pending = remember(catalog, revision) {
        scope.async(Dispatchers.IO, start = kotlinx.coroutines.CoroutineStart.LAZY) {
            runCatching { book.read(catalog.tables) }
        }
    }
    LaunchedEffect(pending) { loaded = pending.await() }
    val lists = loaded ?: Result.success(emptyList())
    val settingsScroll = rememberScrollState()
    val timetableScroll = rememberSaveable(active?.id, state.week) { mutableIntStateOf(0) }
    var fromSettings by rememberSaveable { mutableStateOf(shortcut?.takeIf { it=="add" }) }
    LaunchedEffect(Unit) { if(shortcut=="today") send(ScheduleAction.GoToToday) }
    fun changed() {
        context.scheduleNotices()
        context.sendBroadcast(widgetRefresh(context))
    }
    var manage by rememberSaveable { mutableStateOf(false) }
    var initialDetail by rememberSaveable { mutableStateOf<String?>(null) }
    var initialExam by rememberSaveable { mutableStateOf<Exam?>(null) }
    var linked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.content,loaded,active?.id) {
        if(linked || link?.action!="com.sconance.cugschedule.detail" || loaded==null) return@LaunchedEffect
        val origin=link.getStringExtra("source") ?: return@LaunchedEffect
        val event=link.getStringExtra("event")
        fun missing() {
            linked=true
            android.widget.Toast.makeText(context,"安排已变更，请查看最新课表",android.widget.Toast.LENGTH_SHORT).show()
        }
        val course=link.getStringExtra("course").orEmpty()
        if(course.isEmpty()) {
            val entry=lists.getOrNull()?.find { it.id==origin }
            initialExam=entry?.rows?.firstOrNull { row -> entry.copy(rows=listOf(row)).events().firstOrNull()?.let { it.id==event || it.legacyId==event }==true }
            if(initialExam==null) missing() else { linked=true;exams=true }
        } else {
            val week=(state.content as? WeekContent.Ready)?.schedule ?: return@LaunchedEffect
            val table=catalog.tables.find { it.id==origin } ?: return@LaunchedEffect missing()
            if(active?.id!=origin) { send(ScheduleAction.SelectTable(origin));return@LaunchedEffect }
            val date=runCatching { java.time.LocalDate.parse(link.getStringExtra("date")) }.getOrNull() ?: return@LaunchedEffect missing()
            val target=table.term.weekOn(date) ?: return@LaunchedEffect missing()
            if(week.week!=target) { send(ScheduleAction.SelectWeek(target));return@LaunchedEffect }
            if(week.courses.none { it.id==course }) return@LaunchedEffect missing()
            send(ScheduleAction.PickDate(date))
            linked=true
            fromSettings="detail/$course"
        }
    }
    var tablesFromSettings by rememberSaveable { mutableStateOf(false) }
    var semester by rememberSaveable { mutableStateOf(false) }
    var addingExam by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var hub by rememberSaveable { mutableStateOf(shortcut=="import") }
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
    if (loaded == null && (exams || sharing || state.importState is ImportState.Preview)) {
        DelayedProgress()
        return
    }
    if (semester && active != null) {
        fun finishSemester() { send(ScheduleAction.ClearTableResult); semester = false }
        LaunchedEffect(state.tableResult) { if (state.tableResult is TableResult.Saved) finishSemester() }
        TableSettings(state, active, ::finishSemester, {}, {}, {}, false, semesterOnly = true) {
            send(ScheduleAction.EditTable(it))
        }
        return
    }
    if (manage) {
        PageMotion(Modifier.fillMaxSize()) { TableManager(state, send, initialDetail) { opened ->
            manage = false; initialDetail = null; settings = tablesFromSettings && !opened; tablesFromSettings = false
        } }
        return
    }
    if (exams) {
        if (lists.isFailure) {
            AlertDialog(onDismissRequest = { exams = false; addingExam = false; examImport = false }, title = { Text("考试表读取失败，原数据已保留") },
                confirmButton = { TextButton({ revision++; exams = false; addingExam = false; examImport = false }) { Text("返回") } })
        } else key(active?.id) {
            ExamScreen(active, state.catalog.tables, lists.getOrThrow(), loadWeek,
                { updated ->
                    withContext(Dispatchers.IO) { book.save(updated) }
                    changed()
                    loaded = Result.success((lists.getOrThrow().filterNot { it.id == updated.id } + updated).sortedBy { it.name })
                }, { id ->
                    book.remove(id)
                    changed()
                    loaded = Result.success(lists.getOrThrow().filterNot { it.id == id })
                }, initialImport = examImport, initialExam = initialExam, initialAdd = addingExam,
                    preferredDate = state.pickedDate ?: state.today) {
                exams = false; addingExam = false; examImport = false; initialExam = null
            }
        }
        return
    }
    if (settings) {
        PageMotion(Modifier.fillMaxSize()) { SettingsHub(state, { settings = false }, { openTables(fromSettings = true) },
            { settings = false; fromSettings = "courses" }, { settings = false; fromSettings = "records" }, settingsScroll) }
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
                is ImportState.Preview -> {
                    val check = rememberConflictCheck()
                    PreviewScreen(result.plan, back, { action ->
                        check.run({ importExamConflicts(result.plan, action.includeConflicts, action.choice, lists.getOrThrow()) }) {
                            send(action)
                        }
                    }) { close(); hub = false }
                    ConflictDialog(check)
                }
                else -> Column(Modifier.fillMaxSize().mountains().safeDrawingPadding().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (result) {
                        is ImportState.Saved -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            MarkIcon(Mark.Import)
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
            forms.SaveableStateProvider("target") {
                TargetScreen(state, close, source is CugSource) { target ->
                    source?.let { send(ScheduleAction.PreviewImport(it, target)) }
                }
            }
        }
        hub -> PageMotion(Modifier.fillMaxSize()) { ImportCenter(active, { hub = false }, { browser = true },
            { file.launch(arrayOf("text/calendar", "application/ics", "text/x-vcalendar", "application/octet-stream")) }, { examImport = true; exams = true }) }
        else -> {
            val check = rememberConflictCheck()
            val ready = (state.content as? WeekContent.Ready)?.schedule
            if (sharing && active != null && ready != null) {
                val linked = remember(lists, active.id) {
                    lists.getOrNull()?.filter { !it.archived && active.id in it.targets }?.flatMap { it.rows }?.distinct()
                }
                PageMotion(Modifier.fillMaxSize()) { ShareScreen(active, ready, linked) { sharing = false } }
                return
            }
            fun dispatch(action: ScheduleAction) {
                if (action !is ScheduleAction.EditCourse || active == null || ready == null ||
                    action.edit is CourseEdit.Cancel || action.edit is CourseEdit.Delete) {
                    send(action)
                    return
                }
                check.run({
                    courseConflicts(active, ready.courses, (loaded ?: pending.await()).getOrThrow(), action.edit)
                }) { confirmed ->
                    send(if (confirmed) ScheduleAction.EditCourse(CourseEdit.Confirmed(action.edit)) else action)
                }
            }
            val byMonday = remember(lists, active?.id) {
                lists.getOrNull().orEmpty().indexByMonday(active?.id)
            }
            MainPage(false, { exams = true }) {
                ScheduleScreen(state, ::dispatch, exams = { week ->
                    byMonday[week.monday].orEmpty()
                }, manageExams = { exams = true },
                    inspectExam = { initialExam = it; exams = true },
                    hasLinkedExams = byMonday.isNotEmpty(), allExams=remember(byMonday){byMonday.values.flatten()},
                    quickImport = { hub = true },
                    quickTables = { openTables() },
                    editSemester = { send(ScheduleAction.ClearTableResult); semester = true },
                    addExam = { addingExam = true; exams = true },
                    quickSettings = { settings = true }, savedScroll = timetableScroll, editorFromSettings = fromSettings,
                    backToSettings = { settings = fromSettings in listOf("courses","records"); fromSettings = null }) { dismiss ->
                    Column {
                        DropdownMenuItem({ Text("导入与同步") }, { dismiss(); hub = true })
                        DropdownMenuItem({ Text("分享课表") }, { dismiss(); sharing = true }, enabled = ready != null)
                    }
                }
            }
            ConflictDialog(check)
        }
    }
}

@Composable
private fun TargetScreen(state: ScheduleUiState, close: () -> Unit, school: Boolean, preview: (ImportTarget) -> Unit) {
    val tables = state.catalog.tables.filterNot { it.archived }
    var id by rememberSaveable { mutableStateOf(state.activeTableId) }
    var name by rememberSaveable { mutableStateOf("") }
    val defaultDate = LocalUpdates.current.semester.start
    var userDate by rememberSaveable { mutableStateOf<String?>(null) }
    val date = userDate ?: defaultDate.toString()
    var count by rememberSaveable { mutableStateOf((state.term?.weekCount ?: 20).toString()) }
    val preferred = defaultCampus()
    var campus by rememberSaveable { mutableStateOf(preferred) }
    val start = runCatching { LocalDate.parse(date) }.getOrNull()
    val weeks = count.toIntOrNull()
    Column(Modifier.fillMaxSize().mountains().safeDrawingPadding().imePadding().padding(16.dp)) {
        var discard by remember { mutableStateOf(false) }
        val cancel = {
            if (name.isNotBlank() || userDate != null || count != (state.term?.weekCount ?: 20).toString() ||
                campus != preferred || id != state.activeTableId) discard = true else close()
        }
        BackHandler { cancel() }
        ExitConfirmation(discard, { discard = false }, close)
        PageTitle("选择目标课表", cancel)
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
                        Text("${table.campus.label()} · ${table.term.startsOn} · ${table.term.weekCount} 周")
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
                    DateButton(start ?: state.today) { userDate = it.toString() }
                    OutlinedTextField(count, { count = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth(),
                        label = { Text("学期总周数") }, singleLine = true, isError = weeks == null || weeks <= 0)
                    CampusPair(campus, preferred) { campus = it }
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
    "${slot.date} ${slot.fixed.label(slot.firstPeriod, slot.lastPeriod)} · " +
        listOfNotNull(name, teacher, slot.campus?.label() ?: "跟随课表", slot.room).joinToString(" · ") +
        info.summary().let { if (it.isBlank()) "" else "\n$it" }

@Composable
private fun PreviewScreen(plan: ImportPreview, back: () -> Unit, send: (ScheduleAction.ConfirmImport) -> Unit, done: () -> Unit) {
    var include by remember(plan) { mutableStateOf(false) }
    var choice by remember(plan) { mutableStateOf(SyncChoice()) }
    val flagged = remember(plan) { plan.revisions.filter { it.conflicts.isNotEmpty() }.map { it.before.id }.toSet() }
    var duplicatesOpen by remember(plan) { mutableStateOf(false) }
    val additions = plan.lessons.size
    val conflicts = remember(plan) {
        flagged.size + plan.conflicting.size
    }
    val count = remember(plan, include) { plan.selected(include).size }
    var discard by remember { mutableStateOf(false) }
    val cancel = { if (choice != SyncChoice() || include) discard = true else back() }
    BackHandler { cancel() }
    ExitConfirmation(discard, { discard = false }, back)
    Column(Modifier.fillMaxSize().mountains().safeDrawingPadding().padding(16.dp)) {
        PageTitle("核对导入内容", cancel)
        Text(plan.table.name + " · " + plan.table.campus.label(), style = MaterialTheme.typography.titleLarge)
        Text("待新增 $additions 次课 · 可更新 ${plan.revisions.size} 门 · 可删除 ${plan.missing.size} 门")
        Text("冲突 ${plan.conflicting.size} 次课 · 更新冲突 ${flagged.size} 门 · 重复跳过 ${plan.duplicates.size} 次")
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(plan.warnings) { Text(it, color = MaterialTheme.colorScheme.error) }
            items(plan.revisions) { change ->
                val id = change.before.id
                Pick("更新 · ${change.after.name}", id, choice.updates, include || id !in flagged) {
                    choice = choice.copy(updates = it)
                }
                change.diffLines().forEach { Text(it) }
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
                Text("勾选后跟随教务更新")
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
            if(plan.duplicates.isNotEmpty()) item { TextButton({ duplicatesOpen=!duplicatesOpen }) { Text("重复课次 · ${plan.duplicates.size} "+if(duplicatesOpen)"收起" else "展开") } }
            if(duplicatesOpen) items(plan.duplicates) { Text("重复，跳过 · " + it.label()) }
        }
        if (conflicts > 0) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Checkbox(include, {
                include = it
                if (!it) choice = choice.copy(updates = choice.updates - flagged)
            })
            Text("保留冲突课次，更新仍需勾选")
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

internal fun Revision.diffLines():List<String> = buildList {
    val old=before.details
    fun diff(label:String,a:String?,b:String?) {
        if(a!=b) add("$label  "+a.orEmpty().ifBlank { "未填" }+" → "+b.orEmpty().ifBlank { "未填" })
    }
    diff("课程名称",old.name,after.name)
    diff("教师",old.teacher,after.teacher)
    diff("学分",old.info.credits,after.info.credits)
    diff("课程代码",old.info.code,after.info.code)
    diff("教学班",old.info.teachingClass,after.info.teachingClass)
    diff("考核方式",old.info.assessment,after.info.assessment)
    diff("备注",old.info.notes,after.info.notes)
    val a=old.meetings.filterNot { it in after.meetings }
    val b=after.meetings.filterNot { it in old.meetings }
    fun Meeting.timeText()="周"+"一二三四五六日"[day.value-1]+" "+fixed.label(firstPeriod,lastPeriod)
    fun Meeting.full()=timeText()+" · "+weeks.compactWeeks()+"周 · "+(campus?.label() ?: "跟随课表")+" "+room.orEmpty()
    if(a.size==1 && b.size==1) {
        val x=a.first();val y=b.first()
        diff("上课时间",x.timeText(),y.timeText())
        diff("周次",x.weeks.compactWeeks(),y.weeks.compactWeeks())
        diff("教室",x.room,y.room)
        diff("校区",x.campus?.label() ?: "跟随课表",y.campus?.label() ?: "跟随课表")
    } else {
        a.forEach { add("原安排  "+it.full()) };b.forEach { add("新安排  "+it.full()) }
    }
}

private fun CourseDraft.summary() = listOfNotNull(teacher, info.summary().takeIf { it.isNotBlank() }, meetings.joinToString("；") {
    "周${"一二三四五六日"[it.day.value - 1]} ${it.fixed.label(it.firstPeriod, it.lastPeriod)} " +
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
