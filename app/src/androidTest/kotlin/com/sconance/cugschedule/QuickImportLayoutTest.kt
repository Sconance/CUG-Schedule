package com.sconance.cugschedule

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.importer.*
import com.sconance.cugschedule.presentation.ScheduleUiState
import com.sconance.cugschedule.ui.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate

class QuickImportLayoutTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation = instrumentation.uiAutomation

    private fun confirm(page: String, label: String) {
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.text?.toString() == label) return node
            repeat(node.childCount) { node.getChild(it)?.let(::find)?.let { found -> return found } }
            return null
        }
        repeat(65) {
            SystemClock.sleep(100)
            var node = automation.rootInActiveWindow?.let(::find) ?: return@repeat
            while (!node.isClickable) node = node.parent ?: return@repeat
            if (!node.isEnabled || !node.isVisibleToUser) return@repeat
            val bounds = Rect().also(node::getBoundsInScreen)
            SystemClock.sleep(650)
            val screen = automation.takeScreenshot()
            assertTrue(bounds.toString(), Rect(0, 0, screen.width, screen.height).contains(bounds))
            File(instrumentation.targetContext.cacheDir, "quick-$page.png").outputStream().use {
                screen.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            screen.recycle()
            assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            instrumentation.waitForIdleSync()
            return
        }
        fail("Missing visible action: $label")
    }

    private fun typeName(name: String) {
        fun input(node: AccessibilityNodeInfo): Boolean {
            if (node.isEditable) return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, name)
            })
            return (0 until node.childCount).any { node.getChild(it)?.let(::input) == true }
        }
        repeat(40) {
            SystemClock.sleep(100)
            if (automation.rootInActiveWindow?.let(::input) == true) return
        }
        fail("Missing name field")
    }

    @Test fun newTableUsesTermDefaults() {
        val source = quickCourseSource(JSONObject("""{"kbList":[{"kcmc":"大学英语","xqj":"1","jcs":"1-2","zcd":"1-16周"}]}"""),2026,1)
        var target: ImportTarget? = null
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent { CugTheme { TargetScreen(ScheduleUiState(), {}, source) { target = it } } } }
            confirm("choose-course", "新建课表")
            typeName("我的课程")
            confirm("course", "确认导入")
            val table = (target as ImportTarget.New).table
            assertEquals("我的课程", table.name)
            assertEquals(20, table.weekCount)
        }
    }

    @Test fun newExamTableDoesNotAutoLinkEvenWhenSemesterMatches() {
        val rows = quickExams(JSONObject("""{"totalCount":1,"items":[{"kcmc":"高等数学","kssj":"2026-12-31 (19:00-21:00)"}]}"""),2026,1)
        val other = Timetable("春季", Term("spring", LocalDate.of(2027,3,1),20), Campus.FUTURE_CITY)
        val matching = Timetable("秋季", Term("fall", LocalDate.of(2026,8,31),20), Campus.NANWANGSHAN)
        var links: Set<String>? = null
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent { CugTheme {
                ExamDestination(emptyList(), listOf(other, matching), other, null, rows, {}) { links = it.targets }
            } } }
            confirm("choose-exam", "新建考试表")
            typeName("独立考试")
            confirm("exam", "确认导入")
            assertEquals(emptySet<String>(), links)
        }
    }

    @Test fun bottomActionsRemainAccessible() {
        var kind: QuickKind? = null
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent { CugTheme {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.weight(1f))
                    ImportBar(true, {}, { kind = it })
                }
            } } }
            confirm("bar", "一键导入\n考试")
            assertEquals(QuickKind.EXAMS, kind)
        }
    }

    @Test fun choosingExistingExamTablePreservesLinks() {
        val rows = quickExams(JSONObject("""{"totalCount":1,"items":[{"kcmc":"大学英语","kssj":"2026-12-30 (14:00-16:00)"}]}"""),2026,1)
        val table = Timetable("秋季", Term("fall", LocalDate.of(2026,8,31),20), Campus.NANWANGSHAN)
        val existing = com.sconance.cugschedule.data.ExamTable("期末安排", emptyList(), setOf(table.id))
        var result: com.sconance.cugschedule.data.ExamTable? = null
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent { CugTheme {
                ExamDestination(listOf(existing), listOf(table), table, null, rows, {}) { result = it }
            } } }
            confirm("existing-exam", "期末安排")
            confirm("sync-exam", "确认同步")
            assertEquals(existing.id, result?.id)
            assertEquals(existing.targets, result?.targets)
            assertEquals(rows, result?.rows)
        }
    }
}
