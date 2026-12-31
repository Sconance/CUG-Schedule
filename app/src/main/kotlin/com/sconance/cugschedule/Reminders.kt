package com.sconance.cugschedule

import android.app.*
import android.content.*
import android.os.Build
import androidx.core.content.edit
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.*

internal fun Context.scheduleNotices() = sendBroadcast(Intent(this, ReminderReceiver::class.java))
internal fun Context.precise() = Build.VERSION.SDK_INT < 31 || getSystemService(AlarmManager::class.java)!!.canScheduleExactAlarms()
internal fun Context.channelsReady(): NotificationManager {
    val m = getSystemService(NotificationManager::class.java)!!
    m.createNotificationChannels(channels.map { (key,name) ->
        NotificationChannel(key,name,when(key) {
            TIMER -> NotificationManager.IMPORTANCE_LOW
            EXAM -> NotificationManager.IMPORTANCE_HIGH
            else -> NotificationManager.IMPORTANCE_DEFAULT
        })
    })
    return m
}
private val lock = Mutex()
private val workers = CoroutineScope(SupervisorJob()+Dispatchers.IO)
private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
private fun Context.signal(action: String,id: String=""): PendingIntent =
    PendingIntent.getBroadcast(this,0,Intent(this,ReminderReceiver::class.java).setAction("$action/$id"), FLAGS)
internal fun Context.detail(e: Entry): PendingIntent = PendingIntent.getActivity(this,0,
    Intent(this,MainActivity::class.java).setAction("com.sconance.cugschedule.detail")
        .setData(android.net.Uri.Builder().scheme("cugschedule").authority("event").appendPath(e.source).appendPath(e.id).build())
        .putExtra("source",e.source).putExtra("event",e.id).putExtra("course",e.course)
        .putExtra("date",e.start.toLocalDate().toString()), FLAGS)

internal fun Context.showNotice(kind: String, title: String, body: String, event: Entry?=null, test: Boolean=false, finished:Boolean=false) {
    val manager = channelsReady()
    if (!manager.areNotificationsEnabled()) return
    val b = Notification.Builder(this,kind).setSmallIcon(R.drawable.ic_notice)
        .setContentTitle(title).setContentText(body).setStyle(Notification.BigTextStyle().bigText(body))
        .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(kind!=TIMER || test || finished)
        .setContentIntent(event?.let { detail(it) } ?: PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),FLAGS))
    if (event!=null) {
        fun action(label:String,key:String) {
            b.addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?,label,signal(key,event.id)).build())
        }
        if (kind==TIMER) {
            b.setOnlyAlertOnce(true).setWhen(event.start.millis()).setUsesChronometer(true).setChronometerCountDown(true)
                .setDeleteIntent(signal("dismiss",event.id))
            action("关闭本场倒计时","dismiss")
        } else {
            if (event.start>LocalDateTime.now().plusMinutes(5)) action("5 分钟后再提醒","later")
            action("忽略本次","skip")
        }
        b.setTimeoutAfter(((if (kind==TIMER) event.start else event.end).millis()-System.currentTimeMillis()).coerceAtLeast(1000))
    }
    manager.notify(if(finished) "exam-finished" else if(test) "preview" else if(kind==TIMER) TIMER else event?.id ?: kind,1,b.build())
}
internal fun LocalDateTime.millis() = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

internal fun Context.diagnostics()=getSharedPreferences("notice-diagnostics",0)
internal fun Context.checkNotices() {
    val d=diagnostics()
    if(d.getLong("wake",0)<=System.currentTimeMillis() || d.getBoolean("exact",false)!=precise() ||
        d.getBoolean("allowed",false)!=getSystemService(NotificationManager::class.java)!!.areNotificationsEnabled())
        scheduleNotices()
}
internal fun Context.testAlarm() {
    val a=getSystemService(AlarmManager::class.java)!!
    val at=System.currentTimeMillis()+60000
    diagnostics().edit { putLong("testing",at);remove("tested") }
    val pi=signal("test")
    try {
        if(precise()) a.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi)
        else a.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi)
    } catch(_:SecurityException) { a.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi) }
}
private fun Context.backup(at:Long) {
    getSystemService(AlarmManager::class.java)!!.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,signal("backup"))
}
private val generation=java.util.concurrent.atomic.AtomicLong()
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        val revision=if(intent.action==null) generation.incrementAndGet() else null
        workers.launch {
            val c=context.applicationContext
            try {
                if(revision!=null) delay(180)
                lock.withLock {
                    if(intent.action=="test/") {
                        c.showNotice(CLASS,"定时测试成功","系统已触发提醒",test=true)
                        c.diagnostics().edit { remove("testing");putLong("tested",System.currentTimeMillis()) }
                    }
                    else if(revision==null || revision==generation.get()) c.rebuild(intent.action.orEmpty())
                }
            }
            catch (e:Exception) {
                android.util.Log.w("Reminders","Schedule refresh failed",e)
                c.diagnostics().edit { putString("state","调度失败，5 分钟后重试"); remove("wake") }
                c.backup(System.currentTimeMillis()+300000)
            }
            finally { result.finish() }
        }
    }
}
private suspend fun Context.rebuild(command:String) {
    val prefs = noticePrefs()
    val history = getSharedPreferences("notice-history",0)
    val now = LocalDateTime.now()
    val alarm = getSystemService(AlarmManager::class.java)!!
    val wake = signal("wake")
    val manager = getSystemService(NotificationManager::class.java)!!
    val id = command.substringAfter("/")
    when(command.substringBefore("/")) {
        "dismiss" -> prefs.edit { putString("dismiss",id) }
        "later","skip" -> {
            manager.cancel(id,1)
            if(command.startsWith("skip/")) history.edit { remove("later/"+id) }
            history.edit { putLong(command,now.plusMinutes(5).millis()) }
        }
    }
    val requested=rules()
    val blocked=channelsReady().let { m->channels.keys.filter { m.getNotificationChannel(it)?.importance==0 } }
    val r=Rules(requested.values+blocked.associateWith { "0" })
    val diag=diagnostics()
    diag.edit { putBoolean("exact",precise());putBoolean("allowed",manager.areNotificationsEnabled()) }
    if (!r.enabled || !manager.areNotificationsEnabled()) {
        history.edit { remove("checked") }
        alarm.cancel(wake)
        alarm.cancel(signal("backup"))
        diag.edit { remove("wake");remove("next"); putString("state",if(requested.enabled) "系统通知或渠道已关闭" else "未启用提醒") }
        manager.activeNotifications.filter { it.notification.channelId in channels && it.tag!="preview" }
            .forEach { manager.cancel(it.tag,it.id) }
        return
    }
    if(r.paused(now.toLocalDate())) {
        val resume=LocalDate.parse(r["pauseEnd"]).plusDays(1).atStartOfDay().millis()
        manager.activeNotifications.filter { it.notification.channelId in channels && it.tag!="preview" }
            .forEach { manager.cancel(it.tag,it.id) }
        history.edit { putLong("checked",resume) }
        diag.edit { putLong("wake",resume);putLong("next",resume);putString("state","暂停至 "+r["pauseEnd"]) }
        try {
            if(precise()) alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,resume,wake)
            else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,resume,wake)
        } catch(_:SecurityException) { alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,resume,wake) }
        backup(resume+180000)
        return
    }
    val items = agenda(r,window=now.toLocalDate()).items
    val unique = items.distinctBy { it.id }
    val valid = items.filter { r.on(it.kind) && r[it.override]!="off" && it.end>now }.associateBy { it.id }
    manager.activeNotifications.filter { it.notification.channelId in listOf(CLASS,EXAM) && it.tag!="preview" && it.tag !in valid }
        .forEach { manager.cancel(it.tag,it.id) }
    val midnight=now.toLocalDate().plusDays(1).atStartOfDay()
    var next = LocalDateTime.MAX
    fun consider(at: LocalDateTime) { if(at>now && at<next) next=at }
    val last = history.getLong("checked",0)
    val cutoff = maxOf(now.minusHours(2).millis(),last.takeIf { it in 1..now.millis() } ?: now.withSecond(0).withNano(0).millis())
    val sent = mutableSetOf<String>()
    fun due(key:String,at:LocalDateTime):Boolean {
        consider(at)
        if(at>now || at.millis()<cutoff || history.contains(key)) return false
        history.edit { putLong(key,now.millis()) }
        return true
    }
    val snapshot=history.all
    for (alert in items.filter { it.end>now && it.start<midnight.plusDays(7) }.planned(r,snapshot)) {
        val (event,at)=alert
        consider(at)
        if (!alert.timely(now) || !due(alert.key,at) || !sent.add(event.id)) continue
        val fields = event.fields(now)
        val stamp=now.format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))
        val records=diag.getString("deliveries","").orEmpty().lines()
        showNotice(event.kind,render(r[event.kind+".title"],fields).ifBlank { event.name },render(r[event.kind+".body"],fields),event)
        diag.edit { putString("deliveries",(listOf("$stamp  ${event.name.take(40)}")+records).take(20).joinToString("\n")) }
    }
    if (r.on(DIGEST)) {
        val time = LocalTime.parse(r["at"])
        val date = now.toLocalDate()
        val tomorrow = date.plusDays(1)
        consider(tomorrow.atTime(time))
        val rows = unique.filter { it.start.toLocalDate()==tomorrow }
        if (due("digest/$date",date.atTime(time)) && (rows.isNotEmpty() || !r.on("skipEmpty"))) {
            showNotice(DIGEST,"明日概览 · ${rows.size} 项",rows.joinToString("\n") {
                "${it.start.toLocalTime()}  ${it.name}  "+(it.facts["教室"] ?: it.facts["考场"]).orEmpty()
            }.ifBlank { "明天没有安排" })
        }
    } else manager.cancel(DIGEST,1)
    if(r.on(TIMER)) unique.filter { it.kind==EXAM }.forEach {
        consider(it.start); consider(it.end)
        consider(it.start.minusDays((r["limit"].toLongOrNull() ?: 7L).coerceIn(1,365)))
    }
    if(r.on(TIMER) && r.on("finished")) {
        val lastExam=unique.filter { e ->
            e.kind==EXAM && (r["from"].isBlank() || e.start.toLocalDate().toString()>=r["from"]) &&
                (r["until"].isBlank() || e.start.toLocalDate().toString()<=r["until"])
        }.maxByOrNull { it.end }
        if(lastExam!=null && now<lastExam.end.plusMinutes(10) && due("finished/"+lastExam.id,lastExam.end))
            showNotice(TIMER,"本轮考试已结束","辛苦了，好好休息一下。",finished=true)
    }
    val target = unique.countdown(r,now)
    if (target==null) manager.cancel(TIMER,1) else {
        if(r.on("fun")) thresholds.forEach { consider(target.start.minusMinutes(it)) }
        val where = render("[日期] [开始时间] · [考场] · [座位号]",target.fields(now))
        showNotice(TIMER,"下一场 · "+target.name,listOf(where,target.phrase(now,r)).filter { it.isNotEmpty() }.joinToString("\n"),target)
    }
    history.edit {
        putLong("checked",now.millis())
        if(history.getLong("clean",0)<now.minusDays(1).millis()) {
            putLong("clean",now.millis())
            snapshot.forEach { (key,value) -> if (key!="checked" && value is Long && value<now.minusDays(9).millis()) remove(key) }
        }
    }
    val whenMs = minOf(next,midnight).millis()
    diag.edit {
        putLong("wake",whenMs)
        putLong("next",if(next==LocalDateTime.MAX) 0 else next.millis())
        putLong("checked",now.millis())
        val line=if(sent.isEmpty()) "调度正常" else "已发送 "+sent.size+" 条提醒"
        putString("state",line)
        val stamp=now.format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))
        val old=diag.getString("log","").orEmpty().lines()
        putString("log",(listOf("$stamp  $line")+old).distinct().take(8).joinToString("\n"))
    }
    backup(minOf(whenMs+180000,now.plusHours(6).millis()))
    try {
        if(precise()) alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,whenMs,wake)
        else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,whenMs,wake)
    } catch (_: SecurityException) { alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,whenMs,wake) }
}
