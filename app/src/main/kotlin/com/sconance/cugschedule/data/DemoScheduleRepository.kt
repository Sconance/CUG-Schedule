package com.sconance.cugschedule.data

import com.sconance.cugschedule.contract.*
import java.time.LocalDate
import com.sconance.cugschedule.importer.buildPreview
import kotlinx.coroutines.Dispatchers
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
    private var cleaned = false
    override suspend fun listTerms() = writes.withLock {
        if (!cleaned) {
            catalogSettings?.cleanDeletedTables(data)
            cleaned = true
        }
        data.tables.map { it.term }
    }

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

    override suspend fun previewImport(source: ScheduleSource, target: ImportTarget): ImportPreview {
        val table = when (target) {
            is ImportTarget.Existing -> data.tables.find { it.id == target.id }
                ?: throw ImportError("目标课表不存在")
            is ImportTarget.New -> {
                val options = target.table
                val name = options.name.trim()
                if (name.isEmpty() || data.tables.any { it.name == name }) throw ImportError("课表名称为空或已存在")
                if (options.weekCount <= 0) throw ImportError("总周数必须大于零")
                Timetable(name, Term(UUID.randomUUID().toString(), options.startDate, options.weekCount), options.campus)
            }
        }
        val baseline = if (target is ImportTarget.New) emptyList() else courseStore.read(table.term)
        return withContext(Dispatchers.IO) {
            buildPreview(table, target is ImportTarget.New, source.parse(table), baseline, source is com.sconance.cugschedule.importer.CugSource)
        }
    }

    override suspend fun confirmImport(plan: ImportPreview, includeConflicts: Boolean, choice: SyncChoice): String = writes.withLock {
        val table = plan.table
        if (plan.isNew) {
            if (data.tables.any { it.id == table.id || it.name == table.name })
                throw ImportError("课表名称已使用，请重新预览")
        } else if (table !in data.tables || courseStore.read(table.term) != plan.baseline) {
            throw ImportError("目标课表已发生变化，请重新预览")
        }
        val additions = withContext(Dispatchers.Default) {
            plan.courses(includeConflicts).map { draft ->
                if (draft.validate(table.term, table.campus) != null) throw ImportError("排课不合法，请重新预览")
                Course(UUID.randomUUID().toString(), draft, schoolName = draft.name.takeIf { plan.school })
            }
        }
        val updates = plan.revisions.filter { it.before.id in choice.updates }.associateBy { it.before.id }
        if (updates.keys != choice.updates ||
            !plan.missing.map { it.id }.containsAll(choice.removals) ||
            !plan.linkable.map { it.id }.containsAll(choice.links) ||
            updates.values.any { (!includeConflicts && it.conflicts.isNotEmpty()) ||
                it.after.validate(table.term, table.campus) != null })
            throw ImportError("选择无效或存在冲突，请重新预览")
        val retained = plan.baseline.filterNot { it.id in choice.removals }.map { old ->
            when (old.id) {
                in updates -> updates.getValue(old.id).after.let { old.copy(details = it, schoolName = it.name) }
                in choice.links -> old.copy(schoolName = old.details.name)
                else -> old
            }
        }
        if (additions.isEmpty() && retained == plan.baseline) throw ImportError("没有可写入的课程")
        withContext(NonCancellable) {
            courseStore.replace(table.term, retained + additions)
            if (plan.isNew) publish(TimetableCatalog(data.tables + table, data.defaultId ?: table.id))
        }
        table.id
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
            is TableEdit.Configure -> edit.id
            is TableEdit.Create -> null
            is TableEdit.Copy -> edit.id
            is TableEdit.Rename -> edit.id
            is TableEdit.Delete -> edit.id
            is TableEdit.Archive -> edit.id
            is TableEdit.Move -> edit.id
            is TableEdit.SetDefault -> edit.id
        }
        val source = tables.find { it.id == sourceId }
        if (sourceId != null && source == null) return TableResult.Failed(TableIssue.NOT_FOUND)
        val name = when (edit) {
            is TableEdit.Create -> edit.name
            is TableEdit.Copy -> edit.name
            is TableEdit.Rename -> edit.name
            is TableEdit.Configure -> edit.name
            else -> null
        }?.trim()
        if (name != null) {
            if (name.isEmpty()) return TableResult.Failed(TableIssue.EMPTY_NAME)
            if (tables.any { it.name == name && !((edit is TableEdit.Rename || edit is TableEdit.Configure) && it.id == sourceId) })
                return TableResult.Failed(TableIssue.DUPLICATE_NAME)
        }
        when (edit) {
            is TableEdit.Configure -> {
                val old = requireNotNull(source)
                if (edit.weeks <= 0 || (edit.currentWeek != null && edit.currentWeek !in 1..edit.weeks))
                    return TableResult.Failed(TableIssue.INVALID_WEEKS)
                val base = old.term.copy(startDate = edit.start, weekCount = edit.weeks, calibratedMonday = null)
                val term = edit.currentWeek?.let { base.calibrate(edit.today, it) }
                    ?: if (edit.preserveCalibration && edit.start == old.term.startDate)
                        base.copy(calibratedMonday = old.term.calibratedMonday) else base
                if (term != old.term || edit.campus != old.campus) for (course in courseStore.read(old.term)) {
                    if (course.details.meetings.any { it.fixed == null && it.lastPeriod > (it.campus ?: edit.campus).scheduleOn(term.firstMonday).periods.size })
                        return TableResult.Failed(TableIssue.PERIOD_LIMIT)
                    if (course.details.validate(term, edit.campus, allowOverlap = true) != null)
                        return TableResult.Failed(TableIssue.OUTSIDE_TERM)
                    if (course.changes.mapNotNull { it.target }.any {
                            term.weekOn(it.date) == null || it.time(edit.campus) == null
                        } || course.hasConflict(term, edit.campus)) return TableResult.Failed(TableIssue.ADJUSTMENT)
                }
                val updated = old.copy(archived=old.archived && !edit.makeDefault,name = name ?: old.name, term = term, campus = edit.campus)
                publish(TimetableCatalog(tables.map { if (it.id == old.id) updated else it },
                    if (edit.makeDefault) old.id else data.defaultId))
            }
            is TableEdit.Create, is TableEdit.Copy -> {
                val id = UUID.randomUUID().toString()
                val table = if (edit is TableEdit.Create) {
                    if (edit.weekCount < 1) return TableResult.Failed(TableIssue.INVALID_WEEKS)
                    Timetable(requireNotNull(name), Term(id, edit.startDate, edit.weekCount), edit.campus)
                } else {
                    val original = requireNotNull(source)
                    Timetable(requireNotNull(name), original.term.copy(id = id, timetableId = id), original.campus)
                }
                val originals = source?.let { courseStore.read(it.term) }.orEmpty()
                val courses = originals.map(::copyCourse)
                if (source != null) {
                    val ids = originals.zip(courses) { old, new -> old.id to new.id }.toMap()
                    catalogSettings?.copyDisplay(source.id, id, ids)
                }
                courseStore.replace(table.term, courses)
                publish(TimetableCatalog(tables + table, data.defaultId ?: id))
                return TableResult.Saved(id)
            }
            is TableEdit.Rename -> publish(data.copy(tables = tables.map {
                if (it.id == edit.id) it.copy(name = requireNotNull(name)) else it
            }))
            is TableEdit.Archive -> {
                if(edit.archived && data.defaultId==edit.id) return TableResult.Failed(TableIssue.NOT_FOUND)
                publish(data.copy(tables=tables.map { if(it.id==edit.id) it.copy(archived=edit.archived) else it }))
            }
            is TableEdit.Move -> {
                val group=tables.filter { it.archived==source?.archived }
                val other=group.getOrNull(group.indexOf(source)+edit.direction)
                if(other!=null) publish(data.copy(tables=tables.map {
                    when(it.id) { edit.id -> other; other.id -> requireNotNull(source); else -> it }
                }))
            }
            is TableEdit.SetDefault -> publish(data.copy(defaultId = edit.id,tables=tables.map {
                if(it.id==edit.id) it.copy(archived=false) else it
            }))
            is TableEdit.Delete -> {
                val remaining = tables.filterNot { it.id == edit.id }
                val fallback = if (data.defaultId == edit.id) (remaining.firstOrNull { !it.archived } ?: remaining.firstOrNull())?.id else data.defaultId
                courseStore.remove(requireNotNull(source).term)
                publish(TimetableCatalog(remaining.map { if(it.id==fallback) it.copy(archived=false) else it }, fallback))
                catalogSettings?.cleanDeletedTables(data, edit.id)
            }
        }
        return TableResult.Saved(requireNotNull(sourceId))
    }

    override fun projectWeek(snapshot: WeekSchedule, week: Int): WeekSchedule? {
        val table = data.tables.find { it.term == snapshot.term } ?: return null
        if (table.campus != snapshot.campus || week !in snapshot.term.browsingWeeks) return null
        return snapshot.forPage(week)
    }

    override suspend fun loadWeek(termId: String, week: Int): WeekSchedule {
        val table = data.tables.first { it.term.id == termId }
        val term = table.term
        require(week in term.browsingWeeks)
        val monday = term.firstMonday.plusWeeks(week.toLong() - 1)
        val courses = courseStore.read(term)
        return WeekSchedule(term, week, monday, table.campus, courses.expand(term, week), courses)
    }

    override suspend fun editCourse(termId: String, edit: CourseEdit): CourseResult = writes.withLock {
        val table = data.tables.first { it.term.id == termId }
        courseStore.edit(table.term, table.campus, edit)
    }
}
