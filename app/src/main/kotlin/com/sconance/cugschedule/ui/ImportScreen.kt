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
    NavigationHost {
        ImportPages(state,send,loadWeek,shortcut,link)
    }
}

@Composable
private fun ImportPages(state: ScheduleUiState, send: (ScheduleAction) -> Unit, loadWeek: suspend (String, Int) -> WeekSchedule, shortcut: String?, link: android.content.Intent?) {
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
    var quickExamRows by remember { mutableStateOf<List<Exam>?>(null) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    var refreshTable by remember { mutableStateOf<String?>(null) }
    var changes by remember { mutableStateOf("") }
    val portalHistory=remember { android.os.Bundle() }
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
        TableManager(state, send, initialDetail) { opened ->
            manage = false; initialDetail = null; settings = tablesFromSettings && !opened; tablesFromSettings = false
        }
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
                    preferredDate = state.pickedDate ?: state.today, initialRows = quickExamRows, history=portalHistory,
                onCourseImport = { imported ->
                    source = imported; browser = false; exams = false; examImport = false; quickExamRows = null; hub = true
                }) {
                exams = false; addingExam = false; examImport = false; initialExam = null; quickExamRows = null
            }
        }
        return
    }
    val settingsEditor = fromSettings == "courses" || fromSettings == "records"
    if (settings || settingsEditor) {
        SettingsHub(state, { settings = false }, { openTables(fromSettings = true) },
            { settings = false; fromSettings = "courses" }, { settings = false; fromSettings = "records" }, settingsScroll) { send(ScheduleAction.ClearTableResult); semester=true }
        if (!settingsEditor) return
    }
    val forms = rememberSaveableStateHolder()
    val result = state.importState
    val close = {
        send(ScheduleAction.CloseImport)
        forms.removeState("target")
        browser = source is CugSource && result !is ImportState.Saved
        if(!browser) portalHistory.clear()
        source = null
        refreshTable=null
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
                    val plan = result.plan
                    if(plan.school) SideEffect { changes="检测新增 "+plan.courses(true).size+" 门 · 可更新 "+plan.revisions.size+" 门 · 待核对 "+plan.missing.size+" 门" }
                    if(plan.school && !plan.isNew && plan.warnings.isEmpty() && plan.conflicts.isEmpty() &&
                        plan.lessons.isEmpty() && plan.pending.isEmpty() && plan.revisions.isEmpty() && plan.missing.isEmpty() && plan.linkable.isEmpty()) {
                        LaunchedEffect(plan) {
                            context.noteSync(plan.table.id,"没有变化")
                            android.widget.Toast.makeText(context,"课表已是最新",android.widget.Toast.LENGTH_SHORT).show()
                            close();browser=false;portalHistory.clear();hub=false
                        }
                    } else if (plan.isNew && plan.school && (plan.lessons.isNotEmpty() || plan.pending.isNotEmpty()) && plan.conflicts.isEmpty() && plan.warnings.isEmpty()) {
                        LaunchedEffect(plan) { send(ScheduleAction.ConfirmImport()) }
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else PreviewScreen(plan, back, { action ->
                        check.run({ importExamConflicts(result.plan, action.includeConflicts, action.choice, lists.getOrThrow()) }) {
                            send(action)
                        }
                    }) { if(plan.school && plan.warnings.isEmpty()) context.noteSync(plan.table.id,"没有变化"); close(); browser=false; portalHistory.clear(); hub = false }
                    ConflictDialog(check)
                }
                else -> Column(Modifier.fillMaxSize().slidePage(5).safeDrawingPadding().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (result) {
                        is ImportState.Saved -> LaunchedEffect(result) {
                            if(source is CugSource) context.noteSync(result.tableId,changes+" · 已选更新 "+result.choice.updates.size+" · 移除 "+result.choice.removals.size)
                            android.widget.Toast.makeText(context, "课表已保存", android.widget.Toast.LENGTH_SHORT).show()
                            close()
                        }
                        is ImportState.Failed -> {
                            Text(result.message)
                            if(source is CugSource) OutlinedButton({close()}) { Text("返回教务重新查询") }
                            else OutlinedButton({
                                close()
                                file.launch(arrayOf("text/calendar","application/ics","text/x-vcalendar","application/octet-stream"))
                            }) { Text("重新选择文件") }
                        }
                        else -> {
                            LinearProgressIndicator()
                            Text(if (result == ImportState.Saving) "正在保存" else "正在检查课表")
                        }
                    }
                    if (result != ImportState.Saving && result !is ImportState.Saved) Button(onClick = back, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(if (result == ImportState.Reading) "取消" else "返回")
                    }
                }
            }
        }
        browser -> CugBrowser(close, refreshKind=refreshTable?.let { com.sconance.cugschedule.importer.QuickKind.COURSES }, history=portalHistory, onExams = { imported ->
            hub = false; quickExamRows = imported; browser = false; examImport = true; exams = true
        }) { incoming ->
            source=incoming; browser=false
            val target=active?.takeIf { it.id==refreshTable && incoming.year!=null && incoming.semester!=null &&
                it.term.startDate.schoolTermName()==incoming.year.toString()+"-"+(incoming.year+1)+" 学年第 "+incoming.semester+" 学期" }
            refreshTable=null
            if(target!=null) send(ScheduleAction.PreviewImport(incoming, ImportTarget.Existing(target.id)))
        }
        source != null -> {
            forms.SaveableStateProvider("target") {
                TargetScreen(state, close, source as? CugSource) { target ->
                    source?.let { send(ScheduleAction.PreviewImport(it, target)) }
                }
            }
        }
        hub -> PageMotion(Modifier.fillMaxSize()) { ImportCenter(active, { hub = false }, { browser = true },
            { file.launch(arrayOf("text/calendar", "application/ics", "text/x-vcalendar", "application/octet-stream")) }) }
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
                if (action is ScheduleAction.JumpDate) fromSettings = null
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
            val schedule: @Composable () -> Unit = {
                ScheduleScreen(state, ::dispatch, exams = { week ->
                    byMonday[week.monday].orEmpty()
                }, manageExams = { exams = true },
                    inspectExam = { fromSettings = null; initialExam = it; exams = true },
                    searchableExams=remember(lists) { lists.getOrNull().orEmpty().filterNot { it.archived }.flatMap { it.rows }.distinct() },
                    hasLinkedExams = byMonday.isNotEmpty(), allExams=remember(byMonday){byMonday.values.flatten()},
                    quickImport = { hub = true },
                    quickTables = { openTables() },
                    refreshSchool={portalHistory.clear();refreshTable=active?.id;browser=true},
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
            if (settingsEditor) schedule() else MainPage(false, { exams = true }, schedule)
            ConflictDialog(check)
        }
    }
}

@Composable
internal fun TargetScreen(state: ScheduleUiState, close: () -> Unit, school: CugSource?, preview: (ImportTarget) -> Unit) {
    val tables = state.catalog.tables.filterNot { it.archived }
    val defaultDate = school?.suggestedStart ?: LocalUpdates.current.semester.start
    val year = school?.year
    val half = school?.semester
    val termName = if (year != null && half != null) "$year-${year + 1} 学年第 $half 学期" else null
    val matches = tables.filter { termName == null || it.term.startDate.schoolTermName() == termName }
    var id by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var userDate by rememberSaveable { mutableStateOf<String?>(null) }
    val date = userDate ?: defaultDate.toString()
    var count by rememberSaveable { mutableStateOf("20") }
    val preferred = defaultCampus()
    var campus by rememberSaveable { mutableStateOf(school?.suggestedCampus ?: preferred) }
    val start = runCatching { LocalDate.parse(date) }.getOrNull()
    val weeks = count.toIntOrNull()
    val wrongTerm = termName != null && start?.schoolTermName() != termName
    val duplicate = state.catalog.tables.any { it.name == name.trim() }
    val target = tables.find { it.id == id }
    var discard by remember { mutableStateOf(false) }
    val cancel = { if (creating && (name.isNotBlank() || userDate != null || campus != (school?.suggestedCampus ?: preferred) || count != "20")) discard = true else close() }
    ExitConfirmation(discard, { discard = false }, close)
    BackHandler { cancel() }
    Column(Modifier.fillMaxSize().slidePage(4).safeDrawingPadding().imePadding().padding(16.dp)) {
        PageTitle(if (school == null) "导入日历" else "导入课表", cancel)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (termName != null) item { ImportHeading(termName) }
            item { FormSection("导入到") }
            item {
                DestinationRow("新建课表", creating) { id = null; creating = true }
            }
            if (creating) item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("课表名称") },
                        singleLine = true, isError = duplicate)
                    if (duplicate) Text("名称已使用", color = MaterialTheme.colorScheme.error)
                    CampusPair(campus, preferred) { campus = it }
                    if(school?.suggestedStart!=null && userDate==null) Text("按教务周次推算第一周周一",style=MaterialTheme.typography.bodySmall)
                    DateButton(start ?: state.today) { userDate = it.toString() }
                    if (wrongTerm) Text("请选择 $termName 的开学日期", color = MaterialTheme.colorScheme.error)
                    OutlinedTextField(count, { count = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth(),
                        label = { Text("学期总周数") }, singleLine = true, isError = weeks == null || weeks <= 0)
                }
            }
            items(matches, key = { it.id }) { table ->
                DestinationRow(table.name, table.id == id, "${table.campus.label()} · ${table.term.startsOn} 开学") {
                    id = table.id
                    creating = false
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Button({
            preview(id?.let { ImportTarget.Existing(it) }
                ?: ImportTarget.New(TableEdit.Create(name, start!!, weeks!!, campus)))
        }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = target != null ||
            (creating && !wrongTerm && !duplicate && start != null && weeks != null && weeks > 0 && name.isNotBlank())) {
            Text(if (school == null) "预览课程" else if (id == null) "确认导入" else "检查更新")
        }
    }
}

@Composable
internal fun DestinationRow(title: String, selected: Boolean, subtitle: String? = null, choose: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(onClick = choose, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = if (selected) scheme.primaryContainer else scheme.surface) {
        Row(Modifier.padding(14.dp).heightIn(min = 26.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            RadioButton(selected, null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

private val termFormat = Regex("""^(\d{4})-(\d{4}) 学年第 ([12]) 学期$""")

@Composable
internal fun ImportHeading(name: String) {
    val title = name.replace(termFormat) {
        "${it.groupValues[1]}–${it.groupValues[2]} · 第${it.groupValues[3]}学期"
    }
    Text(title, style = MaterialTheme.typography.titleMedium,
        textAlign = androidx.compose.ui.text.style.TextAlign.Start,
        softWrap = true)
}

internal fun LocalDate.schoolTermName(): String {
    val year = if (monthValue >= 8) this.year else this.year - 1
    return "$year-${year + 1} 学年第 ${if (monthValue in 2..7) 2 else 1} 学期"
}

internal fun Campus.label() = if (this == Campus.FUTURE_CITY) "未来城" else "南望山"

@Composable
private fun ConflictSummary(conflicts: List<ImportConflict>) {
    var expanded by remember(conflicts) { mutableStateOf(false) }
    val pairs = remember(conflicts) { conflicts.map { it.incoming.name + " 与 " + it.other.name }.distinct() }
    Text(pairs.take(2).joinToString("、") + (if (pairs.size > 2) "等" else "") + "时间重叠",
        color = MaterialTheme.colorScheme.error)
    TextButton({ expanded = !expanded }) { Text(if (expanded) "收起" else "查看 ${conflicts.size} 处冲突") }
    if (expanded) conflicts.forEach { Text(it.incoming.label() + "\n与 " + it.other.label()) }
}

private fun ImportedLesson.label() =
    "${slot.date} ${slot.fixed.label(slot.firstPeriod, slot.lastPeriod)} · " +
        listOfNotNull(name, teacher, slot.campus?.label() ?: "跟随课表", slot.room).joinToString(" · ") +
        info.summary().let { if (it.isBlank()) "" else "\n$it" }

@Composable
private fun PreviewScreen(plan: ImportPreview, back: () -> Unit, send: (ScheduleAction.ConfirmImport) -> Unit, done: () -> Unit) {
    var include by remember(plan) { mutableStateOf(false) }
    var choice by remember(plan) { mutableStateOf(SyncChoice()) }
    val flagged = remember(plan) { plan.revisions.filter { it.conflicts.isNotEmpty() }.map { it.before.id }.toSet() }
    var details by remember(plan) { mutableStateOf(false) }
    val drafts = remember(plan) { plan.courses(true) }
    val additions = drafts.size
    val conflicts = remember(plan) {
        flagged.size + plan.conflicting.size
    }
    val count = remember(plan, include) { plan.courses(include).size }
    var discard by remember { mutableStateOf(false) }
    val cancel = { if (choice != SyncChoice() || include) discard = true else back() }
    BackHandler { cancel() }
    ExitConfirmation(discard, { discard = false }, back)
    Column(Modifier.fillMaxSize().slidePage(5).safeDrawingPadding().padding(16.dp)) {
        PageTitle(if (plan.isNew) "导入课表" else "同步课表", cancel)
        Text(plan.table.name, style = MaterialTheme.typography.titleLarge)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (additions > 0) item {
                TextButton({ details = !details }) {
                    Text("新增 $additions 门课程  " + if (details) "收起" else "查看")
                }
            }
            if (details) items(drafts) {
                Text(it.name, style = MaterialTheme.typography.titleMedium)
                Text(it.summary(), style = MaterialTheme.typography.bodySmall)
            }
            items(plan.warnings.distinct()) { Text(it, color = MaterialTheme.colorScheme.error) }
            items(plan.revisions) { change ->
                val id = change.before.id
                Pick("更新 · ${change.after.name}", id, choice.updates, include || id !in flagged) {
                    choice = choice.copy(updates = it)
                }
                change.diffLines().forEach { Text(it) }
                if (change.conflicts.isNotEmpty()) ConflictSummary(change.conflicts)
            }
            if (plan.missing.isNotEmpty() || plan.linkable.isNotEmpty()) item {
                Text("未匹配课程默认保留", style = MaterialTheme.typography.titleMedium)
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
            if (plan.conflicts.isNotEmpty()) item { ConflictSummary(plan.conflicts) }
        }
        if (conflicts > 0) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Checkbox(include, {
                include = it
                if (!it) choice = choice.copy(updates = choice.updates - flagged)
            })
            Text("允许导入时间重叠的课程")
        }
        if (!include && plan.conflicting.isNotEmpty()) Text("将跳过 ${plan.conflicting.size} 次冲突课程")
        val noChanges = additions == 0 && plan.revisions.isEmpty() && plan.missing.isEmpty() && plan.linkable.isEmpty()
        if (noChanges) {
            Text(if (plan.warnings.isEmpty()) "课表已是最新" else "没有可导入的变化", color = MaterialTheme.colorScheme.primary)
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
    diff("未排课周次",old.pendingWeeks,after.pendingWeeks)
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

private fun CourseDraft.summary() = listOfNotNull(teacher, pendingWeeks?.ifBlank { "未排课" }, info.summary().takeIf { it.isNotBlank() }, meetings.joinToString("；") {
    "周${"一二三四五六日"[it.day.value - 1]} ${it.fixed.label(it.firstPeriod, it.lastPeriod)} " +
        "${it.weeks.compactWeeks()}周 ${it.campus?.label() ?: "跟随课表"} ${it.room.orEmpty()}"
}).joinToString(" · ")

@Composable
private fun Pick(label: String, id: String, selected: Set<String>, enabled: Boolean = true,
                 change: (Set<String>) -> Unit) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Checkbox(id in selected, { change(if (it) selected + id else selected - id) }, enabled = enabled)
        Text(label, style = MaterialTheme.typography.titleSmall)
    }
}
