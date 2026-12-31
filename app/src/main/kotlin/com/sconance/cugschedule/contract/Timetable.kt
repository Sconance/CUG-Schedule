package com.sconance.cugschedule.contract

import java.time.LocalDate

data class Timetable(val name: String, val term: Term, val campus: Campus, val archived:Boolean=false) {
    val id: String get() = term.timetableId
}

data class TimetableCatalog(
    val tables: List<Timetable> = emptyList(),
    val defaultId: String? = null
) {
    init {
        require(tables.map { it.id }.distinct().size == tables.size)
        require(tables.map { it.term.id }.distinct().size == tables.size)
        require(if (tables.isEmpty()) defaultId == null else tables.any { it.id == defaultId })
    }
}

interface CatalogSettings {
    fun read(): TimetableCatalog?
    fun save(catalog: TimetableCatalog)
    suspend fun copyDisplay(from: String, to: String, courseIds: Map<String, String>) {}
    suspend fun cleanDeletedTables(catalog: TimetableCatalog, deletedId: String? = null) {}
}

sealed interface TableEdit {
    data class Create(
        val name: String, val startDate: LocalDate, val weekCount: Int,
        val campus: Campus = Campus.NANWANGSHAN
    ) : TableEdit
    data class Configure(val id: String, val start: LocalDate, val weeks: Int, val campus: Campus,
                         val currentWeek: Int?, val today: LocalDate, val makeDefault: Boolean,
                         val name: String? = null, val preserveCalibration: Boolean = false) : TableEdit
    data class Rename(val id: String, val name: String) : TableEdit
    data class Copy(val id: String, val name: String) : TableEdit
    data class Delete(val id: String) : TableEdit
    data class Archive(val id:String,val archived:Boolean):TableEdit
    data class Move(val id:String,val direction:Int):TableEdit
    data class SetDefault(val id: String) : TableEdit
}

enum class TableIssue { EMPTY_NAME, DUPLICATE_NAME, INVALID_WEEKS, OUTSIDE_TERM, PERIOD_LIMIT, ADJUSTMENT, NOT_FOUND, STORAGE }

sealed interface TableResult {
    data object Saving : TableResult
    data class Saved(val id: String) : TableResult
    data class Failed(val issue: TableIssue) : TableResult
}
