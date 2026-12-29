package com.sconance.cugschedule

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.core.app.ActivityScenario
import com.sconance.cugschedule.ui.PageLayout
import com.sconance.cugschedule.ui.fitPage
import com.sconance.cugschedule.ui.desktopAgent
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class BrowserLayoutTest {
    @Test fun wideGridAndPhoneLayoutPreservePage() = checkPage("jwgl.cug.edu.cn")

    @Test fun portalRequestsDesktopBeforePageScriptsRun() = checkPage("i.cug.edu.cn")

    private fun checkPage(host: String) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var web: WebView
            val ready = CountDownLatch(1)
            scenario.onActivity { activity ->
                web = WebView(activity)
                activity.setContentView(web)
                web.settings.apply {
                    userAgentString = desktopAgent(userAgentString)
                    javaScriptEnabled = true
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    builtInZoomControls = true
                }
                web.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) { ready.countDown() }
                }
                val columns = (1..7).joinToString("") { "<td>Day $it</td>" }
                web.loadDataWithBaseURL("https://$host/", """
                    <meta name="viewport" content="width=device-width,initial-scale=1,user-scalable=no">
                    <script>window.desktop = !/Mobile|Android/.test(navigator.userAgent)</script>
                    <body style="margin:0"><input id="term"><table style="width:1320px">
                    <tr>$columns</tr></table></body>
                """.trimIndent(), "text/html", "UTF-8", "https://$host/")
            }
            assertTrue(ready.await(15, TimeUnit.SECONDS))
            fun js(script: String): String {
                val done = CountDownLatch(1)
                var response = ""
                scenario.onActivity { web.evaluateJavascript(script) { response = it; done.countDown() } }
                assertTrue(done.await(5, TimeUnit.SECONDS))
                return response
            }
            fun expect(script: String) {
                repeat(40) {
                    if (js(script) == "true") return
                    Thread.sleep(100)
                }
                fail("Viewport mismatch: " + js("[innerWidth,visualViewport.width,visualViewport.scale,document.documentElement.scrollWidth,location.hostname,document.querySelector('meta').content]"))
            }
            assertEquals("true", js("window.desktop"))
            js("document.querySelector('input').value='kept'")
            scenario.onActivity { web.fitPage(PageLayout.AUTO) }
            expect("visualViewport.width + 3 >= document.querySelector('table').getBoundingClientRect().right")
            // Wait for the second viewport pass to reach the native WebView before zooming.
            expect("document.querySelector('meta').content.startsWith('width=1320,')")
            val drawn = CountDownLatch(1)
            scenario.onActivity {
                web.postVisualStateCallback(1L, object : WebView.VisualStateCallback() {
                    override fun onComplete(requestId: Long) { drawn.countDown() }
                })
            }
            assertTrue(drawn.await(5, TimeUnit.SECONDS))
            scenario.onActivity { web.zoomBy(1.6f) }
            expect("visualViewport.width < 1100")
            scenario.onActivity { web.fitPage(PageLayout.AUTO) }
            expect("visualViewport.width >= 1317")
            scenario.onActivity { web.fitPage(PageLayout.PHONE) }
            expect("Math.abs(visualViewport.scale - 1) < 0.02")
            scenario.onActivity { web.fitPage(PageLayout.DESKTOP) }
            expect("visualViewport.width >= 1317")
            assertEquals("true", js("document.querySelector('input').value==='kept'"))
            scenario.onActivity { web.destroy() }
        }
    }
}
