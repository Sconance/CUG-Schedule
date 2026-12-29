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
    if (!complete) warnings.add("教务结果不完整，仅添加新课程，暂停更新和删除")
    val incoming = rows.distinct().groupBy { it.name }
    val tracked = baseline.filter { it.schoolName != null }.groupBy { it.schoolName }
    val legacy = baseline.filter { it.schoolName == null && !it.locallyEdited && it.changes.isEmpty() }
        .groupBy { it.details.name }
    val term = table.term
    val occupied = rows.mapNotNull { term.weekOn(it.slot.date) }.distinct().flatMap { w ->
        baseline.flatMap { it.lessons(term, w) }
    }.groupBy { it.date }
    val batch = rows.distinct().groupBy { it.slot.date }
    var budget = MAX_ROWS
    for ((name, entries) in incoming) {
        val previous = tracked[name].orEmpty()
        if (previous.isEmpty() && name !in legacy) continue
        val drafts = entries.asDrafts(term, table.campus)
        if (previous.isEmpty()) {
            if (complete) drafts.forEach { draft ->
                legacy[name]?.singleOrNull { it.details.sameSchedule(draft) }?.let { diff.linkable.add(it) }
            }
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
            batch[slot.date].orEmpty().filter { it.name != name }.forEach { check(it, false) }
        }
        diff.revisions.add(Revision(old, draft.copy(info = draft.info.fillFrom(old.details.info)), conflicts.distinctBy { it.incoming to it.other }))
    }
    if (complete) for (old in baseline) {
        val name = old.schoolName ?: continue
        if (name in incoming) continue
        if (old.locallyEdited || old.changes.isNotEmpty()) warnings.add("$name 有本地修改，已保留")
        else diff.missing.add(old)
    }
    return diff
}
