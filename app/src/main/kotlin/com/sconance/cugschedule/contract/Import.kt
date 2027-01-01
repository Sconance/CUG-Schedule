package com.sconance.cugschedule.contract

sealed interface ImportTarget {
    data class Existing(val id: String) : ImportTarget
    data class New(val table: TableEdit.Create) : ImportTarget
}

data class ImportedLesson(val name: String, val teacher: String?, val slot: LessonSlot, val info: CourseInfo = CourseInfo())
data class ParsedSchedule(val lessons: List<ImportedLesson>, val warnings: List<String>, val complete: Boolean = true,
    val pending: List<CourseDraft> = emptyList())

fun interface ScheduleSource {
    fun parse(table: Timetable): ParsedSchedule
}

data class ImportConflict(
    val incoming: ImportedLesson,
    val other: ImportedLesson,
    val otherIsExisting: Boolean
)

data class Revision(val before: Course, val after: CourseDraft, val conflicts: List<ImportConflict>)
data class SyncChoice(
    val updates: Set<String> = emptySet(),
    val removals: Set<String> = emptySet(),
    val links: Set<String> = emptySet()
)

class ImportPreview internal constructor(
    val table: Timetable,
    val isNew: Boolean,
    val lessons: List<ImportedLesson>,
    val duplicates: List<ImportedLesson>,
    val conflicts: List<ImportConflict>,
    val warnings: List<String>,
    internal val baseline: List<Course>,
    val school: Boolean = false,
    val revisions: List<Revision> = emptyList(),
    val missing: List<Course> = emptyList(),
    val linkable: List<Course> = emptyList(),
    val pending: List<CourseDraft> = emptyList()
) {
    val conflicting by lazy {
        conflicts.flatMap { if (it.otherIsExisting) listOf(it.incoming) else listOf(it.incoming, it.other) }.toSet()
    }

    private val safe by lazy { lessons.filterNot { it in conflicting } }
    private val allDrafts by lazy { lessons.asDrafts(table.term, table.campus) + pending }
    private val safeDrafts by lazy { if (conflicting.isEmpty()) allDrafts else safe.asDrafts(table.term, table.campus) + pending }
    fun selected(includeConflicts: Boolean = false) = if (includeConflicts) lessons else safe
    fun courses(includeConflicts: Boolean = false) = if (includeConflicts) allDrafts else safeDrafts
}

internal fun CourseInfo.compatible(other: CourseInfo): Boolean =
    (code.isBlank() || other.code.isBlank() || code.equals(other.code, true)) &&
        (teachingClass.isBlank() || other.teachingClass.isBlank() || teachingClass.equals(other.teachingClass, true))

internal fun List<ImportedLesson>.sections() =
    groupBy { it.name to it.teacher }.values.flatMap { same ->
        val code = same.map { it.info.code.lowercase() }.filter { it.isNotBlank() }.distinct().singleOrNull()
        val section = same.map { it.info.teachingClass.lowercase() }.filter { it.isNotBlank() }.distinct().singleOrNull()
        same.groupBy { (it.info.code.lowercase().ifBlank { code.orEmpty() }) to
            it.info.teachingClass.lowercase().ifBlank { section.orEmpty() } }.values
    }

internal fun List<ImportedLesson>.asDrafts(term: Term, campus: Campus): List<CourseDraft> {
    return sections().flatMap { rows ->
        val first = rows.first()
        val info = rows.fold(CourseInfo()) { acc, row -> acc.fillFrom(row.info) }
        val groups = mutableListOf<MutableList<Meeting>>()
        for ((pattern, dates) in rows.groupBy {
            val s = it.slot
            Meeting(s.date.dayOfWeek, s.firstPeriod, s.lastPeriod, emptySet(), s.room, s.campus, s.fixed)
        }) {
            val meeting = pattern.copy(weeks = dates.map { term.weekOn(it.slot.date)!! }.toSortedSet())
            val group = groups.find { existing ->
                existing.none { it.overlaps(meeting, term, campus) }
            } ?: mutableListOf<Meeting>().also { groups.add(it) }
            group.add(meeting)
        }
        groups.map { CourseDraft(first.name, it, first.teacher, info) }
    }
}

class ImportError(message: String) : IllegalArgumentException(message)

sealed interface ImportState {
    data object Reading : ImportState
    data class Preview(val plan: ImportPreview) : ImportState
    data object Saving : ImportState
    data class Saved(val tableId: String, val lessons: Int, val choice: SyncChoice = SyncChoice()) : ImportState
    data class Failed(val message: String) : ImportState
}
