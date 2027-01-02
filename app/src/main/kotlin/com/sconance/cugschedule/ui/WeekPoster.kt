package com.sconance.cugschedule.ui

import android.graphics.*
import androidx.core.graphics.createBitmap
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.sconance.cugschedule.contract.WeekSchedule
import com.sconance.cugschedule.export.ShareEvent
import java.io.OutputStream
import java.time.LocalTime
import java.util.Locale

private fun LocalTime.minuteOfDay() = hour * 60 + minute

internal fun writePoster(out: OutputStream, name: String, week: WeekSchedule,
                         events: List<ShareEvent>, options: DisplayOptions, scale: Int = 1) {
    val resolved = options.resolved(week.courses)
    val first = minOf(8, events.minOfOrNull { it.start.hour } ?: 8)
    val last = maxOf(18, events.maxOfOrNull { (it.end.minuteOfDay() + 59) / 60 } ?: 18)
    val step = minOf(248f, 4100f / (last - first))
    val top = 386f
    val height = (top + (last - first) * step + 138).toInt()
    val bitmap = createBitmap(2160/scale, (height+scale-1)/scale)
    try {
        val canvas = Canvas(bitmap).apply { scale(1f/scale,1f/scale) }
        canvas.drawColor(0xfff2f5fb.toInt())
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        val navy = 0xff192c4b.toInt()
        val grey = 0xff556983.toInt()
        val accent = 0xff3157bc.toInt()
        fun style(size: Float, ink: Int, bold: Boolean) {
            paint.color = ink
            paint.textSize = size
            paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        fun text(value: String, x: Float, y: Float, size: Float, ink: Int, bold: Boolean = false, width: Int = 2000) {
            style(size, ink, bold)
            canvas.drawText(TextUtils.ellipsize(value, paint, width.toFloat(), TextUtils.TruncateAt.END).toString(),
                x, y, paint)
        }
        fun box(x: Float, y: Float, w: Float, h: Float, color: Int, r: Float = 16f) {
            paint.color = color
            canvas.drawRoundRect(x, y, x+w, y+h, r, r, paint)
        }
        val monday = week.monday
        val exams = events.count { it.lesson == null }
        box(56f, 52f, 12f, 131f, accent, 6f)
        text(name, 98f, 114f, 70f, navy, true, 1460)
        text("$monday   —   ${monday.plusDays(6)}", 99f, 178f, 36f, grey)
        text(if (week.week < 1) "第0周 · 未开学" else "第 ${week.week} 周", 1690f, 112f, 60f, accent, true, 420)
        text("${events.size - exams} 次课  ·  $exams 场考试", 1690f, 178f, 32f, grey, width = 435)
        val col = 279f
        fun y(time: LocalTime) = top + (time.minuteOfDay() - first * 60) * step / 60
        for (i in 0..6) {
            val day = monday.plusDays(i.toLong())
            val x = 158f + i * col
            box(x, 235f, col-8, height-321f, Color.WHITE, 22f)
            text("周${"一二三四五六日"[i]}", x+19, 310f, 40f, if (i >= 5) accent else navy, true)
            text("${day.monthValue}/${day.dayOfMonth}", x+130, 310f, 32f, grey)
        }
        for (hour in first..last) {
            val line = top + (hour-first)*step
            text(String.format(Locale.ROOT, "%02d:00", hour), 29f, line+10, 33f, grey)
            box(158f, line, col*7-8, 2f, 0xffdce3ef.toInt(), 0f)
        }
        for (day in 0..6) {
            val items = events.filter { it.date == monday.plusDays(day.toLong()) }.sortedBy { it.start }
            var index = 0
            while (index < items.size) {
                val cluster = mutableListOf<Pair<ShareEvent,Int>>()
                val ends = mutableListOf<Float>()
                do {
                    val event = items[index++]
                    val lane = ends.indexOfFirst { it <= y(event.start) }.let { if (it < 0) ends.size else it }
                    val bottom = maxOf(y(event.end), y(event.start) + 100f)
                    if (lane == ends.size) ends.add(bottom) else ends[lane] = bottom
                    cluster.add(event to lane)
                } while (index < items.size && y(items[index].start) < ends.max())
                val width = (col - 14) / ends.size
                for ((event, lane) in cluster) {
                    val x = 161f + day * col + width * lane
                    val start = y(event.start) + 3
                    val h = maxOf(y(event.end) - start - 3, 94f)
                    val w = width - 4
                    val lesson = event.lesson
                    val color = if (lesson == null) androidx.compose.ui.graphics.Color(0xffc33819)
                        else resolved.color(lesson.courseId, lesson.name)
                    val ink = if (color.luminance() > .18f) Color.BLACK else Color.WHITE
                    box(x, start, w, h, color.toArgb())
                    canvas.save()
                    canvas.clipRect(x, start, x+w, start+h)
                    val narrow = ends.size > 1
                    val inset = if (narrow) 6f else 13f
                    val usable = (w - 2*inset).toInt().coerceAtLeast(1)
                    val small = if (narrow) 20f else if (h < 210) 23f else 27f
                    val lineHeight = small + 7f
                    val details = listOf(event.room, event.teacher, event.campus).filter { it.isNotBlank() }
                    val time = "${event.start}–${event.end}"
                    text(time, x+inset, start+lineHeight, minOf(small, usable / 6.3f), ink, true, usable)
                    val footer = minOf(details.size, ((h - 88f) / lineHeight).toInt().coerceAtLeast(0))
                    val available = h-lineHeight*(footer+1)-9
                    val title = (if (lesson == null) "考试 · " else "") + event.name
                    var size = if (narrow) 24f else 36f
                    fun layout(): StaticLayout {
                        style(size, ink, true)
                        return StaticLayout.Builder.obtain(title, 0, title.length, paint, usable)
                            .setIncludePad(false).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                            .setMaxLines((available / (size*1.25f)).toInt().coerceAtLeast(1))
                            .setEllipsize(TextUtils.TruncateAt.END).build()
                    }
                    var label = layout()
                    while (size > 21 && (label.height > available || label.getEllipsisCount(label.lineCount-1) > 0)) {
                        size -= 2
                        label = layout()
                    }
                    canvas.save()
                    canvas.translate(x+inset, start+lineHeight+4)
                    label.draw(canvas)
                    canvas.restore()
                    details.take(footer).forEachIndexed { n, detail ->
                        text(detail, x+inset, start+h-10-(footer-1-n)*lineHeight, small, ink, width = usable)
                    }
                    canvas.restore()
                }
            }
        }
        text("CUG Schedule     /     武汉时间", 60f, height-30f, 29f, grey, true)
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
    } finally { bitmap.recycle() }
}
