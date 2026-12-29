package com.sconance.cugschedule

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.core.app.ActivityScenario
import com.sconance.cugschedule.contract.ImportError
import com.sconance.cugschedule.importer.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ExamPageTest {
    @Test fun extractRenderedRowsWithoutNetwork() {
        val done = CountDownLatch(1)
        var json = ""
        val fields = examFields.keys.reversed().joinToString("") {
            "<td aria-describedby='tabGrid_$it'>" + (if (it == "ksbz") "&nbsp;" else "样例$it") + "</td>"
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val view = WebView(activity)
                activity.setContentView(view)
                view.settings.blockNetworkLoads = true
                view.settings.javaScriptEnabled = true
                view.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(v: WebView, url: String) {
                        v.evaluateJavascript(examScript) { json = it; done.countDown() }
                    }
                }
                val base = "https://jwgl.cug.edu.cn/"
                view.loadDataWithBaseURL(base, """
                    <div id="tabGrid_kssj">考试时间</div>
                    <table id="tabGrid"><tr>$fields</tr></table>
                    <div>共 1 页<span id="next_pager"></span></div>1 - 1 共 1 条
                """, "text/html", "UTF-8", base)
            }
            assertTrue(done.await(15, TimeUnit.SECONDS))
            val rows = parseExams(json)
            assertEquals(17, rows.single().fields.size)
            assertEquals("样例zwh", rows.single().fields["zwh"])
            assertEquals("", rows.single().fields["ksbz"])
            assertEquals(rows, parseExams(encodeExams(rows)))
            for (key in listOf("pages", "total")) {
                val partial = JSONObject(json).put(key, 2).toString()
                assertTrue(runCatching { parseExams(partial) }.exceptionOrNull() is ImportError)
            }
        }
    }
}
