package com.sconance.cugschedule.export

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.expand
import com.sconance.cugschedule.importer.Exam
import com.sconance.cugschedule.importer.timed
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

internal data class ShareEvent(
    val key: String, val name: String, val date: LocalDate, val start: LocalTime, val end: LocalTime,
    val room: String, val campus: String, val teacher: String = "", val lesson: Lesson? = null
)

internal fun WeekSchedule.exportEvents(exams: List<Exam>, wholeTerm: Boolean,
                                       teachers: Boolean, rooms: Boolean): List<ShareEvent> {
    val source = if (wholeTerm) (1..term.weekCount).flatMap { courses.expand(term, it) } else lessons
    val events = source.map { lesson ->
        val clock = requireNotNull(lesson.slot().time(campus))
        val site = if ((lesson.campus ?: campus) == Campus.FUTURE_CITY) "未来城" else "南望山"
        ShareEvent("lesson:${lesson.occurrenceId}", lesson.name, lesson.date, clock.start, clock.end,
            if (rooms) lesson.room.orEmpty() else "", site,
            if (teachers) lesson.teacher.orEmpty() else "", lesson)
    }
    val tests = exams.distinct().mapNotNull { exam ->
        val t = exam.timed() ?: return@mapNotNull null
        val number = term.weekOn(t.date) ?: return@mapNotNull null
        if (!wholeTerm && number != week) return@mapNotNull null
        val fields = exam.fields
        ShareEvent("exam:${exam.name}:${exam.time}:${fields["kch"]}:${fields["jxbmc"]}",
            exam.name, t.date, t.start, t.end, if (rooms) fields["cdmc"].orEmpty() else "",
            fields["cdxqmc"].orEmpty().removeSuffix("校区"))
    }
    return (events + tests).sortedWith(compareBy({ it.date }, { it.start }, { it.name }))
}

private val utc = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)
private val wuhan = ZoneId.of("Asia/Shanghai")
private fun String.escapeText() = replace("\\", "\\\\").replace("\r\n", "\n").replace('\r', '\n')
    .replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")

// RFC 5545 folds at 75 UTF-8 octets, including the continuation space.
private fun StringBuilder.line(value: String) {
    var length = 0
    var index = 0
    while (index < value.length) {
        val cp = value.codePointAt(index)
        val size = when { cp < 128 -> 1; cp < 2048 -> 2; cp < 65536 -> 3; else -> 4 }
        if (length + size > 75) { append("\r\n "); length = 1 }
        appendCodePoint(cp)
        length += size
        index += Character.charCount(cp)
    }
    append("\r\n")
}

internal fun calendarText(table: String, name: String, events: List<ShareEvent>, now: Instant = Instant.now()) = buildString {
    line("BEGIN:VCALENDAR")
    line("VERSION:2.0")
    line("PRODID:-//CUG Schedule//Android//ZH")
    line("CALSCALE:GREGORIAN")
    line("X-WR-CALNAME:${name.escapeText()}")
    for (e in events) {
        val uid = UUID.nameUUIDFromBytes("$table:${e.key}".toByteArray())
        line("BEGIN:VEVENT")
        line("UID:$uid@cug-schedule.local")
        line("DTSTAMP:${utc.format(now)}")
        line("DTSTART:${utc.format(e.date.atTime(e.start).atZone(wuhan))}")
        line("DTEND:${utc.format(e.date.atTime(e.end).atZone(wuhan))}")
        line("SUMMARY:" + (if (e.lesson == null) "【考试】" else "") + e.name.escapeText())
        if (e.lesson == null) line("X-CUG-KIND:EXAM")
        if (e.lesson?.fixed != null) line("X-CUG-FIXED:1")
        e.lesson?.campus?.let { line("X-CUG-CAMPUS:${it.name}") }
        if (e.room.isNotBlank()) line("LOCATION:${e.room.escapeText()}")
        val description = listOfNotNull(e.campus.takeIf { it.isNotBlank() }?.let { "校区：$it" },
            e.teacher.takeIf { it.isNotBlank() }?.let { "教师：$it" }).joinToString("\n")
        if (description.isNotBlank()) line("DESCRIPTION:${description.escapeText()}")
        line("END:VEVENT")
    }
    line("END:VCALENDAR")
}
