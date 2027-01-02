package com.sconance.cugschedule.ui

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri
import androidx.core.content.edit
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.*
import com.sconance.cugschedule.contract.TimetableCatalog
import kotlinx.coroutines.*
import java.time.*

@Composable
private fun Offsets(r:Rules,key:String,save:(String,String)->Unit) {
    val values=r.offsets(key)
    var custom by rememberSaveable(key) { mutableStateOf("") }
    fun update(n:Long) {
        val list=if(n in values) values-n else values+n
        if(list.isNotEmpty()) save(key,list.sorted().joinToString(","))
    }
    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        (listOf(0L,5,10,15,30,60,120,1440)+values).distinct().sorted().forEach {
            FilterChip(it in values,{update(it)},{Text(when(it) {
                0L -> "开始时"
                1440L -> "前一天"
                else -> "$it 分钟"
            })})
        }
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        OutlinedTextField(custom,{custom=it.filter(Char::isDigit).take(5)},Modifier.weight(1f),
            label={Text("提前分钟数 · 最多 7 天")},singleLine=true)
        TextButton({ update(custom.toLong()); custom="" },enabled=custom.toLongOrNull()?.let { it in 1..10080 && it !in values }==true) { Text("添加") }
    }
}
@Composable
internal fun CourseReminder(table:String,course:String) {
    val context=LocalContext.current
    var r by remember(course) { mutableStateOf(context.rules()) }
    val key=overrideKey(table,course)
    fun save(k:String,v:String) {
        context.noticePrefs().edit { putString(k,v) }
        r=context.rules()
        context.scheduleNotices()
    }
    FormSection("课前提醒")
    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        listOf("跟随课表","不提醒","自定义").forEachIndexed { i,label ->
            FilterChip(i==when(r[key]) { "" -> 0; "off" -> 1; else -> 2 },
                { save(key,listOf("","off",r["class.offset"])[i]) },{Text(label)})
        }
    }
    if(r[key] !in listOf("","off")) {
        Offsets(r,key,::save)
        if(!r.on(CLASS)) Text("请在设置中开启课前提醒",style=MaterialTheme.typography.bodySmall)
    }
}
@Composable
internal fun ToolsPage(section:String,catalog:TimetableCatalog,active:String?,exit:()->Unit) {
    val c=LocalContext.current
    val startPage = when(section) { "课程提醒" -> CLASS; "考试提醒" -> EXAM; else -> "" }
    var page by rememberSaveable(section) { mutableStateOf(startPage) }
    val rootScroll = rememberScrollState()
    val channelScroll = channels.keys.associateWith { key(it) { rememberScrollState() } }
    var permissionParent by rememberSaveable(section) { mutableStateOf(startPage) }
    fun permissions() {
        permissionParent = page
        page = "权限与后台运行"
    }
    fun back() {
        when (page) {
            startPage -> exit()
            "权限与后台运行" -> page = permissionParent
            else -> page = startPage
        }
    }
    BackHandler { back() }
    var r by remember { mutableStateOf(c.rules()) }
    var refresh by remember { mutableIntStateOf(0) }
    val stats=section=="学期统计"
    val data by produceState<Agenda?>(null,r["tables"],r["books"],active,section) {
        if(stats || (section=="通知与提醒" || startPage.isNotEmpty())) value=withContext(Dispatchers.IO) { runCatching { c.agenda(r,active.takeIf { stats },if(stats) null else LocalDate.now(),15) }.getOrNull() }
    }
    val textChanged=remember { java.util.concurrent.atomic.AtomicBoolean() }
    DisposableEffect(Unit) {
        onDispose { if(textChanged.get()) c.scheduleNotices() }
    }
    var exactHint by rememberSaveable { mutableStateOf(false) }
    fun guide() {
        if(!c.precise() && !c.noticePrefs().contains("guided")) {
            c.noticePrefs().edit { putString("guided","1") }
            exactHint=true
        }
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if(it) guide()
        refresh++
        c.scheduleNotices()
    }
    val system=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refresh++
        c.scheduleNotices()
    }
    fun launch(i:Intent) {
        runCatching { system.launch(i) }.onFailure {
            android.widget.Toast.makeText(c,"请在系统设置中打开应用权限",android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    if(exactHint) AlertDialog(onDismissRequest={exactHint=false},title={Text("允许准时提醒？")},
        text={Text("开启闹钟和提醒权限可减少延迟。稍后也可在权限与后台运行中设置。")},
        confirmButton={TextButton({exactHint=false;if(Build.VERSION.SDK_INT>=31) launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,"package:${c.packageName}".toUri()))}) {Text("去设置")}},
        dismissButton={TextButton({exactHint=false}) {Text("稍后")}})
    fun save(k:String,v:String) {
        c.noticePrefs().edit { putString(k,v) }
        r=c.rules()
        if(k.endsWith(".title") || k.endsWith(".body") || k.startsWith("phrase")) textChanged.set(true) else c.scheduleNotices()
        if(k in channels && v=="1" && Build.VERSION.SDK_INT>=33 && !c.channelsReady().areNotificationsEnabled())
            permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        else if(k in channels && v=="1") guide()
    }
    @Composable fun flag(k:String,label:String) = Toggle(label,r.on(k)) { save(k,if(it) "1" else "0") }
    val now by produceState(LocalDateTime.now(),refresh) { while(true) { value=LocalDateTime.now();delay(30000) } }
    key(page) {
        val depth = when {
            page == startPage -> 2
            page == "权限与后台运行" && permissionParent != startPage -> 4
            else -> 3
        }
        val scroll = when {
            page == startPage -> rootScroll
            page in channels -> channelScroll.getValue(page)
            else -> rememberScrollState()
        }
        Column(Modifier.fillMaxSize().slidePage(depth).safeDrawingPadding().imePadding().verticalScroll(scroll).padding(16.dp),
            verticalArrangement=Arrangement.spacedBy(9.dp)) {
            PageTitle(channels[page] ?: page.ifBlank { section },::back)
            when {
                section=="桌面小部件" -> WidgetGuide()
                stats -> data?.let { d ->
                    val classes=d.items.filter { it.kind==CLASS }
                    val total=classes.sumOf { it.periods }
                    val done=classes.filter { it.end<=now }.sumOf { it.periods }
                    val byCourse=classes.groupBy { it.override }
                    val recorded=d.courses.mapNotNull { it.details.info.credits.toBigDecimalOrNull() }
                    val credits=recorded.sumOf { it }.stripTrailingZeros().toPlainString()
                    val creditLabel=when {
                        recorded.isEmpty() -> "学分未填写"
                        recorded.size<d.courses.size -> "已填 $credits 学分"
                        else -> "$credits 学分"
                    }
                    FormSection(catalog.tables.find { it.id==active }?.name.orEmpty())
                    Text("${d.courses.size} 门课 · $creditLabel",style=MaterialTheme.typography.headlineSmall)
                    LinearProgressIndicator(progress={ done.toFloat()/total.coerceAtLeast(1) },modifier=Modifier.fillMaxWidth())
                    Text("共 $total 节 · 已上 $done 节 · 剩余 ${total-done} 节")
                    Text("待考 ${d.items.distinctBy { it.id }.count { it.kind==EXAM && it.start>now }} 场")
                    classes.lastOrNull()?.let { Text("最后一次课  ${it.start.toLocalDate()}") }
                    if(d.courses.any { it.details.meetings.any { m-> m.fixed!=null } }) Text("自定义时间按每 45 分钟一节向上折算")
                    FormSection("各课程进度")
                    d.courses.forEach { course ->
                        val list=byCourse[overrideKey(active.orEmpty(),course.id)].orEmpty()
                        Text(course.details.name + if (course.details.pendingWeeks != null) " · 未排课" else "   "+list.count { it.end<=now }+"/"+list.size+" 次")
                    }
                } ?: Text("正在读取课表…")
                section=="权限与后台运行" || page=="权限与后台运行" -> Diagnostics(::launch,refresh)
                page.isBlank() -> {
                    val manager=remember(refresh){ c.channelsReady() }
                    val ids=r.scope("tables",catalog.defaultId.orEmpty())
                    fun status(id:String)=when {
                        !r.on(id) -> "关闭"
                        r.paused(now.toLocalDate()) -> "暂停中"
                        !manager.areNotificationsEnabled() -> "通知未授权"
                        manager.getNotificationChannel(id).importance==0 -> "系统已关闭此渠道"
                        id==CLASS && catalog.tables.none { !it.archived && it.id in ids } -> "未选择有效课表"
                        id in listOf(EXAM,TIMER) && data!=null && data?.exams?.none { b ->
                            if(r["books"].isBlank()) b.targets.any { it in ids } else b.id in r.scope("books","")
                        }==true -> "未选择有效考试表"
                        !c.precise() -> "已开启，可能延迟"
                        else -> "已开启"
                    }
                    channels.filterKeys { it!=CLASS && it!=EXAM }.forEach { (id,name) -> HubRow(name,status(id),{page=id},mark=Mark.Calendar) }
                    Column {
                        HubRow("暂停提醒",if(r["pauseEnd"]>=now.toLocalDate().toString()) r["pauseStart"]+" 至 "+r["pauseEnd"] else "不暂停",{page="暂停提醒"})
                        HubRow("提醒来源","课表与考试表",{page="提醒来源"})
                        HubRow("未来七天","查看提醒计划",{page="未来七天"})
                    }
                    HubRow("权限与后台运行","",{ permissions() })
                }
                page=="暂停提醒" -> {
                    val day=now.toLocalDate()
                    var start by remember { mutableStateOf(runCatching { LocalDate.parse(r["pauseStart"]) }.getOrDefault(day)) }
                    var end by remember { mutableStateOf(runCatching { LocalDate.parse(r["pauseEnd"]) }.getOrDefault(day)) }
                    fun pause(a:LocalDate?,b:LocalDate?) {
                        c.noticePrefs().edit { putString("pauseStart",a?.toString().orEmpty());putString("pauseEnd",b?.toString().orEmpty()) }
                        r=c.rules(); c.scheduleNotices();back()
                    }
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        OutlinedButton({pause(null,null)}) { Text("不暂停") }
                        OutlinedButton({pause(day,day)}) { Text("今天") }
                        OutlinedButton({pause(day.plusDays(1),day.plusDays(1))}) { Text("明天") }
                    }
                    FormSection("指定日期范围")
                    DateField(start,"开始") { start=it;if(end<start) end=start }
                    DateField(end,"结束") { end=it }
                    Button({pause(start,end)},enabled=end>=start && end>=day) { Text("暂停至结束日午夜") }
                    Text("暂停期间不发送四类提醒，结束后自动恢复。")
                }
                page=="提醒来源" -> {
                    @Composable fun choose(k:String,label:String,choices:List<Pair<String,String>>) {
                        val custom=r[k].isNotEmpty()
                        val selected=r[k].split(",").filter { it.isNotBlank() && it!="-" }
                        FlowRow {
                            FilterChip(!custom,{save(k,"")},{Text(label)})
                            FilterChip(custom,{if(!custom) save(k,"-")},{Text("自定义")})
                        }
                        if(!custom) return
                        if(selected.isEmpty()) Text("未选择来源，不会发送对应提醒")
                        choices.forEach { (id,name) ->
                            Toggle(name,id in selected) { save(k,(if(it) selected+id else selected-id).joinToString(",").ifEmpty { "-" }) }
                        }
                        if(selected.any { id-> choices.none { it.first==id } }) Text("部分来源已移除，请重新选择")
                    }
                    FormSection("课程")
                    choose("tables","跟随默认课表",catalog.tables.filterNot { it.archived }.map { it.id to it.name })
                    FormSection("考试")
                    choose("books","跟随所选课表关联的考试表",data?.exams.orEmpty().map { it.id to it.name })
                    Text("时间待定的考试暂不提醒。")
                }
                page=="未来七天" -> {
                    val history=c.getSharedPreferences("notice-history",0)
                    val records by produceState<Map<String,*>>(emptyMap<String,Any>(),history) {
                        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs, _ ->
                            value = prefs.all
                        }
                        history.registerOnSharedPreferenceChangeListener(listener)
                        value = history.all
                        awaitDispose { history.unregisterOnSharedPreferenceChangeListener(listener) }
                    }
                    val diagnostics = remember(c) { c.diagnostics() }
                    val deliveries by produceState<String?>(null,diagnostics) {
                        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
                            if (key == null || key == "deliveries") value = prefs.getString("deliveries",null)
                        }
                        diagnostics.registerOnSharedPreferenceChangeListener(listener)
                        value = diagnostics.getString("deliveries",null)
                        awaitDispose { diagnostics.unregisterOnSharedPreferenceChangeListener(listener) }
                    }
                    val items=data?.items.orEmpty()
                    val zone = java.time.ZoneId.systemDefault()
                    val planned = remember(items,r,records,zone) { items.planned(r,records,zone) }
                    val list=remember(planned,now) {
                        planned.filter { it.at in now..now.plusDays(7) }
                    }
                    items.distinctBy { it.id }.filter { it.start in now..now.plusDays(7) }.forEach { e ->
                        val skipped="skip/"+e.id
                        val later="later/"+e.id
                        if(skipped in records || (records[later] as? Long ?: 0)>now.millis()) {
                            HubRow(e.name,if(skipped in records) "已忽略 · 点击恢复" else "已延后 · 点击取消延后",{
                                history.edit { remove(skipped);remove(later) }
                                c.scheduleNotices()
                            })
                        }
                    }
                    val manager=remember(refresh) { c.channelsReady() }
                    if(!manager.areNotificationsEnabled()) Text("系统通知已关闭，以下仅为计划时间")
                    else if(list.any { manager.getNotificationChannel(it.event.kind).importance==0 }) Text("部分渠道已关闭，相关计划不会发送")
                    if(list.isEmpty()) Text("未来七天没有课前或考试提醒")
                    list.forEach { Text("${it.at.toLocalDate()}  ${it.at.toLocalTime()}   ${it.event.name}") }
                    if(r.on(DIGEST)) Text("明日概览 · 每天 "+r["at"])
                    FormSection("最近发送")
                    Text(deliveries ?: "暂无课程或考试提醒")
                }
                else -> {
                    val name=channels.getValue(page)
                    flag(page,name)
                    if (r.on(page)) {
                        val m=remember(refresh) { c.channelsReady() }
                        val ch=m.getNotificationChannel(page)
                        if(r.on(page) && (!m.areNotificationsEnabled() || ch.importance==0 || !c.precise())) {
                            HubRow(when {
                                !m.areNotificationsEnabled() -> "未授权发送通知"
                                ch.importance==0 -> "系统已关闭该渠道"
                                else -> "未授权精确闹钟，可能延迟"
                            },"检查权限",{ permissions() })
                        }
                        HubRow("系统通知设置",if(ch.importance==0) "已关闭" else "声音${if(ch.sound==null) "关" else "开"} · 振动${if(ch.shouldVibrate()) "开" else "关"}",{
                            launch(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,c.packageName)
                                .putExtra(Settings.EXTRA_CHANNEL_ID,page))
                        })
                        when(page) {
                            CLASS,EXAM -> {
                                FormSection("提前提醒 · 可多选")
                                Offsets(r,"$page.offset",::save)
                                val sample=data?.items?.firstOrNull { it.kind==page && it.start>now } ?: Entry(page,"高等数学",now.plusHours(1).withSecond(0).withNano(0),
                                    now.plusHours(3).withSecond(0).withNano(0),mapOf("教室" to "公教 201","考场" to "教一 302","座位号" to "16","校区" to "南望山"))
                                val fields=sample.fields(now)
                                val keys=listOf("课程名称","日期","开始时间","结束时间","校区","课程代码","教学班","备注")+
                                    if(page==CLASS) listOf("教室","教师","节次","距离上课时间","考核方式","学分") else listOf("考场","座位号","考试方式","考试名称")
                                for((suffix,label) in listOf("title" to "标题","body" to "正文")) {
                                    val k="$page.$suffix"
                                    key(k) { TemplateEditor(label,r[k],keys) { save(k,it.take(400)) } }
                                }
                                TextButton({for(k in listOf("$page.title","$page.body")) save(k,defaults.getValue(k))}) { Text("恢复默认格式") }
                                val title=render(r["$page.title"],fields).ifBlank { sample.name }
                                val body=render(r["$page.body"],fields)
                                FormSection("通知预览")
                                Text(title,style=MaterialTheme.typography.titleMedium)
                                Text(body)
                                Button({c.showNotice(page,title,body,test=true)},enabled=m.areNotificationsEnabled() && ch.importance>0) { Text("发送测试通知") }
                            }
                            TIMER -> {
                                flag("before","首场考试前也显示")
                                flag("finished","最后一场结束时提示")
                                flag("mergeSeries","跨考试表接续倒计时")
                                FormSection("最多提前显示")
                                val limit=r["limit"].toIntOrNull() ?: 7
                                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    listOf(1,3,7).forEach { n->FilterChip(n==limit,{save("limit",n.toString())},{Text("${n} 天")}) }
                                }
                                var custom by remember { mutableStateOf("") }
                                OutlinedTextField(custom,{ custom=it.filter(Char::isDigit).take(3)
                                    if(custom.toIntOrNull() in 1..365) save("limit",custom)
                                    else if(custom.isEmpty()) save("limit","7")
                                },label={Text("自定义 1–365 天 · 当前 $limit 天")})
                                flag("fun","紧迫感文案")
                                if(r.on("fun")) phrases.forEachIndexed { i,p ->
                                    OutlinedTextField(r.values["phrase$i"] ?: p,{save("phrase$i",it.take(90))},Modifier.fillMaxWidth(),
                                        label={Text(listOf("3 天内","24 小时内","6 小时内","1 小时内")[i])})
                                }
                                FormSection("限定考试日期")
                                listOf("from" to "开始","until" to "结束").forEach { (k,label) ->
                                    DateField(r[k].takeIf { it.isNotBlank() }?.let { LocalDate.parse(it) } ?: now.toLocalDate(),
                                        label+if(r[k].isBlank()) " · 不限" else "") { save(k,it.toString()) }
                                }
                                if(r["until"].isNotBlank() && r["from"]>r["until"]) Text("结束日期早于开始日期，当前没有匹配的考试")
                                TextButton({save("from","");save("until","")}) { Text("不限日期") }
                                if(r["dismiss"].isNotBlank()) TextButton({save("dismiss","")}) { Text("恢复已关闭的倒计时") }
                                Text("考完后自动显示下一场，划掉仅关闭本场。")
                                data?.items?.countdown(r,now)?.let { Text("下一场 · ${it.name}   ${left(now,it.start)}") }
                            }
                            DIGEST -> {
                                ClockField(LocalTime.parse(r["at"]),"每天发送",Modifier.fillMaxWidth()) { save("at",it.toString()) }
                                flag("skipEmpty","明天没有安排时跳过")
                            }
                        }
                    }
                }
            }
        }
    }
}
