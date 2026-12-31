package com.sconance.cugschedule

import android.app.NotificationManager
import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.importer.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class ReminderDeviceTest {
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    private fun await(condition:()->Boolean) {
        repeat(60) { if(condition()) return;Thread.sleep(100) }
        fail("Notification state timed out")
    }
    @Test fun digestDeliveredOnce() {
        val manager=context.channelsReady()
        org.junit.Assume.assumeTrue(manager.areNotificationsEnabled())
        val prefs=context.noticePrefs()
        val history=context.getSharedPreferences("notice-history",0)
        val old=context.rules().values
        val now=LocalDateTime.now().withSecond(0).withNano(0)
        val key="digest/"+now.toLocalDate()
        val snapshot=history.all.filterKeys { it==key || it=="checked" }
        try {
            history.edit().remove("checked").remove(key).apply()
            prefs.edit().putString(DIGEST,"1").putString("at",now.toLocalTime().toString()).apply()
            context.scheduleNotices()
            await { manager.activeNotifications.any { it.tag==DIGEST } }
            manager.cancel(DIGEST,1)
            context.scheduleNotices()
            Thread.sleep(700)
            assertFalse(manager.activeNotifications.any { it.tag==DIGEST })
        } finally {
            manager.cancel(DIGEST,1)
            prefs.edit().clear().apply { old.forEach { (k,v)->putString(k,v) } }.apply()
            history.edit().remove("checked").remove(key).apply { snapshot.forEach { (k,v)-> putLong(k,v as Long) } }.apply()
            context.scheduleNotices()
        }
    }
    @Test fun independentChannelsCountdownAndDismissal() {
        val manager=context.channelsReady()
        org.junit.Assume.assumeTrue(manager.areNotificationsEnabled())
        assertEquals(4,channels.keys.map { manager.getNotificationChannel(it).id }.distinct().size)
        val book=ExamBook(context)
        val now=LocalDateTime.now().withSecond(0).withNano(0)
        val exam=Exam(examFields.keys.associateWith {
            when(it) {
                "kcmc" -> "测试考试"
                "xnmc" -> "2026-2027"
                "xqmmc" -> "1"
                "kssj" -> "${now.plusDays(1).toLocalDate()}(10:00-12:00)"
                else -> ""
            }
        })
        val entry=ExamTable("测试",listOf(exam),emptySet())
        val prefs=context.noticePrefs()
        val old=context.rules().values
        fun countdown()=manager.activeNotifications.find { it.tag==TIMER }
        try {
            book.save(entry)
            prefs.edit().putString(TIMER,"1").putString("books",entry.id).putString("before","1").apply()
            context.scheduleNotices()
            await { countdown()!=null }
            val n=countdown()!!.notification
            assertEquals(TIMER,n.channelId)
            assertTrue(n.extras.getBoolean(android.app.Notification.EXTRA_SHOW_CHRONOMETER))
            n.deleteIntent.send()
            await { countdown()==null && context.rules()["dismiss"]==entry.events().single().id }
            context.scheduleNotices()
            Thread.sleep(600)
            assertNull(countdown())
            context.showNotice(CLASS,"测试","教室",test=true)
            await { manager.activeNotifications.any { it.tag=="preview" && it.notification.channelId==CLASS } }
        } finally {
            manager.cancel("preview",1)
            book.remove(entry.id)
            prefs.edit().clear().apply { old.forEach { (k,v)->putString(k,v) } }.apply()
            context.scheduleNotices()
        }
    }
}
