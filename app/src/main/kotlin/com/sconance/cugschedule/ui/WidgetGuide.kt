package com.sconance.cugschedule.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.*
import com.sconance.cugschedule.contract.*
import kotlinx.coroutines.*
import java.time.*

internal val WidgetKind.sizing get() = when(this) {
    WidgetKind.NEXT -> 155 to 65
    WidgetKind.TODAY -> 155 to 145
    WidgetKind.WEEK -> 315 to 290
    else -> 315 to 145
}
internal fun sampleWeek():WeekSchedule {
    val day=LocalDate.of(2026,9,7)
    val names=listOf("高等数学","大学英语","地球科学","离散数学","计算机网络")
    val lessons=List(15) {
        val n=it%names.size
        val period=1+it%3*2
        Lesson("$it","$n",names[n],day.plusDays((it/3).toLong()),period,period+1,"公教 30$n","李老师")
    }
    return WeekSchedule(Term("sample",day,20),1,day,Campus.NANWANGSHAN,lessons)
}
internal fun sampleExam(now:LocalDateTime)=Entry(EXAM,"高等数学",now.plusDays(2),now.plusDays(2).plusHours(2),
    mapOf("考场" to "公教 203","座位号" to "16 号"))
internal val sampleColors=DisplayOptions(colors=listOf(0xff4269bc,0xffbc5069,0xff16806f,0xff935bbf,0xffa06228)
    .mapIndexed { i,v -> i.toString() to v.toInt() }.toMap())
@Composable
internal fun WidgetGuide() {
    val c=LocalContext.current
    val m=remember { AppWidgetManager.getInstance(c) }
    val installed=remember { mutableStateMapOf<WidgetKind,List<Int>>() }
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer=androidx.lifecycle.LifecycleEventObserver { _,event ->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_RESUME) WidgetKind.entries.forEach {
                installed[it]=m.getAppWidgetIds(ComponentName(c,it.provider)).toList()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val labels=linkedMapOf(WidgetKind.NEXT to "当前或下一节 · 2×1",WidgetKind.TODAY to "今日剩余 · 2×2",
        WidgetKind.CLOCK to "今日全部 · 4×2",WidgetKind.AGENDA to "近日课程 · 4×2",
        WidgetKind.WEEK to "本周课表 · 4×4",WidgetKind.EXAMS to "下一场考试 · 4×2")
    var tutorial by remember { mutableStateOf(false) }
    TextButton({ tutorial = !tutorial }) { Text(if (tutorial) "收起教程" else "如何添加小部件？") }
    if (tutorial) {
        Text("长按桌面空白处 → 小部件（添加工具）→ CUG 课程表。拖到桌面后选择课表并保存。")
        Text("长按小部件拖动边框调整大小。点 ⋯ 修改外观，点课程查看详情，点页码翻页。周课表点「上周」「下周」切换，点「本周」返回。宽度不足时隐藏「本周」，次日自动复位。")
    }
    if(installed.values.any { it.isNotEmpty() }) {
        FormSection("已添加")
        labels.forEach { (kind,label) -> installed[kind]?.forEachIndexed { index,id ->
            HubRow(label.substringBefore(" ·")+" "+(index+1),"修改设置",{
                c.startActivity(Intent(c,WidgetSettings::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id))
            })
        } }
    }
    FormSection("布局预览")
    val sample = remember { sampleWeek() }
    var showing by remember { mutableStateOf(WidgetKind.NEXT) }
    labels.forEach { (kind,label) ->
        val (w,h)=kind.sizing
        val preview by produceState<android.graphics.Bitmap?>(null,kind,showing==kind) {
            if(showing!=kind) { value=null; return@produceState }
            value=withContext(Dispatchers.Default) {
                val week=sample
                val now=week.monday.atTime(8,0)
                drawScheduleWidget(kind,week,now,sampleColors,WidgetStyle(null,-1,96,16),w,h,1.6f,exam=sampleExam(now)).first
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            TextButton({showing=kind},Modifier.weight(1f)) { Text(label + if(showing==kind) " ▴" else " ▾") }
            if(m.isRequestPinAppWidgetSupported) TextButton({
                if(!m.requestPinAppWidget(ComponentName(c,kind.provider),null,null))
                    android.widget.Toast.makeText(c,"请长按桌面手动添加",android.widget.Toast.LENGTH_SHORT).show()
            }) { Text("添加到桌面") }
        }
        preview?.let { Image(it.asImageBitmap(),label,Modifier.width(w.dp).height(h.dp)) }
    }
    var faq by remember { mutableStateOf(false) }
    TextButton({ faq = !faq }) { Text(if (faq) "收起常见问题" else "常见问题与刷新") }
    if (!faq) return
    Text("今日剩余包含正在上的课。近日课程可设 1 至 7 天。考试倒计时可跟随课表或独立选择多个考试表。")
    Text("可以添加多个小部件，分别选课表和透明度。浅色壁纸建议提高背景不透明度。")
    Text("内容没更新？先核对默认课表、开学日期和电池后台限制，再点下方刷新。")
    var updated by remember { mutableStateOf(false) }
    OutlinedButton({ c.sendBroadcast(widgetRefresh(c).putExtra("force",true));updated=true }) { Text(if(updated) "已请求刷新" else "刷新全部小部件") }
}
