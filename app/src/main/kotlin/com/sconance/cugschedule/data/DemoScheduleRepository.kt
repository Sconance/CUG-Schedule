package com.sconance.cugschedule.data

import com.sconance.cugschedule.contract.*
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class DemoScheduleRepository(
    private val settings: CampusSettings? = null,
    private val termSettings: TermSettings? = null,
    private val courseStore: CourseStore = DemoCourses(),
    private val catalogSettings: CatalogSettings? = null
) : ScheduleRepository {
    private val writes = Mutex()
    private var data = catalogSettings?.read() ?: legacyCatalog()

    // Keep the original identifiers so existing course files remain readable.
    private fun legacyCatalog(): TimetableCatalog {
        val initial = Term("demo", LocalDate.of(2026, 9, 7), 20)
        val old = termSettings?.read(initial) ?: initial
        val campus = settings?.read(old.timetableId) ?: Campus.NANWANGSHAN
        return TimetableCatalog(listOf(Timetable("我的课表", old, campus)), old.timetableId)
    }

    val term: Term get() = data.tables.first { it.id == data.defaultId }.term
    override fun catalog() = data
    override suspend fun listTerms() = data.tables.map { it.term }

    private fun publish(next: TimetableCatalog) {
        catalogSettings?.save(next)
        data = next
    }

    override fun setCampus(timetableId: String, campus: Campus) {
        val table = data.tables.first { it.id == timetableId }
        if (catalogSettings == null) settings?.save(timetableId, campus)
        publish(data.copy(tables = data.tables.map { if (it == table) it.copy(campus = campus) else it }))
    }

    override fun saveTerm(term: Term) {
        val table = data.tables.first { it.id == term.timetableId && it.term.id == term.id }
        if (catalogSettings == null) termSettings?.save(term)
        publish(data.copy(tables = data.tables.map { if (it == table) it.copy(term = term) else it }))
    }

    override suspend fun editTable(edit: TableEdit): TableResult = writes.withLock {
        withContext(NonCancellable) { changeTable(edit) }
    }

    private fun copyCourse(course: Course): Course {
        val newId = UUID.randomUUID().toString()
        return course.copy(id = newId, changes = course.changes.map { change ->
            val key = if (change.originalWeek == null) "extra:${UUID.randomUUID()}" else {
                require(change.occurrenceId.startsWith("${course.id}:"))
                newId + change.occurrenceId.removePrefix(course.id)
            }
            change.copy(occurrenceId = key)
        })
    }

    private suspend fun changeTable(edit: TableEdit): TableResult {
        val tables = data.tables
        val sourceId = when (edit) {
            is TableEdit.Create -> null
            is TableEdit.Copy -> edit.id
            is TableEdit.Rename -> edit.id
            is TableEdit.Delete -> edit.id
            is TableEdit.SetDefault -> edit.id
        }
        val source = tables.find { it.id == sourceId }
        if (sourceId != null && source == null) return TableResult.Failed(TableIssue.NOT_FOUND)
        val name = when (edit) {
            is TableEdit.Create -> edit.name
            is TableEdit.Copy -> edit.name
            is TableEdit.Rename -> edit.name
            else -> null
        }?.trim()
        if (name != null) {
            if (name.isEmpty()) return TableResult.Failed(TableIssue.EMPTY_NAME)
            if (tables.any { it.name == name && !(edit is TableEdit.Rename && it.id == edit.id) })
                return TableResult.Failed(TableIssue.DUPLICATE_NAME)
        }
        when (edit) {
            is TableEdit.Create, is TableEdit.Copy -> {
                val id = UUID.randomUUID().toString()
                val table = if (edit is TableEdit.Create) {
                    if (edit.weekCount < 1) return TableResult.Failed(TableIssue.INVALID_WEEKS)
                    Timetable(requireNotNull(name), Term(id, edit.startDate, edit.weekCount), edit.campus)
                } else {
                    val original = requireNotNull(source)
                    Timetable(requireNotNull(name), original.term.copy(id = id, timetableId = id), original.campus)
                }
                val courses = source?.let { courseStore.read(it.term).map(::copyCourse) }.orEmpty()
                courseStore.replace(table.term, courses)
                publish(TimetableCatalog(tables + table, data.defaultId ?: id))
                return TableResult.Saved(id)
            }
            is TableEdit.Rename -> publish(data.copy(tables = tables.map {
                if (it.id == edit.id) it.copy(name = requireNotNull(name)) else it
            }))
            is TableEdit.SetDefault -> publish(data.copy(defaultId = edit.id))
            is TableEdit.Delete -> {
                val remaining = tables.filterNot { it.id == edit.id }
                val fallback = if (data.defaultId == edit.id) remaining.firstOrNull()?.id else data.defaultId
                courseStore.remove(requireNotNull(source).term)
                publish(TimetableCatalog(remaining, fallback))
            }
        }
        return TableResult.Saved(requireNotNull(sourceId))
    }

    override suspend fun loadWeek(termId: String, week: Int): WeekSchedule {
        val table = data.tables.first { it.term.id == termId }
        val term = table.term
        require(week in 1..term.weekCount)
        val monday = term.firstMonday.plusWeeks(week.toLong() - 1)
        val courses = courseStore.read(term)
        return WeekSchedule(term, week, monday, table.campus, courses.expand(term, week), courses)
    }

    override suspend fun editCourse(termId: String, edit: CourseEdit): CourseResult = writes.withLock {
        val table = data.tables.first { it.term.id == termId }
        courseStore.edit(table.term, table.campus, edit)
    }
}
