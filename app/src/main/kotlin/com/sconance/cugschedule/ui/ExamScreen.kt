@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.sconance.cugschedule.ui

import androidx.core.content.edit
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.sconance.cugschedule.importer.*

import androidx.compose.foundation.*
import androidx.compose.ui.Alignment
import com.sconance.cugschedule.contract.Timetable
import com.sconance.cugschedule.data.*

@Composable
internal fun ExamScreen(active: Timetable?, tables: List<Timetable>, entries: List<ExamTable>,
                        loadWeek: suspend (String, Int) -> com.sconance.cugschedule.contract.WeekSchedule,
                        save: suspend (ExamTable) -> Unit, remove: (String) -> Unit, initialImport: Boolean = false, initialExam: Exam? = null, initialAdd: Boolean = false, preferredDate: java.time.LocalDate? = null,
                        initialRows: List<Exam>? = null, history:android.os.Bundle=remember { android.os.Bundle() }, onCourseImport: (CugSource) -> Unit = {}, close: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("exam-view", 0) }
    var weekly by remember { mutableStateOf(prefs.getBoolean("weekly", false)) }
    var visibleColumns by remember { mutableStateOf(selectedExamColumns(prefs.getStringSet("visible-columns-v1", null))) }
    var filter by remember { mutableStateOf(false) }
    var headerMenu by remember { mutableStateOf(false) }
    var tableMenu by remember { mutableStateOf(false) }
    if (filter) ExamColumnFilter(visibleColumns.toSet(), { filter = false }) {
        visibleColumns = selectedExamColumns(it)
        prefs.edit { putStringSet("visible-columns-v1", visibleColumns.toSet()) }
        filter = false
    }
    fun mode(value: Boolean) {
        weekly = value
        prefs.edit { putBoolean("weekly", value) }
    }
    val initialTable = entries.firstOrNull { initialExam != null && initialExam in it.rows && active?.id in it.targets }
        ?: entries.firstOrNull { initialExam != null && initialExam in it.rows }
    var detail by remember { mutableStateOf(listOfNotNull(initialExam)) }
    val selectionKey = "selected:" + (active?.id ?: "independent")
    var selected by rememberSaveable(active?.id) { mutableStateOf(initialTable?.id ?: prefs.getString(selectionKey, null)) }
    LaunchedEffect(selected) { prefs.edit { putString(selectionKey, selected) } }
    val available=entries.filterNot { it.archived }
    val current = if (initialAdd) available.find { it.id == selected && active?.id in it.targets }
        ?: available.firstOrNull { active?.id in it.targets }
    else available.find { it.id == selected } ?: available.find { active?.id in it.targets } ?: available.firstOrNull()
    var preview by remember { mutableStateOf(initialRows?.distinctSessions()) }
    var refreshing by remember { mutableStateOf<String?>(null) }
    var browser by remember { mutableStateOf(initialImport && initialRows == null) }
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var manual by rememberSaveable { mutableStateOf(initialAdd) }
    var original by rememberSaveable { mutableStateOf<Exam?>(null) }
    var removing by remember { mutableStateOf<Exam?>(null) }
    var restoreDetail by remember { mutableStateOf<List<Exam>>(emptyList()) }
    val scope = rememberCoroutineScope()
    var writing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun persist(table: ExamTable, done: () -> Unit) {
        if (writing) return
        writing = true
        scope.launch {
            try {
                save(table)
                done()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally { writing = false }
        }
    }
    if (failed) AlertDialog(onDismissRequest = { failed = false }, text = { Text("保存失败，请重试") },
        confirmButton = { TextButton({ failed = false }) { Text("关闭") } })
    fun endDetail() {
        detail = emptyList()
        if (initialExam != null || initialAdd) close()
    }
    if (writing) {
        BackHandler { }
        DelayedProgress()
    }
    if (manual) {
        val check = rememberConflictCheck()
        val linkedTable = tables.firstOrNull { it.id == active?.id && it.id in current?.targets.orEmpty() }
            ?: tables.firstOrNull { it.id in current?.targets.orEmpty() }
        ExamEditor(active, available, current, original, { if (initialAdd) close(); manual = false; detail = restoreDetail; restoreDetail = emptyList() }, linkedTable, preferredDate.takeIf { initialAdd }) { changed, replacement ->
            check.run({ examConflicts(changed, original, replacement, entries, tables, loadWeek) }) {
                persist(changed) {
                    selected = changed.id
                    endDetail()
                    manual = false
                    restoreDetail = emptyList()
                }
            }
        }
        ConflictDialog(check)
        if (writing) SaveShield()
        return
    }
    if (detail.isNotEmpty()) ExamDetail(detail, ::endDetail,
        { original = it; restoreDetail = detail; detail = emptyList(); manual = true },
        { removing = it; restoreDetail = detail; detail = emptyList() })
    var removed by remember(current?.id) { mutableStateOf<Pair<ExamTable,ExamTable>?>(null) }
    LaunchedEffect(removed) { if(removed!=null) { kotlinx.coroutines.delay(7000); removed=null } }
    removing?.let { exam ->
        if (current != null) AlertDialog(onDismissRequest = { removing = null; detail = restoreDetail; restoreDetail = emptyList() },
            title = { Text("删除这场考试？") },
            text = { Text("「${exam.name}」\n${exam.time}\n将从「${current.name}」及其关联课表中移除，保留考试表和其他考试。") },
            confirmButton = { TextButton({ val changed=current.changeExam(exam,null); persist(changed) { removed=current to changed; detail=emptyList(); removing = null; restoreDetail = emptyList() } }) { Text("确认删除") } },
            dismissButton = { TextButton({ removing = null; detail = restoreDetail; restoreDetail = emptyList() }) { Text("取消") } })
    }
    if (writing && removing != null) SaveShield()
    var query by rememberSaveable(current?.id) { mutableStateOf("") }
    var filters by rememberSaveable(current?.id) { mutableStateOf(false) }
    var category by rememberSaveable(current?.id) { mutableIntStateOf(0) }
    var sharing by remember { mutableStateOf(false) }
    val clock by produceState(java.time.LocalDateTime.now()) {
        while(true) { value=java.time.LocalDateTime.now(); kotlinx.coroutines.delay(60000-System.currentTimeMillis()%60000) }
    }
    val ordered=remember(current?.rows) { current?.rows.orEmpty().chronological() }
    val rows = preview ?: remember(ordered,category,query,clock.takeIf { category in 1..2 }) { ordered.visibleExams(clock,category,query,ordered=true) }
    if(sharing && current!=null) { ShareExams(current,rows) { sharing=false };return }
    if(initialExam==null && !initialAdd && preview==null) LaunchedEffect(current?.id) { if(current!=null && current.id!=selected) selected=current.id }
    val back = { if (preview != null) { preview=null; browser=true } else close() }
    BackHandler { back() }
    if (browser) {
        CugBrowser(refreshKind=refreshing?.let { QuickKind.EXAMS },history=history,onClose = { refreshing=null;history.clear(); browser = false; if (initialImport) close() },
            onExams = { incoming ->
                val rows=incoming.distinctSessions()
                val book=entries.find { it.id==refreshing && !it.archived && it.rows.firstOrNull()?.term==rows.firstOrNull()?.term }
                val diff=book?.compareExams(rows)
                if(book!=null && diff!=null && diff.additions.isEmpty() && diff.updates.isEmpty() && diff.ambiguous.isEmpty()) {
                    context.noteSync("exam/"+book.id,"没有变化")
                    android.widget.Toast.makeText(context,"考试表已是最新",android.widget.Toast.LENGTH_SHORT).show()
                    refreshing=null;history.clear()
                } else preview=rows
                browser=false
            },
            onExtract = { browser = false; onCourseImport(it) })
        return
    }
    if (editing || preview != null) {
        val check = rememberConflictCheck()
        val previewing=preview!=null
        ExamDestination(refreshing,entries, tables.filterNot { it.archived }, active, if (preview == null) current else null, preview ?: current?.rows.orEmpty(), { if (preview != null) back() else editing = false }) { changed ->
            check.run({ batchExamConflicts(changed, entries, tables, loadWeek) }) {
                persist(changed) {
                    selected = changed.id
                    editing = false
                    preview = null
                    if(previewing) {
                        val before=entries.find { it.id==changed.id }?.rows.orEmpty()
                        val removedCount=before.count { it !in changed.rows }
                        context.noteSync("exam/"+changed.id,"新增 "+(changed.rows.size-before.size)+" 场 · 更新 "+removedCount+" 场")
                    }
                    refreshing=null;history.clear(); category=0; query=""; filters=false
                }
            }
        }
        ConflictDialog(check)
        if (writing) SaveShield()
    }
    if (deleting && current != null) AlertDialog(onDismissRequest = { deleting = false },
        title = { Text("删除「${current.name}」？") },
        text = { Text("将从所有关联课表移除这张考试表，课程保持不变。") },
        confirmButton = { TextButton({ remove(current.id); deleting = false }) { Text("删除") } },
        dismissButton = { TextButton({ deleting = false }) { Text("取消") } })
    if (preview == null) {
        val linked = tables.filter { current != null && it.id in current.targets }
        val term = if (current == null) active?.term else
            linked.find { it.id == active?.id }?.term ?: linked.firstOrNull()?.term
        MainPage(true, close) {
            val scheme = MaterialTheme.colorScheme
            Column(Modifier.fillMaxSize().statusBarsPadding().displayCutoutPadding().padding(horizontal = 5.dp)) {
                Surface(color = scheme.surface.copy(alpha = .9f)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 5.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("考试表", fontSize = 21.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp)
                            Box {
                                Text((current?.name ?: if(entries.isEmpty()) "暂无考试表" else "历史考试表") + " ▾",
                                    Modifier.fillMaxWidth().clickable { tableMenu = true }, fontSize = 12.sp,
                                    color = scheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if(tableMenu) ModalBottomSheet(onDismissRequest={tableMenu=false}) {
                                    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                                    Text("切换考试表",style=MaterialTheme.typography.titleLarge)
                                    available.forEach { entry ->
                                        DropdownMenuItem({ Text((if (entry.id == current?.id) "✓ " else "") + entry.name) },
                                            { selected = entry.id; tableMenu = false })
                                    }
                                    entries.filter { it.archived }.forEach { book ->
                                        DropdownMenuItem({Text("恢复归档 · "+book.name)},{
                                            tableMenu=false;persist(book.copy(archived=false)) { selected=book.id }
                                        })
                                    }
                                    if (entries.isEmpty()) Text("暂无考试表")
                                    current?.let { book -> SyncRow("exam/"+book.id,"刷新当前考试表") { history.clear();refreshing=book.id;tableMenu=false;browser=true } }
                                    }
                                }
                            }
                        }
                        TextButton({ original = null; manual = true }, contentPadding = PaddingValues(horizontal = 3.dp),
                            modifier = Modifier.size(48.dp).semantics { contentDescription = "添加考试" }) { Text("＋", fontSize = 23.sp) }
                        Box {
                            TextButton({ headerMenu = true }, contentPadding = PaddingValues(horizontal = 3.dp),
                                modifier = Modifier.size(48.dp).semantics { contentDescription = "更多考试操作" }) { Text("⋮", fontSize = 24.sp) }
                            DropdownMenu(headerMenu, { headerMenu = false }) {
                                DropdownMenuItem({ Text("教务导入考试") }, { headerMenu = false; browser = true })
                                if (current != null) {
                                    DropdownMenuItem({Text("分享考试图片 / ICS")},{headerMenu=false;sharing=true},enabled=rows.isNotEmpty())
                                    DropdownMenuItem({Text("归档考试表")},{headerMenu=false;persist(current.copy(archived=true)){ selected=null }})
                                    DropdownMenuItem({ Text("考试表名称与关联课表") }, { headerMenu = false; editing = true })
                                    DropdownMenuItem({ Text("删除考试表", color = scheme.error) }, { headerMenu = false; deleting = true })
                                }
                            }
                        }
                    }
                }
                if(current?.rows?.isNotEmpty()==true) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp)
                    .background(scheme.surfaceVariant.copy(alpha = .7f), MaterialTheme.shapes.large).padding(3.dp)) {
                    listOf(true, false).forEach { view ->
                        val chosen = weekly == view
                        Surface(onClick = { mode(view) }, modifier = Modifier.weight(1f),
                            shape = MaterialTheme.shapes.large,
                            color = if (chosen) scheme.primary else androidx.compose.ui.graphics.Color.Transparent) {
                            Box(Modifier.heightIn(min = 42.dp), contentAlignment = Alignment.Center) {
                                Text(if (view) "周视图" else "列表", style = MaterialTheme.typography.labelLarge,
                                    color = if (chosen) scheme.onPrimary else scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if(current?.rows?.isNotEmpty()==true) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=8.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        listOf("全部","待考","已结束","待定").forEachIndexed { i,label->
                            FilterChip(category==i,{category=i},{Text(label)})
                        }
                        TextButton({filters=!filters;if(!filters)query=""},contentPadding=PaddingValues(horizontal=6.dp)){Text(if(filters) "收起" else "搜索")}
                    }
                    if(filters) OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().padding(horizontal=10.dp),singleLine=true,
                        label={Text("课程、代码、考场")})
                }
                if (!weekly && current?.rows?.isNotEmpty()==true) Row(Modifier.fillMaxWidth().heightIn(min = 30.dp).padding(horizontal = 5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("${rows.size} 场" +
                        if (linked.isNotEmpty()) " · ${linked.size} 张关联课表" else "",
                        Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                    TextButton({ filter = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Text("显示字段 ▾", fontSize = 13.sp)
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        rows.isEmpty() && current?.rows?.isNotEmpty()==true -> Text("没有匹配的考试",Modifier.align(Alignment.Center))
                        weekly -> key(current?.id,category,query) { ExamWeek(rows, { mode(false) }, { detail = it }, term) }
                        rows.isEmpty() -> Column(Modifier.align(Alignment.Center).padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("暂无考试")
                            Button({ browser = true }) { Text("教务导入") }
                            OutlinedButton({ original = null; manual = true }) { Text("手动添加考试") }
                        }
                        else -> key(current?.id) { ExamRows(rows, visibleColumns,clock) { detail = it } }
                    }
                    removed?.let { (before,after) ->
                        if(current==after) Snackbar(Modifier.align(Alignment.BottomCenter).padding(12.dp),action={
                            TextButton({ persist(before) { removed=null } },enabled=!writing) {
                                Text("撤销",color=scheme.inversePrimary)
                            }
                        }) { Text("已删除考试") }
                    }
                }
            }
        }
        return
    }

}

@Composable
internal fun ExamDestination(preferred:String?,entries: List<ExamTable>, tables: List<Timetable>, active: Timetable?,
                            original: ExamTable?, rows: List<Exam>, close: () -> Unit,
                            finish: (ExamTable) -> Unit) {
    val eligible = remember(entries, rows) {
        entries.filterNot { it.archived }.filter { it.rows.isEmpty() || it.rows.first().term == rows.firstOrNull()?.term }
    }
    var target by remember { mutableStateOf(original ?: eligible.find { it.id==preferred }) }
    var creating by remember { mutableStateOf(false) }
    val plan = remember(target, rows) { if (original == null) target?.compareExams(rows) else null }
    var selected by remember(target) { mutableStateOf(emptySet<Exam>()) }
    val merged = remember(plan, selected, rows) { plan?.merge(requireNotNull(target), selected) ?: rows }
    val sizeCheck by key(merged) {
        produceState<Boolean?>(null) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { encodeExams(merged).length > MAX_BYTES }
        }
    }
    val term = rows.firstOrNull()?.term.orEmpty()
    val defaults = target?.targets.orEmpty()
    var details by remember { mutableStateOf(false) }
    var name by remember(target) { mutableStateOf(target?.name.orEmpty()) }
    var ids by remember(target) { mutableStateOf(defaults) }
    val duplicate = entries.any { it.id != target?.id && it.name == name.trim() }
    val outside = remember(tables, ids, merged) { tables.filter { it.id in ids }.filter { table ->
        merged.any { exam ->
            val date = runCatching { java.time.LocalDate.parse(exam.time.take(10)) }.getOrNull()
            date == null || table.term.weekOn(date) == null
        }
    } }
    var discard by remember { mutableStateOf(false) }
    val dirty = selected.isNotEmpty() || name != target?.name.orEmpty() ||
        ids != defaults
    var afterDiscard by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun choose(next: ExamTable?) {
        if (next == target && (creating || target != null)) return
        val applyChoice = { target = next; creating = next == null }
        if (dirty) {
            afterDiscard = applyChoice
            discard = true
        } else applyChoice()
    }
    val cancel = {
        afterDiscard = null
        if (dirty) discard = true else close()
    }
    FormPageDialog(onDismissRequest = cancel, title = { Text(if (original == null) "导入考试" else "考试表与关联课表") }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (original == null) {
                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.primaryContainer) {
                    Column(Modifier.padding(16.dp)) {
                        ImportHeading(term)
                        TextButton({ details = !details }) { Text("共 ${rows.size} 场考试  " + if (details) "收起" else "查看") }
                    }
                }
                if (details) rows.forEach { exam ->
                    Text(exam.name, style = MaterialTheme.typography.titleSmall)
                    Text(listOf(exam.time, exam.fields["cdmc"], exam.fields["zwh"]?.takeIf { it.isNotBlank() }?.let { "$it 号" })
                        .filterNot { it.isNullOrBlank() }.joinToString(" · "))
                    val other = examFields.mapNotNull { (key, label) ->
                        if (key in setOf("kcmc","kssj","xnmc","xqmmc","cdmc","zwh")) null
                        else exam.fields[key]?.takeIf { it.isNotBlank() }?.let { "$label  $it" }
                    }
                    if (other.isNotEmpty()) Text(other.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                }
                FormSection("导入到")
                DestinationRow("新建考试表", creating) { choose(null) }
                eligible.forEach { entry ->
                    DestinationRow(entry.name, target?.id == entry.id, "${entry.rows.size} 场考试") { choose(entry) }
                }
                if (plan != null) {
                    if (plan.additions.isNotEmpty()) Text("新增 ${plan.additions.size} 场考试")
                    if (plan.additions.isEmpty() && plan.updates.none { !it.locked } && plan.ambiguous.isEmpty())
                        Text("没有需要同步的考试。", color = MaterialTheme.colorScheme.primary)
                    plan.updates.forEach { update ->
                        val old = update.before
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (!update.locked) Checkbox(old in selected, {
                                        selected = if (it) selected + old else selected - old
                                    })
                                    Text((if (update.locked) "手动维护，保留 · " else "更新 · ") + old.name,
                                        fontWeight = FontWeight.Bold)
                                }
                                val session = listOf("ksmc", "jxbmc").mapNotNull { old.fields[it]?.ifBlank { null } }
                                if (session.isNotEmpty()) Text(session.joinToString(" · "))
                                if ("kssj" !in update.changes) Text(old.time)
                                update.changes.forEach { key ->
                                    fun value(exam: Exam) = exam.fields[key].orEmpty().ifBlank { "待定" }
                                    Text(examFields.getValue(key) + "  " + value(old) + " → " + value(update.after))
                                }
                            }
                        }
                    }
                    plan.ambiguous.forEach { Text("多场考试无法唯一匹配，已跳过 · " + it.name + "  " + it.time) }
                }
                if (sizeCheck == true) Text("合并后考试表过大，请新建考试表", color = MaterialTheme.colorScheme.error)
            }
            if (creating || target != null) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("考试表名称") }, singleLine = true, isError = duplicate)
                if (duplicate) Text("名称已使用，请改名或选择原考试表", color = MaterialTheme.colorScheme.error)
                if (tables.isNotEmpty()) FormSection("关联课表（可选）")
                tables.forEach { table ->
                    Row(Modifier.fillMaxWidth().clickable {
                        ids = if (table.id in ids) ids - table.id else ids + table.id
                    }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(table.id in ids, null)
                        Spacer(Modifier.width(12.dp))
                        Text(table.name + if (active?.id == table.id) "（当前）" else "")
                    }
                }
            }
            if (outside.isNotEmpty()) Text("部分日期不在 ${outside.joinToString { it.name }} 的学期内或尚未确定，可在考试安排中查看。",
                color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = {
        Button({
            finish(target?.copy(name = name.trim(), rows = merged, targets = ids)
                ?: ExamTable(name.trim(), rows, ids))
        }, enabled = (creating || target != null) && name.isNotBlank() && !duplicate && sizeCheck == false && (target == null || dirty || plan?.additions?.isNotEmpty() == true)) {
            Text(if (original != null) "保存" else if (target != null) "确认同步" else "确认导入")
        }
    }, dismissButton = { TextButton(cancel) { Text("取消") } })
    ExitConfirmation(discard, { discard = false }, afterDiscard ?: close)
}


@Composable
internal fun ExamStrip(rows: List<Exam>, open: () -> Unit) {
    var expanded by remember(rows) { mutableStateOf(false) }
    val first = rows.first()
    Surface(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp)
        .clickable { expanded = true }, color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = MaterialTheme.shapes.medium) {
        Text("本周 ${rows.size} 场考试  ·  ${first.time.drop(5)}  ${first.name}",
            Modifier.padding(10.dp), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
    if (expanded) FormPageDialog(onDismissRequest = { expanded = false }, title = { Text("本周考试") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { exam ->
                    Text(exam.name, style = MaterialTheme.typography.titleMedium)
                    Text(exam.time)
                    Text(listOf("cdxqmc","cdmc").joinToString(" ") { exam.fields[it].orEmpty() } +
                        " · 座号 " + exam.fields["zwh"].orEmpty().ifBlank { "待定" })
                    Spacer(Modifier.height(14.dp))
                }
            }
        }, confirmButton = { TextButton({ expanded = false; open() }) { Text("管理考试表") } },
        dismissButton = { TextButton({ expanded = false }) { Text("关闭") } })
}
