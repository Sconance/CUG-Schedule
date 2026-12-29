package com.sconance.cugschedule.ui

import android.annotation.SuppressLint
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sconance.cugschedule.importer.*

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun CugBrowser(onClose: () -> Unit, onExtract: (CugSource) -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var message by remember { mutableStateOf("登录门户并进入教务系统，再点「个人课表」查询") }
    var host by remember { mutableStateOf("") }
    val back = {
        val view = web
        if (view != null && view.canGoBack()) view.goBack() else onClose()
    }
    BackHandler { back() }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = back) { Text("返回") }
            TextButton(onClick = { web?.loadUrl(CUG_PORTAL) }) { Text("信息门户") }
            TextButton(onClick = { web?.loadUrl(CUG_GRID) }) { Text("个人课表") }
            TextButton(onClick = onClose) { Text("关闭") }
        }
        Text(host, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelSmall)
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { context ->
                WebView(context).apply {
                    web = this
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        // Request the full timetable grid instead of the compact mobile view.
                        userAgentString = userAgentString.replace(" Mobile", "")
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        builtInZoomControls = true
                        displayZoomControls = false
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            if (!request.isForMainFrame) return false
                            if (schoolHost(request.url.toString()) != null) return false
                            message = "仅支持学校 HTTPS 页面，请从信息门户进入"
                            return true
                        }
                        override fun onPageStarted(view: WebView, url: String, icon: android.graphics.Bitmap?) {
                            host = schoolHost(url).orEmpty()
                            if (host.isEmpty()) view.stopLoading()
                            else message = if (host == "jwgl.cug.edu.cn") "查询学期并选表格视图，未登录请先进入信息门户"
                                else "登录门户并进入教务系统，再点「个人课表」查询"
                        }
                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame) message = "连接失败，请检查网络后点「信息门户」重试"
                        }
                    }
                    loadUrl(CUG_PORTAL)
                }
            },
            onRelease = { web = null; it.stopLoading(); it.destroy() }
        )
        Text(message, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
        Button(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            onClick = {
                val view = web ?: return@Button
                if (schoolHost(view.url) != "jwgl.cug.edu.cn") {
                    message = "请登录后点击上方「个人课表」并查询"
                    return@Button
                }
                view.evaluateJavascript(GRID_SCRIPT) { json ->
                    if (web !== view || schoolHost(view.url) != "jwgl.cug.edu.cn") return@evaluateJavascript
                    if (json.isNullOrBlank() || json == "null") message = "请打开学生个人课表，查询后选择表格视图"
                    else onExtract(CugSource(json))
                }
            }
        ) { Text("导入当前课表") }
    }
}
