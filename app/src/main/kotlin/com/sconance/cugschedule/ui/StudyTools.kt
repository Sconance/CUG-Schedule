package com.sconance.cugschedule.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.actualLessons
import com.sconance.cugschedule.importer.Exam
import com.sconance.cugschedule.importer.timed
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

internal fun Context.noteSync(id:String, summary:String) {
    val prefs=getSharedPreferences("school-history",0)
    val date=LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    val rows=listOf("$date  $summary")+prefs.getString(id,"").orEmpty().lines().filter(String::isNotBlank)
    prefs.edit { putString(id,rows.take(10).joinToString("\n")) }
}

@Composable
internal fun SyncRow(id:String,label:String,refresh:()->Unit) {
    val context=LocalContext.current
    var history by remember(id) { mutableStateOf(false) }
    val log=remember(id) { context.getSharedPreferences("school-history",0).getString(id,"").orEmpty() }
    HorizontalDivider()
    TextButton(refresh,Modifier.fillMaxWidth()) { Text("↻  $label") }
    if(log.isNotBlank()) TextButton({history=!history}) { Text("上次同步  "+log.take(16)+if(history)"  ▴" else "  ▾") }
    if(history) Text(log,Modifier.padding(12.dp),style=MaterialTheme.typography.bodySmall)
}

@Composable
internal fun AliasDialog(lesson:Lesson,options:DisplayOptions,close:()->Unit,save:(DisplayOptions)->Unit) {
    val room=lesson.room.orEmpty()
    var title by remember { mutableStateOf(options.names[lesson.name].orEmpty()) }
    var place by remember { mutableStateOf(options.rooms[room].orEmpty()) }
    fun changed(map:Map<String,String>,key:String,value:String)=
        if(value.isBlank() || key.isBlank()) map-key else map+(key to value.trim())
    AlertDialog(onDismissRequest=close,title={ Text("显示简称") },text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(lesson.name)
            OutlinedTextField(title,{title=it.take(30)},label={Text("课程简称")},singleLine=true)
            if(room.isNotBlank()) {
                Text(room)
                OutlinedTextField(place,{place=it.take(30)},label={Text("教室简称")},singleLine=true)
            }
            Text("留空恢复原名，适用于本表同名课程和教室",style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton={TextButton({save(options.copy(names=changed(options.names,lesson.name,title),rooms=changed(options.rooms,room,place)))}){Text("保存")}},
    dismissButton={TextButton(close){Text("取消")}})
}

private data class Hit(val title:String,val info:String,val day:LocalDate?,val terms:String,val course:String?=null,val exam:Exam?=null)

@Composable
internal fun StudySearch(week:WeekSchedule, exams:List<Exam>, linked:List<Exam>, options:DisplayOptions,today:LocalDate,
                         close:()->Unit,jump:(LocalDate)->Unit,detail:(String)->Unit,inspect:(Exam)->Unit) {
    var query by remember { mutableStateOf("") }
    val index by produceState<List<Hit>?>(null,week.courses,week.term,week.campus,exams,options,today) {
        value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            buildList {
                week.courses.forEach { course ->
                    val d=course.details
                    val terms=listOfNotNull(d.name,options.names[d.name],d.teacher,d.info.code,d.info.teachingClass).joinToString(" ")
                    val lessons=course.actualLessons(week.term)
                    if(lessons.isEmpty()) add(Hit(d.name,"查看课程",null,terms,course.id))
                    lessons.forEach { l ->
                        val room=l.room.orEmpty()
                        val time=l.slot().time(week.campus)?.start?.toString().orEmpty()
                        add(Hit(d.name,listOfNotNull(l.date.toString(),time,room,l.teacher).joinToString("  "),l.date,
                            terms+" "+room+" "+options.rooms[room].orEmpty(),course.id))
                    }
                }
                exams.forEach { e ->
                    val room=e.fields["cdmc"].orEmpty()
                    add(Hit("考试 · "+e.name,e.time+"  "+room,e.timed()?.date,listOfNotNull(e.name,room,options.names[e.name],options.rooms[room],e.fields["kch"],e.fields["ksmc"]).joinToString(" "),exam=e))
                }
            }.sortedWith(compareBy<Hit> { it.day==null }.thenBy { (it.day ?: today)<today }
                .thenBy { kotlin.math.abs((it.day ?: today).toEpochDay()-today.toEpochDay()) }.thenBy { it.info })
        }
    }
    FormPageDialog(onDismissRequest=close,title={Text("搜索课程与考试")},confirmButton={TextButton(close){Text("关闭")}},text={
        Column {
            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("名称、简称、教师、地点或课程代码")})
            val results=remember(index,query) { index.orEmpty().filter { it.terms.contains(query.trim(),true) } }
            if(index==null) LinearProgressIndicator() else if(results.isEmpty()) Text("没有匹配的安排")
            LazyColumn(Modifier.heightIn(max=390.dp)) {
                items(results) { h ->
                    TextButton({
                        close()
                        when {
                            h.exam!=null && (h.exam !in linked || !options.showExams) -> inspect(h.exam)
                            h.day!=null && week.term.displayWeek(h.day) in week.term.browsingWeeks -> jump(h.day)
                            h.exam!=null -> inspect(h.exam)
                            h.course!=null -> detail(h.course)
                        }
                    },Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(h.title)
                            Text(h.info,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    })
}
