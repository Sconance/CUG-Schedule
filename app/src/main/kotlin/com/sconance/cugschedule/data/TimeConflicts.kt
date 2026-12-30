package com.sconance.cugschedule.data

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.importer.Exam
import com.sconance.cugschedule.importer.timed
import java.time.LocalDate
import java.time.LocalTime

internal data class EventTime(
    val title: String, val date: LocalDate, val start: LocalTime, val end: LocalTime, val place: String
) {
    fun overlaps(other: EventTime) = date == other.date && start < other.end && other.start < end
}

internal data class TimeConflict(val table: String, val proposed: EventTime, val existing: EventTime)

private fun Exam.event(): EventTime? = timed()?.let {
    EventTime("考试 · $name", it.date, it.start, it.end,
        listOfNotNull(fields["cdxqmc"], fields["cdmc"]).joinToString(" ").trim())
}

private fun Lesson.event(table: Timetable): EventTime {
    val actual = campus ?: table.campus
    val time = requireNotNull(slot().time(actual))
    val label = if (actual == Campus.FUTURE_CITY) "未来城" else "南望山"
    return EventTime("课程 · $name", date, time.start, time.end, "$label ${room.orEmpty()}".trim())
}

private fun List<ExamTable>.linked(id: String) = filter { id in it.targets }.flatMap { it.rows }.distinct()

// Apply the edit to an isolated copy so moves, cancellations and extra lessons use the same rules as saving.
internal fun courseConflicts(table: Timetable, courses: List<Course>, exams: List<ExamTable>,
                             edit: CourseEdit): List<TimeConflict> {
    if (edit is CourseEdit.Delete || edit is CourseEdit.Cancel) return emptyList()
    val term = table.term
    val next = courses.toMutableList()
    val saved = next.edit(edit, term, table.campus, allowOverlap = true) as? CourseResult.Saved
        ?: return emptyList() // Normal save reports validation failures.
    val changed = next.single { it.id == saved.id }
    val old = courses.find { it.id == saved.id }
    val dates = changed.details.meetings.flatMap { it.weeks }.toMutableSet()
    changed.changes.mapNotNullTo(dates) { it.target?.date?.let(term::weekOn) }
    val examDays = exams.linked(table.id).mapNotNull { it.event() }.groupBy { it.date }
    val result = mutableListOf<TimeConflict>()
    for (week in dates.sorted()) {
        val proposed = changed.lessons(term, week)
        val before = if (edit is CourseEdit.Adjust) old?.lessons(term, week).orEmpty().toSet() else emptySet()
        val added = proposed.filterNot { it in before }
        if (added.isEmpty()) continue
        val other = next.filterNot { it.id == saved.id }.flatMap { it.lessons(term, week) } +
            proposed.filter { it in before }
        val occupied = other.map { it.event(table) }.toMutableList()
        for (lesson in added) {
            val event = lesson.event(table)
            for (existing in occupied + examDays[event.date].orEmpty()) {
                if (event.overlaps(existing)) result.add(TimeConflict(table.name, event, existing))
            }
            occupied.add(event)
        }
    }
    return result.sortedBy { it.proposed.date }
}

internal suspend fun examConflicts(
    changed: ExamTable, original: Exam?, replacement: Exam, entries: List<ExamTable>,
    tables: List<Timetable>, load: suspend (String, Int) -> WeekSchedule
): List<TimeConflict> {
    val event = replacement.event() ?: return emptyList()
    val result = mutableListOf<TimeConflict>()
    val siblings = entries.find { it.id == changed.id }?.rows.orEmpty().filterNot { it == original }
    for (other in siblings.mapNotNull { it.event() }) {
        if (event.overlaps(other)) result.add(TimeConflict(changed.name, event, other))
    }
    for (table in tables.filter { it.id in changed.targets }) {
        val linked = entries.filterNot { it.id == changed.id }.linked(table.id)
        val week = table.term.weekOn(event.date)
        val lessons = if (week != null) load(table.term.id, week).lessons else emptyList()
        for (other in linked.mapNotNull { it.event() } + lessons.map { it.event(table) }) {
            if (event.overlaps(other)) result.add(TimeConflict(table.name, event, other))
        }
    }
    return result
}

internal suspend fun batchExamConflicts(
    changed: ExamTable, entries: List<ExamTable>, tables: List<Timetable>,
    load: suspend (String, Int) -> WeekSchedule
): List<TimeConflict> {
    val previous = entries.find { it.id == changed.id }
    val retained = previous?.rows.orEmpty().toHashSet()
    val fresh = changed.rows.filterNot { it in retained }.mapNotNull { it.event() }
    val result = mutableListOf<TimeConflict>()
    val days = changed.rows.filter { it in retained }.mapNotNull { it.event() }
        .groupByTo(mutableMapOf()) { it.date }
    for (event in fresh) {
        val others = days.getOrPut(event.date) { mutableListOf() }
        for (other in others) if (event.overlaps(other)) result += TimeConflict(changed.name, event, other)
        others.add(event)
    }
    for (table in tables.filter { it.id in changed.targets }) {
        val candidates = if (table.id in previous?.targets.orEmpty()) fresh else days.values.flatten()
        val linked = entries.filterNot { it.id == changed.id }.linked(table.id).mapNotNull { it.event() }.groupBy { it.date }
        for ((week, events) in candidates.groupBy { table.term.weekOn(it.date) }) {
            val lessons = week?.let { load(table.term.id, it).lessons }.orEmpty().groupBy { it.date }
            for (event in events) {
                val occupied = lessons[event.date].orEmpty().map { it.event(table) } + linked[event.date].orEmpty()
                for (other in occupied) if (event.overlaps(other)) result += TimeConflict(table.name, event, other)
            }
        }
    }
    return result.distinct().sortedBy { it.proposed.date }
}

internal fun importExamConflicts(plan: ImportPreview, include: Boolean, choice: SyncChoice,
                                 entries: List<ExamTable>): List<TimeConflict> {
    val table = plan.table
    val days = entries.linked(table.id).mapNotNull { it.event() }.groupBy { it.date }
    if (days.isEmpty()) return emptyList()
    val result = mutableListOf<TimeConflict>()
    fun check(event: EventTime) {
        for (other in days[event.date].orEmpty()) {
            if (event.overlaps(other)) result += TimeConflict(table.name, event, other)
        }
    }
    for (row in plan.selected(include)) {
        if (row.slot.date !in days) continue
        val slot = row.slot
        check(Lesson("", "", row.name, slot.date, slot.firstPeriod, slot.lastPeriod, slot.room,
            row.teacher, slot.campus, slot.fixed).event(table))
    }
    val weeks = days.keys.mapNotNull(table.term::weekOn).distinct()
    for (revision in plan.revisions.filter { it.before.id in choice.updates }) {
        val updated = revision.before.copy(details = revision.after)
        for (week in weeks) updated.lessons(table.term, week).forEach { check(it.event(table)) }
    }
    return result.distinct().sortedBy { it.proposed.date }
}
