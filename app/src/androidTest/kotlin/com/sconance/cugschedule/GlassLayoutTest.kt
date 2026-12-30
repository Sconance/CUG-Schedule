package com.sconance.cugschedule

import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.sconance.cugschedule.data.DemoScheduleRepository
import com.sconance.cugschedule.presentation.ScheduleUiState
import com.sconance.cugschedule.presentation.WeekContent
import com.sconance.cugschedule.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassLayoutTest {
    @Test fun preferredCampusRoundTrip() {
        val prefs = InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("campus-test", 0)
        try {
            prefs.edit().clear().apply()
            assertTrue(prefs.preferredCampus() == com.sconance.cugschedule.contract.Campus.NANWANGSHAN)
            prefs.edit().putString("defaultCampus", "FUTURE_CITY").apply()
            assertTrue(prefs.preferredCampus() == com.sconance.cugschedule.contract.Campus.FUTURE_CITY)
        } finally { prefs.edit().clear().apply() }
    }

    @Test fun mixedWeekShowsStableDateAndSeason() {
        val repo = DemoScheduleRepository()
        val week = runBlocking { repo.loadWeek("demo", 4) }
        val state = ScheduleUiState(listOf(week.term), week.term, 4, WeekContent.Ready(week),
            week.monday, catalog = repo.catalog())
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    CugTheme {
                        CompositionLocalProvider(LocalGlass provides true) {
                            MainPage(false, {}) { ScheduleScreen(state, {}) }
                        }
                    }
                }
            }
            val labels = mutableListOf<String>()
            fun visit(node: android.view.accessibility.AccessibilityNodeInfo) {
                node.text?.let { labels.add(it.toString()) }
                node.contentDescription?.let { labels.add(it.toString()) }
                repeat(node.childCount) { node.getChild(it)?.let(::visit) }
            }
            val deadline = android.os.SystemClock.uptimeMillis() + 5000L
            while (android.os.SystemClock.uptimeMillis() < deadline) {
                labels.clear()
                automation.rootInActiveWindow?.let(::visit)
                if (labels.any { "启用冬季作息" in it }) break
                android.os.SystemClock.sleep(100)
            }
            val summary = labels.take(30).joinToString()
            assertTrue(summary, "今日" in labels)
            assertTrue(summary, labels.any { "第4周" in it } && labels.none { "09/28–10/04" in it })
            assertTrue(summary, labels.any { "启用冬季作息" in it })
        }
    }
}
