@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sconance.cugschedule.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.contract.Timetable
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.importer.*
import java.time.LocalDate
import java.time.LocalTime

@Composable
internal fun ExamEditor(active: Timetable?, entries: List<ExamTable>, current: ExamTable?,
                        original: Exam?, close: () -> Unit, linked: Timetable?, preferredDate: LocalDate?, save: (ExamTable, Exam) -> Unit) {
    val parsed = original?.timed()
    var create by rememberSaveable { mutableStateOf(current == null) }
    var title by rememberSaveable { mutableStateOf("") }
    var associate by rememberSaveable { mutableStateOf(false) }
    val target = current.takeUnless { create }
    val source = if (create) active else linked
    val knownDate = remember(target) { target?.rows?.firstNotNullOfOrNull { it.timed()?.date } }
    val start = source?.term?.startsOn ?: knownDate ?: LocalDate.now()
    val year = if (start.monthValue >= 8) start.year else start.year - 1
    val semester = target?.rows?.firstOrNull()?.fields
    var fields by rememberSaveable {
        mutableStateOf(original?.fields ?: examFields.keys.associateWith {
            when (it) {
                "xnmc" -> semester?.get(it) ?: "$year-${year+1}"
                "xqmmc" -> semester?.get(it) ?: if (start.monthValue >= 8) "1" else "2"
                "cdxqmc" -> source?.let { it.campus.label() + "校区" }.orEmpty()
                else -> ""
            }
        })
    }
    var date by rememberSaveable { mutableStateOf(parsed?.date ?: runCatching {
        LocalDate.parse(original?.time.orEmpty().take(10))
    }.getOrNull() ?: preferredDate?.takeIf { original == null } ?: source?.let { LocalDate.now().coerceIn(it.term.startsOn, it.term.endsOn) } ?: knownDate ?: LocalDate.now()) }
    fun chooseDestination(newTable: Boolean) {
        if (create == newTable) return
        val next = if (newTable) active else linked
        val reference = if (newTable) null else current?.rows?.firstOrNull()
        val today = LocalDate.now()
        val fallback = if (newTable) today else current?.rows?.firstNotNullOfOrNull { it.timed()?.date } ?: today
        val first = next?.term?.startsOn ?: fallback
        val nextYear = if (first.monthValue >= 8) first.year else first.year - 1
        val defaults = mutableMapOf("xnmc" to (reference?.fields?.get("xnmc") ?: "$nextYear-${nextYear+1}"),
            "xqmmc" to (reference?.fields?.get("xqmmc") ?: if (first.monthValue >= 8) "1" else "2"))
        if (fields["cdxqmc"] == source?.let { it.campus.label() + "校区" }.orEmpty())
            defaults["cdxqmc"] = next?.let { it.campus.label() + "校区" }.orEmpty()
        if (preferredDate == null && date == (source?.let { today.coerceIn(it.term.startsOn, it.term.endsOn) } ?: knownDate ?: today))
            date = next?.let { today.coerceIn(it.term.startsOn, it.term.endsOn) } ?: fallback
        fields = fields + defaults
        create = newTable
    }
    var from by rememberSaveable { mutableStateOf(parsed?.start ?: LocalTime.of(9, 0)) }
    var to by rememberSaveable { mutableStateOf(parsed?.end ?: LocalTime.of(11, 0)) }
    var keep by rememberSaveable { mutableStateOf(original != null && parsed == null) }
    var more by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val initial = rememberSaveable { listOf(fields, date, from, to, keep, create, title, associate) }
    val dirty = initial != listOf(fields, date, from, to, keep, create, title, associate)
    var discard by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val requestClose = { if (saving) Unit else if (dirty) discard = true else close() }
    BackHandler { requestClose() }
    if (discard) DiscardChanges({ discard = false }, close)
    val duplicate = create && entries.any { it.name == title.trim() }
    val valid = (!create || title.isNotBlank() && !duplicate) && (keep || from < to) &&
        listOf("kcmc","xnmc","xqmmc").all { !fields[it].isNullOrBlank() }
    @Composable fun field(key: String, modifier: Modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(fields[key].orEmpty(), { fields = fields + (key to it); error = null },
            modifier, label = { Text(examFields.getValue(key)) }, singleLine = key != "ksbz")
    }

    Column(Modifier.fillMaxSize().slidePage(2).safeDrawingPadding().imePadding().padding(16.dp)) {
        PageTitle(if (original == null) "手动添加考试" else "编辑考试", requestClose)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FormSection("考试信息")
            if (current != null && original == null) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!create, { chooseDestination(false) }, { Text("当前考试表") })
                    Spacer(Modifier.width(8.dp))
                    FilterChip(create, { chooseDestination(true) }, { Text("新建考试表") })
                }
            }
            if (target == null) {
                OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("考试表名称") },
                    singleLine = true, isError = duplicate)
                if (duplicate) Text("已有同名考试表，请修改名称", color = MaterialTheme.colorScheme.error)
                if (active != null) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(associate, { associate = it })
                        Text("关联「${active.name}」")
                    }
                }
            } else Text("保存到「${target.name}」 · 关联 ${target.targets.size} 张课表")
            field("kcmc")
            if (semester == null || (original != null && target.rows.size == 1)) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth < 340.dp || LocalDensity.current.fontScale > 1.2f) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            field("xnmc"); field("xqmmc")
                        }
                    } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        field("xnmc", Modifier.weight(2f))
                        field("xqmmc", Modifier.weight(1f))
                    }
                }
            } else Text(target.rows.first().term)
            if (keep) {
                Text("考试时间 · " + if (original != null && parsed == null) original.time.ifBlank { "待定" } else "待定")
                OutlinedButton({ keep = false }, Modifier.fillMaxWidth()) { Text("指定考试日期和时间") }
            } else {
                TextButton({ keep = true }, Modifier.fillMaxWidth()) { Text("时间待定，稍后填写") }
                DateField(date, "考试日期") { date = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClockField(from, "开始", Modifier.weight(1f)) { to = shiftedEnd(from, to, it); from = it }
                    ClockField(to, "结束", Modifier.weight(1f)) { to = it }
                }
                if (from >= to) Text("结束时间需晚于开始时间", color = MaterialTheme.colorScheme.error)
                if ((!create || associate) && source != null && source.term.weekOn(date) == null) Text("日期超出关联课表的学期，仍可在考试安排查看。")
            }
            HorizontalDivider()
            FormSection("考试地点")
            field("cdxqmc")
            field("cdmc")
            field("zwh")
            field("ksfs")
            field("ksbz")
            TextButton({ more = !more }) { Text(if (more) "收起其他信息" else "更多信息 · 考试名称、课程代码等") }
            if (more) listOf("ksmc","kch","cxbj","jxbmc","kkxy","jxbzc","xqmc","cdjc").forEach { field(it) }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button({
            val book = target ?: ExamTable(title.trim(), emptyList(), if (associate) setOfNotNull(active?.id) else emptySet())
            val values = fields.mapValues { it.value.trim() }.toMutableMap()
            if (!keep) values["kssj"] = "$date($from-$to)"
            else if (original == null || parsed != null) values["kssj"] = "待定"
            if (semester != null && !(original != null && book.rows.size == 1)) {
                for (k in listOf("xnmc", "xqmmc")) values[k] = semester.getValue(k)
            }
            val replacement = Exam(values)
            if (saving) return@Button
            saving = true
            scope.launch {
                try {
                    val changed = withContext(Dispatchers.Default) { book.changeExam(original, replacement) }
                    save(changed, replacement)
                } catch (e: IllegalArgumentException) {
                    error = e.message
                } finally { saving = false }
            }
        }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !saving && valid && (original == null || dirty)) { Text("保存考试") }
    }
}
