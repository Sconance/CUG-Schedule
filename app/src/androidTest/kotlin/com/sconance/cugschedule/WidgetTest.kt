package com.sconance.cugschedule

import android.appwidget.*
import android.content.*
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.sconance.cugschedule.ui.*
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class WidgetTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun layoutsAndSettings() = runBlocking {
        val prefs = context.getSharedPreferences("widget-test-options", 0)
        val selected = DisplayOptions(gridLines = true, timeline = true, highlight = true, fade = true, wallTheme = true,
            mask = 40, brightness = 85, blur = 4, opacity = 80, scheme = 3)
        selected.save(prefs)
        assertEquals(selected, prefs.options())
        val repo = com.sconance.cugschedule.data.DemoScheduleRepository()
        val week = repo.loadWeek("demo", 1)
        for (kind in WidgetKind.entries) {
            val style = WidgetStyle(null, 0xff133255.toInt(), 0, 10)
            val (bitmap, title) = drawScheduleWidget(kind, week, week.monday.atTime(8, 0),
                selected.resolved(week.courses), style, 300, 300, 3f)
            assertTrue(title.isNotBlank())
            assertEquals(0, bitmap.getPixel(0, 0))
            assertTrue(bitmap.byteCount < 1800000)
        }
    }

    @Test fun agendaPagesAndStyle() = runBlocking {
        val style = WidgetStyle(null, android.graphics.Color.WHITE, 88, 14, 115, 7, true)
        style.save(context, -777)
        try {
            assertEquals(style, widgetStyle(context, -777))
            val week = com.sconance.cugschedule.data.DemoScheduleRepository().loadWeek("demo", 1)
            val now = week.monday.atTime(8, 0)
            var pages = 0
            val first = drawScheduleWidget(WidgetKind.AGENDA, week, now, DisplayOptions(), style, 300, 125, 2f) { pages = it }
            assertTrue(pages >= 3)
            val last = drawScheduleWidget(WidgetKind.AGENDA, week, now, DisplayOptions(), style, 300, 125, 2f, page = pages - 1)
            assertFalse(first.first.sameAs(last.first))
        } finally {
            context.deleteSharedPreferences("widget--777")
        }
    }

    @Test fun hostReceivesUpdates() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("host") == "true")
        val manager = AppWidgetManager.getInstance(context)
        val host = AppWidgetHost(context, 872)
        try {
            for (kind in WidgetKind.entries) {
                val id = host.allocateAppWidgetId()
                assertTrue(manager.bindAppWidgetIdIfAllowed(id, ComponentName(context, kind.provider)))
                val data = manager.getAppWidgetInfo(id)
                assertEquals(WidgetSettings::class.java.name, data.configure.className)
                val latch = java.util.concurrent.CountDownLatch(1)
                val deadline = android.os.SystemClock.uptimeMillis() + 6000
                val inst = InstrumentationRegistry.getInstrumentation()
                inst.runOnMainSync {
                    val view = host.createView(context, id, data)
                    host.startListening()
                    view.postInvalidate()
                    context.sendBroadcast(widgetRefresh(context))
                    val handler = android.os.Handler(android.os.Looper.getMainLooper())
                    handler.postDelayed(object : Runnable {
                        override fun run() {
                            val image = view.findViewById<android.widget.ImageView>(R.id.widget_image)
                            if (image?.drawable != null) latch.countDown()
                            else if (latch.count > 0 && android.os.SystemClock.uptimeMillis() < deadline) handler.postDelayed(this, 100)
                        }
                    }, 120)
                }
                assertTrue(kind.name, latch.await(6, java.util.concurrent.TimeUnit.SECONDS))
                val settings = inst.startActivitySync(Intent(context, WidgetSettings::class.java)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                try {
                    assertTrue(settings is WidgetSettings)
                    inst.waitForIdleSync()
                    assertFalse(settings.isFinishing)
                } finally {
                    inst.runOnMainSync { settings.finish() }
                }
                host.stopListening()
            }
        } finally { host.deleteHost() }
    }
}
