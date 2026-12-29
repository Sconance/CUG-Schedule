package com.sconance.cugschedule

import android.content.Context
import android.graphics.BitmapFactory
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.export.*
import com.sconance.cugschedule.ui.*
import com.sconance.cugschedule.importer.Exam
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate

class PosterTest {
    @Test fun rendersFullWeekAndGrantsReadableUri() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val date = LocalDate.of(2026, 9, 7)
        val lessons = listOf("高等数学", "计算机网络", "大学英语", "地球科学概论", "算法设计与分析", "实验课", "晚课").mapIndexed { i, name ->
            val first = listOf(1,3,5,1,7,5,11)[i]
            Lesson("id$i","id$i",name,date.plusDays(i.toLong()),first,first+1,"公教2-301","李老师")
        }
        val week = WeekSchedule(Term("a",date,18),1,date,Campus.FUTURE_CITY,lessons)
        val exam = Exam(mapOf("kcmc" to "期末考试","kssj" to "2026-09-09(09:30-11:00)", "cdmc" to "A101"))
        val file = File(context.cacheDir, "schedule-share/test.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { writePoster(it, "秋季学期", week, week.exportEvents(listOf(exam),false,true,true),DisplayOptions()) }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files",file,"课表.png")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it,null,bounds) }
        assertEquals(2160, bounds.outWidth)
        assertTrue(bounds.outHeight > 3000)
    }
}
