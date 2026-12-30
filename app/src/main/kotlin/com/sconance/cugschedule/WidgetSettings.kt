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
                val preview by produceState<android.graphics.Bitmap?>(null, week, style) {
                    val current = week
                    val draft = style
                    val width = if (kind == WidgetKind.TODAY) 145 else 300
                    val height = when (kind) { WidgetKind.TODAY, WidgetKind.AGENDA -> 130; WidgetKind.WEEK -> 265; WidgetKind.CLOCK -> 320 }
                    value = withContext(Dispatchers.Default) {
                        val options = getSharedPreferences("display-${table?.id}", 0).options().resolved(current?.courses.orEmpty())
                        drawScheduleWidget(kind, current, now, options, draft, width, height, 1.5f).first
                    }
                }
                Column(Modifier.fillMaxSize().mountains().safeDrawingPadding().padding(18.dp)) {
                    Text("桌面课表", style = MaterialTheme.typography.headlineSmall)
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        preview?.let { Image(it.asImageBitmap(), "预览", Modifier.fillMaxWidth().height(if (kind == WidgetKind.TODAY || kind == WidgetKind.AGENDA) 142.dp else 240.dp)) }
                        FormSection("课表")
                        FilterChip(style.table == null, { style = style.copy(table = null) }, { Text("跟随默认课表") })
                        catalog.tables.forEach { item ->
                            FilterChip(style.table == item.id, { style = style.copy(table = item.id) }, { Text(item.name) })
                        }
                        if (table == null) Text("请先在应用内创建课表，或重新选择课表")
                        FormSection("外观")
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
                    style = style.copy(color = it ?: 0xffeef5ff.toInt())
                    picker = false
                }
            }
        }
    }
}
