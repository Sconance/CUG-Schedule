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
    val fitScreen: Boolean = true,
    val timeline: Boolean = false,
    val highlight: Boolean = false,
    val fade: Boolean = false,
    val wallTheme: Boolean = false,
    val blur: Int = 0,
    val brightness: Int = 100,
    val mask: Int = 0,
    val opacity: Int = 100,
    val scheme: Int = 0,
    val gridLines: Boolean = false,
    val splitOverlap:Boolean=false,
    val compact: Boolean = false,
    val shortRooms: Boolean = true,
    val names:Map<String,String> = emptyMap(), val rooms:Map<String,String> = emptyMap(),
    val dailyCount:Boolean=false, val showSeat:Boolean=false,val examType:Boolean=false,val examColor:Int?=null
) : java.io.Serializable {
    fun save(prefs: SharedPreferences) {
        com.sconance.cugschedule.WidgetChanges.dirty.set(true)
        prefs.edit {
            clear().putInt("font", font).putInt("height", height)
                .putBoolean("weekends", weekends).putBoolean("inactive", inactive)
                .putBoolean("teacher", teacher).putBoolean("room", room).putBoolean("time", time)
                .putString("photo", photo).putBoolean("showExams", showExams)
                .putInt("photoOpacity", photoOpacity).putInt("cardRadius", cardRadius)
                .putBoolean("softCards", softCards).putBoolean("showAxisTime", showAxisTime)
                .putBoolean("fitScreen", fitScreen).putBoolean("compact", compact).putBoolean("shortRooms", shortRooms)
                .putBoolean("timeline", timeline)
                .putBoolean("highlight", highlight)
                .putBoolean("fade", fade)
                .putBoolean("wallTheme", wallTheme)
                .putInt("blur", blur)
                .putInt("brightness", brightness)
                .putInt("mask", mask)
                .putInt("opacity", opacity)
                .putInt("scheme", scheme).putBoolean("gridLines", gridLines).putBoolean("splitOverlap",splitOverlap)
            background?.let { putInt("background", it) }
            names.forEach { (k,v)->putString("alias:$k",v) }
            rooms.forEach { (k,v)->putString("roomAlias:$k",v) }
            putBoolean("dailyCount",dailyCount).putBoolean("showSeat",showSeat).putBoolean("examType",examType)
            examColor?.let { putInt("examColor",it) }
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
    getBoolean("showAxisTime", true), getBoolean("fitScreen", true),
    getBoolean("timeline", false),
    getBoolean("highlight", false),
    getBoolean("fade", false),
    getBoolean("wallTheme", false),
    getInt("blur", 0).coerceIn(0, 24),
    getInt("brightness", 100).coerceIn(40, 150),
    getInt("mask", 0).coerceIn(0, 80),
    getInt("opacity", 100).coerceIn(40, 100),
    getInt("scheme", 0).coerceIn(0, 3), getBoolean("gridLines", false),getBoolean("splitOverlap",false),
    getBoolean("compact", false), getBoolean("shortRooms", true),
    aliases("alias:"),aliases("roomAlias:"),getBoolean("dailyCount",false),getBoolean("showSeat",false),
    getBoolean("examType",false),all["examColor"] as? Int
)

private fun SharedPreferences.aliases(prefix:String)=all.entries.mapNotNull { (key,value)->
    if(key.startsWith(prefix) && value is String) key.removePrefix(prefix) to value else null
}.toMap()

internal fun DisplayOptions.label(lesson: Lesson, name: String = lesson.name) = listOfNotNull(
    name, lesson.room?.takeIf { room }?.let { "@${it.roomLabel(shortRooms)}" }, lesson.teacher?.takeIf { teacher }
).joinToString("\n")

// These placeholders are for rendering only. They never enter the schedule or conflict checks.
internal fun WeekSchedule.placeholders(): List<Lesson> {
    if (week !in 1..term.weekCount) return emptyList()
    val blocked = lessons + weekChanges.mapNotNull { it.original }.filter { it.date in days }
    return courses.flatMap { course ->
        course.details.meetings.mapNotNull { m ->
            val date = monday.with(m.day)
            if (week in m.weeks || date < term.startsOn || blocked.any {
                it.slot().overlaps(LessonSlot(date, m.firstPeriod, m.lastPeriod, m.room, m.campus, m.fixed), campus)
            }) return@mapNotNull null
            if (m.weeks.none { w -> w in 1..term.weekCount && course.changes.none {
                it.occurrenceId == course.keyFor(w, m)
            } }) return@mapNotNull null
            Lesson("inactive:${course.id}:${m.day}:${m.firstPeriod}", course.id, course.details.name,
                date, m.firstPeriod, m.lastPeriod, m.room, course.details.teacher, m.campus, m.fixed)
        }
    }.distinct()
}

internal fun DisplayOptions.dates(week: WeekSchedule) = week.days.keys.take(if (weekends) 7 else 5)

internal fun DisplayOptions.withCourseColor(courses: List<Course>, course: Course, rgb: Int?): DisplayOptions {
    val name = course.details.name.trim()
    val ids = courses.filter { it.details.name.trim() == name }.map { it.id }
    return copy(colors = if (rgb == null) colors - ids.toSet() else colors + ids.associateWith { rgb })
}
