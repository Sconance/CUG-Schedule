package com.sconance.cugschedule

import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.test.core.app.ActivityScenario
import com.sconance.cugschedule.importer.Exam
import com.sconance.cugschedule.importer.examFields
import com.sconance.cugschedule.ui.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ExamViewsTest {
    @Test fun bothLayoutsWithBottomBarAndUnscheduledRows() {
        val rows = listOf("2027-01-03(09:00-11:00)", "2027-01-04(14:30-16:30)", "待定").map { value ->
            Exam(examFields.keys.associateWith { if (it == "kssj") value else "示例" })
        }
        val groups = examWeeks(rows)
        assertEquals(listOf(LocalDate.of(2026,12,28), LocalDate.of(2027,1,4)), groups.keys.toList())
        val weekly = mutableStateOf(false)
        val first = CountDownLatch(1)
        val second = CountDownLatch(1)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    MaterialTheme {
                        MainPage(true, {}) {
                            if (weekly.value) {
                                Box(Modifier.fillMaxSize().onGloballyPositioned {
                                    if (it.size.height > 0) second.countDown()
                                }) { ExamWeek(rows, {}, {}) }
                            } else {
                                Box(Modifier.fillMaxSize().onGloballyPositioned {
                                    if (it.size.width > 0) first.countDown()
                                }) { ExamRows(rows, inspect = {}) }
                            }
                        }
                    }
                }
            }
            assertTrue(first.await(10, TimeUnit.SECONDS))
            scenario.onActivity { weekly.value = true }
            assertTrue(second.await(10, TimeUnit.SECONDS))
        }
    }
}
