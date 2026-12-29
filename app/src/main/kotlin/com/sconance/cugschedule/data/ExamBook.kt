package com.sconance.cugschedule.data

import android.content.Context
import com.sconance.cugschedule.contract.Timetable
import com.sconance.cugschedule.importer.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

internal data class ExamTable(
    val name: String, val rows: List<Exam>, val targets: Set<String>,
    val id: String = UUID.randomUUID().toString()
)

internal fun List<ExamTable>.forWeek(tableId: String, monday: LocalDate) =
    filter { tableId in it.targets }.flatMap { it.rows }.distinct().filter {
        val date = runCatching { LocalDate.parse(it.time.take(10)) }.getOrNull()
        date != null && date >= monday && date < monday.plusDays(7)
    }.sortedBy { it.time }

internal class ExamBook(private val context: Context) {
    private val prefs = context.getSharedPreferences("exam-lists-v1", 0)

    fun read(tables: List<Timetable>): List<ExamTable> {
        for (table in tables) {
            val key = "migrated:${table.id}"
            if (prefs.contains(key)) continue
            val legacy = context.getSharedPreferences("exams-${table.id}", 0).getString("data", null) ?: continue
            val rows = parseExams(legacy)
            val entry = ExamTable("${table.name} · 考试", rows, setOf(table.id))
            prefs.edit().putString("list:${entry.id}", encode(entry)).putBoolean(key, true).apply()
        }
        return prefs.all.filterKeys { it.startsWith("list:") }.map { (key, raw) ->
            val obj = JSONObject(raw as String)
            val ids = obj.getJSONArray("targets")
            ExamTable(obj.getString("name"), if (obj.has("data")) parseExams(obj.getString("data")) else emptyList(),
                List(ids.length()) { ids.getString(it) }.toSet(), key.removePrefix("list:"))
        }.sortedBy { it.name }
    }

    private fun encode(entry: ExamTable) = JSONObject().put("name", entry.name)
        .put("targets", JSONArray(entry.targets)).put("data", entry.rows.takeIf { it.isNotEmpty() }?.let(::encodeExams)).toString()

    fun save(entry: ExamTable) {
        require(entry.name.isNotBlank())
        prefs.edit().putString("list:${entry.id}", encode(entry)).apply()
    }

    fun remove(id: String) = prefs.edit().remove("list:$id").apply()
}


internal fun ExamTable.changeExam(original: Exam?, replacement: Exam?): ExamTable {
    require(original != null || replacement != null)
    require(original == null || original in rows)
    val other = rows.filterNot { it == original }
    if (replacement == null) return copy(rows = other)
    require(replacement !in other) { "这场考试已经存在" }
    require(other.all { it.term == replacement.term }) { "同一考试表只能包含一个学期" }
    val updated = other + replacement
    val json = encodeExams(updated)
    require(json.length <= MAX_BYTES) { "考试表过大，请新建考试表" }
    return copy(rows = parseExams(json))
}
