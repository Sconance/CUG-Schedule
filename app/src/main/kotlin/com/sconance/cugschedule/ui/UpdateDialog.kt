package com.sconance.cugschedule.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.sconance.cugschedule.BuildConfig
import com.sconance.cugschedule.data.*
import java.io.File
import kotlinx.coroutines.*

private enum class Stage { OFFER, DOWNLOADING, FAILED, PERMISSION, READY }

@Composable
internal fun UpdateDialog(release: Release, close: () -> Unit, refresh: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var stage by remember { mutableStateOf(Stage.OFFER) }
    val source = LocalUpdates.current.source
    var site by remember { mutableStateOf(source.sites().first()) }
    var switching by remember { mutableStateOf(false) }
    var percent by remember { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf("") }
    var file by remember { mutableStateOf<File?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var handedOff by remember { mutableStateOf(false) }
    val asset = release.apk

    fun install() {
        val apk = file
        if (apk == null || !apk.isFile) {
            failure = "安装包已清理，请重新下载"
            stage = Stage.FAILED
            return
        }
        if (!context.packageManager.canRequestPackageInstalls()) {
            stage = Stage.PERMISSION
            return
        }
        stage = Stage.READY
        failure = ""
        runCatching {
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", apk)
            val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(intent)
            handedOff = true
        }.onFailure { failure = "无法打开系统安装界面，请检查设备的安装限制。" }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (context.packageManager.canRequestPackageInstalls()) install()
        else failure = "尚未允许安装。可重新授权，也可稍后再更新。"
    }
    fun download() {
        if (asset == null) { close(); refresh(); return }
        percent = 0
        switching = false
        site = source.sites().first()
        failure = ""
        stage = Stage.DOWNLOADING
        job = scope.launch {
            try {
                file = downloadUpdate(context, release, source, { switching = it != site; site = it }) { percent = it; if (it > 0) switching = false }
                install()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = if (e is IllegalArgumentException) "安装包校验未通过，已停止安装。"
                    else "下载失败，请检查网络和可用空间后重试。"
                stage = Stage.FAILED
            }
        }
    }
    fun dismiss() {
        job?.cancel()
        if (!handedOff) file?.delete()
        close()
    }
    val scroll = rememberScrollState()
    LaunchedEffect(stage, failure) { scroll.scrollTo(0) }
    AlertDialog(onDismissRequest = ::dismiss,
        title = { Text("发现新版本 " + release.tag) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("当前版本 " + BuildConfig.VERSION_NAME + (asset?.let {
                    " · %.2f MB".format(it.size / 1048576.0)
                } ?: ""), style = MaterialTheme.typography.bodySmall)
                if (failure.isNotBlank()) Text(failure, color = MaterialTheme.colorScheme.error)
                when (stage) {
                    Stage.DOWNLOADING -> {
                        Text(if (switching) "正在切换至 Gitee…" else if (percent == 100) "正在校验安装包…" else "正在从 ${site.label} 下载  $percent%")
                        LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                    Stage.PERMISSION -> Text("安装包已校验。请在系统设置中允许 CUG 课程表安装应用，返回后由你确认安装。")
                    Stage.READY -> Text("安装包已校验。若已关闭系统安装界面，可再次打开。")
                    Stage.OFFER -> if (asset == null) Text("该版本暂未提供可校验的安装包，请稍后重新检查。")
                    Stage.FAILED -> Unit
                }
                if (stage == Stage.OFFER) Text(release.notes.ifBlank { "新版本已发布" })
            }
        },
        confirmButton = {
            when (stage) {
                Stage.OFFER -> Button(::download) { Text(if (asset == null) "重新检查" else "立即更新") }
                Stage.DOWNLOADING -> Unit
                Stage.FAILED -> Button(::download) { Text("重新下载") }
                Stage.READY -> Button(::install) { Text("再次安装") }
                Stage.PERMISSION -> Button({
                    if (context.packageManager.canRequestPackageInstalls()) install()
                    else runCatching {
                        permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            "package:${context.packageName}".toUri()))
                    }.onFailure { failure = "请在系统设置中手动允许安装未知应用。" }
                }) { Text("前往设置") }
            }
        },
        dismissButton = { TextButton(::dismiss) {
            Text(when (stage) {
                Stage.DOWNLOADING -> "取消下载"
                Stage.READY -> "关闭"
                else -> "稍后再说"
            })
        } })
}
