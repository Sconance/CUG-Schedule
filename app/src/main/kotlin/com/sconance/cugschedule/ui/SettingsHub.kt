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
                         courses: () -> Unit, records: () -> Unit, scroll: ScrollState, semester: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("general", 0) }
    var campus by remember { mutableStateOf(prefs.preferredCampus()) }
    var last by remember { mutableStateOf(prefs.getBoolean("restoreLast", false)) }
    var appearance by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    var section by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    if(section in listOf("学期统计","桌面小部件","通知与提醒","课程提醒","考试提醒")) {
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
    BackHandler { if (appearance) appearance = false else if(section.isNotEmpty()) section="" else close() }
    if (appearance && table != null) {
        val displayPrefs = remember(table.id) { context.getSharedPreferences("display-${table.id}", 0) }
        DisplaySettings(displayPrefs.options(), (state.content as? WeekContent.Ready)?.schedule, { appearance = false }) {
            it.save(displayPrefs); context.sendBroadcast(com.sconance.cugschedule.widgetRefresh(context)); appearance = false
        }
    }

    if(section.isNotEmpty()) {
        Column(Modifier.fillMaxSize().slidePage(2).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            PageTitle(section,{section=""})
            when(section) {
                "外观与主题" -> Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassStylePicker(LocalGlass.current) { glass,jade -> style.edit { putBoolean("glass", glass); putBoolean("jade",jade) } }
                Text("明暗模式",style=MaterialTheme.typography.titleMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(theme == mode, { theme = mode; style.edit { putString("mode", mode.name) } }, { Text(if(mode==ThemeMode.DARK) "夜航深色" else mode.label) })
                    }
                }
            }
        }

                "默认校区" -> Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("新课表默认校区", style = MaterialTheme.typography.titleMedium)
                CampusPair(campus, campus) {
                    campus = it
                    prefs.edit { putString("defaultCampus", it.name) }
                }
            }
        }
                "启动设置" -> Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("启动时恢复上次课表", style = MaterialTheme.typography.titleSmall)
                    if (!last) Text("打开默认课表", style = MaterialTheme.typography.bodySmall)
                }
                Switch(last, { last = it; prefs.edit { putBoolean("restoreLast", it) } })
            }
        }

                "存储与缓存" -> ClearCacheRow()
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().slidePage(1).safeDrawingPadding().verticalScroll(scroll).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        PageTitle("设置",close)
        val ready=state.content is WeekContent.Ready
        Group("教学管理") {
            Item("课表管理",Mark.Calendar,action=tables)
            Item("学期设置",Mark.Calendar,table!=null,semester)
            Item("课程管理",Mark.File,ready,courses)
            Item("调课记录",Mark.Update,ready,records)
            Item("学期统计",Mark.Exam,table!=null) { section="学期统计" }
        }
        Group("个性化") {
            Item("外观与主题",Mark.Palette) { section="外观与主题" }
            Item("课表显示",Mark.Calendar,table!=null) { appearance=true }
            Item("桌面小部件",Mark.Share) { section="桌面小部件" }
        }
        Group("通知") {
            Item("课程提醒",Mark.Calendar) { section="课程提醒" }
            Item("考试提醒",Mark.Exam) { section="考试提醒" }
            Item("提醒管理",Mark.Info) { section="通知与提醒" }
        }
        Group("通用") {
            Item("默认校区",Mark.Import) { section="默认校区" }
            Item("启动设置",Mark.Update) { section="启动设置" }
            Item("存储与缓存",Mark.Clear) { section="存储与缓存" }
            Item("关于",Mark.Info) { about=true }
        }
    }
}

@Composable
private fun Group(label:String, content:@Composable ColumnScope.()->Unit) {
    Text(label,Modifier.padding(start=6.dp,top=6.dp),style=MaterialTheme.typography.labelLarge,
        color=MaterialTheme.colorScheme.onSurfaceVariant)
    Surface(shape=MaterialTheme.shapes.medium,color=MaterialTheme.colorScheme.surface.copy(alpha=if(LocalGlass.current) .87f else 1f)) {
        Column(Modifier.padding(vertical=3.dp),content=content)
    }
}

@Composable
private fun Item(text:String,mark:Mark,enabled:Boolean=true,action:()->Unit) {
    val scheme=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(enabled=enabled,onClick=action).heightIn(min=50.dp).padding(horizontal=14.dp),
        verticalAlignment=Alignment.CenterVertically) {
        MarkIcon(mark,plain=true)
        Text(text,Modifier.weight(1f).padding(horizontal=12.dp),style=MaterialTheme.typography.bodyLarge,
            color=if(enabled) scheme.onSurface else scheme.outline)
        if(enabled) Text("›",style=MaterialTheme.typography.titleLarge,color=scheme.outline)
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
                          calendar: () -> Unit) {
    BackHandler(onBack = close)
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageTitle("导入与同步", close)
        if (active != null) Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primaryContainer,
            shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp)) {
                Text("当前课表", style = MaterialTheme.typography.labelMedium)
                Text(active.name, style = MaterialTheme.typography.titleLarge)
                Text("${active.campus.label()} · ${active.term.weekCount} 周")
            }
        }
        HubRow("地大教务导入", "", school, mark = Mark.Calendar)
        HubRow("ICS 日历导入", "", calendar, mark = Mark.File)
    }
}
