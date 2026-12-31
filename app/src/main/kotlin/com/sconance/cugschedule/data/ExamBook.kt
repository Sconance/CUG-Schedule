package com.sconance.cugschedule.data

import androidx.core.content.edit
import android.content.Context
import com.sconance.cugschedule.contract.Timetable
import com.sconance.cugschedule.importer.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

internal data class ExamTable(
    val name: String, val rows: List<Exam>, val targets: Set<String>,
    val id: String = UUID.randomUUID().toString(),
    val manual: Map<Exam, Exam> = emptyMap(), val archived:Boolean=false
)

internal fun List<ExamTable>.indexByMonday(tableId: String?) =
    filter { !it.archived && tableId in it.targets }.flatMap { it.rows }.distinct().sortedBy { it.time }
        .groupBy { exam ->
            runCatching { LocalDate.parse(exam.time.take(10)).with(java.time.DayOfWeek.MONDAY) }.getOrNull()
        }

internal fun List<ExamTable>.forWeek(tableId: String, monday: LocalDate) =
    indexByMonday(tableId)[monday].orEmpty()

internal class ExamBook(private val context: Context) {
    private val prefs = context.getSharedPreferences("exam-lists-v1", 0)

    // Modify only the link array. Preserve manually edited rows and unknown fields verbatim.
    internal fun unlinkDeleted(deleted: (String) -> Boolean) {
        val records = prefs.all
        prefs.edit {
            for ((key, raw) in records) {
                if (!key.startsWith("list:") || raw !is String) continue
                val record = runCatching { JSONObject(raw) }.getOrNull() ?: continue
                val targets = record.optJSONArray("targets") ?: continue
                val kept = JSONArray()
                for (index in 0 until targets.length()) {
                    val id = targets.opt(index)
                    if (id !is String || !deleted(id)) kept.put(id)
                }
                if (kept.length() != targets.length()) putString(key, record.put("targets", kept).toString())
            }
        }
    }

    fun read(tables: List<Timetable>): List<ExamTable> {
        for (table in tables) {
            val key = "migrated:${table.id}"
            if (prefs.contains(key)) continue
            val legacy = context.getSharedPreferences("exams-${table.id}", 0).getString("data", null) ?: continue
            val rows = parseExams(legacy)
            val entry = ExamTable("${table.name} · 考试", rows, setOf(table.id))
            prefs.edit { putString("list:${entry.id}", encode(entry)).putBoolean(key, true) }
        }
        return prefs.all.filterKeys { it.startsWith("list:") }.map { (key, raw) ->
            val obj = JSONObject(raw as String)
            val ids = obj.getJSONArray("targets")
            val manualRows = obj.optJSONArray("manual") ?: JSONArray()
            val manual = (0 until manualRows.length()).associate { i ->
                val pair = manualRows.getJSONObject(i)
                fun exam(key: String) = Exam(examFields.keys.associateWith { pair.getJSONObject(key).getString(it) })
                exam("current") to exam("source")
            }
            ExamTable(obj.getString("name"), if (obj.has("data")) parseExams(obj.getString("data")) else emptyList(),
                List(ids.length()) { ids.getString(it) }.toSet(), key.removePrefix("list:"), manual,obj.optBoolean("archived",false))
        }.sortedBy { it.name }
    }

    private fun encode(entry: ExamTable) = JSONObject().put("name", entry.name).put("archived",entry.archived)
        .put("manual", JSONArray(entry.manual.map { (current, source) ->
            JSONObject().put("current", JSONObject(current.fields)).put("source", JSONObject(source.fields))
        }))
        .put("targets", JSONArray(entry.targets)).put("data", entry.rows.takeIf { it.isNotEmpty() }?.let(::encodeExams)).toString()

    fun save(entry: ExamTable) {
        require(entry.name.isNotBlank())
        prefs.edit { putString("list:${entry.id}", encode(entry)) }
    }

    fun remove(id: String) = prefs.edit { remove("list:$id") }
}


internal fun ExamTable.changeExam(original: Exam?, replacement: Exam?): ExamTable {
    require(original != null || replacement != null)
    require(original == null || original in rows)
    val other = rows.filterNot { it == original }
    val kept = manual.filterKeys { it != original }
    if (replacement == null) return copy(rows = other, manual = kept)
    require(replacement !in other) { "这场考试已经存在" }
    require(other.all { it.term == replacement.term }) { "同一考试表只能包含一个学期" }
    val updated = other + replacement
    val json = encodeExams(updated)
    require(json.length <= MAX_BYTES) { "考试表过大，请新建考试表" }
    val normalized = parseExams(json)
    val saved = normalized.singleOrNull { it !in other } ?: throw IllegalArgumentException("这场考试已经存在")
    return copy(rows = normalized, manual = kept + (saved to (original?.let { manual[it] ?: it } ?: saved)))
}
