package com.sconance.cugschedule.ui
import com.sconance.cugschedule.contract.*
import java.time.LocalDate
import java.time.LocalTime
internal data class AgendaLesson(val lesson: Lesson, val time: ClassTime)
internal data class TodayAgenda(val count: Int, val running: List<AgendaLesson>, val next: AgendaLesson?)
internal fun WeekSchedule.todayAgenda(date: LocalDate, now: LocalTime): TodayAgenda {
    val actual = lessons.filter { it.date == date }
        .mapNotNull { lesson -> timeOf(lesson)?.let { AgendaLesson(lesson, it) } }
        .sortedWith(compareBy({ it.time.start }, { it.time.end }, { it.lesson.name }))
    return TodayAgenda(actual.size, actual.filter { now >= it.time.start && now < it.time.end },
        actual.firstOrNull { now < it.time.start })
}
