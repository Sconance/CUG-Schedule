package com.sconance.cugschedule

import android.graphics.*
import androidx.core.graphics.createBitmap
import android.text.TextPaint
import android.text.TextUtils
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.ui.DisplayOptions
import com.sconance.cugschedule.ui.label
import java.time.LocalDateTime
import kotlin.math.*

internal fun WeekSchedule.widgetLessons(kind: WidgetKind, now: LocalDateTime, days: Int = 3,
                                        next: WeekSchedule? = null): List<Lesson> {
    val today = now.toLocalDate()
    val all = if (kind == WidgetKind.AGENDA || kind==WidgetKind.NEXT) lessons + next?.lessons.orEmpty() else lessons
    return all.filter { lesson ->
        when (kind) {
            WidgetKind.TODAY -> lesson.date == today && lesson.slot().time(campus)?.let { it.end > now.toLocalTime() } == true
            WidgetKind.AGENDA -> lesson.date >= today && lesson.date < today.plusDays(days.toLong())
            WidgetKind.CLOCK -> lesson.date == today
            WidgetKind.NEXT -> lesson.slot().time(campus)?.let { lesson.date.atTime(it.end)>now }==true
            WidgetKind.EXAMS -> false
            WidgetKind.WEEK -> true
        }
    }.sortedWith(compareBy({ it.date }, { it.slot().time(campus)?.start }))
}

internal fun drawScheduleWidget(kind: WidgetKind, week: WeekSchedule?, now: LocalDateTime, options: DisplayOptions,
                                style: WidgetStyle, width: Int, height: Int, density: Float,
                                title: String? = null, next: WeekSchedule? = null, page: Int = 0,
                                exam: Entry? = null, hits: MutableList<WidgetHit>? = null,
                                mixed:List<Entry> = emptyList(), report: (Int) -> Unit = {}): Pair<Bitmap, String> {
    val daily = kind == WidgetKind.TODAY || kind == WidgetKind.AGENDA
    val clock = style.times
    val w = (if (width > 0) width else if (kind == WidgetKind.TODAY) 140 else 300).coerceIn(104, 650).toFloat()
    val h = (if (height > 0) height else if (daily || kind == WidgetKind.CLOCK) 130 else 310).coerceIn(if(kind==WidgetKind.NEXT) 44 else 100, 650).toFloat()
    val scale = min(density, sqrt((if(kind==WidgetKind.WEEK) 400000f else 245000f) / (w * h)))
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
        pen.isFakeBoldText = style.weight==2 || bold && style.weight==1
        pen.textSize = size
        val needed = pen.measureText(value)
        if (needed > width) pen.textSize = max(size * .84f, size * width / needed)
        pen.color = color
        if (style.alpha < 60 && color == ink) pen.setShadowLayer(2f, 0f, 1f, Color.BLACK)
        canvas.drawText(TextUtils.ellipsize(value, pen, width, TextUtils.TruncateAt.END).toString(), x, y, pen)
        pen.clearShadowLayer()
    }
    box(0f, 0f, w, h, (style.color and 0xffffff) or ((style.alpha * 255 / 100) shl 24), style.radius.toFloat())
    if(style.mode==1 && style.alpha>0) {
        pen.style=Paint.Style.STROKE
        pen.strokeWidth=1.2f
        pen.color=0x77ffffff
        canvas.drawRoundRect(1f,1f,w-1,h-1,style.radius.toFloat(),style.radius.toFloat(),pen)
        pen.style=Paint.Style.FILL
    }
    if (week == null && kind==WidgetKind.EXAMS) return drawScheduleWidget(kind,WeekSchedule(Term("empty",now.toLocalDate(),1),1,now.toLocalDate(),Campus.NANWANGSHAN,emptyList()),now,options,style,width,height,density,title,next,page,exam,hits,mixed,report)
    if (week == null) {
        text("请选择课表", 12f, h / 2, w - 24, 13f)
        return bitmap to "请在小部件设置选择课表"
    }
    val today = now.toLocalDate()
    val testById=mixed.associateBy { "exam/"+it.id }
    val testRows=testById.map { (id,e)->
        Lesson(id,id,"考 · "+e.name,e.start.toLocalDate(),1,1,e.facts["考场"],null,
            fixed=ClassTime(e.start.toLocalTime(),e.end.toLocalTime()))
    }
    fun withTests(w:WeekSchedule):WeekSchedule = if(testRows.isEmpty()) w else
        w.copy(lessons=w.lessons+testRows.filter { it.date in w.days })
    val current=withTests(week)
    val following=next?.let(::withTests)
    val initial = current.widgetLessons(kind,now,style.days,following).filter { lesson ->
        (kind == WidgetKind.WEEK && today !in week.days) || !style.hide || lesson.slot().time(week.campus)?.let { lesson.date.atTime(it.end)>now }==true
    }
    val tomorrow = style.tomorrow && initial.isEmpty() && kind in listOf(WidgetKind.TODAY,WidgetKind.CLOCK)
    val rows = if(tomorrow) current.widgetLessons(WidgetKind.NEXT,now,2,following).filter { it.date==today.plusDays(1) } else initial
    fun titleOf(l:Lesson)=options.names[l.name] ?: l.name
    fun details(l:Lesson) = listOfNotNull(testById[l.courseId]?.facts?.get("座位号")?.takeIf { style.mixedSeat && it.isNotBlank() }?.let { "座号 "+it },
        (options.rooms[l.room] ?: l.room).takeIf { style.fields and 1!=0 },
        l.teacher.takeIf { style.fields and 4!=0 },
        (testById[l.courseId]?.facts?.get("校区") ?: (l.campus ?: week.campus).label()).takeIf { style.fields and 8!=0 }).joinToString(" · ")
    fun range(l:Lesson) = if(style.fields and 2==0) "" else l.slot().time(week.campus)?.let { "${it.start}–${it.end}" }.orEmpty()
    fun hit(x:Float,y:Float,width:Float,height:Float,l:Lesson) {
        if(hits!=null) (testById[l.courseId] ?: l.entry(week))?.let { hits.add(WidgetHit(x,y,width,height,it)) }
    }
    val date = "${today.monthValue}/${today.dayOfMonth} 周${"一二三四五六日"[today.dayOfWeek.value - 1]}"
    val heading = if (kind == WidgetKind.WEEK) when {
        week.week < 1 -> "未开学 · "+week.monday.monthValue+"/"+week.monday.dayOfMonth
        week.week > week.term.weekCount -> "第"+week.week+"周 · 已结课"
        else -> "第${week.week}周"
    } else if(tomorrow) "明天" else date
    val description = heading + rows.joinToString("；") { "${it.date} ${it.name} ${range(it)} ${details(it)}" }
    fun accent(lesson: Lesson) = if(lesson.courseId in testById) (options.examColor ?: 0xffb93552.toInt()) else if(style.mode==0) ink else options.colors[lesson.courseId] ?: 0xff4274da.toInt()
    val zoom = style.font / 100f
    fun header(pages: Int) {
        report(pages)
        val right = w - if(kind==WidgetKind.WEEK && w>=190) (if(w>=240) 160 else 120) else if (pages > 1) 83 else 40
        if (kind == WidgetKind.WEEK && right <= 150) {
            val sunday = week.monday.plusDays(6)
            val dates = week.monday.monthValue.toString()+"/"+week.monday.dayOfMonth+"–"+sunday.monthValue+"/"+sunday.dayOfMonth
            text(if (week.week < 1) "未开学" else heading, 6f, 13f, right - 8, 10f, bold = true)
            text(dates, 6f, 26f, right - 8, 9f)
        } else if (right > 150) {
            text(title ?: "课程表", 12f, 21f, right - 92, 12f * zoom, bold = true)
            text(heading, right - 75, 21f, 75f, 11f * zoom)
        } else text(if (right < 63 && kind != WidgetKind.WEEK) date.substringBefore(" ") else heading, 10f, 21f, right - 10, 10f)
        box(10f, 31f, w - 20, .65f, (ink and 0xffffff) or 0x30000000, 0f)
    }
    if(kind==WidgetKind.NEXT || kind==WidgetKind.EXAMS) {
        report(1)
        val lesson=rows.firstOrNull()
        val item=if(kind==WidgetKind.EXAMS) exam else lesson?.entry(week)
        if(item==null) {
            val empty=if(kind==WidgetKind.EXAMS) "暂无关联考试" else "近期无课"
            text(empty,10f,h*.6f,w-48,12f)
            return bitmap to empty
        }
        val label=when {
            kind==WidgetKind.EXAMS -> "距考试 "+left(now,item.start)
            item.start<=now -> "正在上课"
            item.start.toLocalDate()==today -> "下一节"
            item.start.toLocalDate()==today.plusDays(1) -> "明天"
            else -> item.start.toLocalDate().toString().drop(5)
        }
        val detail=if(lesson!=null) listOf(range(lesson),details(lesson)).filter { it.isNotBlank() }.joinToString("  ")
            else render("[日期] [开始时间]"+(if(style.room) " · [考场]" else "")+(if(style.seat) " · [座位号]" else ""),item.fields(now))
        val size=min(zoom,h/55f)
        val accent=if(style.mode==0) ink else lesson?.let { accent(it) } ?: if(style.ink==Color.WHITE) 0xffffbbbb.toInt() else 0xffac3550.toInt()
        box(6f,h*.2f,3f,h*.6f,accent,1.5f)
        text(label,14f,h*.24f,w-55,11f*size,bold=true)
        text(options.names[item.name] ?: item.name,14f,h*.57f,w-if(h<73) 54 else 22,min(18f*size,h*.28f),bold=true)
        text(detail,14f,h*.87f,w-20,11f*size)
        hits?.add(WidgetHit(0f,0f,w,h,item))
        return bitmap to "$label  ${item.name}  $detail"
    }
    if (kind != WidgetKind.WEEK) {
        val agenda = kind == WidgetKind.AGENDA
        val bar = kind == WidgetKind.CLOCK
        val top = if (agenda) 54f else 35f
        val capacity = ((h - top - 4) / ((if (bar) 30f else 44f) * zoom)).toInt().coerceAtLeast(1)
        val columns = if (agenda) min(style.days, (w / (86 * zoom)).toInt().coerceAtLeast(1)) else 1
        val dates = List(if (agenda) style.days else 1) { today.plusDays(if(tomorrow) 1 else it.toLong()) }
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
                if(lesson.slot().time(week.campus)==null) return@row
                val y = top + i * step
                val color = accent(lesson)
                hit(x,y,widthPerDay,step,lesson)
                val range = range(lesson)
                val room = details(lesson)
                if(style.mode==0 && i>0) box(x+3,y,widthPerDay-6,.6f,(ink and 0xffffff) or 0x30000000,0f)
                if(style.mode==2 && !bar) box(x+1,y+1,widthPerDay-2,step-2,(color and 0xffffff) or 0x1a000000,6f)
                if (bar && style.mode!=0) {
                    box(x, y + 1, widthPerDay, step - 3, color, 7f)
                    val fg = if (Color.luminance(color) > .18f) Color.BLACK else Color.WHITE
                    val mid = y + step / 2 + 3
                    val split = if(range.isEmpty()) 6f else min(widthPerDay * .43f, 84f * zoom)
                    text(range, x + 6, mid, split - 8, min(11f * zoom, (split - 8) / 6.5f), fg)
                    val tail = if (room.isBlank()) 0f else widthPerDay * .3f
                    text(titleOf(lesson), x + split, mid, widthPerDay - split - tail - 5, 12f * zoom, fg, true)
                    text(room, x + widthPerDay - tail, mid, tail - 5, 10f * zoom, fg)
                } else {
                    val size = min(zoom, step / 43)
                    box(x + 4, y + 3, 3f, step - 6, color, 1.5f)
                    val usable=widthPerDay-15
                    pen.textSize=12f*size
                    val cut=pen.breakText(titleOf(lesson),true,usable-1,null)
                    val wrap=cut in 1 until titleOf(lesson).length && (step>=56f*size || range.isBlank() || room.isBlank())
                    val detail=if(wrap && room.isNotBlank() && range.isNotBlank()) listOf(room,range) else listOf(room,range).filter { it.isNotBlank() }
                    val count=1+detail.size+if(wrap) 1 else 0
                    val rowHeight=(step-5)/count
                    val fs=min(12*size,rowHeight*.86f)
                    text(if(wrap) titleOf(lesson).take(cut) else titleOf(lesson),x+12,y+rowHeight*.85f+2,usable,fs,bold=true)
                    if(wrap) text(titleOf(lesson).drop(cut),x+12,y+rowHeight*1.85f+2,usable,fs,bold=true)
                    detail.forEachIndexed { j,v->
                        text(v,x+12,y+2+rowHeight*(j+if(wrap) 2.85f else 1.85f),usable,min(10*size,rowHeight*.82f))
                    }
                }
            }
        }
    } else {
        header(1)
        val grid = com.sconance.cugschedule.ui.ExamGrid(current, emptyList(), current.days.keys.toList())
        val compact = w < 230f
        val left = if (compact) (if (clock) 27f else 14f) else if (clock) 35f else 19f
        val col = (w - left - if (compact) 3 else 7) / 7
        val periods = week.gridPeriods(if (today in week.days) today else week.monday)
        val step = (h - 53) / grid.height
        val font = minOf(11f * zoom, col * (if (compact) .7f else .43f), step * .8f)
        periods.forEachIndexed { i, p ->
            val y = 46 + step * (grid.top(i) + .5f)
            text(if (clock) p.start.toString() else p.number.toString(), if (compact) 1f else 6f, y + 3, left - (if (compact) 1 else 6), min(font, if (compact && clock) 8f else 9f))
        }
        repeat(7) { day ->
            val x = left + day * col
            val date = week.monday.plusDays(day.toLong())
            if (date == today) box(x, 29f, col, h - 36, 0x333780ff, 6f)
            val label = "一二三四五六日"[day].toString() + if (col >= 26) date.dayOfMonth else ""
            val size = minOf(font, if (label.length == 1) col * .8f else col / 2.5f, 10f)
            text(label, x + (col - size * (1f + .55f * (label.length - 1))) / 2, 42f, col, size, bold = date == today)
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
                val usable = span - 4
                val size = min(font, if (usable < 15f) usable else usable / 2).coerceAtLeast(5f)
                val lines = ((high - 3) / (size + 1)).toInt().coerceAtLeast(1)
                if (high < 5f || span < 5f) return@forEach
                hit(start,y,span,high,lesson)
                if (usable < size || high < size + 3) return@forEach
                val detail = if(lines<3) "" else " "+details(lesson)+" "+range(lesson)
                var rest = titleOf(lesson) + detail
                for (line in 0 until lines) {
                    if (rest.isEmpty()) break
                    pen.textSize = size
                    pen.isFakeBoldText = style.weight==2
                    val n = if (line == lines - 1 && usable >= 2 * size) rest.length else pen.breakText(rest, true, usable, null).coerceAtLeast(1)
                    text(rest.take(n), start + 2, y + 2 + (line + 1) * (size + 1), span - 4, size, fg)
                    rest = rest.drop(n).trimStart()
                }
            }
        }
    }
    return bitmap to description
}
