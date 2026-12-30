package com.sconance.cugschedule

import android.graphics.*
import androidx.core.graphics.createBitmap
import android.text.TextPaint
import android.text.TextUtils
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.ui.DisplayOptions
import java.time.LocalDateTime
import kotlin.math.*

internal fun WeekSchedule.widgetLessons(kind: WidgetKind, now: LocalDateTime): List<Lesson> =
    lessons.filter { lesson ->
        when (kind) {
            WidgetKind.TODAY -> lesson.date == now.toLocalDate() &&
                timeOf(lesson)?.let { it.end > now.toLocalTime() } == true
            WidgetKind.AGENDA -> lesson.date == now.toLocalDate()
            else -> true
        }
    }.sortedWith(compareBy({ it.date }, { timeOf(it)?.start }))

internal fun drawScheduleWidget(kind: WidgetKind, week: WeekSchedule?, now: LocalDateTime, options: DisplayOptions,
                                style: WidgetStyle, width: Int, height: Int, density: Float): Pair<Bitmap, String> {
    val daily = kind == WidgetKind.TODAY || kind == WidgetKind.AGENDA
    val clock = kind == WidgetKind.CLOCK
    val w = (if (width > 0) width else if (kind == WidgetKind.TODAY) 140 else 300).coerceIn(104, 650).toFloat()
    val h = (if (height > 0) height else if (daily) 130 else 310).coerceIn(100, 650).toFloat()
    val scale = min(density, sqrt(420000f / (w * h)))
    val bitmap = createBitmap(ceil(w * scale).toInt(), ceil(h * scale).toInt(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(scale, scale)
    val pen = TextPaint(Paint.ANTI_ALIAS_FLAG)
    fun box(x: Float, y: Float, width: Float, height: Float, rgb: Int, radius: Float) {
        pen.color = rgb
        canvas.drawRoundRect(x, y, x + width, y + height, radius, radius, pen)
    }
    val ink = style.ink
    fun text(value: String, x: Float, y: Float, width: Float, size: Float, color: Int = ink, bold: Boolean = false) {
        if (width <= 0) return
        pen.textSize = size
        pen.color = color
        pen.isFakeBoldText = bold
        if (style.alpha < 45 && color == ink) pen.setShadowLayer(2f, 0f, 1f, Color.BLACK)
        canvas.drawText(TextUtils.ellipsize(value, pen, width, TextUtils.TruncateAt.END).toString(), x, y, pen)
        pen.clearShadowLayer()
    }
    box(0f, 0f, w, h, (style.color and 0xffffff) or ((style.alpha * 255 / 100) shl 24), style.radius.toFloat())
    if (week == null) {
        text("请选择课表", 12f, h / 2, w - 24, 13f)
        return bitmap to "请在小部件设置选择课表"
    }
    val rows = week.widgetLessons(kind, now)
    val today = now.toLocalDate()
    val heading = when {
        kind == WidgetKind.TODAY -> "今日剩余"
        daily -> "今日课程  ${today.monthValue}/${today.dayOfMonth}"
        week.week < 1 -> "未开学"
        week.week > week.term.weekCount -> "第${week.week}周 · 已结课"
        else -> "第${week.week}周    ${week.monday.monthValue}/${week.monday.dayOfMonth} – ${week.monday.plusDays(6).monthValue}/${week.monday.plusDays(6).dayOfMonth}"
    }
    text(heading, 13f, 22f, w - 48, 14f, bold = true)
    val description = heading + rows.joinToString("；") { "${it.name} ${week.timeOf(it)?.start} ${it.room.orEmpty()}" }
    fun accent(lesson: Lesson) = options.colors[lesson.courseId] ?: 0xff4274da.toInt()
    if (daily) {
        if (rows.isEmpty()) text("今日课程已全部结束".takeIf { week.lessons.any { it.date == today } } ?: "今日无课",
            12f, h * .6f, w - 24, 12f)
        val capacity = ((h - 36) / 22).toInt().coerceAtLeast(1)
        val shown = rows.take(capacity)
        val step = min(46f, (h - 36) / max(1, shown.size))
        shown.forEachIndexed { i, lesson ->
            val y = 32 + step * i
            val time = week.timeOf(lesson) ?: return@forEachIndexed
            val active = now.toLocalTime() >= time.start && now.toLocalTime() < time.end
            box(11f, y + 2, if (active) 5f else 3f, step - 5, accent(lesson), 2f)
            val room = lesson.room.orEmpty()
            if (step >= 34 && w < 205) {
                text(lesson.name, 21f, y + 13, w - 30, 12f, bold = true)
                text("${time.start}  $room", 21f, y + 28, w - 30, 10f)
            } else {
                text(time.start.toString(), 20f, y + step / 2 + 4, 38f, 11f, bold = active)
                val space = if (w >= 205) w * .32f else 0f
                text(lesson.name, 60f, y + step / 2 + 4, w - space - 68, 12f, bold = active)
                if (space > 0) text(room, w - space, y + step / 2 + 4, space - 8, 11f)
            }
        }
        if (shown.size < rows.size) text("+${rows.size - shown.size}", w - 60, 22f, 26f, 11f)
    } else {
        val left = if (clock) 35f else 19f
        val col = (w - left - 7) / 7
        val periods = week.gridPeriods(today)
        val step = (h - 53) / periods.size
        val font = minOf(11f, col * .43f, step * .65f)
        periods.forEachIndexed { i, p ->
            val y = 46 + step * (i + .5f)
            text(if (clock) p.start.toString() else p.number.toString(), 6f, y + 3, left - 6, min(font, 9f))
        }
        repeat(7) { day ->
            val x = left + day * col
            val date = week.monday.plusDays(day.toLong())
            if (date == today) box(x, 29f, col, h - 36, 0x333780ff, 6f)
            text("一二三四五六日"[day].toString(), x + (col - font) / 2, 41f, col, font, bold = date == today)
            val lessons = rows.filter { it.date == date }
            lessons.forEach { lesson ->
                val overlap = lessons.filter { it.firstPeriod <= lesson.lastPeriod && it.lastPeriod >= lesson.firstPeriod }
                val span = col / overlap.size
                val start = x + span * overlap.indexOf(lesson)
                val y = 46 + (lesson.firstPeriod - 1) * step
                val high = step * (lesson.lastPeriod - lesson.firstPeriod + 1)
                val color = accent(lesson)
                box(start + 1, y + 1, span - 2, high - 2, color, 4f)
                val fg = if (Color.luminance(color) > .18f) Color.BLACK else Color.WHITE
                val size = min(font, (span - 4) / 2).coerceAtLeast(5f)
                val lines = ((high - 3) / (size + 1)).toInt().coerceAtLeast(1)
                var rest = lesson.name + (lesson.room?.let { " @$it" } ?: "")
                for (line in 0 until lines) {
                    if (rest.isEmpty()) break
                    pen.textSize = size
                    pen.isFakeBoldText = false
                    val n = if (line == lines - 1) rest.length else pen.breakText(rest, true, max(1f, span - 4), null).coerceAtLeast(1)
                    text(rest.take(n), start + 2, y + 2 + (line + 1) * (size + 1), span - 4, size, fg)
                    rest = rest.drop(n)
                }
            }
        }
    }
    return bitmap to description
}
