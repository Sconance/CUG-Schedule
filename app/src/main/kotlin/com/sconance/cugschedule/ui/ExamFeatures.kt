package com.sconance.cugschedule.ui

import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.createBitmap
import androidx.compose.runtime.*
import com.sconance.cugschedule.importer.*
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.ExamTable
import java.time.*
import java.io.OutputStream

internal fun List<Exam>.chronological() = sortedBy { e -> e.timed()?.let { it.date.atTime(it.start) } ?: LocalDateTime.MAX }

internal fun List<Exam>.visibleExams(now:LocalDateTime,filter:Int,query:String, ordered:Boolean=false):List<Exam> =
    (if(ordered) this else chronological()).filter { e ->
        val t=e.timed()
        val matches=query.isBlank() || listOf("kcmc","kch","cdmc","ksmc","cdxqmc").any { e.fields[it].orEmpty().contains(query.trim(),true) }
        matches && when(filter) {
            1 -> t!=null && t.date.atTime(t.end)>now
            2 -> t!=null && t.date.atTime(t.end)<=now
            3 -> t==null
            else -> true
        }
    }

@Composable
internal fun ShareExams(book:ExamTable,rows:List<Exam>,close:()->Unit) {
    val week=remember(book,rows) {
        val dates=rows.mapNotNull { it.timed()?.date }
        val monday=(dates.minOrNull() ?: LocalDate.now()).with(DayOfWeek.MONDAY)
        val term=Term(book.id,monday,(((dates.maxOrNull() ?: monday).toEpochDay()-monday.toEpochDay())/7+1).toInt())
        WeekSchedule(term,1,monday,Campus.NANWANGSHAN,emptyList())
    }
    ShareScreen(Timetable(book.name,week.term,week.campus),week,rows,examOnly=true,close=close)
}

internal fun examPoster(out:OutputStream,name:String,rows:List<Exam>,rooms:Boolean,scale:Int=1) {
    val step=minOf(210,12000/rows.size.coerceAtLeast(1)).coerceAtLeast(1)
    val bitmap=createBitmap(1440/scale,(280+rows.size*step+scale-1)/scale)
    try {
        val canvas=Canvas(bitmap).apply { scale(1f/scale,1f/scale) }
        canvas.drawColor(0xffeef4fb.toInt())
        val paint=TextPaint(Paint.ANTI_ALIAS_FLAG)
        fun text(s:String,x:Float,y:Float,size:Float,width:Float,accent:Boolean=false) {
            paint.color=if(accent) 0xff2856ab.toInt() else 0xff172943.toInt()
            paint.textSize=size
            paint.isFakeBoldText=accent
            canvas.drawText(TextUtils.ellipsize(s,paint,width,TextUtils.TruncateAt.END).toString(),x,y,paint)
        }
        text(name,64f,108f,62f,1312f,true)
        text("考试安排   ·   ${rows.size} 场",64f,180f,36f,1312f)
        rows.forEachIndexed { i,e ->
            val y=230f+i*step
            paint.color=Color.WHITE
            canvas.drawRoundRect(40f,y,1400f,y+step*.94f,24f,24f,paint)
            val fs=minOf(42f,step*.24f)
            text(e.name,74f,y+step*.37f,fs,1280f,true)
            text(e.time.ifBlank { "时间待定" },74f,y+step*.75f,fs*.84f,if(rooms) 700f else 1280f)
            if(rooms) text(listOf("cdxqmc","cdmc").mapNotNull { e.fields[it] }.joinToString(" "),805f,y+step*.75f,fs*.8f,540f)
        }
        check(bitmap.compress(Bitmap.CompressFormat.PNG,100,out))
    } finally { bitmap.recycle() }
}
