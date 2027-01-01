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
    @Test fun readCourseInfoFromVisiblePage() {
        val json = render(currentPageScript, """
            <table id="kbgrid_table1"><tr><td id="1-1"><div class="timetable_con">
            <span class="title">示例课程*</span>
            <p><i title="节/周"></i>(1-2节)1-3周</p>
            <p><i title="学分"></i>2.5学分</p><p>课程代码：001A</p>
            <p><i title="教学班组成"></i>行政班</p><p><i title="教学班名称"></i>示例-01</p>
            <p><i title="考核方式"></i>考查</p><p>备注：带教材</p>
            </div></td></tr></table>
        """)
        val row = JSONObject(json).getJSONArray("rows").getJSONObject(0)
        assertEquals("2.5学分", row.getString("credits"))
        assertEquals("001A", row.getString("code"))
        assertEquals("示例-01", row.getString("teachingClass"))
        assertEquals("考查", row.getString("assessment"))
        assertEquals("带教材", row.getString("notes"))
    }

    @Test fun quickImportReadsTermAndPaginatesInsideOfflineWebView() {
        val result = render("""
            (function() {
                const term = $QUICK_CONTEXT;
                return {term, state:window.testResult};
            })()
        """, """
            <body>2026-2027 学年 第二学期
            <script>
              const path='/jwglxt/kwgl/kscx_cxXsksxxIndex.html';
              performance.getEntriesByType=()=>[{name:location.origin+path+'?gnmkdm=N358105&doType=query'}];
              window.fetch=async (url, request)=>{
                if (request.body.get('xnm')!=='2026' || request.body.get('xqm')!=='12') throw Error('学期错误');
                const n=request.body.get('queryModel.currentPage');
                return new Response(JSON.stringify({items:[{kcmc:'考试'+n,xh_id:'sensitive'}],totalCount:2,totalPage:2}),
                  {headers:{'Content-Type':'application/json'}});
              };
              ${quickRequest(QuickKind.EXAMS,2026,2,"/jwglxt/kwgl/kscx_cxXsksxxIndex.html","testResult")}
            </script></body>
        """, QUICK_PAGE)
        val json = JSONObject(result)
        assertEquals(2, json.getJSONObject("term").getInt("semester"))
        assertTrue(json.getJSONObject("term").getString("exam").endsWith("Index.html"))
        assertEquals(2, json.getJSONObject("state").getJSONObject("data").getJSONArray("items").length())
        assertFalse(result.contains("sensitive"))
    }

    private fun render(script: String, html: String, base: String = "https://jwgl.cug.edu.cn/"): String {
        val done = CountDownLatch(1)
        var json = ""
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val view = WebView(activity)
                activity.setContentView(view)
                view.settings.blockNetworkLoads = true
                view.settings.javaScriptEnabled = true
                view.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(v: WebView, url: String) {
                        v.evaluateJavascript(script) { json = it; done.countDown() }
                    }
                }
                view.loadDataWithBaseURL(base, html, "text/html", "UTF-8", base)
            }
            assertTrue(done.await(15, TimeUnit.SECONDS))
        }
        return json
    }

    @Test fun extractRenderedRowsWithoutNetwork() {
        val fields = examFields.keys.reversed().joinToString("") {
            "<td aria-describedby='tabGrid_$it'>" + (if (it == "ksbz") "&nbsp;" else "样例$it") + "</td>"
        }
        val json = render(currentPageScript, """
            <div id="tabGrid_kssj">考试时间</div>
            <table id="tabGrid"><tr>$fields</tr></table>
            <div>共 1 页<span id="next_pager"></span></div>1 - 1 共 1 条
        """)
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
