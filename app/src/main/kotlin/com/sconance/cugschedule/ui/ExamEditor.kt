@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sconance.cugschedule.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.contract.Timetable
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.importer.*
import java.time.LocalDate
import java.time.LocalTime

@Composable
internal fun ExamEditor(active: Timetable?, entries: List<ExamTable>, current: ExamTable?,
                        original: Exam?, close: () -> Unit, save: (ExamTable, Exam) -> Unit) {
    val context = LocalContext.current
    val parsed = original?.timed()
    val start = active?.term?.startDate ?: LocalDate.now()
    val year = if (start.monthValue >= 8) start.year else start.year - 1
    var create by remember { mutableStateOf(current == null) }
    var title by remember { mutableStateOf(active?.let { "${it.name} · 考试" } ?: "我的考试") }
    val target = current.takeUnless { create }
    val semester = target?.rows?.firstOrNull()?.fields
    var fields by remember {
        mutableStateOf(original?.fields ?: examFields.keys.associateWith {
            when (it) {
                "xnmc" -> semester?.get(it) ?: "$year-${year+1}"
                "xqmmc" -> semester?.get(it) ?: if (start.monthValue >= 8) "1" else "2"
                "cdxqmc" -> active?.let { it.campus.label() + "校区" }.orEmpty()
                else -> ""
            }
        })
    }
    var date by remember { mutableStateOf(parsed?.date ?: runCatching {
        LocalDate.parse(original?.time.orEmpty().take(10))
    }.getOrNull() ?: active?.let { LocalDate.now().coerceIn(it.term.startsOn, it.term.endsOn) } ?: LocalDate.now()) }
    var from by remember { mutableStateOf(parsed?.start ?: LocalTime.of(9, 0)) }
    var to by remember { mutableStateOf(parsed?.end ?: LocalTime.of(11, 0)) }
    var keep by remember { mutableStateOf(original != null && parsed == null) }
    var more by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val initial = remember { listOf(fields, date, from, to, keep, create, title) }
    val dirty = initial != listOf(fields, date, from, to, keep, create, title)
    var discard by remember { mutableStateOf(false) }
    val requestClose = { if (dirty) discard = true else close() }
    BackHandler { requestClose() }
    if (discard) DiscardChanges({ discard = false }, close)
    val duplicate = create && entries.any { it.name == title.trim() }
    val valid = (!create || title.isNotBlank() && !duplicate) && (keep || from < to) &&
        listOf("kcmc","xnmc","xqmmc").all { !fields[it].isNullOrBlank() }
    @Composable fun field(key: String, modifier: Modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(fields[key].orEmpty(), { fields = fields + (key to it); error = null },
            modifier, label = { Text(examFields.getValue(key)) }, singleLine = key != "ksbz")
    }
    fun pick(value: LocalTime, update: (LocalTime) -> Unit) {
        TimePickerDialog(context, { _, h, m -> update(LocalTime.of(h, m)) },
            value.hour, value.minute, true).show()
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(if (original == null) "手动添加考试" else "编辑考试",
                Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(requestClose) { Text("取消") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FormSection("考试信息")
            if (current != null && original == null) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!create, { create = false }, { Text("当前考试表") })
                    Spacer(Modifier.width(8.dp))
                    FilterChip(create, { create = true }, { Text("新建考试表") })
                }
            }
            if (target == null) {
                OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("考试表名称") },
                    singleLine = true, isError = duplicate)
                Text(if (duplicate) "已有同名考试表，请修改名称" else if (active == null) "独立保存" else "保存后关联「${active.name}」")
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
                OutlinedButton({
                    DatePickerDialog(context, { _, y, m, d -> date = LocalDate.of(y, m + 1, d) },
                        date.year, date.monthValue - 1, date.dayOfMonth).show()
                }, Modifier.fillMaxWidth()) { Text("考试日期   $date") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ pick(from) { from = it } }, Modifier.weight(1f)) { Text("开始 $from") }
                    OutlinedButton({ pick(to) { to = it } }, Modifier.weight(1f)) { Text("结束 $to") }
                }
                if (from >= to) Text("结束时间需晚于开始时间", color = MaterialTheme.colorScheme.error)
                if (active != null && active.term.weekOn(date) == null) Text("日期超出当前课表的学期，仍可在考试安排查看。")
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
            val book = target ?: ExamTable(title.trim(), emptyList(), setOfNotNull(active?.id))
            val values = fields.mapValues { it.value.trim() }.toMutableMap()
            if (!keep) values["kssj"] = "$date($from-$to)"
            else if (original == null || parsed != null) values["kssj"] = "待定"
            if (semester != null && !(original != null && book.rows.size == 1)) {
                for (k in listOf("xnmc", "xqmmc")) values[k] = semester.getValue(k)
            }
            val replacement = Exam(values)
            val changed = try { book.changeExam(original, replacement) }
                catch (e: IllegalArgumentException) { error = e.message; return@Button }
            save(changed, replacement)
        }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = valid && (original == null || dirty)) { Text("保存考试") }
    }
}
