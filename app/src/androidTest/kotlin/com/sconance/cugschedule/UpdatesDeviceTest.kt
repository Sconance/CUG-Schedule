package com.sconance.cugschedule

import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.ui.*
import org.junit.Assert.*
import org.junit.Test

class UpdatesDeviceTest {
    @Test fun cachedDateSurvivesStaleOrMalformedResponses() {
        val prefs = InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("test-updates", 0)
        prefs.edit().clear().apply()
        try {
            assertEquals(bundledSemester, prefs.semesterDefault())
            val newer = prefs.acceptSemester("""{"revision":4,"startDate":"2027-03-01"}""")
            assertEquals("2027-03-01", newer.start.toString())
            prefs.acceptSemester("""{"revision":3,"startDate":"2026-08-31"}""")
            assertTrue(runCatching { prefs.acceptSemester("{}") }.isFailure)
            assertEquals(newer, prefs.semesterDefault())
        } finally { prefs.edit().clear().apply() }
    }

    @Test fun updatePromptContainsReleaseNotesAndBothChoices() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    CugTheme {
                        UpdateHost({ Release("v99.0.0", "测试更新内容") }, { error("offline") }) { }
                    }
                }
            }
            val labels = mutableListOf<String>()
            fun visit(node: android.view.accessibility.AccessibilityNodeInfo) {
                node.text?.let { labels.add(it.toString()) }
                repeat(node.childCount) { node.getChild(it)?.let(::visit) }
            }
            val deadline = android.os.SystemClock.uptimeMillis() + 6000L
            while (android.os.SystemClock.uptimeMillis() < deadline) {
                labels.clear()
                automation.rootInActiveWindow?.let(::visit)
                if (labels.containsAll(listOf("测试更新内容", "稍后再说", "前往更新"))) return@use
                android.os.SystemClock.sleep(100)
            }
            fail(labels.toString())
        }
    }
}
