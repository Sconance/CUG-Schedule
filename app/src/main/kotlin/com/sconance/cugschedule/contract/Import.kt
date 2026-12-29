package com.sconance.cugschedule.contract

sealed interface ImportTarget {
    data class Existing(val id: String) : ImportTarget
    data class New(val table: TableEdit.Create) : ImportTarget
}

data class ImportedLesson(val name: String, val teacher: String?, val slot: LessonSlot)
data class ParsedSchedule(val lessons: List<ImportedLesson>, val warnings: List<String>)

fun interface ScheduleSource {
    fun parse(table: Timetable): ParsedSchedule
}

data class ImportConflict(
    val incoming: ImportedLesson,
    val other: ImportedLesson,
    val otherIsExisting: Boolean
)

class ImportPreview internal constructor(
    val table: Timetable,
    val isNew: Boolean,
    val lessons: List<ImportedLesson>,
    val duplicates: List<ImportedLesson>,
    val conflicts: List<ImportConflict>,
    val warnings: List<String>,
    internal val baseline: List<Course>
) {
    val conflicting by lazy {
        conflicts.flatMap { if (it.otherIsExisting) listOf(it.incoming) else listOf(it.incoming, it.other) }.toSet()
    }

    fun selected(includeConflicts: Boolean = false) =
        if (includeConflicts) lessons else lessons.filterNot { it in conflicting }

    fun courses(includeConflicts: Boolean = false): List<CourseDraft> {
        val term = table.term
        return selected(includeConflicts).groupBy { it.name to it.teacher }.flatMap { (key, rows) ->
            val groups = mutableListOf<MutableList<Meeting>>()
            for ((pattern, dates) in rows.groupBy {
                val s = it.slot
                Meeting(s.date.dayOfWeek, s.firstPeriod, s.lastPeriod, emptySet(), s.room)
            }) {
                val meeting = pattern.copy(weeks = dates.map { term.weekOn(it.slot.date)!! }.toSortedSet())
                val group = groups.find { existing ->
                    existing.none { m ->
                        m.day == meeting.day && m.firstPeriod <= meeting.lastPeriod &&
                            meeting.firstPeriod <= m.lastPeriod && m.weeks.any { it in meeting.weeks }
                    }
                } ?: mutableListOf<Meeting>().also { groups.add(it) }
                group.add(meeting)
            }
            groups.map { CourseDraft(key.first, it, key.second) }
        }
    }
}

class ImportError(message: String) : IllegalArgumentException(message)

sealed interface ImportState {
    data object Reading : ImportState
    data class Preview(val plan: ImportPreview) : ImportState
    data object Saving : ImportState
    data class Saved(val tableId: String, val lessons: Int) : ImportState
    data class Failed(val message: String) : ImportState
}
