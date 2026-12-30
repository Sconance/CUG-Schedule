package com.sconance.cugschedule.ui

import androidx.core.content.edit
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.contract.Timetable
import com.sconance.cugschedule.presentation.*

@Composable
internal fun SettingsHub(state: ScheduleUiState, close: () -> Unit, tables: () -> Unit,
                         imports: () -> Unit, semester: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("general", 0) }
    var campus by remember { mutableStateOf(prefs.preferredCampus()) }
    var last by remember { mutableStateOf(prefs.getBoolean("restoreLast", false)) }
    var appearance by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    if (about) {
        AboutPage { about = false }
        return
    }
    val table = state.catalog.tables.find { it.id == state.activeTableId }
    val style = remember { context.getSharedPreferences("appearance", 0) }
    var theme by remember { mutableStateOf(style.themeMode()) }
    val default = state.catalog.tables.find { it.id == state.catalog.defaultId }
    BackHandler { if (appearance) appearance = false else close() }
    if (appearance && table != null) {
        val displayPrefs = remember(table.id) { context.getSharedPreferences("display-${table.id}", 0) }
        DisplaySettings(displayPrefs.options(), { appearance = false }) {
            it.save(displayPrefs); appearance = false
        }
    }
    Column(Modifier.fillMaxSize().mountains().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PageTitle("设置", close)
        FormSection("全局设置")
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("默认校区与作息", style = MaterialTheme.typography.titleMedium)
                CampusPair(campus, campus) {
                    campus = it
                    prefs.edit { putString("defaultCampus", it.name) }
                }
                Text("用于新建课表。已有课表和跨校区课程不变。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("启动时恢复上次选择", style = MaterialTheme.typography.titleSmall)
                    Text(if (last) "打开最近查看的课表" else "打开默认课表", style = MaterialTheme.typography.bodySmall)
                }
                Switch(last, { last = it; prefs.edit { putBoolean("restoreLast", it) } })
            }
        }
        Spacer(Modifier.height(6.dp))
        FormSection("课表管理")
        HubRow("管理全部课表", default?.let { "默认：${it.name}" } ?: "尚未设置默认课表", tables, mark = Mark.Calendar)
        HubRow("当前学期设置", table?.let { "${it.name} · 共 ${it.term.weekCount} 周" } ?: "请先新建课表",
            semester, table != null, Mark.Calendar)
        FormSection("全局外观")
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassStylePicker(LocalGlass.current) { glass -> style.edit { putBoolean("glass", glass) } }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(theme == mode, { theme = mode; style.edit { putString("mode", mode.name) } }, { Text(mode.label) })
                    }
                }
            }
        }
        FormSection("当前课表")
        HubRow("课表显示设置", table?.name ?: "请先新建课表", { appearance = true }, table != null, mark = Mark.Palette)
        FormSection("数据管理")
        HubRow("导入与同步", "教务课表、考试、ICS 日历", imports, mark = Mark.Import)
        ClearCacheRow()
        Spacer(Modifier.height(6.dp))
        FormSection("其他")
        HubRow("关于", "版本、更新记录与开源许可", { about = true })
    }
}

@Composable
internal fun HubRow(title: String, description: String, action: () -> Unit, enabled: Boolean = true, mark: Mark = Mark.Info) {
    Card(onClick = action, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = if (LocalGlass.current) .84f else 1f))) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            MarkIcon(mark)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (enabled) Text("›", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ImportCenter(active: Timetable?, close: () -> Unit, school: () -> Unit,
                          calendar: () -> Unit, exams: () -> Unit) {
    BackHandler(onBack = close)
    Column(Modifier.fillMaxSize().mountains().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageTitle("导入与同步", close)
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primaryContainer,
            shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp)) {
                Text("当前课表", style = MaterialTheme.typography.labelMedium)
                Text(active?.name ?: "未选择课表", style = MaterialTheme.typography.titleLarge)
                Text(active?.let { "${it.campus.label()} · ${it.term.weekCount} 周" } ?: "可在导入时新建课表")
                if (active?.campus != defaultCampus()) Text("新建课表默认使用" + defaultCampus().label() + "校区",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        HubRow("教务课表导入 / 同步", "从信息门户进入教务，更新课表或新建", school, mark = Mark.Calendar)
        HubRow("教务考试导入", "核对新增场次，逐场确认时间和考场变化", exams, mark = Mark.Exam)
        HubRow("ICS 日历导入", "从手机选择 .ics 文件", calendar, mark = Mark.File)
        Text("同步前可查看新增、更新、冲突和删除项。", color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall)
    }
}
