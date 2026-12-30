package com.sconance.cugschedule.ui

import android.annotation.SuppressLint
import android.webkit.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sconance.cugschedule.importer.*

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun CugBrowser(onClose: () -> Unit, onExams: ((List<Exam>) -> Unit)? = null,
                        onExtract: (CugSource) -> Unit = {}) {
    val prefs = LocalContext.current.getSharedPreferences("portal-tips", 0)
    val exams = onExams != null
    val key = if (exams) "exams" else "courses"
    var guide by remember(key) { mutableStateOf(!prefs.getBoolean(key, false)) }
    var hide by remember(key) { mutableStateOf(false) }
    if (guide) AlertDialog(onDismissRequest = { guide = false },
        title = { Text(if (exams) "考试导入教程" else "课表导入教程") },
        text = {
            Column {
                val page = if (exams) "考试信息查询" else "个人课表查询"
                Text("登录信息门户后点击教务管理→信息查询→$page，再点击下方按钮即可导入")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(hide, { hide = it })
                    Text("不再提示")
                }
            }
        }, confirmButton = {
            TextButton({
                if (hide) prefs.edit { putBoolean(key, true) }
                guide = false
            }) { Text("我知道了") }
        })
    var web by remember { mutableStateOf<WebView?>(null) }
    var host by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var desktop by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf(false) }
    var layout by remember { mutableStateOf(PageLayout.AUTO) }
    val back = {
        val view = web
        if (view != null && view.canGoBack()) view.goBack() else onClose()
    }
    BackHandler { back() }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BackDisc(back)
            Text(host, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box {
                TextButton(onClick = { menu = true }) { Text("更多") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = {
                        Text(if (desktop) "用手机站重新打开门户" else "用电脑站重新打开门户")
                    }, onClick = {
                        menu = false
                        desktop = !desktop
                        layout = if (desktop) PageLayout.AUTO else PageLayout.PHONE
                    })
                    HorizontalDivider()
                    PageLayout.entries.forEach { option ->
                        DropdownMenuItem(text = {
                            Text(if (option == layout) "✓ " + option.label else option.label)
                        }, onClick = {
                            menu = false
                            layout = option
                            web?.fitPage(option)
                        })
                    }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("重置缩放") }, onClick = {
                        menu = false
                        web?.fitPage(layout)
                    })
                    DropdownMenuItem(text = { Text("刷新") }, onClick = {
                        menu = false
                        web?.reload()
                    })
                    DropdownMenuItem(text = { Text("返回信息门户") }, onClick = {
                        menu = false
                        web?.loadUrl(CUG_PORTAL)
                    })
                }
            }
            TextButton(onClick = onClose) { Text("关闭") }
        }
        if (progress < 100) LinearProgressIndicator(progress = { progress / 100f },
            modifier = Modifier.fillMaxWidth())
        key(desktop) {
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { context ->
                    WebView(context).apply {
                        web = this
                        settings.apply {
                            if (desktop) userAgentString = desktopAgent(userAgentString)
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            allowFileAccess = false
                            allowContentAccess = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            setSupportZoom(true)
                            builtInZoomControls = true
                            displayZoomControls = false
                            textZoom = 100
                            setSupportMultipleWindows(false)
                        }
                        addOnLayoutChangeListener { v, l, _, r, _, oldL, _, oldR, _ ->
                            if (oldR > oldL && r - l != oldR - oldL) v.post {
                                if (web === v && progress == 100) web?.fitPage(layout)
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView, value: Int) {
                                if (web === view) progress = value
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            private var upgrades = 0

                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (!request.isForMainFrame || schoolHost(request.url.toString()) != null) return false
                                val target = request.url.toString()
                                if (target == "about:blank") return false
                                val secure = upgradeSchoolLink(target)
                                if (request.hasGesture()) upgrades = 0
                                when {
                                    secure == null -> error = when (request.url.scheme) {
                                        "http", "https" -> "已拦截非学校域名或非常规端口的链接"
                                        else -> "请在信息门户内打开教务管理"
                                    }
                                    request.method != "GET" -> error = "无法安全转发 HTTP 表单"
                                    ++upgrades > 5 -> error = "门户反复跳回 HTTP，已停止跳转"
                                    else -> view.loadUrl(secure)
                                }
                                return true
                            }
                            override fun onPageStarted(view: WebView, url: String, icon: android.graphics.Bitmap?) {
                                error = null
                                host = schoolHost(url).orEmpty()
                                if (host.isEmpty() && url != "about:blank") view.stopLoading()
                            }
                            override fun onPageFinished(view: WebView, url: String) {
                                if (web !== view || error != null || view.url != url) return
                                host = schoolHost(url).orEmpty()
                                if (host.isNotEmpty()) {
                                    upgrades = 0
                                    view.fitPage(layout)
                                }
                            }
                            override fun onReceivedError(view: WebView, request: WebResourceRequest, e: WebResourceError) {
                                if (request.isForMainFrame) error = "连接失败（${e.errorCode}），请检查网络或返回信息门户"
                            }
                        }
                        loadUrl(CUG_PORTAL)
                    }
                },
                onRelease = { if (web === it) web = null; it.stopLoading(); it.destroy() }
            )
        }
        error?.let { message ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
                Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { web?.reload() }) { Text("重试") }
            }
        }
        if (host == "jwgl.cug.edu.cn") {
            Button(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                enabled = progress == 100,
                onClick = {
                    val view = web ?: return@Button
                    if (schoolHost(view.url) != "jwgl.cug.edu.cn") return@Button
                    view.evaluateJavascript(if (onExams == null) GRID_SCRIPT else examScript) { json ->
                        if (web !== view || schoolHost(view.url) != "jwgl.cug.edu.cn") return@evaluateJavascript
                        if (json.isNullOrBlank() || json == "null")
                            error = if (onExams == null) "请在教务系统内查询课表并选择表格视图"
                                else "请进入考试信息查询并显示结果"
                        else if (onExams != null) {
                            try {
                                onExams(parseExams(json))
                            } catch (e: com.sconance.cugschedule.contract.ImportError) {
                                error = e.message
                            } catch (_: org.json.JSONException) {
                                error = "考试表格格式无法识别"
                            }
                        }
                        else onExtract(CugSource(json))
                    }
                }
            ) { Text(if (onExams == null) "导入当前课表" else "导入当前考试") }
        }
    }
}
