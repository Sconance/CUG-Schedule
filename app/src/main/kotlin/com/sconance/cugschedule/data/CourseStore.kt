package com.sconance.cugschedule.data

import com.sconance.cugschedule.contract.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID

interface CourseStore {
    suspend fun replace(term: Term, courses: List<Course>)
    suspend fun remove(term: Term)
    suspend fun read(term: Term): List<Course>
    suspend fun edit(term: Term, campus: Campus, edit: CourseEdit): CourseResult
}

internal fun samples() = listOf(
    Course("a", CourseDraft("示例数学", listOf(
        Meeting(DayOfWeek.MONDAY, 1, 2, (1..16).teachingWeeks(WeekPattern.ODD), "示例楼 101")
    ))),
    Course("b", CourseDraft("示例实验", listOf(
        Meeting(DayOfWeek.MONDAY, 2, 3, setOf(1))
    ), "示例教师")),
    Course("c", CourseDraft("示例英语", listOf(
        Meeting(DayOfWeek.SUNDAY, 3, 4, (1..16).teachingWeeks(WeekPattern.EVEN))
    )))
)

internal class DemoCourses : CourseStore {
    private val data = mutableMapOf("demo" to samples().toMutableList())
    override suspend fun replace(term: Term, courses: List<Course>) {
        data[term.timetableId] = courses.toMutableList()
    }
    override suspend fun remove(term: Term) { data.remove(term.timetableId) }
    override suspend fun read(term: Term) = data[term.timetableId].orEmpty().toList()
    override suspend fun edit(term: Term, campus: Campus, edit: CourseEdit) =
        data.getOrPut(term.timetableId) { mutableListOf() }.edit(edit, term, campus)
}
class LocalCourseStore(private val directory: File, private val showSamples: Boolean = false,
                       private val seedSamples: Boolean = showSamples) : CourseStore {
    private companion object { val lock = Any() }

    private fun file(term: Term): File {
        val key = JSONArray().put(showSamples).put(term.timetableId).put(term.id).toString()
        return File(directory, "courses-v1-${UUID.nameUUIDFromBytes(key.toByteArray())}.json")
    }

    private fun JSONObject.fixedTime(): ClassTime? {
        if (!has("from") && !has("until")) return null
        return ClassTime(java.time.LocalTime.parse(getString("from")),
            java.time.LocalTime.parse(getString("until"))).also { require(it.valid) }
    }

    private fun JSONObject.withTime(time: ClassTime?) = apply {
        if (time != null) put("from", time.start.toString()).put("until", time.end.toString())
    }

    private fun decode(term: Term): List<Course> {
        val file = file(term)
        if (!file.exists()) return if (seedSamples) samples() else emptyList()
        val rows = JSONArray(file.readText())
        return List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            val slots = row.getJSONArray("meetings")
            val meetings = List(slots.length()) { j ->
                val m = slots.getJSONObject(j)
                val weeks = m.getJSONArray("weeks")
                Meeting(DayOfWeek.of(m.getInt("day")), m.getInt("first"), m.getInt("last"),
                    List(weeks.length()) { weeks.getInt(it) }.toSet(), m.optString("room").ifBlank { null },
                    m.optString("campus").takeIf { it.isNotEmpty() }?.let(Campus::valueOf), m.fixedTime())
            }
            val changes = if (row.has("changes")) row.getJSONArray("changes") else JSONArray()
            val exceptions = List(changes.length()) { j ->
                val c = changes.getJSONObject(j)
                val week = if (c.has("week")) c.getInt("week") else null
                val target = if (c.has("date")) LessonSlot(
                    LocalDate.parse(c.getString("date")), c.getInt("first"), c.getInt("last"),
                    c.optString("room").ifBlank { null },
                    c.optString("campus").takeIf { it.isNotEmpty() }?.let(Campus::valueOf), c.fixedTime()
                ) else null
                LessonChange(c.getString("occurrence"), week, target)
            }
            Course(row.getString("id"), CourseDraft(row.getString("name"), meetings,
                row.optString("teacher").ifBlank { null }, CourseInfo(
                    row.optString("credits"), row.optString("code"), row.optString("teachingClass"),
                    row.optString("assessment"), row.optString("notes")), row.optString("pendingWeeks").takeIf { row.has("pendingWeeks") }), exceptions,
                row.optString("schoolName").ifBlank { null }, row.optBoolean("edited"),
                if (row.has("sourceCode")) CourseInfo(code = row.optString("sourceCode"),
                    teachingClass = row.optString("sourceClass")) else null).let { if (row.optInt("keyVersion") >= 2) it else it.migrateKeys() }
        }
    }

    private fun encode(courses: List<Course>): String {
        val rows = JSONArray()
        for ((id, details, changes, schoolName, edited, originalInfo) in courses) {
            val slots = JSONArray()
            for (m in details.meetings) {
                slots.put(JSONObject().put("day", m.day.value).put("first", m.firstPeriod)
                    .put("last", m.lastPeriod).put("weeks", JSONArray(m.weeks)).put("room", m.room).put("campus", m.campus?.name).withTime(m.fixed))
            }
            val exceptions = JSONArray()
            for (change in changes) {
                val item = JSONObject().put("occurrence", change.occurrenceId)
                change.originalWeek?.let { item.put("week", it) }
                change.target?.let { slot ->
                    item.put("date", slot.date.toString()).put("first", slot.firstPeriod)
                        .put("last", slot.lastPeriod).put("room", slot.room).put("campus", slot.campus?.name).withTime(slot.fixed)
                }
                exceptions.put(item)
            }
            rows.put(JSONObject().put("keyVersion", 2).put("schoolName", schoolName).put("edited", edited)
                .put("sourceCode", originalInfo?.code).put("sourceClass", originalInfo?.teachingClass)
                .put("changes", exceptions).put("id", id).put("name", details.name)
                .put("credits", details.info.credits).put("code", details.info.code)
                .put("teachingClass", details.info.teachingClass).put("assessment", details.info.assessment)
                .put("notes", details.info.notes)
                .put("pendingWeeks", details.pendingWeeks).put("teacher", details.teacher).put("meetings", slots))
        }
        return rows.toString()
    }

    override suspend fun read(term: Term) = withContext(Dispatchers.IO) {
        synchronized(lock) { decode(term) }
    }

    override suspend fun edit(term: Term, campus: Campus, edit: CourseEdit) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val target = file(term)
            val courses = decode(term).toMutableList()
            val result = courses.edit(edit, term, campus)
            if (result is CourseResult.Saved) write(target, courses)
            result
        }
    }

    override suspend fun replace(term: Term, courses: List<Course>) = withContext(Dispatchers.IO) {
        synchronized(lock) { write(file(term), courses) }
    }

    override suspend fun remove(term: Term) {
        withContext(Dispatchers.IO) {
            synchronized(lock) { Files.deleteIfExists(file(term).toPath()) }
        }
    }

    private fun write(target: File, courses: List<Course>) {
        val tmp = File.createTempFile("course", ".tmp", directory)
        try {
            tmp.writeText(encode(courses))
            Files.move(tmp.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }
}
