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

@Composable
internal fun ExamScreen(id: String, table: String, close: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(id) { context.getSharedPreferences("exams-$id", 0) }
    var saved by remember(id) { mutableStateOf(prefs.getString("data", null)) }
    var preview by remember(id) { mutableStateOf<List<Exam>?>(null) }
    var browser by remember { mutableStateOf(false) }
    val stored = remember(saved) { runCatching { saved?.let(::parseExams) }.getOrNull() }
    val rows = preview ?: stored.orEmpty()
    val back = { if (preview != null) preview = null else close() }
    BackHandler { back() }
    if (browser) {
        CugBrowser(onClose = { browser = false }, onExams = { preview = it; browser = false })
        return
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
        TextButton(onClick = back) { Text(if (preview == null) "返回课表" else "取消导入") }
        Text("考试安排 · $table", style = MaterialTheme.typography.titleLarge)
        if (rows.isNotEmpty()) Text("${rows.first().term} · ${rows.size} 场 · 点按查看详情")
        if (saved != null && stored == null) Text("本地考试数据读取失败", color = MaterialTheme.colorScheme.error)
        if (preview != null) {
            Text("请核对学期并确认未筛选课程。保存将替换该课表原有的 ${stored.orEmpty().size} 场考试。")
        } else if (rows.isEmpty()) {
            Text("从信息门户进入教务管理，打开「考试信息查询」，查询目标学期全部考试后点「导入当前考试」。")
        }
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
        Button(onClick = {
            val incoming = preview
            if (incoming == null) browser = true else {
                val data = encodeExams(incoming)
                prefs.edit().putString("data", data).apply()
                saved = data
                preview = null
            }
        }, modifier = Modifier.fillMaxWidth()) {
            Text(if (preview == null) "从教务导入考试" else "确认保存 ${rows.size} 场考试")
        }
    }
}
