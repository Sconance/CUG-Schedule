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
import com.sconance.cugschedule.data.forPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

class WidgetSettings : ComponentActivity() {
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
                var style by remember { mutableStateOf(widgetStyle(this, id)) }
                var picker by remember { mutableStateOf(false) }
                val table = catalog.tables.find { it.id == (style.table ?: catalog.defaultId) }
                val now = remember { LocalDateTime.now() }
                val week by produceState<com.sconance.cugschedule.contract.WeekSchedule?>(null, table) {
                    value = table?.let { runCatching { repo.loadWeek(it.term.id, it.term.displayWeek(now.toLocalDate())) }.getOrNull() }
                }
                val following = remember(week) {
                    if (kind == WidgetKind.AGENDA) week?.let { it.forPage(it.week + 1) } else null
                }
                val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
                    android.content.res.Configuration.ORIENTATION_LANDSCAPE
                val size = remember(id, landscape) {
                    widgetSize(AppWidgetManager.getInstance(this@WidgetSettings).getAppWidgetOptions(id), landscape)
                }
                val preview by produceState<android.graphics.Bitmap?>(null, week, style, size) {
                    val current = week
                    val draft = style
                    val width = size.first.takeIf { it > 0 } ?: if (kind == WidgetKind.TODAY) 145 else 300
                    val height = size.second.takeIf { it > 0 } ?: if (kind == WidgetKind.WEEK) 265 else 130
                    kotlinx.coroutines.delay(65)
                    value = withContext(Dispatchers.Default) {
                        val options = getSharedPreferences("display-${table?.id}", 0).options().resolved(current?.courses.orEmpty())
                        drawScheduleWidget(kind, current, now, options, draft, width, height, 1.5f, table?.name, following).first
                    }
                }
                Column(Modifier.fillMaxSize().mountains().safeDrawingPadding().padding(18.dp)) {
                    Text("桌面课表", style = MaterialTheme.typography.headlineSmall)
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        preview?.let { Image(it.asImageBitmap(), "预览", Modifier.fillMaxWidth().heightIn(max = 270.dp).aspectRatio(it.width.toFloat() / it.height)) }
                        FormSection("课表")
                        FilterChip(style.table == null, { style = style.copy(table = null) }, { Text("跟随默认课表") })
                        catalog.tables.forEach { item ->
                            FilterChip(style.table == item.id, { style = style.copy(table = item.id) }, { Text(item.name) })
                        }
                        if (table == null) Text("请先在应用内创建课表，或重新选择课表")
                        if (kind == WidgetKind.AGENDA) {
                            Text("显示天数 ${style.days} 天")
                            ValueSlider(style.days.toFloat(), 1f..7f, 5) { style = style.copy(days = it.toInt()) }
                        }
                        if (kind == WidgetKind.WEEK) {
                            FilterChip(style.times, { style = style.copy(times = !style.times) }, { Text("显示作息时间") })
                        }
                        FormSection("外观")
                        Text("字号 ${style.font}%")
                        ValueSlider(style.font.toFloat(), 80f..120f, 7) { style = style.copy(font = it.toInt()) }
                        OutlinedButton({ picker = true }) { Text("背景颜色") }
                        Text("背景不透明度 ${style.alpha}%")
                        ValueSlider(style.alpha.toFloat(), 0f..100f, 19) { style = style.copy(alpha = it.toInt()) }
                        Text("圆角 ${style.radius} dp")
                        ValueSlider(style.radius.toFloat(), 0f..36f, 17) { style = style.copy(radius = it.toInt()) }
                    }
                    Button({
                        style.save(this@WidgetSettings, id)
                        sendBroadcast(widgetRefresh(this@WidgetSettings))
                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                        finish()
                    }, Modifier.fillMaxWidth(), enabled = table != null) { Text("保存") }
                }
                if (picker) ColorChooser("背景颜色", style.color, { picker = false }) {
                    style = style.copy(color = it ?: android.graphics.Color.WHITE)
                    picker = false
                }
            }
        }
    }
}
