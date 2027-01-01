package com.sconance.cugschedule.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.actualLessons
import com.sconance.cugschedule.importer.*
import java.time.*
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*

internal data class CardSpan(val top:Float,val bottom:Float,val lesson:Lesson?=null,val exam:ExamBlock?=null)
internal data class Placement(val item:CardSpan,val cluster:List<CardSpan>,val lane:Int,val lanes:Int,val top:Float,val bottom:Float)
internal fun arrangeCards(items:List<CardSpan>,split:Boolean):List<Placement> {
    val groups=mutableListOf<MutableList<CardSpan>>()
    var end=-Float.MAX_VALUE
    for(item in items.sortedBy { it.top }) {
        if(item.top>=end) groups.add(mutableListOf())
        groups.last().add(item)
        end=maxOf(end,item.bottom)
    }
    return groups.flatMap { group ->
        val ends=mutableListOf<Float>()
        val lanes=group.map { item ->
            var lane=ends.indexOfFirst { it<=item.top }
            if(lane<0) {lane=ends.size;ends.add(item.bottom)} else ends[lane]=item.bottom
            lane
        }
        if(!split || ends.size>3) listOf(Placement(group.first(),group,0,1,group.first().top,group.maxOf { it.bottom }))
        else group.mapIndexed { i,v -> Placement(v,group,lanes[i],ends.size,v.top,v.bottom) }
    }
}
internal fun Course.matchesExam(e:Exam):Boolean {
    val code=e.fields["kch"].orEmpty().trim()
    val team=e.fields["jxbmc"].orEmpty().trim()
    val info=details.info
    if(team.isNotEmpty() && info.teachingClass.isNotBlank() && team!=info.teachingClass) return false
    return if(code.isNotEmpty() && info.code.isNotBlank()) code==info.code else details.name.trim()==e.name.trim()
}

@Composable
internal fun minuteClock(): LocalDateTime {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val now by produceState(LocalDateTime.now(), owner) {
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                value = LocalDateTime.now()
                delay(60000 - System.currentTimeMillis() % 60000)
            }
        }
    }
    return now
}

@Composable
internal fun CourseProgress(course:Course,week:WeekSchedule,exams:List<Exam>,jump:(LocalDate)->Unit,inspect:(Exam)->Unit) {
    val now = minuteClock()
    val meetings=remember(course,week.term,week.campus) {
        course.actualLessons(week.term).mapNotNull { l ->
            l.slot().time(week.campus)?.let { t-> l to t }
        }.sortedBy { (l,t)-> l.date.atTime(t.start) }
    }
    val done=meetings.count { (l,t)->l.date.atTime(t.end)<=now }
    val next=meetings.firstOrNull { (l,t)->l.date.atTime(t.start)>now }
    if(meetings.isNotEmpty()) {
        LinearProgressIndicator(progress={done.toFloat()/meetings.size},modifier=Modifier.fillMaxWidth())
        Text("已上 $done 次 · 剩余 ${meetings.size-done} 次",style=MaterialTheme.typography.bodyMedium)
        next?.let { (l,t)->
            TextButton({jump(l.date)},contentPadding=PaddingValues(0.dp)) {
                Text("下次上课  ${l.date}  ${t.start}  ${l.room.orEmpty()}  ›",maxLines=2,overflow=TextOverflow.Ellipsis)
            }
        }
        var expanded by remember(course.id) { mutableStateOf(false) }
        Text("最后一次课  "+meetings.last().first.date,style=MaterialTheme.typography.bodySmall)
        TextButton({ expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
            Text(if (expanded) "收起课次" else "全部上课安排（${meetings.size}次）")
        }
        if (expanded) meetings.forEach { (l, t) ->
            TextButton({ jump(l.date) }, contentPadding = PaddingValues(0.dp)) {
                Text("${l.date}  ${t.start}–${t.end}  ${l.room.orEmpty()} ›")
            }
        }
    }
    exams.filter { course.matchesExam(it) && week.courses.count { c -> c.matchesExam(it) }==1 }.forEach { e->
        TextButton({inspect(e)},contentPadding=PaddingValues(0.dp)) {
            Text("考试  "+e.time.ifBlank { "时间待定" }+"  "+e.fields["cdmc"].orEmpty()+"  ›")
        }
    }
}
