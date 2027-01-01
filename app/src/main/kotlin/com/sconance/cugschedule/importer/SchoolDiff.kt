package com.sconance.cugschedule.importer

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.lessons

internal class SchoolDiff {
    val handled = mutableSetOf<ImportedLesson>()
    val revisions = mutableListOf<Revision>()
    val missing = mutableListOf<Course>()
    val linkable = mutableListOf<Course>()
}

private fun CourseDraft.sameSchedule(other: CourseDraft) =
    teacher == other.teacher && name == other.name && meetings.toSet() == other.meetings.toSet()

internal fun compareSchool(table: Timetable, baseline: List<Course>, rows: List<ImportedLesson>,
                          warnings: MutableList<String>, complete: Boolean): SchoolDiff {
    val diff = SchoolDiff()
    if (baseline.isEmpty()) return diff
    if (!complete && rows.isNotEmpty()) warnings.add("教务结果不完整，仅添加新课程，暂停更新和删除")
    val groups = rows.distinct().sections()
    val tracked = baseline.filter { it.schoolName != null }
    val legacy = baseline.filter { it.schoolName == null && !it.locallyEdited && it.changes.isEmpty() }
    val term = table.term
    val candidates = groups.map { entries ->
        val info = entries.fold(CourseInfo()) { acc, row -> acc.fillFrom(row.info) }
        val compatible = tracked.filter { (it.originalInfo ?: it.details.info).compatible(info) }
        val strong = compatible.filter {
            val old = it.originalInfo ?: it.details.info
            old.code.isNotBlank() && old.teachingClass.isNotBlank() &&
                info.code.isNotBlank() && info.teachingClass.isNotBlank()
        }
        val matches = strong.ifEmpty { compatible.filter { it.schoolName == entries.first().name } }
        val teacher = matches.filter { it.details.teacher == entries.first().teacher }
        if (matches.size > 1 && teacher.size == 1) teacher else matches
    }
    val uses = candidates.flatten().groupingBy { it.id }.eachCount()
    val occupied = rows.mapNotNull { term.weekOn(it.slot.date) }.distinct().flatMap { w ->
        baseline.flatMap { it.lessons(term, w) }
    }.groupBy { it.date }
    val batch = rows.distinct().groupBy { it.slot.date }
    var budget = MAX_ROWS
    for ((index, entries) in groups.withIndex()) {
        val name = entries.first().name
        val previous = candidates[index]
        val drafts = entries.asDrafts(term, table.campus)
        if (previous.isEmpty()) {
            if (complete) drafts.forEach { draft ->
                legacy.singleOrNull { it.details.sameSchedule(draft) && it.details.info.compatible(draft.info) }
                    ?.let { diff.linkable.add(it) }
            }
            continue
        }
        if (previous.any { uses[it.id] != 1 }) {
            diff.handled.addAll(entries)
            warnings.add(name + " 对应多个教学班或教师，已保留原课")
            continue
        }
        if (drafts.size == previous.size && drafts.all { d -> previous.any { it.details.sameSchedule(d) && d.info.fillFrom(it.details.info) == it.details.info } }) continue
        diff.handled.addAll(entries)
        if (!complete) continue
        val old = previous.singleOrNull()
        val draft = drafts.singleOrNull()
        if (old == null || draft == null) {
            warnings.add("$name 有同名或多教师安排，无法唯一匹配，保留原课")
            continue
        }
        if (old.locallyEdited || old.changes.isNotEmpty()) {
            warnings.add("$name 有本地编辑或调停课记录，保留本地版本")
            continue
        }
        val conflicts = mutableListOf<ImportConflict>()
        for (row in entries) {
            val slot = row.slot
            fun check(other: ImportedLesson, existing: Boolean) {
                if (!slot.overlaps(other.slot, table.campus)) return
                if (--budget < 0) throw ImportError("冲突过多，请检查课表")
                conflicts.add(ImportConflict(row, other, existing))
            }
            occupied[slot.date].orEmpty().filter { it.courseId != old.id }.forEach {
                check(ImportedLesson(it.name, it.teacher, it.slot()), true)
            }
            batch[slot.date].orEmpty().filter { it !in entries }.forEach { check(it, false) }
        }
        diff.revisions.add(Revision(old, draft.copy(info = draft.info.fillFrom(old.details.info)), conflicts.distinctBy { it.incoming to it.other }))
    }
    if (complete) for (old in baseline) {
        val name = old.schoolName ?: continue
        if (old.id in uses) continue
        if (old.locallyEdited || old.changes.isNotEmpty()) warnings.add("$name 有本地修改，已保留")
        else diff.missing.add(old)
    }
    return diff
}
