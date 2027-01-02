package com.sconance.cugschedule

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.ui.*
import com.sconance.cugschedule.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

class WidgetSettings : ComponentActivity() {
    private var resumeCount by mutableIntStateOf(0)
    override fun onResume() {
        super.onResume()
        resumeCount++
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        setResult(RESULT_CANCELED)
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider
        val kind = WidgetKind.entries.firstOrNull { it.provider.name == provider?.className && provider.packageName == packageName }
            ?: return finish()
        val repo = widgetRepository(this)
        val catalog = repo.catalog()
        setContent {
            CugTheme {
                val initial=remember { widgetStyle(this,id) }
                var style by remember { mutableStateOf(initial) }
                var discard by remember { mutableStateOf(false) }
                androidx.activity.compose.BackHandler(enabled=style!=initial) { discard=true }
                ExitConfirmation(discard,{discard=false}) { finish() }
                val night=androidx.compose.foundation.isSystemInDarkTheme()
                var picker by remember { mutableStateOf(false) }
                val table = catalog.tables.find { !it.archived && it.id == (style.table ?: catalog.defaultId) }
                var demo by remember { mutableStateOf(false) }
                var backdrop by remember { mutableIntStateOf(0) }
                var tab by remember { mutableIntStateOf(0) }
                val books by produceState<List<ExamTable>>(emptyList(),resumeCount) {
                    value=withContext(Dispatchers.IO) { runCatching {
                        ExamBook(this@WidgetSettings).read(catalog.tables).filterNot { it.archived }
                    }.getOrDefault(emptyList()) }
                }
                val wall by produceState<WallFrame?>(null,table,backdrop) {
                    value=null
                    val prefs=getSharedPreferences("display-${table?.id}",0).options()
                    if(backdrop==2) prefs.photo?.let { uri ->
                        value=runCatching { WallpaperCache.prepare(this@WidgetSettings,uri,prefs.blur) }.getOrNull()
                    }
                }
                val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
                    android.content.res.Configuration.ORIENTATION_LANDSCAPE
                val size=remember(id,landscape,resumeCount) {
                    val actual=widgetSize(AppWidgetManager.getInstance(this@WidgetSettings).getAppWidgetOptions(id),landscape)
                    if(actual.first>0 && actual.second>0) actual else kind.sizing
                }
                val now by produceState(LocalDateTime.now(),demo) {
                    if(demo) value=sampleWeek().monday.atTime(8,0)
                    else while(true) {
                        value=LocalDateTime.now().withSecond(0).withNano(0)
                        kotlinx.coroutines.delay(60000L-System.currentTimeMillis()%60000L)
                    }
                }
                val week by produceState<com.sconance.cugschedule.contract.WeekSchedule?>(null,table,now.toLocalDate(),demo) {
                    value=if(demo) sampleWeek() else table?.let {
                        runCatching { repo.loadWeek(it.term.id,it.term.displayWeek(now.toLocalDate())) }.getOrNull()
                    }
                }
                var page by remember(table,demo,style.days,kind,now.toLocalDate()) { mutableIntStateOf(0) }
                val preview by produceState<Pair<android.graphics.Bitmap,Int>?>(null,week,style,size,page,now,demo,books,night) {
                    kotlinx.coroutines.delay(145)
                    val current=week?.let { if(kind==WidgetKind.WEEK) it.forPage((it.week+page).coerceIn(it.term.browsingWeeks)) else it }
                    val draft=style.themed(night)
                    val moment=now
                    val sample=demo
                    val (width,height)=size
                    val index=page
                    value=withContext(Dispatchers.Default) {
                        val options=if(sample) sampleColors else getSharedPreferences("display-${table?.id}",0).options().resolved(current?.courses.orEmpty())
                        val following=current?.following(kind,draft,moment)
                        val exam=if(kind!=WidgetKind.EXAMS) null else if(sample) sampleExam(moment)
                            else books.nextExam(table?.id,moment,draft)
                        val mixed=if(!draft.mixed) emptyList() else if(sample) listOf(sampleExam(moment).copy(start=moment.plusHours(4),end=moment.plusHours(5))) else
                            books.filter { table?.id in it.targets }.flatMap { it.events() }.distinctBy { it.id }
                        var pages=1
                        drawScheduleWidget(kind,current,moment,options,draft,width,height,2f,
                            if(sample) "示例课表" else table?.name,following,index,exam,mixed=mixed) { pages=it }.first to pages
                    }
                }
                Column(Modifier.fillMaxSize().mountains().safeDrawingPadding().padding(horizontal=16.dp)) {
                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                        Text("小部件预览", Modifier.weight(1f),style = MaterialTheme.typography.titleMedium)
                        TextButton({demo=!demo}) { Text(if(demo) "示例数据" else "实际课表") }
                        TextButton({backdrop=(backdrop+1)%3}) { Text(listOf("浅色底","深色底","课表背景")[backdrop]) }
                    }
                    val maxHeight=with(androidx.compose.ui.platform.LocalDensity.current) {
                        (androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height*.29f).toDp()
                    }
                    Box(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Color(if(backdrop==1) 0xff243147 else 0xffbfcfe5),
                        MaterialTheme.shapes.large).padding(8.dp), contentAlignment=androidx.compose.ui.Alignment.Center) {
                        wall?.takeIf { backdrop==2 }?.let {
                            Image(it.image.asImageBitmap(),null,Modifier.matchParentSize(),contentScale=androidx.compose.ui.layout.ContentScale.Crop)
                        }
                        preview?.let { (bitmap,pages) ->
                            BoxWithConstraints(Modifier.heightIn(max=maxHeight).widthIn(max=size.first.dp).aspectRatio(bitmap.width.toFloat()/bitmap.height)) {
                                Image(bitmap.asImageBitmap(),"预览",Modifier.fillMaxSize())
                                val slot = maxWidth * (40f / size.first.coerceAtLeast(104))
                                Row(Modifier.align(androidx.compose.ui.Alignment.TopEnd)) {
                                    if (kind == WidgetKind.WEEK && week != null && size.first >= 190) {
                                        val turns = if (size.first >= 240) listOf(0,-1,1) else listOf(-1,1)
                                        turns.forEach { n ->
                                            TextButton({
                                                page = if (n == 0) 0 else (page+n).coerceIn(-5200,5200)
                                            }, Modifier.size(slot,slot*.8f),contentPadding=PaddingValues(0.dp)) {
                                                Text(when(n) { -1 -> "上周"; 1 -> "下周"; else -> "本周" },
                                                    maxLines=1, fontSize=with(androidx.compose.ui.platform.LocalDensity.current) { (slot*.29f).toSp() },
                                                    color=androidx.compose.ui.graphics.Color(style.themed(night).ink))
                                            }
                                        }
                                    }
                                    if(pages>1) TextButton({page=(page+1)%pages},Modifier.size(44.dp,36.dp),contentPadding=PaddingValues(0.dp)) {
                                        Text("${page%pages+1}/$pages ›",color=androidx.compose.ui.graphics.Color(style.ink))
                                    }
                                    Text("⋯",color=androidx.compose.ui.graphics.Color(style.ink),modifier=Modifier.width(slot),textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceAround) {
                        listOf("来源","内容","外观").forEachIndexed { i,label->
                            FilterChip(tab==i,{tab=i},{Text(label)})
                        }
                    }
                    val scroll=rememberScrollState()
                    LaunchedEffect(tab) { scroll.scrollTo(0) }
                    Column(Modifier.weight(1f).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if(tab==0) {
                        if(kind==WidgetKind.EXAMS) {
                            FilterChip(style.books!=null,{style=style.copy(books=if(style.books==null) emptySet() else null)},{Text("独立选择考试表")})
                            if(style.books!=null) {
                                if(books.isEmpty()) Text("请先添加考试表")
                                books.forEach { b ->
                                    Toggle(b.name,b.id in style.books.orEmpty()) { checked ->
                                        val ids=style.books.orEmpty()
                                        style=style.copy(books=if(checked) ids+b.id else ids-b.id)
                                    }
                                }
                            }
                        }
                        if(style.books==null) {
                        FormSection(if(kind==WidgetKind.EXAMS) "跟随课表关联的考试" else "课表")
                        FilterChip(style.table == null, { style = style.copy(table = null) }, { Text("跟随默认课表") })
                        catalog.tables.filterNot { it.archived }.forEach { item ->
                            FilterChip(style.table == item.id, { style = style.copy(table = item.id) }, { Text(item.name) })
                        }
                        if (table == null) Text("请先在应用内创建课表，或重新选择课表")
                        }
                        } else if(tab==1) {
                        if(kind==WidgetKind.EXAMS) {
                            Toggle("显示考场",style.room) { style=style.copy(room=it) }
                            Toggle("显示座位号",style.seat) { style=style.copy(seat=it) }
                        }
                        if (kind == WidgetKind.AGENDA) {
                            Text("显示天数 ${style.days} 天")
                            ValueSlider(style.days.toFloat(), 1f..7f, 5) { style = style.copy(days = it.toInt()) }
                        }
                        if (kind == WidgetKind.WEEK) {
                            FilterChip(style.times, { style = style.copy(times = !style.times) }, { Text("显示作息时间") })
                        }
                        if(kind!=WidgetKind.EXAMS) {
                            if(kind!=WidgetKind.NEXT) Toggle("同时显示关联考试",style.mixed) { style=style.copy(mixed=it) }
                            if(kind!=WidgetKind.NEXT && style.mixed) Toggle("显示考试座位号",style.mixedSeat) { style=style.copy(mixedSeat=it) }
                            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                listOf("教室","时间","教师","校区").forEachIndexed { i,label ->
                                    val bit=1 shl i
                                    FilterChip(style.fields and bit!=0,{style=style.copy(fields=style.fields xor bit)},{Text(label)})
                                }
                            }
                            if(kind in listOf(WidgetKind.WEEK,WidgetKind.AGENDA,WidgetKind.CLOCK))
                                Toggle("隐藏已结束的课",style.hide) { style=style.copy(hide=it) }
                            if(kind==WidgetKind.TODAY || kind==WidgetKind.CLOCK)
                                Toggle("无剩余内容时显示明天",style.tomorrow) { style=style.copy(tomorrow=it) }
                        }
                        } else {
                        FormSection("外观")
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            listOf("极简","半透明","多彩").forEachIndexed { i,label ->
                                FilterChip(style.mode==i,{style=style.copy(mode=i,alpha=listOf(100,38,92)[i])},{Text(label)})
                            }
                        }
                        Toggle("背景跟随系统深浅色",style.darkAuto) {style=style.copy(darkAuto=it)}
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            listOf("常规","标题加粗","全部加粗").forEachIndexed { i,t ->
                                FilterChip(style.weight==i,{style=style.copy(weight=i)},{Text(t)})
                            }
                        }
                        Text("字号 ${style.font}%")
                        ValueSlider(style.font.toFloat(), 80f..120f, 7) { style = style.copy(font = it.toInt()) }
                        OutlinedButton({ picker = true },enabled=!style.darkAuto) { Text("背景颜色") }
                        Text("背景不透明度 ${style.alpha}%")
                        ValueSlider(style.alpha.toFloat(), 0f..100f, 19) { style = style.copy(alpha = it.toInt()) }
                        Text("圆角 ${style.radius} dp")
                        ValueSlider(style.radius.toFloat(), 0f..36f, 17) { style = style.copy(radius = it.toInt()) }
                    }
                    }
                    Button({
                        style.save(this@WidgetSettings, id)
                        sendBroadcast(widgetRefresh(this@WidgetSettings))
                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                        finish()
                    }, Modifier.fillMaxWidth(), enabled = if(style.books!=null) books.any { it.id in style.books.orEmpty() } else table != null) { Text("保存") }
                }
                if (picker) ColorChooser("背景颜色", style.color, { picker = false }) {
                    style = style.copy(color = it ?: android.graphics.Color.WHITE)
                    picker = false
                }
            }
        }
    }
}
