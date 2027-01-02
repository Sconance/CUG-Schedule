package com.sconance.cugschedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.*
import android.os.Bundle
import android.widget.RemoteViews
import androidx.core.content.edit
import androidx.core.net.toUri
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.contract.WeekSchedule
import com.sconance.cugschedule.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.*

internal object WidgetChanges {
    val dirty = java.util.concurrent.atomic.AtomicBoolean()
}

class NextWidget : ScheduleWidget()
class ExamWidget : ScheduleWidget()
class TodayWidget : ScheduleWidget()
class AgendaWidget : ScheduleWidget()
class WeekWidget : ScheduleWidget()
class ClockWidget : ScheduleWidget()

open class ScheduleWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context, invalidate=ids)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = refresh(context,invalidate=intArrayOf(id))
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
            PAGE -> {
                val id = intent.getIntExtra("id", -1)
                if (id < 0) return
                val prefs = context.getSharedPreferences("widget-$id", 0)
                val date = LocalDate.now().toString()
                val previous = if (prefs.getString("pageDate", null) == date) prefs.getInt("page", 0) else 0
                val delta = intent.getIntExtra("delta", 0)
                val target = when {
                    !intent.hasExtra("delta") -> intent.getIntExtra("next", 0)
                    delta == 0 -> 0
                    else -> (previous + delta).coerceIn(-5200, 5200)
                }
                prefs.edit { putInt("page", target).putString("pageDate", date) }
                refresh(context, id)
            }
            REFRESH, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED -> refresh(context,force=intent.getBooleanExtra("force",false))
        }
    }
}

private const val PAGE = "com.sconance.cugschedule.WIDGET_PAGE"
private const val REFRESH = "com.sconance.cugschedule.UPDATE_WIDGETS"
internal fun widgetRefresh(context: Context) = Intent(context, WidgetRefresh::class.java).setAction(REFRESH)

private val widgetLock = Mutex()
private val latestRefresh=java.util.concurrent.atomic.AtomicLong()
private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private fun BroadcastReceiver.refresh(context: Context, only: Int? = null,force:Boolean=false,invalidate:IntArray=intArrayOf()) {
    val pending = goAsync()
    val batch=if(only==null && !force && invalidate.isEmpty()) latestRefresh.incrementAndGet() else null
    worker.launch {
        try {
            if(batch!=null) kotlinx.coroutines.delay(100)
            widgetLock.withLock {
                if(batch!=null && batch!=latestRefresh.get()) return@withLock
                if(force) fingerprints.clear()
                invalidate.forEach { fingerprints.remove(it) }
                updateWidgets(context.applicationContext, only)
            }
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
    WEEK(WeekWidget::class.java), CLOCK(ClockWidget::class.java),
    NEXT(NextWidget::class.java), EXAMS(ExamWidget::class.java)
}

internal data class WidgetStyle(val table: String?, val color: Int, val alpha: Int, val radius: Int,
                               val font: Int = 100, val days: Int = 3, val times: Boolean = false,
                               val mode: Int = 2, val fields: Int = 3, val hide: Boolean = false, val tomorrow: Boolean = false,
                               val books:Set<String>?=null, val room:Boolean=true,val seat:Boolean=true,
                               val darkAuto:Boolean=false,val weight:Int=1,val mixed:Boolean=false,val mixedSeat:Boolean=false) {
    fun themed(dark:Boolean)=if(!darkAuto) this else copy(color=if(dark) 0xff192337.toInt() else android.graphics.Color.WHITE)

    fun save(context: Context, id: Int) {
        context.getSharedPreferences("widget-$id", 0).edit {
            putBoolean("darkAuto",darkAuto).putInt("weight",weight).putBoolean("mixed",mixed).putBoolean("mixedSeat",mixedSeat)
            putStringSet("books",books).putBoolean("room",room).putBoolean("seat",seat)
            putInt("mode",mode).putInt("fields",fields).putBoolean("hide",hide).putBoolean("tomorrow",tomorrow)
            putInt("font", font).putInt("days", days).putBoolean("times", times).remove("page")
            putString("table", table).putInt("color", color).putInt("alpha", alpha).putInt("radius", radius)
        }
    }
    val ink get() = if (alpha < 45 || android.graphics.Color.luminance(color) < .35f) android.graphics.Color.WHITE
        else android.graphics.Color.rgb(22, 37, 63)
}

internal fun widgetStyle(context: Context, id: Int) = context.getSharedPreferences("widget-$id", 0).run {
    WidgetStyle(getString("table", null), getInt("color", android.graphics.Color.WHITE), getInt("alpha", 92), getInt("radius", 18),
        getInt("font", 100).coerceIn(80, 120), getInt("days", 3).coerceIn(1, 7), getBoolean("times", false),
        getInt("mode",2),getInt("fields",3),getBoolean("hide",false),getBoolean("tomorrow",false),
        getStringSet("books",null),getBoolean("room",true),getBoolean("seat",true),getBoolean("darkAuto",false),getInt("weight",1),getBoolean("mixed",false),getBoolean("mixedSeat",false))
}

internal fun widgetSize(options: Bundle, landscape: Boolean): Pair<Int, Int> {
    val w = options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
    val h = options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
    return w to h
}

internal fun List<ExamTable>.nextExam(id:String?,now:LocalDateTime,style:WidgetStyle):Entry? =
    filter { b -> !b.archived && (style.books?.contains(b.id) ?: (id in b.targets)) }
        .flatMap { it.events() }.filter { it.start>now }.minByOrNull { it.start }

internal fun WeekSchedule.following(kind:WidgetKind,style:WidgetStyle,now:LocalDateTime):WeekSchedule? {
    if(kind==WidgetKind.NEXT) {
        if(widgetLessons(kind,now).isNotEmpty()) return null
        for(i in maxOf(week+1,1)..term.weekCount) {
            val candidate=forPage(i)
            if(candidate.lessons.isNotEmpty()) return candidate
        }
    } else if((style.tomorrow || kind==WidgetKind.AGENDA) && week+1 in term.browsingWeeks) return forPage(week+1)
    return null
}
private val fingerprints=mutableMapOf<Int,Int>()
internal data class WidgetHit(val x:Float,val y:Float,val w:Float,val h:Float,val e:Entry)
private suspend fun updateWidgets(context: Context, only: Int?) {
    val manager = AppWidgetManager.getInstance(context)
    val installed = WidgetKind.entries.flatMap { kind ->
        manager.getAppWidgetIds(ComponentName(context, kind.provider)).map { it to kind }
    }
    fingerprints.keys.retainAll(installed.map { it.first }.toSet())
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
    val books by lazy { ExamBook(context).read(catalog.tables) }
    val linkedEvents = mutableMapOf<String, List<Entry>>()
    val displays=mutableMapOf<String,DisplayOptions>()
    val future=mutableMapOf<String,WeekSchedule?>()
    for ((id, kind) in installed) runCatching {
        if (only != null && id != only) return@runCatching
        val style = widgetStyle(context,id).themed(context.resources.configuration.uiMode and 48 == 32)
        val page = context.getSharedPreferences("widget-$id", 0).run {
            if (getString("pageDate", null) == day.toString()) getInt("page", 0) else 0
        }
        val table = catalog.tables.find { !it.archived && it.id == (style.table ?: catalog.defaultId) }
        val base = table?.let { weeks.getOrPut(it.id) { repo.loadWeek(it.term.id, it.term.displayWeek(day)) } }
        val week=if(kind==WidgetKind.WEEK && base!=null && page!=0) base.forPage((base.week+page).coerceIn(base.term.browsingWeeks)) else base
        val display = displays.getOrPut(table?.id.orEmpty()) {
            context.getSharedPreferences("display-${table?.id}",0).options().resolved(week?.courses.orEmpty())
        }
        val dynamic=kind==WidgetKind.NEXT || kind==WidgetKind.TODAY || style.hide
        if(dynamic) week?.lessons?.filter { it.date == day }?.forEach { lesson ->
            week.timeOf(lesson)?.let { time ->
                for (t in listOf(time.start, time.end)) {
                    val boundary = day.atTime(t)
                    if (boundary > now && boundary < next) next = boundary
                }
            }
        }
        val options = manager.getAppWidgetOptions(id)
        val landscape = context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val (w, h) = widgetSize(options, landscape)
        val futureKey=table?.id+":"+kind.name+":"+style.tomorrow
        if(futureKey !in future) future[futureKey]=week?.following(kind,style,now)
        val upcoming=future[futureKey]
        var pages = 1
        val hits = mutableListOf<WidgetHit>()
        val mixed = if (style.mixed && table != null && kind != WidgetKind.EXAMS) linkedEvents.getOrPut(table.id) {
            books.asSequence().filter { !it.archived && table.id in it.targets }
                .flatMap { it.events() }.distinctBy { it.id }.toList()
        } else emptyList()
        if(dynamic) mixed.filter { it.start.toLocalDate()==day }.forEach { e ->
            if(e.start>now) next=minOf(next,e.start)
            if(e.end>now) next=minOf(next,e.end)
        }
        val exam = if (kind==WidgetKind.EXAMS) books.nextExam(table?.id,now,style) else null
        if(exam!=null) next=minOf(next,exam.start,now.plusMinutes(if(exam.start<=now.plusHours(1)) 1 else 15))
        val boundary=if(dynamic) week?.lessons?.filter { it.date==day }?.map { l->
            week.timeOf(l)?.let { t -> when { now.toLocalTime()<t.start -> 0; now.toLocalTime()<t.end -> 1; else -> 2 } }
        } else null
        val signature=listOf(kind,style,table,week?.lessons,upcoming?.lessons,day,display.colors,display.names,display.rooms,display.examColor,w,h,page,boundary,
            mixed,mixed.map { if(now<it.start) 0 else if(now<it.end) 1 else 2 },exam,exam?.let { left(now,it.start) }).hashCode()
        if(fingerprints[id]==signature && only==null) return@runCatching
        val result = drawScheduleWidget(kind, week, now, display, style, w, h, context.resources.displayMetrics.density,
            table?.name, upcoming, page,exam,hits,mixed) { pages = it }
        val views = RemoteViews(context.packageName, R.layout.schedule_widget)
        views.setImageViewBitmap(R.id.widget_image, result.first)
        views.setContentDescription(R.id.widget_image, result.second)
        views.setViewVisibility(R.id.widget_page, if (pages > 1) android.view.View.VISIBLE else android.view.View.GONE)
        if (pages > 1) {
            views.setTextColor(R.id.widget_page, style.ink)
            views.setTextViewText(R.id.widget_page, "${page % pages + 1}/$pages ›")
            val more = widgetRefresh(context).setAction(PAGE).putExtra("id", id).putExtra("next", (page + 1) % pages)
            views.setOnClickPendingIntent(R.id.widget_page, PendingIntent.getBroadcast(context, id, more,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        val weekNav=kind==WidgetKind.WEEK && week != null && w>=190
        for((viewId,delta) in listOf(R.id.widget_prev to -1,R.id.widget_next to 1, R.id.widget_current to 0)) {
            val visible = weekNav && (delta != 0 || w >= 240)
            views.setViewVisibility(viewId,if(visible) android.view.View.VISIBLE else android.view.View.GONE)
            if(visible) {
                views.setTextColor(viewId,style.ink)
                val turn=widgetRefresh(context).setAction(PAGE).putExtra("id",id).putExtra("delta",delta)
                    .setData("cugschedule://week/$id/$delta".toUri())
                views.setOnClickPendingIntent(viewId,PendingIntent.getBroadcast(context,id,turn,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }
        }
        views.setTextColor(R.id.widget_setup, style.ink)
        val settings = Intent(context, WidgetSettings::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        views.setOnClickPendingIntent(R.id.widget_setup, PendingIntent.getActivity(context, id, settings,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        views.setOnClickPendingIntent(R.id.widget_image, PendingIntent.getActivity(context, id,
            Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        views.removeAllViews(R.id.widget_hits)
        val density=context.resources.displayMetrics.density
        if(w>0 && h>0) hits.forEach { hit ->
            val zone=RemoteViews(context.packageName,R.layout.widget_hit)
            fun px(value:Float)=(value.coerceAtLeast(0f)*density).toInt()
            zone.setViewPadding(R.id.hit_outer,px(hit.x),px(hit.y),px(w-hit.x-hit.w),px(h-hit.y-hit.h))
            zone.setContentDescription(R.id.hit_target,hit.e.name)
            zone.setOnClickPendingIntent(R.id.hit_target,context.detail(hit.e))
            views.addView(R.id.widget_hits,zone)
        }
        manager.updateAppWidget(id, views)
        fingerprints[id]=signature
    }.onFailure { android.util.Log.w("Widget", "Widget update failed", it) }
    if (only == null) {
        try {
            if(context.precise()) alarm.setExact(AlarmManager.RTC,next.millis(),tick)
            else alarm.set(AlarmManager.RTC,next.millis(),tick)
        } catch(_:SecurityException) { alarm.set(AlarmManager.RTC,next.millis(),tick) }
    }
}
