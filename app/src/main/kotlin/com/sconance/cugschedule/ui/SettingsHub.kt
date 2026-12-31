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
                         courses: () -> Unit, records: () -> Unit, scroll: ScrollState) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("general", 0) }
    var campus by remember { mutableStateOf(prefs.preferredCampus()) }
    var last by remember { mutableStateOf(prefs.getBoolean("restoreLast", false)) }
    var appearance by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    var section by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    if(section.isNotEmpty()) {
        ToolsPage(section,state.catalog,state.activeTableId) { section="" }
        return
    }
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
        DisplaySettings(displayPrefs.options(), (state.content as? WeekContent.Ready)?.schedule, { appearance = false }) {
            it.save(displayPrefs); context.sendBroadcast(com.sconance.cugschedule.widgetRefresh(context)); appearance = false
        }
    }
    Column(Modifier.fillMaxSize().mountains().safeDrawingPadding().verticalScroll(scroll).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PageTitle("设置", close)
        FormSection("当前课表")
        HubRow("管理全部课表", default?.let { "默认：${it.name}" } ?: "尚未设置默认课表", tables, mark = Mark.Calendar)
        HubRow("课程管理与配色", "", courses, state.content is WeekContent.Ready, Mark.Calendar)
        HubRow("调课记录", "", records, state.content is WeekContent.Ready, Mark.File)
        HubRow("学期统计",table?.name.orEmpty(),{ section="学期统计" },table!=null,Mark.File)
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
        HubRow("课表显示设置", table?.name ?: "请先新建课表", { appearance = true }, table != null, mark = Mark.Palette)
        HubRow("桌面小部件","添加、调整与使用教程",{ section="桌面小部件" },mark=Mark.Palette)
        FormSection("提醒")
        HubRow("通知与提醒","课前、考试、倒计时与明日概览",{ section="通知与提醒" },mark=Mark.Calendar)
        HubRow("权限与后台运行","通知、闹钟与故障排查",{section="权限与后台运行"})
        FormSection("全局设置")
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("默认校区与作息", style = MaterialTheme.typography.titleMedium)
                CampusPair(campus, campus) {
                    campus = it
                    prefs.edit { putString("defaultCampus", it.name) }
                }
                Text("仅用于新建课表",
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
        ClearCacheRow()
        Spacer(Modifier.height(6.dp))
        FormSection("其他")
        HubRow("关于", "", { about = true })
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
                if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            }
        }
        HubRow("教务课表导入 / 同步", "", school, mark = Mark.Calendar)
        HubRow("教务考试导入", "", exams, mark = Mark.Exam)
        HubRow("ICS 日历导入", "", calendar, mark = Mark.File)
    }
}
