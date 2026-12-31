package com.sconance.cugschedule

import android.content.Context
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.importer.timed
import com.sconance.cugschedule.ui.label
import java.time.*
import java.util.UUID

internal const val CLASS = "class"
internal const val EXAM = "exam"
internal const val TIMER = "timer"
internal const val DIGEST = "digest"
internal val channels = linkedMapOf(CLASS to "课前提醒", EXAM to "考试提醒", TIMER to "下一场考试倒计时", DIGEST to "明日概览")
internal val defaults = mapOf(
    "class.body" to "[开始时间]–[结束时间] · [教室]\n[校区]", "class.title" to "[课程名称]",
    "exam.title" to "[课程名称]", "exam.body" to "[日期] · [开始时间]–[结束时间]\n[校区] · [考场] · [座位号]",
    "class.offset" to "10", "exam.offset" to "1440,120,30", "at" to "21:00")
internal val phrases = listOf("还有三天，稳住节奏", "最后一天，查漏补缺", "倒计时六小时，准备出发", "最后一小时，带好证件")
internal val thresholds = listOf(4320L,1440L,360L,60L)
internal fun Context.noticePrefs() = getSharedPreferences("reminders", 0)
internal data class Rules(val values: Map<String, String>) {
    operator fun get(k: String) = values[k] ?: defaults[k].orEmpty()
    fun on(k: String) = this[k] == "1"
    fun offsets(k: String) = this[k].split(",").mapNotNull { it.toLongOrNull() }.filter { it in 0..10080 }.distinct()
    val enabled get() = channels.keys.any(::on)
    fun paused(day:LocalDate) = this["pauseStart"].isNotEmpty() &&
        day.toString() in this["pauseStart"]..this["pauseEnd"]
    fun scope(k: String, id: String) = this[k].ifBlank { id }.split(",").toSet()
}
internal fun Context.rules() = Rules(noticePrefs().all.mapValues { it.value.toString() })
internal fun overrideKey(table: String, course: String) = "course.$table.$course"
internal data class Entry(val kind: String, val name: String, val start: LocalDateTime, val end: LocalDateTime,
                          val facts: Map<String,String>, val override: String = "", val periods: Int = 0, val source:String="", val course:String="", val semester:String="") {
    val legacyId = UUID.nameUUIDFromBytes(listOf(kind,name.trim(),start,end,facts["课程代码"].orEmpty(),facts["教学班"].orEmpty()).toString().toByteArray()).toString()
    val id = UUID.nameUUIDFromBytes(listOf(kind,name.trim(),start,end,facts["校区"],facts["教师"],facts["考试名称"]).toString().toByteArray()).toString()
    fun fields(now: LocalDateTime) = facts + mapOf("课程名称" to name, "日期" to start.toLocalDate().toString(),
        "开始时间" to start.toLocalTime().toString(), "结束时间" to end.toLocalTime().toString(),
        "距离上课时间" to left(now,start))
}
internal fun left(now: LocalDateTime, target: LocalDateTime): String {
    val m = (Duration.between(now,target).seconds + 59) / 60
    return if (m <= 0) "已开始" else listOfNotNull((m/1440).takeIf { it>0 }?.let { "${it}天" },
        (m/60%24).takeIf { it>0 }?.let { "${it}小时" }, (m%60).takeIf { it>0 }?.let { "${it}分钟" }).joinToString("")
}
private val token = Regex("""\[([^\]]+)]""")
internal fun render(template: String, fields: Map<String,String>) = template.lines().map { line ->
    line.split("·").map { part -> token.replace(part) { fields[it.groupValues[1]].orEmpty() }.trim() }
        .filter { it.isNotBlank() && it.any(Char::isLetterOrDigit) }.joinToString(" · ").trim { it in " –—-·" }
}.filter { it.isNotBlank() }.joinToString("\n")

internal fun Lesson.entry(week: WeekSchedule, info: CourseInfo = week.courses.find { it.id==courseId }?.details?.info ?: CourseInfo()): Entry? {
    val t = slot().time(week.campus) ?: return null
    return Entry(CLASS,name,date.atTime(t.start),date.atTime(t.end), mapOf(
        "教师" to teacher.orEmpty(), "教室" to room.orEmpty(), "校区" to (campus ?: week.campus).label(),
        "节次" to if (fixed==null) "第$firstPeriod–${lastPeriod}节" else "", "课程代码" to info.code,
        "教学班" to info.teachingClass,"备注" to info.notes,"学分" to info.credits,"考核方式" to info.assessment),
        overrideKey(week.term.timetableId,courseId), if (fixed==null) lastPeriod-firstPeriod+1 else
            ((Duration.between(t.start,t.end).toMinutes()+44)/45).toInt(),week.term.timetableId,courseId)
}
internal fun ExamTable.events() = rows.mapNotNull { e ->
    val t = e.timed() ?: return@mapNotNull null
    val f = e.fields
    Entry(EXAM,e.name,t.date.atTime(t.start),t.date.atTime(t.end), mapOf("考场" to f["cdmc"].orEmpty(),
        "座位号" to f["zwh"].orEmpty(), "校区" to f["cdxqmc"].orEmpty().ifBlank { f["xqmc"].orEmpty() },
        "考试名称" to f["ksmc"].orEmpty(), "考试方式" to f["ksfs"].orEmpty(), "备注" to f["ksbz"].orEmpty(),
        "课程代码" to f["kch"].orEmpty(),"教学班" to f["jxbmc"].orEmpty()),source=id,semester=e.term)
}
internal data class Agenda(val items: List<Entry>,val exams: List<ExamTable>,val courses: List<Course>)
internal suspend fun Context.agenda(r: Rules, table: String? = null, window: LocalDate? = null, horizon: Long = 8): Agenda {
    val repo = widgetRepository(this)
    val catalog = repo.catalog()
    val ids = table?.let { setOf(it) } ?: r.scope("tables",catalog.defaultId.orEmpty()) -
        catalog.tables.filter { it.archived }.map { it.id }.toSet()
    val books = ExamBook(this).read(catalog.tables).filterNot { it.archived }
    val exams = books.filter { b -> if (table==null && r["books"].isNotBlank()) b.id in r.scope("books","")
        else b.targets.any { it in ids } }.flatMap { it.events() }
    val courses = mutableListOf<Course>()
    val lessons = catalog.tables.filter { it.id in ids }.flatMap { t ->
        val w = repo.loadWeek(t.term.id,1)
        courses.addAll(w.courses)
        val info = w.courses.associate { it.id to it.details.info }
        val weeks = if(window==null) 1..t.term.weekCount else
            maxOf(1,t.term.displayWeek(window))..minOf(t.term.weekCount,t.term.displayWeek(window.plusDays(horizon)))
        weeks.flatMap { w.courses.expand(t.term,it) }.mapNotNull { l -> l.entry(w,info[l.courseId] ?: CourseInfo()) }
    }
    return Agenda((exams+lessons).sortedBy { it.start },books,courses)
}
internal data class Alert(val event: Entry,val at: LocalDateTime) {
    val key get() = event.id+"@"+at
}
internal fun List<Entry>.alerts(r: Rules): List<Alert> = flatMap { e ->
    val custom = r[e.override]
    if (!r.on(e.kind) || custom=="off") emptyList() else
        r.offsets(if (custom.isBlank()) e.kind+".offset" else e.override).map { Alert(e,e.start.minusMinutes(it)) }
}.distinctBy { it.key }.sortedBy { it.at }

internal fun List<Entry>.countdown(r: Rules, now: LocalDateTime): Entry? {
    if (!r.on(TIMER)) return null
    val exams = filter { it.kind==EXAM && (r["from"].isBlank() || it.start.toLocalDate().toString() >= r["from"]) &&
        (r["until"].isBlank() || it.start.toLocalDate().toString() <= r["until"]) }
    if (exams.any { now>=it.start && now<it.end }) return null
    val next = exams.filter { it.start>now }.minByOrNull { it.start } ?: return null
    val limit=r["limit"].toLongOrNull() ?: 7L
    if (next.start>now.plusDays(limit.coerceIn(1,365))) return null
    if (!r.on("before") && exams.none { it.end<=now && (if(next.semester.isNotBlank() && !next.semester.contains("null")) it.semester==next.semester else it.end>=next.start.minusDays(45)) &&
            (it.source==next.source || r.on("mergeSeries")) }) return null
    return next.takeUnless { r["dismiss"]==it.id || r["dismiss"]==it.legacyId }
}
internal fun List<Entry>.planned(r:Rules, history:Map<String,*>, zone:ZoneId=ZoneId.systemDefault()):List<Alert> {
    val later=filter { r.on(it.kind) && r[it.override]!="off" }.mapNotNull { e ->
        (history["later/"+e.id] as? Long)?.let {
            Alert(e,LocalDateTime.ofInstant(Instant.ofEpochMilli(it),zone))
        }
    }.distinctBy { it.event.id }.associateBy { it.event.id }
    return (alerts(r).filter { a -> later[a.event.id]?.let { a.at>it.at } ?: true } + later.values)
        .filter { !r.paused(it.at.toLocalDate()) && "skip/"+it.event.id !in history && "skip/"+it.event.legacyId !in history && it.key !in history && it.event.legacyId+"@"+it.at !in history && it.at<=it.event.start }
        .sortedBy { it.at }
}
internal fun Alert.timely(now:LocalDateTime) = at<=now && now<event.end &&
    (now<event.start || at==event.start && now<event.start.plusMinutes(1)) &&
    now<at.plusMinutes(10)

internal fun Entry.phrase(now: LocalDateTime,r: Rules): String {
    if (!r.on("fun")) return ""
    val i = thresholds.indexOfLast { now>=start.minusMinutes(it) }
    return if (i<0) "" else r["phrase$i"].ifBlank { phrases[i] }
}
