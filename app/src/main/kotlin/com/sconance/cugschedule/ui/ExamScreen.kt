@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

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
                        save: suspend (ExamTable) -> Unit, remove: (String) -> Unit, initialImport: Boolean = false, initialExam: Exam? = null, initialAdd: Boolean = false, preferredDate: java.time.LocalDate? = null, close: () -> Unit) {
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
    var preview by remember { mutableStateOf<List<Exam>?>(null) }
    var browser by remember { mutableStateOf(initialImport) }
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
    removing?.let { exam ->
        if (current != null) AlertDialog(onDismissRequest = { removing = null; detail = restoreDetail; restoreDetail = emptyList() },
            title = { Text("删除这场考试？") },
            text = { Text("「${exam.name}」\n${exam.time}\n将从「${current.name}」及其关联课表中移除，保留考试表和其他考试。") },
            confirmButton = { TextButton({ persist(current.changeExam(exam, null)) { endDetail(); removing = null; restoreDetail = emptyList() } }) { Text("确认删除") } },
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
    val rows = preview ?: remember(current,category,query,clock) { current?.rows.orEmpty().visibleExams(clock,category,query) }
    if(sharing && current!=null) { ShareExams(current,rows) { sharing=false };return }
    if(initialExam==null && !initialAdd && preview==null) LaunchedEffect(current?.id) { if(current!=null && current.id!=selected) selected=current.id }
    val back = { if (preview != null && !initialImport) preview = null else close() }
    BackHandler { back() }
    if (browser) {
        CugBrowser(onClose = { browser = false; if (initialImport) close() }, onExams = { preview = it.distinctSessions(); browser = false })
        return
    }
    if (editing) {
        val check = rememberConflictCheck()
        ExamDestination(entries, tables.filterNot { it.archived }, active, if (preview == null) current else null, preview ?: current?.rows.orEmpty(), { editing = false }) { changed ->
            check.run({ batchExamConflicts(changed, entries, tables, loadWeek) }) {
                persist(changed) {
                    selected = changed.id
                    editing = false
                    preview = null
                    if (initialImport) close()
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
                                    Modifier.clickable { tableMenu = true }, fontSize = 12.sp,
                                    color = scheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                DropdownMenu(tableMenu, { tableMenu = false }) {
                                    available.forEach { entry ->
                                        DropdownMenuItem({ Text((if (entry.id == current?.id) "✓ " else "") + entry.name) },
                                            { selected = entry.id; tableMenu = false })
                                    }
                                    entries.filter { it.archived }.forEach { book ->
                                        DropdownMenuItem({Text("恢复归档 · "+book.name)},{
                                            tableMenu=false;persist(book.copy(archived=false)) { selected=book.id }
                                        })
                                    }
                                    if (entries.isEmpty()) DropdownMenuItem({ Text("暂无考试表") }, {}, enabled = false)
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
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp)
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
                        TextButton({filters=!filters;if(!filters)query=""}){Text(if(filters) "收起" else "搜索")}
                    }
                    if(filters) OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().padding(horizontal=10.dp),singleLine=true,
                        label={Text("课程、代码、考场")})
                }
                if (!weekly) Row(Modifier.fillMaxWidth().heightIn(min = 30.dp).padding(horizontal = 5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("${rows.size} 场 · ${visibleColumns.size} 列" +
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
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().mountains().safeDrawingPadding().padding(16.dp)) {
        PageTitle("核对考试信息", back)
        Text("${rows.first().term} · ${rows.size} 场 · 点按查看详情")
        Text("请核对学期和考试场次")
        key(current?.id, preview) {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 12.dp)) {
                items(rows) { exam ->
                    var expanded by remember(exam) { mutableStateOf(false) }
                    Card(Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
                        Column(Modifier.padding(14.dp)) {
                            Text(exam.name, style = MaterialTheme.typography.titleMedium)
                            Text(exam.time.ifBlank { "时间待定" })
                            Text(listOf("cdxqmc", "cdmc").mapNotNull { exam.fields[it] }
                                .filter { it.isNotBlank() }.joinToString(" · ") +
                                "  座号 " + exam.fields.getValue("zwh").ifBlank { "待定" })

                            if (expanded) {
                                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                                examFields.forEach { (key, title) ->
                                    if (key !in setOf("kcmc", "kssj", "cdxqmc", "cdmc", "zwh"))
                                        Text("$title  " + exam.fields.getValue(key).ifBlank { "—" })
                                }
                            }
                        }
                    }
                }
            }
        }
        Button({ editing = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("选择考试表和课表") }
    }
}

@Composable
private fun ExamDestination(entries: List<ExamTable>, tables: List<Timetable>, active: Timetable?,
                            original: ExamTable?, rows: List<Exam>, close: () -> Unit,
                            finish: (ExamTable) -> Unit) {
    val eligible = remember(entries, rows) {
        entries.filterNot { it.archived }.filter { it.rows.isEmpty() || it.rows.first().term == rows.firstOrNull()?.term }
    }
    var target by remember {
        mutableStateOf(original ?: eligible.singleOrNull { it.rows.isNotEmpty() })
    }
    val plan = remember(target, rows) { if (original == null) target?.compareExams(rows) else null }
    var selected by remember(target) { mutableStateOf(emptySet<Exam>()) }
    val merged = remember(plan, selected, rows) { plan?.merge(requireNotNull(target), selected) ?: rows }
    val sizeCheck by key(merged) {
        produceState<Boolean?>(null) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { encodeExams(merged).length > MAX_BYTES }
        }
    }
    var name by remember(target) { mutableStateOf(target?.name ?: rows.first().term) }
    var ids by remember(target) { mutableStateOf(target?.targets ?: setOfNotNull(active?.id)) }
    val duplicate = entries.any { it.id != target?.id && it.name == name.trim() }
    val outside = remember(tables, ids, merged) { tables.filter { it.id in ids }.filter { table ->
        merged.any { exam ->
            val date = runCatching { java.time.LocalDate.parse(exam.time.take(10)) }.getOrNull()
            date == null || table.term.weekOn(date) == null
        }
    } }
    val initialTarget = remember { target }
    var discard by remember { mutableStateOf(false) }
    val dirty = selected.isNotEmpty() || name != (target?.name ?: rows.firstOrNull()?.term) ||
        ids != (target?.targets ?: setOfNotNull(active?.id))
    var afterDiscard by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun choose(next: ExamTable?) {
        if (next == target) return
        if (dirty) {
            afterDiscard = { target = next }
            discard = true
        } else target = next
    }
    val cancel = {
        afterDiscard = null
        if (initialTarget != target || dirty) discard = true else close()
    }
    FormPageDialog(onDismissRequest = cancel, title = { Text("考试表与关联课表") }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (original == null) {
                FilterChip(target == null, { choose(null) }, { Text("新建考试表") })
                eligible.forEach { entry ->
                    Row(Modifier.fillMaxWidth().clickable { choose(entry) }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(target?.id == entry.id, { choose(entry) })
                        Text("同步到 · ${entry.name}（${entry.rows.size} 场）")
                    }
                }
                if (eligible.size < entries.size) Text("仅列出同学期考试表和空表")
                if (plan != null) {
                    Text("新增 " + plan.additions.size + " 场 · 重复 " + plan.duplicates +
                        " 场 · 已选更新 " + selected.size + " 场", fontWeight = FontWeight.Bold)
                    Text("仅更新勾选的考试")
                    if (plan.additions.isEmpty() && plan.updates.none { !it.locked } && plan.ambiguous.isEmpty())
                        Text("没有需要同步的考试。", color = MaterialTheme.colorScheme.primary)
                    plan.additions.forEach { Text("新增 · " + it.name + "  " + it.time) }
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
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("考试表名称") }, singleLine = true, isError = duplicate)
            if (duplicate) Text("名称已使用，请改名或选择原考试表", color = MaterialTheme.colorScheme.error)
            Text("添加到哪些课表？", Modifier.padding(top = 14.dp), style = MaterialTheme.typography.titleMedium)
            Text("可多选，留空则独立保存")
            tables.forEach { table ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(table.id in ids, { ids = if (it) ids + table.id else ids - table.id })
                    Text(table.name + if (active?.id == table.id) "（当前）" else "")
                }
            }
            if (outside.isNotEmpty()) Text("部分日期不在 ${outside.joinToString { it.name }} 的学期内或尚未确定，可在考试安排中查看。",
                color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = {
        TextButton({
            finish(target?.copy(name = name.trim(), rows = merged, targets = ids)
                ?: ExamTable(name.trim(), rows, ids))
        }, enabled = name.isNotBlank() && !duplicate && sizeCheck == false) {
            Text(if (original == null && target != null) "确认同步" else "保存")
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
