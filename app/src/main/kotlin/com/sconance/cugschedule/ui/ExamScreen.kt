package com.sconance.cugschedule.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.importer.*

import androidx.compose.foundation.*
import androidx.compose.ui.Alignment
import com.sconance.cugschedule.contract.Timetable
import com.sconance.cugschedule.data.*

@Composable
internal fun ExamScreen(active: Timetable, tables: List<Timetable>, entries: List<ExamTable>,
                        loadWeek: suspend (String, Int) -> com.sconance.cugschedule.contract.WeekSchedule,
                        save: (ExamTable) -> Unit, remove: (String) -> Unit, close: () -> Unit) {
    var selected by remember { mutableStateOf((entries.find { active.id in it.targets } ?: entries.firstOrNull())?.id) }
    val current = entries.find { it.id == selected } ?: entries.firstOrNull()
    var preview by remember { mutableStateOf<List<Exam>?>(null) }
    var browser by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    var original by remember { mutableStateOf<Exam?>(null) }
    var removing by remember { mutableStateOf<Exam?>(null) }
    if (manual) {
        val check = rememberConflictCheck()
        ExamEditor(active, entries, current, original, { manual = false }) { changed, replacement ->
            check.run({ examConflicts(changed, original, replacement, entries, tables, loadWeek) }) {
                save(changed)
                selected = changed.id
                manual = false
            }
        }
        ConflictDialog(check)
        return
    }
    removing?.let { exam ->
        if (current != null) AlertDialog(onDismissRequest = { removing = null },
            title = { Text("删除这场考试？") },
            text = { Text("「${exam.name}」\n${exam.time}\n将从「${current.name}」及其关联课表中移除，保留考试表和其他考试。") },
            confirmButton = { TextButton({ save(current.changeExam(exam, null)); removing = null }) { Text("确认删除") } },
            dismissButton = { TextButton({ removing = null }) { Text("取消") } })
    }
    val rows = preview ?: current?.rows.orEmpty()
    val back = { if (preview != null) preview = null else close() }
    BackHandler { back() }
    if (browser) {
        CugBrowser(onClose = { browser = false }, onExams = { preview = it; browser = false })
        return
    }
    if (editing) ExamDestination(entries, tables, active, if (preview == null) current else null,
        rows, { editing = false }) {
        save(it)
        selected = it.id
        editing = false
        preview = null
    }
    if (deleting && current != null) AlertDialog(onDismissRequest = { deleting = false },
        title = { Text("删除「${current.name}」？") },
        text = { Text("将从所有关联课表移除这张考试表，课程保持不变。") },
        confirmButton = { TextButton({ remove(current.id); deleting = false }) { Text("删除") } },
        dismissButton = { TextButton({ deleting = false }) { Text("取消") } })
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
        TextButton(onClick = back) { Text(if (preview == null) "返回课表" else "取消导入") }
        Text(if (preview == null) "考试安排" else "核对考试信息", style = MaterialTheme.typography.titleLarge)
        if (preview == null && current != null) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                entries.forEach { entry ->
                    FilterChip(entry.id == current.id, { selected = entry.id }, { Text(entry.name) })
                }
            }
            Text("关联课表 · " + tables.filter { it.id in current.targets }.joinToString { it.name }.ifBlank { "独立保存" })
            Row {
                TextButton({ editing = true }) { Text("改名或关联课表") }
                TextButton({ deleting = true }) { Text("删除考试表") }
            }
        }
        if (rows.isNotEmpty()) Text("${rows.first().term} · ${rows.size} 场 · 点按查看详情")
        if (preview != null) Text("请核对学期并确认未筛选课程。下一步选择保存位置。")
        else if (rows.isEmpty()) Text("暂无考试。可以手动添加，也可以从教务导入。")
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
                            if (preview == null) Row {
                                TextButton({ original = exam; manual = true }) { Text("编辑") }
                                TextButton({ removing = exam }) { Text("删除本场", color = MaterialTheme.colorScheme.error) }
                            }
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
        if (preview == null) OutlinedButton({ original = null; manual = true }, Modifier.fillMaxWidth()) {
            Text("＋ 手动添加考试")
        }
        Button({ if (preview == null) browser = true else editing = true }, Modifier.fillMaxWidth()) {
            Text(if (preview == null) "从教务导入考试" else "选择考试表和课表")
        }
    }
}

@Composable
private fun ExamDestination(entries: List<ExamTable>, tables: List<Timetable>, active: Timetable,
                            original: ExamTable?, rows: List<Exam>, close: () -> Unit,
                            finish: (ExamTable) -> Unit) {
    var target by remember { mutableStateOf(original) }
    var name by remember(target) { mutableStateOf(target?.name ?: rows.first().term) }
    var ids by remember(target) { mutableStateOf(target?.targets ?: setOf(active.id)) }
    val duplicate = entries.any { it.id != target?.id && it.name == name.trim() }
    val outside = tables.filter { it.id in ids }.filter { table ->
        rows.any { exam ->
            val date = runCatching { java.time.LocalDate.parse(exam.time.take(10)) }.getOrNull()
            date == null || table.term.weekOn(date) == null
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text("考试表与关联课表") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (original == null) {
                FilterChip(target == null, { target = null }, { Text("新建考试表") })
                entries.forEach { entry ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(target?.id == entry.id, { target = entry })
                        Text("替换 · ${entry.name}（${entry.rows.size} 场）")
                    }
                }
                if (target != null) Text("将替换原考试表，所有关联课表都会更新。", color = MaterialTheme.colorScheme.error)
            }
            OutlinedTextField(name, { name = it }, label = { Text("考试表名称") }, singleLine = true, isError = duplicate)
            if (duplicate) Text("名称已使用，请改名或选择原考试表", color = MaterialTheme.colorScheme.error)
            Text("显示在哪些课表？", Modifier.padding(top = 14.dp), style = MaterialTheme.typography.titleMedium)
            Text("可以多选，不选则独立保存。")
            tables.forEach { table ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(table.id in ids, { ids = if (it) ids + table.id else ids - table.id })
                    Text(table.name + if (active.id == table.id) "（当前）" else "")
                }
            }
            if (outside.isNotEmpty()) Text("部分日期不在 ${outside.joinToString { it.name }} 的学期内或尚未确定，可在考试安排中查看。",
                color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = {
        TextButton({
            finish(target?.copy(name = name.trim(), rows = rows, targets = ids)
                ?: ExamTable(name.trim(), rows, ids))
        }, enabled = name.isNotBlank() && !duplicate) {
            Text(if (original == null && target != null) "确认替换" else "保存")
        }
    }, dismissButton = { TextButton(close) { Text("取消") } })
}


@Composable
internal fun ExamStrip(rows: List<Exam>, open: () -> Unit) {
    var expanded by remember(rows) { mutableStateOf(false) }
    val first = rows.first()
    Surface(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp)
        .clickable { expanded = true }, color = androidx.compose.ui.graphics.Color(0xFFFFEACF),
        shape = MaterialTheme.shapes.medium) {
        Text("本周 ${rows.size} 场考试  ·  ${first.time.drop(5)}  ${first.name}",
            Modifier.padding(10.dp), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
    if (expanded) AlertDialog(onDismissRequest = { expanded = false }, title = { Text("本周考试") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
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
