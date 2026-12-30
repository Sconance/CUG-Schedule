package com.sconance.cugschedule

import android.graphics.*
import androidx.core.graphics.createBitmap
import android.text.TextPaint
import android.text.TextUtils
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.ui.DisplayOptions
import java.time.LocalDateTime
import kotlin.math.*

internal fun WeekSchedule.widgetLessons(kind: WidgetKind, now: LocalDateTime, days: Int = 3,
                                        next: WeekSchedule? = null): List<Lesson> {
    val today = now.toLocalDate()
    val all = if (kind == WidgetKind.AGENDA) lessons + next?.lessons.orEmpty() else lessons
    return all.filter { lesson ->
        when (kind) {
            WidgetKind.TODAY -> lesson.date == today && lesson.slot().time(campus)?.let { it.end > now.toLocalTime() } == true
            WidgetKind.AGENDA -> lesson.date >= today && lesson.date < today.plusDays(days.toLong())
            WidgetKind.CLOCK -> lesson.date == today
            WidgetKind.WEEK -> true
        }
    }.sortedWith(compareBy({ it.date }, { it.slot().time(campus)?.start }))
}

internal fun drawScheduleWidget(kind: WidgetKind, week: WeekSchedule?, now: LocalDateTime, options: DisplayOptions,
                                style: WidgetStyle, width: Int, height: Int, density: Float,
                                title: String? = null, next: WeekSchedule? = null, page: Int = 0,
                                report: (Int) -> Unit = {}): Pair<Bitmap, String> {
    val daily = kind == WidgetKind.TODAY || kind == WidgetKind.AGENDA
    val clock = style.times
    val w = (if (width > 0) width else if (kind == WidgetKind.TODAY) 140 else 300).coerceIn(104, 650).toFloat()
    val h = (if (height > 0) height else if (daily || kind == WidgetKind.CLOCK) 130 else 310).coerceIn(100, 650).toFloat()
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
        pen.isFakeBoldText = bold
        pen.textSize = size
        val needed = pen.measureText(value)
        if (needed > width) pen.textSize = max(size * .84f, size * width / needed)
        pen.color = color
        if (style.alpha < 60 && color == ink) pen.setShadowLayer(2f, 0f, 1f, Color.BLACK)
        canvas.drawText(TextUtils.ellipsize(value, pen, width, TextUtils.TruncateAt.END).toString(), x, y, pen)
        pen.clearShadowLayer()
    }
    box(0f, 0f, w, h, (style.color and 0xffffff) or ((style.alpha * 255 / 100) shl 24), style.radius.toFloat())
    if (week == null) {
        text("请选择课表", 12f, h / 2, w - 24, 13f)
        return bitmap to "请在小部件设置选择课表"
    }
    val rows = week.widgetLessons(kind, now, style.days, next)
    val today = now.toLocalDate()
    val date = "${today.monthValue}/${today.dayOfMonth} 周${"一二三四五六日"[today.dayOfWeek.value - 1]}"
    val heading = if (kind == WidgetKind.WEEK) when {
        week.week < 1 -> "未开学"
        week.week > week.term.weekCount -> "已结课"
        else -> "第${week.week}周"
    } else date
    val description = heading + rows.joinToString("；") { "${it.date} ${it.name} ${it.slot().time(week.campus)?.start} ${it.room.orEmpty()}" }
    fun accent(lesson: Lesson) = options.colors[lesson.courseId] ?: 0xff4274da.toInt()
    val zoom = style.font / 100f
    fun header(pages: Int) {
        report(pages)
        val right = w - if (pages > 1) 83 else 40
        if (right > 150) {
            text(title ?: "课程表", 12f, 21f, right - 92, 12f * zoom, bold = true)
            text(heading, right - 75, 21f, 75f, 11f * zoom)
        } else text(if (right < 63) date.substringBefore(" ") else heading, 10f, 21f, right - 10, 10f)
        box(10f, 31f, w - 20, .65f, (ink and 0xffffff) or 0x30000000, 0f)
    }
    if (kind != WidgetKind.WEEK) {
        val agenda = kind == WidgetKind.AGENDA
        val bar = kind == WidgetKind.CLOCK
        val top = if (agenda) 54f else 35f
        val capacity = ((h - top - 4) / ((if (bar) 30f else 44f) * zoom)).toInt().coerceAtLeast(1)
        val columns = if (agenda) min(style.days, (w / (86 * zoom)).toInt().coerceAtLeast(1)) else 1
        val dates = List(if (agenda) style.days else 1) { today.plusDays(it.toLong()) }
        val pages = dates.chunked(columns).flatMap { group ->
            val count = group.maxOf { day -> rows.count { it.date == day } }
            List(max(1, (count + capacity - 1) / capacity)) { group to it * capacity }
        }
        header(pages.size)
        val (group, offset) = pages[page % pages.size]
        val widthPerDay = (w - 12) / group.size
        val step = min((if (bar) 50f else 62f) * zoom, (h - top - 4) / capacity)
        group.forEachIndexed { index, day ->
            val x = 6 + widthPerDay * index
            if (agenda) {
                val label = when (day) {
                    today -> "今天"
                    today.plusDays(1) -> "明天"
                    else -> "周" + "一二三四五六日"[day.dayOfWeek.value - 1]
                }
                text("$label ${day.dayOfMonth}日", x + 5, 47f, widthPerDay - 8, 10f * zoom, bold = true)
            }
            val items = rows.filter { it.date == day }
            if (items.isEmpty()) text(if (kind == WidgetKind.TODAY && week.lessons.any { it.date == today })
                "今日课程已结束" else "无课", x + 6, top + 21, widthPerDay - 12, 11f * zoom)
            items.drop(offset).take(capacity).forEachIndexed row@{ i, lesson ->
                val time = lesson.slot().time(week.campus) ?: return@row
                val y = top + i * step
                val color = accent(lesson)
                val range = "${time.start}–${time.end}"
                val room = lesson.room.orEmpty()
                if (bar) {
                    box(x, y + 1, widthPerDay, step - 3, color, 7f)
                    val fg = if (Color.luminance(color) > .18f) Color.BLACK else Color.WHITE
                    val mid = y + step / 2 + 3
                    val split = min(widthPerDay * .43f, 84f * zoom)
                    text(range, x + 6, mid, split - 8, min(11f * zoom, (split - 8) / 6.5f), fg)
                    val tail = if (room.isBlank()) 0f else widthPerDay * .3f
                    text(lesson.name, x + split, mid, widthPerDay - split - tail - 5, 12f * zoom, fg, true)
                    text(room, x + widthPerDay - tail, mid, tail - 5, 10f * zoom, fg)
                } else {
                    val size = min(zoom, step / 43)
                    box(x + 4, y + 3, 3f, step - 6, color, 1.5f)
                    text(lesson.name, x + 12, y + step * .32f, widthPerDay - 15, 12f * size, bold = true)
                    text(room, x + 12, y + step * .61f, widthPerDay - 15, 10f * size)
                    text(range, x + 12, y + step * .89f, widthPerDay - 15, min(10f * size, (widthPerDay - 15) / 6.5f))
                }
            }
        }
    } else {
        header(1)
        val grid = com.sconance.cugschedule.ui.ExamGrid(week, emptyList(), week.days.keys.toList())
        val left = if (clock) 35f else 19f
        val col = (w - left - 7) / 7
        val periods = week.gridPeriods(today)
        val step = (h - 53) / grid.height
        val font = minOf(11f * zoom, col * .43f, step * .8f)
        periods.forEachIndexed { i, p ->
            val y = 46 + step * (grid.top(i) + .5f)
            text(if (clock) p.start.toString() else p.number.toString(), 6f, y + 3, left - 6, min(font, 9f))
        }
        repeat(7) { day ->
            val x = left + day * col
            val date = week.monday.plusDays(day.toLong())
            if (date == today) box(x, 29f, col, h - 36, 0x333780ff, 6f)
            text("一二三四五六日"[day].toString(), x + (col - font) / 2, 41f, col, font, bold = date == today)
            val lessons = rows.filter { it.date == date }
            lessons.forEach { lesson ->
                val overlap = lessons.filter { grid.start(it) < grid.finish(lesson) && grid.finish(it) > grid.start(lesson) }
                val span = col / overlap.size
                val start = x + span * overlap.indexOf(lesson)
                val y = 46 + grid.start(lesson) * step
                val high = step * (grid.finish(lesson) - grid.start(lesson))
                val color = accent(lesson)
                box(start + 1, y + 1, max(1f, span - 2), max(1f, high - 2), color, 4f)
                val fg = if (Color.luminance(color) > .18f) Color.BLACK else Color.WHITE
                val size = min(font, (span - 4) / 2).coerceAtLeast(5f)
                val lines = ((high - 3) / (size + 1)).toInt().coerceAtLeast(1)
                if (high < 5f || span < 5f) return@forEach
                val detail = lesson.room?.takeIf { lines >= 3 }?.let { " @$it" }.orEmpty()
                var rest = lesson.name + detail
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
