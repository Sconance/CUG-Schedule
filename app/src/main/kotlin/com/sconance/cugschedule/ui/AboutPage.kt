package com.sconance.cugschedule.ui

import android.content.Intent
import androidx.core.net.toUri
import androidx.core.content.edit
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.BuildConfig
import com.sconance.cugschedule.R
import com.sconance.cugschedule.data.*
import kotlinx.coroutines.*

internal class UpdateSession(initial: SemesterDefault) {
    var source by mutableStateOf(UpdateSource.AUTO)
    var automatic by mutableStateOf<Boolean?>(null)
    var semester by mutableStateOf(initial)
    var manual by mutableStateOf(false)
    var checking by mutableStateOf(false)
    var request by mutableIntStateOf(0)
    var upgrade by mutableStateOf<Release?>(null)
    var message by mutableStateOf<String?>(null)

    fun checkNow() {
        message = null
        manual = true
        if (!checking) request++
    }
}

internal val LocalUpdates = staticCompositionLocalOf { UpdateSession(bundledSemester) }

@Composable
internal fun UpdateHost(
    checkRelease: (() -> Release?)? = null,
    checkSemester: ((android.content.SharedPreferences) -> SemesterDefault)? = null,
    askBeforeNetwork: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.applicationContext.getSharedPreferences("updates", 0) }
    val state = remember {
        UpdateSession(prefs.semesterDefault()).apply {
            source = UpdateSource.entries.find { it.name == prefs.getString("source", null) } ?: UpdateSource.AUTO
            automatic = if (askBeforeNetwork) (prefs.all["automatic"] as? Boolean)?.takeIf {
                !it || prefs.getBoolean("dualSourceNotice", false)
            } else true
        }
    }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val cutoff = System.currentTimeMillis() - 86400000L
            updateFolder(context).listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        }
    }
    LaunchedEffect(state.automatic) {
        if (askBeforeNetwork) state.automatic?.let { prefs.edit { putBoolean("automatic", it); putBoolean("dualSourceNotice", true) } }
    }
    LaunchedEffect(state.request, state.automatic) {
        if (!state.manual && state.automatic != true) {
            state.checking = false
            return@LaunchedEffect
        }
        val day = java.time.LocalDate.now().toEpochDay()
        if (!state.manual && checkRelease == null && prefs.getLong("lastDay", -1) == day) return@LaunchedEffect
        val source = state.source
        state.checking = true
        val config = async(Dispatchers.IO) { runCatching { checkSemester?.invoke(prefs) ?: refreshSemester(prefs, source) } }
        val release = async(Dispatchers.IO) { runCatching { if (checkRelease != null) checkRelease() else latestRelease(source) } }
        val previous = state.semester
        val configResult = config.await()
        state.semester = configResult.getOrDefault(previous)
        val result = release.await()
        if (checkRelease == null && result.isSuccess && configResult.isSuccess) prefs.edit { putLong("lastDay", day) }
        val next = result.getOrNull()
        if (next != null && isNewerVersion(next.tag, BuildConfig.VERSION_NAME) == true) {
            state.upgrade = next
        } else if (state.manual) {
            state.message = when {
                result.exceptionOrNull() is RateLimited -> "GitHub 请求次数已达上限，请稍后再试"
                result.isFailure -> "版本检查失败，请稍后重试"
                next == null -> "暂无新版本"
                else -> "当前已是最新版本"
            }
        }
        state.manual = false
        state.checking = false
    }
    LaunchedEffect(state.message) {
        if (state.message != null) { delay(3500); state.message = null }
    }
    CompositionLocalProvider(LocalUpdates provides state) {
        Box(Modifier.fillMaxSize()) {
            content()
            val status = if (state.manual) "正在检测更新…" else state.message
            if (status != null) Snackbar(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                .padding(16.dp)) { Text(status) }
        }
        state.upgrade?.let { release ->
            key(release) { UpdateDialog(release, { state.upgrade = null }, state::checkNow) }
        }
        if (state.automatic == null) {
            var reading by remember { mutableStateOf(false) }
            if (reading) FormPageDialog(onDismissRequest = { reading = false },
                title = { Text("隐私政策") }, text = { PolicyText() },
                confirmButton = { TextButton({ reading = false }) { Text("返回") } })
            else AlertDialog(onDismissRequest = { state.automatic = false },
                title = { Text("启动时检查更新？") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text("课表和考试保存在本机。自动检查每天优先连接 GitHub，失败时切换至 Gitee 获取版本和学期配置。所选平台 可接收 IP 地址等网络信息。不会发送你的课表或教务账号。")
                        TextButton({ reading = true }) { Text("阅读隐私政策") }
                        Text("选择仅手动检查也能正常使用课表，随时可在「关于」中更改。")
                    }
                },
                confirmButton = { Button({ state.automatic = true }) { Text("允许自动检查") } },
                dismissButton = { TextButton({ state.automatic = false }) { Text("仅手动检查") } })
        }
    }
}

@Composable
private fun PolicyText() {
    val resources = LocalResources.current
    val text = remember(resources) { resources.openRawResource(R.raw.privacy).bufferedReader().use { it.readText() } }
    Text(text, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun AboutPage(close: () -> Unit) {
    val state = LocalUpdates.current
    val context = LocalContext.current
    val aboutScroll = rememberScrollState()
    var license by remember { mutableStateOf(false) }
    var privacy by remember { mutableStateOf(false) }
    BackHandler { if (privacy) privacy = false else if (license) license = false else close() }
    if (privacy) {
        Column(Modifier.fillMaxSize().slidePage(3).safeDrawingPadding().padding(16.dp)) {
            PageTitle("隐私政策", { privacy = false })
            PolicyText()
        }
        return
    }
    if (license) {
        val resources = LocalResources.current
        val text = remember(resources) { resources.openRawResource(R.raw.mit_license).bufferedReader().use { it.readText() } }
        Column(Modifier.fillMaxSize().slidePage(3).safeDrawingPadding().padding(16.dp)) {
            PageTitle("MIT License", { license = false })
            Text(text, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    Column(Modifier.fillMaxSize().slidePage(2).safeDrawingPadding().verticalScroll(aboutScroll).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PageTitle("关于", close)
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primaryContainer,
            shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MarkIcon(Mark.Calendar)
                Text("CUG 课程表", style = MaterialTheme.typography.headlineSmall)
            }
        }
        HubRow("版本 " + BuildConfig.VERSION_NAME, "点击检查更新",
            state::checkNow, !state.manual, Mark.Update)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("每日启动时检查更新和学期配置", Modifier.weight(1f))
            Switch(state.automatic == true, { state.automatic = it })
        }
        Text(if (state.source == UpdateSource.AUTO) "更新源 · GitHub 优先，失败时切换 Gitee" else "更新源")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            UpdateSource.entries.forEach { site ->
                FilterChip(state.source == site, {
                    state.source = site
                    context.getSharedPreferences("updates", 0).edit { putString("source", site.name) }
                }, { Text(site.label) }, enabled = !state.checking)
            }
        }
        var log by remember { mutableStateOf(false) }
        HubRow("更新日志", "", { log = true })
        if (log) AlertDialog(onDismissRequest = { log = false }, title = { Text("更新日志") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FormSection("Beta 9")
                    Text("新增教务刷新记录、课程与考试搜索、课程和教室简称、每日安排数与考试座号显示。优化教务浏览、设置目录、明暗主题和分享预览。")
                    FormSection("Beta 8")
                    Text("进入教务管理后可一键导入本学期课表和考试。可自动识别当前查询页面，手动选择新建或同步到已有表，考试按需关联。")
                    Text("未排课课程可在课程管理中查看和补充时间。增强默认课程配色的区分度，精简设置、提醒和小部件教程。")
                    FormSection("Beta 7")
                    Text("点选中的日期查看当天安排，点周次按日历跳转。课程搜索支持简称和全部课次，长按课程可快速调课、停课或编辑。")
                    Text("新增紧凑一屏、教室精简和删除撤销。自动检查每天一次，支持 GitHub 和 Gitee。")
                    FormSection("Beta 6")
                    Text("课表支持并排或折叠重叠安排，课程详情可查看进度、关联考试并跳到下次课。新增课表归档和排序。")
                    Text("考试支持搜索、状态筛选、归档和单独导出。同步预览展示字段差异，提醒可按日期暂停。")
                    Text("桌面小部件支持系统深浅色、字重、关联考试和周次切换。优化切周和卡片排版。")
                    FormSection("Beta 5")
                    Text("优化提醒调度、权限诊断和桌面小部件。支持拖动通知字段排序、独立选择考试表和跳转对应课程详情。")
                    Text("新增课前与考试提醒、下一场考试倒计时、明日概览、学期统计和桌面快捷方式。小部件支持六种布局和实时预览。")
                    FormSection("Beta 4")
                    Text("课程和调补课可指定起止时间。新增月历、时间滚轮、网格线开关和教务导入指引。")
                    Text("重做四种桌面课表，近日课程支持跨周。优化课表滚动，支持应用内下载更新。")
                    Text("壁纸在本机预加载，课表显示设置支持实时预览。ICS 保留自定义时间，编辑时自动保存草稿。")
                    FormSection("Beta 3")
                    Text("新增桌面小部件、当前时间线、上课高亮和壁纸取色，优化滑动切周。")
                    FormSection("Beta 2")
                    Text("支持浏览学期前后的自然周，合并课程管理和配色，新增缓存清理。")
                }
            }, confirmButton = { TextButton({ log = false }) { Text("关闭") } })
        FormSection("数据与隐私")
        HubRow("隐私政策", "", { privacy = true })
        HubRow("开源许可", "MIT License", { license = true })
        HubRow("项目主页", "GitHub · CUG-Schedule", {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, PROJECT_URL.toUri())) }
                .onFailure { state.message = "无法打开浏览器" }
        }, mark = Mark.Share)
    }
}
