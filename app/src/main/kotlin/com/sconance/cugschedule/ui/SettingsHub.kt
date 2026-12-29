package com.sconance.cugschedule.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.BuildConfig
import com.sconance.cugschedule.contract.Timetable
import com.sconance.cugschedule.presentation.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

@Composable
internal fun SettingsHub(state: ScheduleUiState, close: () -> Unit, tables: () -> Unit,
                         imports: () -> Unit, share: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("general", 0) }
    var last by remember { mutableStateOf(prefs.getBoolean("restoreLast", false)) }
    var appearance by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val table = state.catalog.tables.find { it.id == state.activeTableId }
    val week = (state.content as? WeekContent.Ready)?.schedule
    val default = state.catalog.tables.find { it.id == state.catalog.defaultId }
    fun web(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { result = "无法打开浏览器" }
    }
    BackHandler { if (appearance) appearance = false else close() }
    if (appearance && table != null) {
        val displayPrefs = remember(table.id) { context.getSharedPreferences("display-${table.id}", 0) }
        DisplaySettings(displayPrefs.options(), week?.courses.orEmpty(), { appearance = false }) {
            it.save(displayPrefs); appearance = false
        }
    }
    Column(Modifier.fillMaxSize().mountains().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(close) { Text("‹ 返回") }
        Text("设置", style = MaterialTheme.typography.headlineMedium)
        Text("通用", style = MaterialTheme.typography.titleMedium)
        HubRow("课表管理", default?.let { "默认：${it.name}" } ?: "尚未设置默认课表", tables)
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("启动时恢复上次打开的课表", style = MaterialTheme.typography.titleSmall)
                    Text(if (last) "保留最近选择" else "打开默认课表", style = MaterialTheme.typography.bodySmall)
                }
                Switch(last, { last = it; prefs.edit().putBoolean("restoreLast", it).apply() })
            }
        }
        Spacer(Modifier.height(6.dp))
        Text("外观", style = MaterialTheme.typography.titleMedium)
        HubRow("主题与课表显示", table?.name ?: "请先新建课表", { appearance = true }, table != null)
        if (table == null) {
            GlassStylePicker(LocalGlass.current) { glass ->
                context.getSharedPreferences("appearance", 0).edit().putBoolean("glass", glass).apply()
            }
        }
        Spacer(Modifier.height(6.dp))
        Text("数据与分享", style = MaterialTheme.typography.titleMedium)
        HubRow("导入与同步", "教务课表、考试、ICS 日历", imports)
        HubRow("分享课表", "高清图片、ICS 日历", share, week != null)
        Spacer(Modifier.height(6.dp))
        Text("关于", style = MaterialTheme.typography.titleMedium)
        HubRow("CUG 课程表", "版本 ${BuildConfig.VERSION_NAME}", {}, false)
        HubRow(if (checking) "正在检查发布版本…" else "检查更新", "GitHub Releases", {
            checking = true
            scope.launch {
                result = withContext(Dispatchers.IO) { checkRelease() }
                checking = false
            }
        }, !checking)
        result?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        HubRow("查看发布版本", "在浏览器打开 GitHub Releases", { web("https://github.com/Sconance/CUG-Schedule/releases") })
        HubRow("开源项目", "查看源码及许可", { web("https://github.com/Sconance/CUG-Schedule") })
    }
}

@Composable
internal fun HubRow(title: String, description: String, action: () -> Unit, enabled: Boolean = true) {
    Card(onClick = action, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = if (LocalGlass.current) .84f else 1f))) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (enabled) Text("›", color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
internal fun ImportCenter(active: Timetable?, close: () -> Unit, school: () -> Unit,
                          calendar: () -> Unit, exams: () -> Unit) {
    BackHandler(onBack = close)
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(close) { Text("‹ 返回") }
        Text("导入与同步", style = MaterialTheme.typography.headlineMedium)
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primaryContainer,
            shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp)) {
                Text("当前课表", style = MaterialTheme.typography.labelMedium)
                Text(active?.name ?: "未选择课表", style = MaterialTheme.typography.titleLarge)
                Text(active?.let { "${it.campus.label()} · ${it.term.weekCount} 周" } ?: "可在导入时新建课表")
            }
        }
        HubRow("教务课表导入 / 同步", "登录地大信息门户，选择已有课表比对或新建", school)
        HubRow("教务考试导入", "读取考试信息，选择保存与关联课表", exams)
        HubRow("ICS 日历导入", "从本地日历文件导入课程", calendar)
        Text("同步前可查看新增、更新、冲突和删除项。", color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall)
    }
}

internal fun isNewerVersion(tag: String, installed: String): Boolean? {
    fun parts(s: String): List<Int>? {
        val pieces = s.trim().removePrefix("v").substringBefore('-').split('.')
        if (pieces.size != 3) return null
        return pieces.map { it.toIntOrNull()?.takeIf { n -> n >= 0 } ?: return null }
    }
    val a = parts(tag) ?: return null
    val b = parts(installed) ?: return null
    for (i in 0..2) if (a[i] != b[i]) return a[i] > b[i]
    return false
}
private fun checkRelease(): String {
    var conn: HttpURLConnection? = null
    return try {
        conn = URL("https://api.github.com/repos/Sconance/CUG-Schedule/releases/latest").openConnection() as HttpURLConnection
        conn.connectTimeout = 7000
        conn.readTimeout = 7000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "CUG-Schedule")
        conn.instanceFollowRedirects = false
        when (val status = conn.responseCode) {
            404 -> "GitHub 尚无正式发布版本。"
            200 -> {
                val body = conn.inputStream.bufferedReader().use { reader ->
                    val chars = CharArray(8192)
                    val out = StringBuilder()
                    while (true) {
                        val n = reader.read(chars)
                        if (n == -1) break
                        if (out.length + n > 262144) error("large release")
                        out.append(chars, 0, n)
                    }
                    out.toString()
                }
                val tag = JSONObject(body).optString("tag_name").take(80)
                when (isNewerVersion(tag, BuildConfig.VERSION_NAME)) {
                    true -> "发现新版本 $tag，可查看发布版本。"
                    false -> "最新正式版 $tag；当前版本 ${BuildConfig.VERSION_NAME}。"
                    null -> "最新发布 $tag，请查看发布说明。"
                }
            }
            else -> "检查失败（HTTP $status），可手动查看发布版本。"
        }
    } catch (_: Exception) { "无法连接 GitHub，请稍后重试或查看发布版本。" }
    finally { conn?.disconnect() }
}
