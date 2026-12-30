package com.sconance.cugschedule.importer

import com.sconance.cugschedule.contract.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val wuhan = ZoneId.of("Asia/Shanghai")
private val dayCodes = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")
private data class Field(val name: String, val value: String, val zone: String?)

private fun Field.dateTime(raw: String = value, fallback: ZoneId = wuhan): ZonedDateTime {
    val zoneId = if (raw.endsWith("Z")) ZoneOffset.UTC else zone?.let { ZoneId.of(it) } ?: fallback
    val text = raw.removeSuffix("Z")
    val pattern = if (text.length == 13) "uuuuMMdd'T'HHmm" else "uuuuMMdd'T'HHmmss"
    return LocalDateTime.parse(text, DateTimeFormatter.ofPattern(pattern)
        .withResolverStyle(java.time.format.ResolverStyle.STRICT)).atZone(zoneId)
}

private fun String.unescape() = Regex("""\\([nN,;\\])""").replace(this) {
    val c = it.groupValues[1]
    if (c.equals("n", true)) "\n" else c
}

class IcsSource(private val text: String) : ScheduleSource {
    override fun parse(table: Timetable): ParsedSchedule {
        if (text.length > MAX_BYTES) throw ImportError("日历文件过大")
        val lines = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
            .replace(Regex("\n[ \t]"), "").lines()
        if (lines.none { it.equals("BEGIN:VCALENDAR", true) } ||
            lines.none { it.equals("END:VCALENDAR", true) }) throw ImportError("不是完整的 ICS 日历")
        val events = mutableListOf<List<Field>>()
        var event: MutableList<Field>? = null
        var nested = 0
        for (line in lines) {
            val head = line.substringBefore(':')
            val key = head.substringBefore(';').uppercase()
            val value = line.substringAfter(':', "")
            when {
                line.equals("BEGIN:VEVENT", true) -> {
                    if (event != null) throw ImportError("事件嵌套异常")
                    event = mutableListOf()
                    nested = 0
                }
                event == null -> continue
                line.equals("END:VEVENT", true) -> {
                    events.add(event)
                    event = null
                }
                key == "BEGIN" -> nested++
                key == "END" -> nested--
                nested == 0 -> event.add(Field(key, value, head.split(';')
                    .find { it.startsWith("TZID=", true) }?.substringAfter('=')?.trim('"')))
            }
        }
        if (event != null || events.isEmpty()) throw ImportError("没有找到完整的日历事件")
        if (events.size > MAX_ROWS) throw ImportError("事件过多")
        val warnings = mutableListOf<String>()
        val rows = mutableListOf<ImportedLesson>()
        val overrides = events.filter { e -> e.any { it.name == "RECURRENCE-ID" } }
            .groupBy { e -> e.find { it.name == "UID" }?.value }
        var budget = 100000
        for ((index, fields) in events.withIndex()) {
            fun field(key: String) = fields.find { it.name == key }
            if (field("X-CUG-KIND")?.value == "EXAM") {
                warnings.add("日历中的考试未写入普通课程")
                continue
            }
            val overrideCampus = Campus.entries.find { it.name == field("X-CUG-CAMPUS")?.value }
            if (field("STATUS")?.value.equals("CANCELLED", true)) continue
            val name = field("SUMMARY")?.value?.unescape()?.trim().orEmpty()
            val label = name.ifEmpty { "事件 ${index + 1}" }
            val checkpoint = rows.size
            try {
                require(name.isNotEmpty() && field("RDATE") == null && field("EXRULE") == null)
                val start = field("DTSTART")!!.dateTime()
                val end = field("DTEND")?.dateTime(fallback = start.zone)
                    ?: start.plus(Duration.parse(field("DURATION")!!.value))
                val duration = Duration.between(start, end)
                require(!duration.isNegative && !duration.isZero && duration < Duration.ofDays(1))
                val excluded = mutableSetOf<Instant>()
                val dates = mutableSetOf<LocalDate>()
                fun exclude(f: Field) {
                    for (raw in f.value.split(',')) {
                        if (raw.length == 8) dates.add(LocalDate.parse(raw, DateTimeFormatter.BASIC_ISO_DATE))
                        else excluded.add(f.dateTime(raw, start.zone).toInstant())
                    }
                }
                fields.filter { it.name == "EXDATE" }.forEach(::exclude)
                if (field("RECURRENCE-ID") == null) field("UID")?.let { uid ->
                    overrides[uid.value].orEmpty().forEach { e -> exclude(e.first { it.name == "RECURRENCE-ID" }) }
                }
                val rule = field("RRULE")?.value?.split(';')?.filter { it.isNotBlank() }
                    ?.associate { it.substringBefore('=').uppercase() to it.substringAfter('=').uppercase() }.orEmpty()
                require(fields.count { it.name == "RRULE" } <= 1)
                require(rule.keys.all { it in setOf("FREQ","INTERVAL","BYDAY","COUNT","UNTIL","WKST") })
                val freq = rule["FREQ"]
                require(rule.isEmpty() || freq == "WEEKLY" || freq == "DAILY")
                val interval = rule["INTERVAL"]?.toLong() ?: 1L
                val count = rule["COUNT"]?.toInt() ?: Int.MAX_VALUE
                val days = rule["BYDAY"]?.split(',')?.map { dayCodes.indexOf(it) + 1 }
                val wkst = dayCodes.indexOf(rule["WKST"] ?: "MO") + 1
                require(interval > 0 && count > 0 && wkst > 0 && days.orEmpty().all { it > 0 })
                val until = rule["UNTIL"]?.let {
                    if (it.length == 8) LocalDate.parse(it, DateTimeFormatter.BASIC_ISO_DATE)
                        .atTime(LocalTime.MAX).atZone(start.zone)
                    else Field("", it, null).dateTime(fallback = start.zone)
                }
                val room = field("LOCATION")?.value?.unescape()
                val teacher = field("X-TEACHER")?.value ?: field("DESCRIPTION")?.value?.unescape()
                    ?.let { Regex("""(?:教师|老师|任课教师)\s*[:：]\s*([^\n;；]+)""").find(it)?.groupValues?.get(1) }
                var cursor = start
                var emitted = 0
                var skipped = 0
                var outside = 0
                val offset = (start.dayOfWeek.value - wkst + 7) % 7
                while (emitted < count && (until == null || !cursor.isAfter(until))) {
                    if (--budget < 0) throw ImportError("重复规则过多，请缩小日历范围")
                    val local = cursor.withZoneSameInstant(wuhan)
                    val date = local.toLocalDate()
                    if (date > table.term.endsOn) { outside++; break }
                    val delta = ChronoUnit.DAYS.between(start.toLocalDate(), cursor.toLocalDate())
                    val match = if (freq == "WEEKLY") {
                        ((delta + offset) / 7) % interval == 0L &&
                            cursor.dayOfWeek.value in (days ?: listOf(start.dayOfWeek.value))
                    } else delta % interval == 0L && (days == null || cursor.dayOfWeek.value in days)
                    if (match) {
                        emitted++
                        if (cursor.toInstant() !in excluded && cursor.toLocalDate() !in dates) {
                            val finish = local.plus(duration)
                            val periods = (overrideCampus ?: table.campus).scheduleOn(date).periods
                            val first = periods.find { it.start == local.toLocalTime() }
                            val last = periods.find { it.end == finish.toLocalTime() }
                            when {
                                date < table.term.startsOn -> outside++
                                finish.toLocalDate() != date || local.second != 0 || finish.second != 0 -> skipped++
                                first == null || last == null || field("X-CUG-FIXED")?.value == "1" -> {
                                    val time = ClassTime(local.toLocalTime(), finish.toLocalTime())
                                    rows.add(ImportedLesson(name, teacher, LessonSlot(date, 1, 1, room, overrideCampus, time)))
                                }
                                else -> rows.add(ImportedLesson(name, teacher, LessonSlot(date, first.number, last.number, room, overrideCampus)))
                            }
                            if (rows.size > MAX_ROWS) throw ImportError("日历课程次数过多")
                        }
                    }
                    if (freq == null) break
                    cursor = cursor.plusDays(1)
                }
                if (skipped > 0) warnings.add("$label 有 $skipped 次跨日或含秒数，已跳过")
                if (outside > 0) warnings.add("$label 超出学期的部分已跳过")
            } catch (e: ImportError) {
                throw e
            } catch (_: Exception) {
                rows.subList(checkpoint, rows.size).clear()
                warnings.add("$label 日期、时区或重复规则不支持，已跳过")
            }
        }
        return ParsedSchedule(rows, warnings)
    }
}
