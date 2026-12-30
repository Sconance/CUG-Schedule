package com.sconance.cugschedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.*
import android.os.Bundle
import android.widget.RemoteViews
import androidx.core.content.edit
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.*

class TodayWidget : ScheduleWidget()
class AgendaWidget : ScheduleWidget()
class WeekWidget : ScheduleWidget()
class ClockWidget : ScheduleWidget()

open class ScheduleWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = refresh(context)
    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach { context.deleteSharedPreferences("widget-$it") }
        context.sendBroadcast(widgetRefresh(context))
    }
    override fun onRestored(context: Context, old: IntArray, new: IntArray) {
        old.zip(new).forEach { (from, to) -> widgetStyle(context, from).save(context, to) }
    }
}

class WidgetRefresh : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            REFRESH, Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED -> refresh(context)
        }
    }
}

private const val REFRESH = "com.sconance.cugschedule.UPDATE_WIDGETS"
internal fun widgetRefresh(context: Context) = Intent(context, WidgetRefresh::class.java).setAction(REFRESH)

private val widgetLock = Mutex()
private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private fun BroadcastReceiver.refresh(context: Context) {
    val pending = goAsync()
    worker.launch {
        try {
            widgetLock.withLock { updateWidgets(context.applicationContext) }
        } catch (e: Exception) {
            android.util.Log.w("Widget", "Refresh failed", e)
        } finally { pending?.finish() }
    }
}

internal fun widgetRepository(context: Context): DemoScheduleRepository {
    val local = BuildConfig.DEBUG || BuildConfig.BUILD_TYPE == "compact"
    return DemoScheduleRepository(LocalCampusSettings(context), LocalTermSettings(context),
        LocalCourseStore(context.filesDir, local, false), LocalCatalogSettings(context, local))
}

internal enum class WidgetKind(val provider: Class<*>) {
    TODAY(TodayWidget::class.java), AGENDA(AgendaWidget::class.java),
    WEEK(WeekWidget::class.java), CLOCK(ClockWidget::class.java)
}

internal data class WidgetStyle(val table: String?, val color: Int, val alpha: Int, val radius: Int) {
    fun save(context: Context, id: Int) {
        context.getSharedPreferences("widget-$id", 0).edit {
            putString("table", table).putInt("color", color).putInt("alpha", alpha).putInt("radius", radius)
        }
    }
    val ink get() = if (alpha < 45 || android.graphics.Color.luminance(color) < .35f) android.graphics.Color.WHITE
        else android.graphics.Color.rgb(22, 37, 63)
}

internal fun widgetStyle(context: Context, id: Int) = context.getSharedPreferences("widget-$id", 0).run {
    WidgetStyle(getString("table", null), getInt("color", 0xffeef5ff.toInt()), getInt("alpha", 92), getInt("radius", 22))
}

private suspend fun updateWidgets(context: Context) {
    val manager = AppWidgetManager.getInstance(context)
    val installed = WidgetKind.entries.flatMap { kind ->
        manager.getAppWidgetIds(ComponentName(context, kind.provider)).map { it to kind }
    }
    val alarm = context.getSystemService(AlarmManager::class.java) ?: return
    val tick = PendingIntent.getBroadcast(context, 0, widgetRefresh(context), PendingIntent.FLAG_IMMUTABLE)
    if (installed.isEmpty()) {
        alarm.cancel(tick)
        return
    }
    val repo = widgetRepository(context)
    val catalog = repo.catalog()
    val now = LocalDateTime.now()
    val day = now.toLocalDate()
    var next = day.plusDays(1).atStartOfDay()
    val weeks = mutableMapOf<String, com.sconance.cugschedule.contract.WeekSchedule>()
    for ((id, kind) in installed) runCatching {
        val style = widgetStyle(context, id)
        val table = catalog.tables.find { it.id == (style.table ?: catalog.defaultId) }
        val week = table?.let { weeks.getOrPut(it.id) { repo.loadWeek(it.term.id, it.term.displayWeek(day)) } }
        val display = context.getSharedPreferences("display-${table?.id}", 0).options().resolved(week?.courses.orEmpty())
        week?.lessons?.filter { it.date == day }?.forEach { lesson ->
            week.timeOf(lesson)?.let { time ->
                for (t in listOf(time.start, time.end)) {
                    val boundary = day.atTime(t)
                    if (boundary > now && boundary < next) next = boundary
                }
            }
        }
        val options = manager.getAppWidgetOptions(id)
        val landscape = context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val w = options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val h = options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        val result = drawScheduleWidget(kind, week, now, display, style, w, h, context.resources.displayMetrics.density)
        val views = RemoteViews(context.packageName, R.layout.schedule_widget)
        views.setImageViewBitmap(R.id.widget_image, result.first)
        views.setContentDescription(R.id.widget_image, result.second)
        views.setTextColor(R.id.widget_setup, style.ink)
        val settings = Intent(context, WidgetSettings::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        views.setOnClickPendingIntent(R.id.widget_setup, PendingIntent.getActivity(context, id, settings,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        views.setOnClickPendingIntent(R.id.widget_image, PendingIntent.getActivity(context, id,
            Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        manager.updateAppWidget(id, views)
    }.onFailure { android.util.Log.w("Widget", "Widget update failed", it) }
    alarm.set(AlarmManager.RTC, next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), tick)
}
