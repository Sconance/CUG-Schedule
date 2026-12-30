package com.sconance.cugschedule.ui

import android.content.Intent
import androidx.core.net.toUri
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
    checkRelease: () -> Release? = ::latestRelease,
    checkSemester: (android.content.SharedPreferences) -> SemesterDefault = ::refreshSemester,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.applicationContext.getSharedPreferences("updates", 0) }
    val state = remember { UpdateSession(prefs.semesterDefault()) }
    LaunchedEffect(state.request) {
        state.checking = true
        val config = async(Dispatchers.IO) { runCatching { checkSemester(prefs) } }
        val release = async(Dispatchers.IO) { runCatching { checkRelease() } }
        val previous = state.semester
        val configResult = config.await()
        state.semester = configResult.getOrDefault(previous)
        val result = release.await()
        val next = result.getOrNull()
        if (next != null && isNewerVersion(next.tag, BuildConfig.VERSION_NAME) == true) {
            state.upgrade = next
        } else if (state.manual) {
            state.message = when {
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
            AlertDialog(onDismissRequest = { state.upgrade = null },
                title = { Text("发现新版本 " + release.tag) },
                text = {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("当前版本 " + BuildConfig.VERSION_NAME, style = MaterialTheme.typography.bodySmall)
                        Text(release.notes.ifBlank { "新版本已发布，是否前往下载？" })
                    }
                },
                confirmButton = {
                    Button({
                        state.upgrade = null
                        val url = PROJECT_URL + "/releases/tag/" + release.tag
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
                            .onFailure { state.message = "无法打开浏览器" }
                    }) { Text("前往更新") }
                },
                dismissButton = { TextButton({ state.upgrade = null }) { Text("稍后再说") } })
        }
    }
}

@Composable
internal fun AboutPage(close: () -> Unit) {
    val state = LocalUpdates.current
    val context = LocalContext.current
    var license by remember { mutableStateOf(false) }
    BackHandler { if (license) license = false else close() }
    if (license) {
        val resources = LocalResources.current
        val text = remember(resources) { resources.openRawResource(R.raw.mit_license).bufferedReader().use { it.readText() } }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            PageTitle("MIT License", { license = false })
            Text(text, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    Column(Modifier.fillMaxSize().mountains().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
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
        FormSection("本版更新")
        Text("Beta 2 新增统一的调课记录和导入冲突检查。支持跨学期浏览、复制课表配色，在课程管理中直接调色。")
        FormSection("数据与隐私")
        Text("课程和考试保存在本机。教务登录由学校网页处理。检查更新时会访问 GitHub。",
            style = MaterialTheme.typography.bodyMedium)
        HubRow("开源许可", "MIT License", { license = true })
        HubRow("项目主页", "GitHub · CUG-Schedule", {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, PROJECT_URL.toUri())) }
                .onFailure { state.message = "无法打开浏览器" }
        }, mark = Mark.Share)
    }
}
