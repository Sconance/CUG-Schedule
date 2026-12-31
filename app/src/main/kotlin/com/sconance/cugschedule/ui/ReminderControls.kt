package com.sconance.cugschedule.ui

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.*
import java.time.*
import kotlin.math.roundToInt

internal fun pieces(text:String)=Regex("""\[[^\]\n]+]|\n|[^\[\n]+|\[""").findAll(text).map { it.value }.toList()

@Composable
internal fun TemplateEditor(label:String,text:String,keys:List<String>,change:(String)->Unit) {
    val parts=remember(text) { pieces(text) }
    var literal by remember { mutableStateOf("") }
    var edit by remember { mutableStateOf(false) }
    var drag by remember { mutableIntStateOf(-1) }
    var target by remember { mutableIntStateOf(-1) }
    fun update(list:List<String>)=change(list.joinToString("").take(400))
    fun move(i:Int,j:Int) {
        if(i in parts.indices && j in parts.indices) update(parts.toMutableList().apply { add(j,removeAt(i)) })
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
        TextButton({edit=!edit}) { Text(if(edit) "收起" else "编辑顺序") }
    }
    if(edit) {
        parts.forEachIndexed { i,p ->
            Row(Modifier.fillMaxWidth().height(46.dp).background(if(i==target) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surface,MaterialTheme.shapes.small),verticalAlignment=Alignment.CenterVertically) {
                Text(" ☰ ",Modifier.pointerInput(parts) {
                    var dy=0f
                    detectDragGestures(onDragStart={drag=i;target=i;dy=0f},onDragEnd={
                        move(drag,target);drag=-1;target=-1
                    },onDragCancel={drag=-1;target=-1}) { event,delta->
                        event.consume();dy+=delta.y
                        target=(i+(dy/46.dp.toPx()).roundToInt()).coerceIn(0,parts.lastIndex)
                    }
                }.padding(8.dp))
                Text(if(p=="\n") "换行" else if(p.isBlank()) "空格" else p.removeSurrounding("[","]"),
                    Modifier.weight(1f),maxLines=1)
                TextButton({move(i,i-1)},Modifier.width(45.dp),enabled=i>0) { Text("↑") }
                TextButton({update(parts.filterIndexed { j,_ -> j!=i })}) { Text("删除") }
            }
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            keys.forEach { field ->
                AssistChip({change(text+(if(text.isEmpty() || text.last()!=']') "" else " · ")+"[$field]")},{Text("+ $field")})
            }
            if(label=="正文") AssistChip({change(text+"\n")},{Text("换行")})
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            OutlinedTextField(literal,{literal=it.take(80)},Modifier.weight(1f),label={Text("文字或分隔符")},singleLine=true)
            TextButton({change(text+literal);literal=""},enabled=literal.isNotEmpty()) { Text("加入") }
        }
    } else FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        parts.forEachIndexed { i,p ->
            InputChip(false,{edit=true},{Text(if(p=="\n") "↵" else p.removeSurrounding("[","]"))},
                trailingIcon={Text(" × ",Modifier.clickable {update(parts.filterIndexed { j,_ -> j!=i })})})
        }
    }
}
@Composable
internal fun Diagnostics(launch:(Intent)->Unit,refresh:Int) {
    val c=LocalContext.current
    val m=remember(refresh) { c.channelsReady() }
    val d=remember { c.diagnostics() }
    var version by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf("") }
    DisposableEffect(d) {
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,_-> version++ }
        d.registerOnSharedPreferenceChangeListener(listener)
        onDispose { d.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val uri="package:${c.packageName}".toUri()
    val details=Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,uri)
    FormSection("基础权限")
    HubRow("发送通知",if(m.areNotificationsEnabled()) "已允许" else "未授权",{
        launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,c.packageName))
    })
    if(Build.VERSION.SDK_INT>=31) HubRow("精确闹钟",if(c.precise()) "已允许" else "未授权，提醒可能延迟",{
        launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,uri))
    })
    HubRow("安装应用更新",if(c.packageManager.canRequestPackageInstalls()) "已允许" else "未授权",{
        launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,uri))
    })
    FormSection("后台运行")
    val advice=when(Build.MANUFACTURER.lowercase()) {
        "xiaomi","redmi","poco" -> "在应用信息中允许自启动，省电策略选择无限制。"
        "huawei","honor" -> "在应用启动管理中允许自启动和后台活动。"
        "oppo","realme","vivo","oneplus" -> "在应用管理中检查自启动与后台耗电管理。"
        else -> "在应用信息中检查后台活动和电池限制。"
    }
    HubRow("自启动与电池管理",advice,{launch(details)})
    HubRow("锁屏与悬浮通知","在系统通知设置中按渠道调整",{
        launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,c.packageName))
    })
    FormSection("通知渠道")
    channels.forEach { (id,name) ->
        HubRow(name,if(!m.areNotificationsEnabled() || m.getNotificationChannel(id).importance==0) "系统已关闭" else "允许",{
            launch(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,c.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID,id))
        })
    }
    FormSection("调度检查")
    fun stamp(k:String)=d.getLong(k,0).takeIf { it>0 }?.let {
        LocalDateTime.ofInstant(Instant.ofEpochMilli(it),ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))
    } ?: "暂无"
    key(version) {
        Text(d.getString("state","等待检查").orEmpty())
        Text("最近检查  "+stamp("checked")+"\n下一次计划  "+stamp("next"))
    }
    val test=m.areNotificationsEnabled() && m.getNotificationChannel(CLASS).importance>0
    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        OutlinedButton({c.showNotice(CLASS,"测试通知","课前提醒渠道正常",test=true)},enabled=test) { Text("立即测试") }
        OutlinedButton({c.testAlarm();result="已安排一分钟后测试"},enabled=test) { Text("定时测试") }
        Button({c.scheduleNotices();result="已请求重新安排"}) { Text("重新安排所有提醒") }
    }
    if(result.isNotBlank() && !result.startsWith("已安排")) Text(result)
    key(version) {
        if(d.contains("testing")) Text("等待定时测试 · 预计 "+stamp("testing"))
        else if(d.contains("tested")) Text("最近触发测试 · "+stamp("tested"))
    }
    var expanded by remember { mutableStateOf(false) }
    TextButton({expanded=!expanded}) {Text(if(expanded) "收起记录" else "最近调度记录")}
    if(expanded) key(version) {Text(d.getString("log",null) ?: "暂无记录")}
}
