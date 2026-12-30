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

    @Test fun manualModeDoesNotFetchUntilRequested() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("updates", 0)
        val old = prefs.all["automatic"] as? Boolean
        val calls = java.util.concurrent.CountDownLatch(2)
        prefs.edit().putBoolean("automatic", false).apply()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val ready = java.util.concurrent.CountDownLatch(1)
                lateinit var session: UpdateSession
                scenario.onActivity { activity ->
                    activity.setContent {
                        CugTheme {
                            UpdateHost({ calls.countDown(); null }, { calls.countDown(); bundledSemester }) {
                                val current = LocalUpdates.current
                                androidx.compose.runtime.SideEffect { session = current; ready.countDown() }
                            }
                        }
                    }
                }
                assertTrue(ready.await(10, java.util.concurrent.TimeUnit.SECONDS))
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                assertEquals(2L, calls.count)
                scenario.onActivity { session.checkNow() }
                assertTrue(calls.await(5, java.util.concurrent.TimeUnit.SECONDS))
            }
        } finally {
            val edit = prefs.edit()
            if (old == null) edit.remove("automatic") else edit.putBoolean("automatic", old)
            edit.apply()
        }
    }

    @Test fun updatePromptContainsReleaseNotesAndBothChoices() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    CugTheme {
                        UpdateHost({ Release("v99.0.0", "测试更新内容", ApkAsset("https://github.com/", 1234, "0".repeat(64))) }, { error("offline") }, askBeforeNetwork = false) { }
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
                if (labels.containsAll(listOf("测试更新内容", "稍后再说", "立即更新"))) return@use
                android.os.SystemClock.sleep(100)
            }
            fail(labels.toString())
        }
    }
}
