package com.sconance.cugschedule.ui

import androidx.core.content.edit
import android.content.SharedPreferences
import com.sconance.cugschedule.contract.*

internal data class DisplayOptions(
    val font: Int = 12,
    val height: Int = 76,
    val weekends: Boolean = true,
    val inactive: Boolean = false,
    val teacher: Boolean = false,
    val room: Boolean = true,
    val time: Boolean = true,
    val background: Int? = null,
    val photo: String? = null,
    val colors: Map<String, Int> = emptyMap(),
    val showExams: Boolean = true,
    val photoOpacity: Int = 38,
    val cardRadius: Int = 10,
    val softCards: Boolean = true,
    val showAxisTime: Boolean = true,
    val fitScreen: Boolean = true
) {
    fun save(prefs: SharedPreferences) {
        prefs.edit {
            clear().putInt("font", font).putInt("height", height)
                .putBoolean("weekends", weekends).putBoolean("inactive", inactive)
                .putBoolean("teacher", teacher).putBoolean("room", room).putBoolean("time", time)
                .putString("photo", photo).putBoolean("showExams", showExams)
                .putInt("photoOpacity", photoOpacity).putInt("cardRadius", cardRadius)
                .putBoolean("softCards", softCards).putBoolean("showAxisTime", showAxisTime)
                .putBoolean("fitScreen", fitScreen)
            background?.let { putInt("background", it) }
            colors.forEach { (id, color) -> putInt("course:$id", color) }
        }
    }
}

internal fun SharedPreferences.options() = DisplayOptions(
    getInt("font", 12).coerceIn(9, 20), getInt("height", 76).coerceIn(48, 140),
    getBoolean("weekends", true), getBoolean("inactive", false),
    getBoolean("teacher", false), getBoolean("room", true), getBoolean("time", true),
    all["background"] as? Int, getString("photo", null),
    all.filterKeys { it.startsWith("course:") }.map { it.key.removePrefix("course:") to it.value as Int }.toMap(),
    getBoolean("showExams", true), getInt("photoOpacity", 38).coerceIn(10, 80),
    getInt("cardRadius", 10).coerceIn(2, 18), getBoolean("softCards", true),
    getBoolean("showAxisTime", true), getBoolean("fitScreen", true)
)

internal fun DisplayOptions.label(lesson: Lesson, name: String = lesson.name) = listOfNotNull(
    name, lesson.room?.takeIf { room }?.let { "@$it" }, lesson.teacher?.takeIf { teacher }
).joinToString("\n")

// These placeholders are for rendering only. They never enter the schedule or conflict checks.
internal fun WeekSchedule.placeholders(): List<Lesson> {
    if (week !in 1..term.weekCount) return emptyList()
    val blocked = lessons + weekChanges.mapNotNull { it.original }.filter { it.date in days }
    return courses.flatMap { course ->
        course.details.meetings.mapNotNull { m ->
            val date = monday.with(m.day)
            if (week in m.weeks || date < term.startsOn || blocked.any {
                it.date == date && it.firstPeriod <= m.lastPeriod && m.firstPeriod <= it.lastPeriod
            }) return@mapNotNull null
            if (m.weeks.none { w -> w in 1..term.weekCount && course.changes.none {
                it.occurrenceId == course.keyFor(w, m)
            } }) return@mapNotNull null
            Lesson("inactive:${course.id}:${m.day}:${m.firstPeriod}", course.id, course.details.name,
                date, m.firstPeriod, m.lastPeriod, m.room, course.details.teacher, m.campus)
        }
    }.distinct()
}

internal fun DisplayOptions.dates(week: WeekSchedule) = week.days.keys.take(if (weekends) 7 else 5)

internal fun DisplayOptions.withCourseColor(courses: List<Course>, course: Course, rgb: Int?): DisplayOptions {
    val name = course.details.name.trim()
    val ids = courses.filter { it.details.name.trim() == name }.map { it.id }
    return copy(colors = if (rgb == null) colors - ids.toSet() else colors + ids.associateWith { rgb })
}
