package com.sconance.cugschedule.ui

import android.annotation.SuppressLint
import android.webkit.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sconance.cugschedule.importer.*
import com.sconance.cugschedule.contract.ImportError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID
import kotlin.coroutines.resume

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun CugBrowser(onClose: () -> Unit, onExams: (List<Exam>) -> Unit,
                        refreshKind: QuickKind?=null, history: android.os.Bundle = remember { android.os.Bundle() }, onExtract: (CugSource) -> Unit) {
    val prefs = LocalContext.current.getSharedPreferences("portal-tips", 0)
    var hide by remember { mutableStateOf(prefs.getBoolean("hideImportGuide", false)) }
    var guide by remember { mutableStateOf(!hide && history.isEmpty && refreshKind==null) }
    fun dismissGuide() {
        prefs.edit { putBoolean("hideImportGuide", hide) }
        guide = false
    }
    if (guide) AlertDialog(onDismissRequest = ::dismissGuide,
        title = { Text("教务导入") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("登录信息门户，进入「教务管理」，点击底部「一键导入课表」或「一键导入考试」，即可获取本学期安排。")
                Text("也可以进入「信息查询」，打开「个人课表查询」的表格视图或「考试信息查询」。查到结果后点击「从当前导入」。")
                Row(Modifier.fillMaxWidth().toggleable(hide) { hide = it }.heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(hide, null)
                    Spacer(Modifier.width(8.dp))
                    Text("不再提示")
                }
            }
        },
        confirmButton = { TextButton(::dismissGuide) { Text("知道了") } })
    var web by remember { mutableStateOf<WebView?>(null) }
    var host by remember { mutableStateOf("") }
    var academicReady by remember { mutableStateOf(false) }
    var quick by remember { mutableStateOf<QuickKind?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var desktop by remember { mutableStateOf(false) }
    var reloadId by remember { mutableIntStateOf(0) }
    var navigation by remember { mutableIntStateOf(0) }
    var crashed by remember { mutableStateOf(false) }
    var fallbackUsed by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf(refreshKind) }
    var blank by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var layout by remember { mutableStateOf(PageLayout.AUTO) }
    var retryKind by remember { mutableStateOf<QuickKind?>(null) }
    var retryCurrent by remember { mutableStateOf(false) }
    fun preserve() {
        history.clear()
        web?.saveState(history)
    }
    fun courses(source:CugSource) { preserve(); onExtract(source) }
    fun exams(rows:List<Exam>) { preserve(); onExams(rows) }
    LaunchedEffect(web,navigation) {
        val view=web ?: return@LaunchedEffect
        blank=false
        repeat(30) { n ->
            delay(700)
            if(web!==view || error!=null || quick!=null) return@LaunchedEffect
            if(n>=5 && progress==100 && schoolHost(view.url)!=null) {
                val ready=withTimeoutOrNull(1500) {
                    view.quickEval("""(()=>{const b=document.body;return !!b && (b.innerText.trim().length>0 || Array.from(b.querySelectorAll('input,iframe,canvas,video,img')).some(e=>e.offsetWidth>25 && e.offsetHeight>12))})()""")
                }
                if(ready=="true") { blank=false;return@LaunchedEffect }
                if(n>=8) blank=true
            }
        }
        if(web===view && error==null && progress<100) error="加载超时，请检查网络或返回门户"
    }
    fun importPage() {
        val view = web ?: return
        if (schoolHost(view.url) != "jwgl.cug.edu.cn") return
        if (reading || quick != null) return
        error = null
        retryKind=null; retryCurrent=true
        reading = true
        val url = view.url
        view.evaluateJavascript(currentPageScript) { json ->
            reading = false
            if (web !== view || view.url != url || schoolHost(view.url) != "jwgl.cug.edu.cn") return@evaluateJavascript
            try {
                when {
                    json.isNullOrBlank() || json == "null" -> error = "请先查询个人课表（表格视图）或考试信息"
                    json.length > MAX_BYTES -> error = "页面数据过大"
                    JSONObject(json).has("pages") -> exams(parseExams(json))
                    else -> courses(CugSource(json))
                }
            } catch (e: ImportError) {
                error = e.message
            } catch (_: org.json.JSONException) {
                error = "无法识别当前页面，请重新查询"
            }
        }
    }
    val back = {
        if (quick != null) quick = null else {
            val view = web
            if (view != null && view.canGoBack()) view.goBack() else onClose()
        }
    }
    BackHandler { back() }
    LaunchedEffect(quick, web) {
        val kind = quick ?: return@LaunchedEffect
        val view = web ?: run { quick = null; return@LaunchedEffect }
        val resultKey = "__cug_quick_" + UUID.randomUUID().toString().replace("-", "")
        try {
            if (!academicPage(view.url)) throw ImportError("请先从信息门户进入教务管理")
            // Always start with the portal's default term, even after browsing another week.
            val useLoaded=refreshKind!=null && view.url==QUICK_PAGE && view.progress==100
            val previousPage = view.quickEval("performance.timeOrigin")
            if(!useLoaded) view.loadUrl(QUICK_PAGE)
            val page = withTimeoutOrNull(20000L) {
                var context: JSONObject? = null
                while (context == null) {
                    if (web !== view) throw CancellationException()
                    if(error!=null) throw ImportError(error.orEmpty())
                    if (view.url.orEmpty().startsWith(QUICK_PAGE) &&
                        (useLoaded || view.quickEval("performance.timeOrigin") != previousPage)) {
                        val raw = view.quickEval(QUICK_CONTEXT)
                        val item = runCatching { JSONObject(raw) }.getOrNull()
                        if (item != null && item.optInt("year") in 2000..2100 &&
                            item.optInt("semester") in 1..2 &&
                            (kind == QuickKind.COURSES || item.optString("exam").isNotBlank())) context = item
                    }
                    if (context == null) delay(350)
                }
                context
            } ?: throw ImportError("新版课表未就绪，请检查教务登录状态，或使用原导入方式")
            val year = page.getInt("year")
            val semester = page.getInt("semester")
            if (view.quickEval(quickRequest(kind, year, semester, page.optString("exam"), resultKey)) != "true")
                throw ImportError("教务页面发生变化，请重试")
            val result = withTimeoutOrNull(22000L) {
                var data: JSONObject? = null
                while (data == null) {
                    if (web !== view || !view.url.orEmpty().startsWith(QUICK_PAGE)) throw ImportError("教务页面已离开")
                    val raw = view.quickEval("(function(){return window[" + JSONObject.quote(resultKey) + "] || null})()")
                    if (raw.length > MAX_BYTES) throw ImportError("数据过大")
                    val message = if (raw == "null") null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        runCatching { JSONObject(raw) }.getOrNull()
                    }
                    when (message?.optString("status")) {
                        "ok" -> data = message.getJSONObject("data")
                        "error" -> throw ImportError(message.optString("message", "查询失败"))
                        else -> delay(250)
                    }
                }
                data
            } ?: throw ImportError("教务查询超时，请重试或使用原导入方式")
            if (web !== view) throw CancellationException()
            if (kind == QuickKind.COURSES) courses(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val start=runCatching {
                    val number=page.getInt("week")
                    require(number in 1..32)
                    val month=page.getInt("month")
                    val monday=java.time.LocalDate.of(if(semester==1 && month>=8) year else year+1,month,page.getInt("day"))
                    require(monday.dayOfWeek==java.time.DayOfWeek.MONDAY)
                    monday.minusWeeks(number-1L).takeIf { if(semester==1) it.year==year && it.monthValue in 8..10 else it.year==year+1 && it.monthValue in 1..4 }
                }.getOrNull()
                quickCourseSource(result, year, semester,start)
            }) else exams(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                quickExams(result, year, semester)
            })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            retryKind=kind; retryCurrent=false
            error = if (e is ImportError) e.message else "教务查询失败，请使用原导入方式"
        } finally {
            if (web === view && schoolHost(view.url) == "jwgl.cug.edu.cn") {
                val key = JSONObject.quote(resultKey)
                view.evaluateJavascript("window[$key]?.controller?.abort(); delete window[$key]", null)
            }
            quick = null
        }
    }
    Column(Modifier.fillMaxSize().slidePage(3).safeDrawingPadding().imePadding()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BackDisc(back)
            Text(host, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box {
                TextButton(onClick = { menu = true }) { Text("更多") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("导入教程") }, onClick = { menu = false; guide = true })
                    DropdownMenuItem(text = {
                        Text(if (desktop) "用手机站重新打开门户" else "用电脑站重新打开门户")
                    }, onClick = {
                        menu = false
                        history.clear()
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
        if(crashed) Spacer(Modifier.weight(1f)) else key(desktop,reloadId) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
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
                                setSupportMultipleWindows(true)
                            }
                            addOnLayoutChangeListener { v, l, t, r, b, oldL, oldT, oldR, oldB ->
                                if (oldR > oldL && (r - l != oldR - oldL || b-t>oldB-oldT+120)) v.post {
                                    if (web === v && progress == 100) web?.fitPage(layout)
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onCreateWindow(view:WebView,dialog:Boolean,userGesture:Boolean,result:android.os.Message):Boolean {
                                    if(web!==view || schoolHost(view.url)==null) return false
                                    val transport=result.obj as? WebView.WebViewTransport ?: return false
                                    val popup=WebView(view.context)
                                    popup.settings.allowFileAccess=false
                                    popup.settings.allowContentAccess=false
                                    var disposed=false
                                    fun disposePopup() {
                                        if(disposed) return
                                        disposed=true
                                        android.os.Handler(android.os.Looper.getMainLooper()).post { popup.destroy() }
                                    }
                                    popup.webViewClient=object:WebViewClient() {
                                        override fun shouldOverrideUrlLoading(child:WebView,request:WebResourceRequest):Boolean {
                                            if(!request.isForMainFrame || disposed) return true
                                            val raw=request.url.toString()
                                            if(raw=="about:blank") return false
                                            val safe=if(schoolHost(raw)!=null) raw else upgradeSchoolLink(raw)
                                            if(web===view) {
                                                if(safe!=null && (userGesture || schoolHost(safe)=="jwgl.cug.edu.cn") && request.method=="GET") view.loadUrl(safe)
                                                else error="无法打开此窗口，请从信息门户重新进入"
                                            }
                                            disposePopup()
                                            return true
                                        }
                                        override fun onRenderProcessGone(child:WebView,detail:RenderProcessGoneDetail):Boolean {
                                            disposePopup()
                                            return true
                                        }
                                    }
                                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({disposePopup()},10000)
                                    transport.webView=popup
                                    result.sendToTarget()
                                    return true
                                }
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
                                    if(web!==view)return
                                    navigation++;blank=false;retryKind=null;retryCurrent=false
                                    error = null
                                    academicReady = false
                                    host = schoolHost(url).orEmpty()
                                    if (host.isEmpty() && url != "about:blank") view.stopLoading()
                                }
                                override fun onPageFinished(view: WebView, url: String) {
                                    if (web !== view || error != null || view.url != url) return
                                    host = schoolHost(url).orEmpty()
                                    academicReady = academicPage(url)
                                    if(academicReady) {
                                        if(!prefs.getBoolean("enteredSchool",false)) prefs.edit { putBoolean("enteredSchool",true) }
                                        if(quick==null) auto?.let { auto=null; quick=it }
                                    } else if(!fallbackUsed && auto!=null && !url.startsWith(CUG_PORTAL) && schoolHost(url)=="jwgl.cug.edu.cn") {
                                        fallbackUsed=true
                                        prefs.edit { remove("enteredSchool") }
                                        view.loadUrl(CUG_PORTAL)
                                    }
                                    if (host.isNotEmpty()) {
                                        upgrades = 0
                                        view.fitPage(layout)
                                    }
                                }
                                override fun onRenderProcessGone(view: WebView, detail:RenderProcessGoneDetail):Boolean {
                                    if(web===view) {
                                        web=null;quick=null;auto=null;history.clear();crashed=true
                                        error="网页进程已退出，请重新加载"
                                    }
                                    return true
                                }
                                override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,response:WebResourceResponse) {
                                    if(web===view && request.isForMainFrame) {
                                        if(auto!=null && !fallbackUsed && response.statusCode in listOf(401,403)) {
                                            fallbackUsed=true;view.loadUrl(CUG_PORTAL);return
                                        }
                                        error=when(response.statusCode) {
                                            401,403 -> "请返回门户重新登录"
                                            else -> "页面加载失败 HTTP "+response.statusCode
                                        }
                                    }
                                }
                                override fun onReceivedError(view: WebView, request: WebResourceRequest, e: WebResourceError) {
                                    if (web===view && request.isForMainFrame) { retryKind=null; retryCurrent=false; error = "连接失败（${e.errorCode}），请检查网络或返回信息门户" }
                                }
                            }
                            if(history.isEmpty || runCatching { restoreState(history) }.getOrNull()==null) {
                                loadUrl(if(auto!=null && prefs.getBoolean("enteredSchool",false)) QUICK_PAGE else CUG_PORTAL)
                            }
                        }
                    },
                    onRelease = { if (web === it) { web = null; it.stopLoading() }; it.destroy() }
                )
            }
        }
        quick?.let { kind ->
            AlertDialog(onDismissRequest = { quick = null },
                title = { Text(if (kind == QuickKind.COURSES) "正在获取课表…" else "正在获取考试…") },
                text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
                confirmButton = { TextButton({ quick = null }) { Text("取消") } })
        }
        if(blank && error==null) {
            Text("页面可能未完整加载",Modifier.padding(horizontal=12.dp))
            Row {
                TextButton({blank=false;web?.fitPage(layout);navigation++}) { Text("重新适配") }
                TextButton({web?.reload()}) { Text("刷新") }
                TextButton({web?.loadUrl(CUG_PORTAL)}) { Text("返回门户") }
            }
        }
        error?.let { message ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
                Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                if(!crashed) TextButton({history.clear();web?.loadUrl(CUG_PORTAL)}) { Text("门户") }
                TextButton(onClick = {
                    error=null
                    when {
                        web==null -> { crashed=false;reloadId++ }
                        retryKind!=null -> quick=retryKind
                        retryCurrent && academicReady -> importPage()
                        else -> web?.reload()
                    }
                }) { Text("重试") }
            }
        }
        ImportBar(academicReady && progress == 100 && quick == null && !reading,
            ::importPage, { error = null; quick = it })
    }
}

@Composable
internal fun ImportBar(enabled: Boolean, current: () -> Unit, quick: (QuickKind) -> Unit) {
    Surface(tonalElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val button = Modifier.weight(1f).heightIn(min = 52.dp).fillMaxHeight()
            val padding = PaddingValues(horizontal = 2.dp, vertical = 6.dp)
            @Composable fun label(first: String, second: String) {
                Text("$first\n$second", style = MaterialTheme.typography.labelLarge,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            OutlinedButton(current, button, enabled, shape = MaterialTheme.shapes.medium, contentPadding = padding) {
                label("从当前", "导入")
            }
            Button({ quick(QuickKind.COURSES) }, button, enabled, shape = MaterialTheme.shapes.medium, contentPadding = padding) {
                label("一键导入", "课表")
            }
            FilledTonalButton({ quick(QuickKind.EXAMS) }, button, enabled, shape = MaterialTheme.shapes.medium, contentPadding = padding) {
                label("一键导入", "考试")
            }
        }
    }
}

private suspend fun WebView.quickEval(script: String): String = suspendCancellableCoroutine { continuation ->
    evaluateJavascript(script) { result -> if (continuation.isActive) continuation.resume(result ?: "null") }
}
