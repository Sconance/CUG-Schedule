package com.sconance.cugschedule.ui

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import java.io.File
import kotlin.coroutines.resume

internal suspend fun clearAppCache(context: Context) = withContext(Dispatchers.Main.immediate) {
    context.getSharedPreferences("portal-tips",0).edit().remove("enteredSchool").apply()
    val cookies = CookieManager.getInstance()
    withTimeout(15_000) {
        suspendCancellableCoroutine { continuation ->
            cookies.removeAllCookies { continuation.resume(Unit) }
        }
    }
    WebStorage.getInstance().deleteAllData()
    val browser = WebView(context)
    try {
        browser.clearCache(true)
    } finally {
        browser.destroy()
    }
    withContext(Dispatchers.IO) {
        cookies.flush()
        check(!cookies.hasCookies())
        val updates = com.sconance.cugschedule.data.updateFolder(context)
        check(!updates.exists() || updates.deleteRecursively())
        WallpaperCache.clear()
        context.cacheDir.listFiles { file -> file.name.startsWith("wall-") && file.extension == "png" }
            ?.forEach { it.delete() }
        val exports = File(context.cacheDir, "schedule-share")
        check(!exports.exists() || exports.deleteRecursively())
    }
}

@Composable
internal fun ClearCacheRow() {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    HubRow("清空缓存", "同时退出教务登录", { confirm = true }, !busy, Mark.Clear)
    if (confirm) AlertDialog(
        onDismissRequest = { if (!busy) confirm = false },
        title = { Text(if (busy) "正在清理…" else "清空缓存并退出教务？") },
        text = { Text("将清除应用内的教务登录状态、网页数据、更新安装包和分享临时文件。课表、考试、设置和已导出的文件都会保留。") },
        confirmButton = {
            TextButton({ busy = true }, enabled = !busy) { Text("确认清空", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton({ confirm = false }, enabled = !busy) { Text("取消") } }
    )
    if (busy) LaunchedEffect(Unit) {
        val result = try {
            clearAppCache(context)
            "缓存已清空，已退出教务登录"
        } catch (_: TimeoutCancellationException) {
            "清理超时，请重试"
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            "部分缓存未清除，请重试"
        }
        confirm = false
        busy = false
        Toast.makeText(context, result, Toast.LENGTH_SHORT).show()
    }
}
