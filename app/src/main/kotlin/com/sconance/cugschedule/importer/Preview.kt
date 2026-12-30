package com.sconance.cugschedule.importer

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.lessons

internal const val MAX_ROWS = 5000
internal const val MAX_BYTES = 2 * 1024 * 1024

internal fun buildPreview(
    table: Timetable, isNew: Boolean, parsed: ParsedSchedule, baseline: List<Course>, school: Boolean = false
): ImportPreview {
    if (parsed.lessons.size > MAX_ROWS) throw ImportError("课程次数过多，请按学期拆分")
    val term = table.term
    val warnings = parsed.warnings.toMutableList()
    val valid = parsed.lessons.mapNotNull {
        val s = it.slot
        if (it.name.isBlank() || term.weekOn(s.date) == null ||
            s.time(table.campus) == null) {
            warnings.add("${it.name} ${s.date} 课程名、日期或节次无效")
            null
        } else ImportedLesson(it.name.trim(), it.teacher?.trim()?.ifBlank { null },
            s.copy(room = s.room?.trim()?.ifBlank { null }), it.info.normalized())
    }
    fun Lesson.row() = ImportedLesson(name, teacher, slot())
    val sync = if (school) compareSchool(table, baseline, valid, warnings,
        parsed.complete && valid.size == parsed.lessons.size && valid.isNotEmpty()) else SchoolDiff()
    val seen = mutableMapOf<ImportedLesson, MutableList<CourseInfo>>()
    fun ImportedLesson.identity() = copy(info = CourseInfo(), slot =
        if (slot.fixed == null) slot else slot.copy(firstPeriod = 1, lastPeriod = 1))
    fun mark(row: ImportedLesson) {
        seen.getOrPut(row.identity()) { mutableListOf() }.add(row.info)
    }
    val occupied = mutableMapOf<java.time.LocalDate, MutableList<Pair<ImportedLesson, Boolean>>>()
    fun add(row: ImportedLesson, existing: Boolean) {
        occupied.getOrPut(row.slot.date) { mutableListOf() }.add(row to existing)
        mark(row)
    }
    for (week in valid.mapNotNull { term.weekOn(it.slot.date) }.distinct()) {
        for (course in baseline) {
            // A re-import must not resurrect the original occurrence of a cancelled or moved class.
            course.regularLessons(term, week).forEach { mark(it.row().copy(info = course.details.info)) }
            course.lessons(term, week).forEach { add(it.row().copy(info = course.details.info), true) }
        }
    }
    val duplicates = mutableListOf<ImportedLesson>()
    val conflicts = mutableListOf<ImportConflict>()
    val incoming = mutableListOf<ImportedLesson>()
    for (row in valid.sortedWith(compareBy({ it.slot.date }, { it.slot.time(table.campus)?.start }))) {
        if (row in sync.handled) continue
        if (seen[row.identity()].orEmpty().any { !school || it.compatible(row.info) }) {
            duplicates.add(row)
            continue
        }
        val slot = row.slot
        for ((other, existing) in occupied[slot.date].orEmpty()) {
            if (slot.overlaps(other.slot, table.campus)) {
                if (conflicts.size >= MAX_ROWS) throw ImportError("冲突过多，请检查课表或拆分文件")
                conflicts.add(ImportConflict(row, other, existing))
            }
        }
        incoming.add(row)
        add(row, false)
    }
    return ImportPreview(table, isNew, incoming, duplicates, conflicts, warnings, baseline, school,
        sync.revisions, sync.missing, sync.linkable)
}
