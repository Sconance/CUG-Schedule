package com.sconance.cugschedule.data

import com.sconance.cugschedule.importer.*

private val scheduleFields = listOf("kssj", "cdxqmc", "cdmc", "cdjc", "zwh")

private fun Exam.timeKey(): Any = timed()?.let { Triple(it.date, it.start, it.end) } ?: time

internal fun List<Exam>.distinctSessions() = distinctBy { exam ->
    listOf(exam.term, exam.fields["kch"].orEmpty().ifBlank { exam.name },
        exam.fields["jxbmc"], exam.fields["ksmc"], exam.fields["cxbj"],
        exam.timeKey(), exam.fields["cdxqmc"], exam.fields["cdmc"], exam.fields["cdjc"], exam.fields["zwh"])
}

internal data class ExamUpdate(val before: Exam, val after: Exam, val locked: Boolean) {
    val changes get() = scheduleFields.filter { !before.sameField(after, it) }
}

internal data class ExamSync(
    val additions: List<Exam>, val updates: List<ExamUpdate>, val duplicates: Int,
    val ambiguous: List<Exam>
) {
    fun merge(table: ExamTable, selected: Set<Exam>): List<Exam> {
        val changes = updates.filter { !it.locked && it.before in selected }.associate { it.before to it.after }
        return (table.rows.map { changes[it] ?: it } + additions).distinct().sortedBy { it.time.ifBlank { "待定" } }
    }
}

private fun Exam.matches(other: Exam): Boolean {
    if (term != other.term) return false
    fun value(key: String) = fields[key].orEmpty().trim()
    fun known(key: String) = value(key).isNotEmpty() && !other.fields[key].isNullOrBlank()
    for (key in listOf("kch", "jxbmc", "ksmc", "cxbj")) {
        if (known(key) && !value(key).equals(other.fields[key]?.trim(), ignoreCase = true)) return false
    }
    return known("kch") || name == other.name
}

private fun Exam.sameField(other: Exam, key: String) =
    fields[key] == other.fields[key] || (key == "kssj" && timeKey() == other.timeKey())

private fun Exam.sameArrangement(other: Exam) = scheduleFields.all { sameField(other, it) }

internal fun ExamTable.compareExams(incoming: List<Exam>): ExamSync {
    require(rows.isEmpty() || incoming.all { it.term == rows.first().term })
    val additions = mutableListOf<Exam>()
    val updates = mutableListOf<ExamUpdate>()
    val ambiguous = mutableListOf<Exam>()
    val sessions = incoming.distinctSessions()
    var duplicates = incoming.size - sessions.size
    val available = rows.toMutableSet()
    val pending = mutableListOf<Exam>()
    // Reserve unchanged sessions before matching a second sitting of the same course.
    for (exam in sessions) {
        val same = available.firstOrNull { it.matches(exam) && it.sameArrangement(exam) }
        if (same != null) {
            available.remove(same)
            duplicates++
        } else pending.add(exam)
    }
    val candidates = pending.associateWith { exam ->
        val options = available.filter { it.matches(exam) || manual[it]?.matches(exam) == true }
        options.filter { it.sameField(exam, "kssj") }.ifEmpty { options }
    }
    val counts = candidates.values.flatten().groupingBy { it }.eachCount()
    for ((exam, matches) in candidates) {
        val old = matches.singleOrNull()
        when {
            matches.isEmpty() -> additions.add(exam)
            old == null || counts[old] != 1 -> ambiguous.add(exam)
            old.sameArrangement(exam) -> duplicates++
            else -> {
                val changed = exam.fields.filterKeys { it in scheduleFields && !old.sameField(exam, it) }
                updates.add(ExamUpdate(old, Exam(old.fields + changed), old in manual))
            }
        }
    }
    return ExamSync(additions, updates, duplicates, ambiguous)
}
