package com.sconance.cugschedule.ui

import android.content.ClipData
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.export.*
import com.sconance.cugschedule.importer.Exam
import com.sconance.cugschedule.importer.timed
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*

@OptIn(ExperimentalCoroutinesApi::class)
private val exportDispatcher = Dispatchers.IO.limitedParallelism(1)

private data class ExportFile(val file: File, val count: Int, val exams: Int,
                              val preview: androidx.compose.ui.graphics.ImageBitmap?, val generate: () -> Unit)

@Composable
internal fun ShareScreen(table: Timetable, week: WeekSchedule, exams: List<Exam>?, examOnly:Boolean=false, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val display = remember { context.getSharedPreferences("display-${table.id}", 0).options() }
    var image by rememberSaveable { mutableStateOf(true) }
    var semester by rememberSaveable { mutableStateOf(true) }
    var teachers by rememberSaveable { mutableStateOf(display.teacher) }
    var rooms by rememberSaveable { mutableStateOf(display.room) }
    var tests by rememberSaveable { mutableStateOf(examOnly || display.showExams) }
    var message by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val weekTitle = if (week.week < 1) "第0周 · 未开学" else "第${week.week}周"
    val full = examOnly || (!image && semester)
    val mime = if (image) "image/png" else "text/calendar"
    val directory = remember { File(context.cacheDir, "schedule-share") }
    val name = table.name.replace(Regex("[^a-zA-Z0-9一-龥_-]"), "_").take(50) +
        (if(examOnly) "_考试安排" else if (full) "_全学期" else "_$weekTitle") + if (image) ".png" else ".ics"
    val result by key(image, full, teachers, rooms, tests, week, exams) {
        produceState<Result<ExportFile>?>(null) {
            message = ""
            value = withContext(exportDispatcher) {
                runCatching {
                    delay(150)
                    val events = week.exportEvents(if (tests) exams.orEmpty() else emptyList(), full, teachers, rooms)
                    directory.mkdirs()
                    directory.listFiles()?.filter { it.lastModified() < System.currentTimeMillis()-86400000L }
                        ?.forEach { it.delete() }
                    val file = File(directory, UUID.randomUUID().toString() + "-" + name)
                    val includeRooms=rooms
                    fun render(stream:java.io.OutputStream, divisor:Int) {
                        if(examOnly) examPoster(stream,table.name,exams.orEmpty(),includeRooms,divisor)
                        else writePoster(stream,table.name,week,events,display,divisor)
                    }
                    val preview=if(image) {
                        val bytes=java.io.ByteArrayOutputStream().also { render(it,3) }.toByteArray()
                        BitmapFactory.decodeByteArray(bytes,0,bytes.size).asImageBitmap()
                    } else null
                    ensureActive()
                    ExportFile(file,events.size,events.count { it.lesson==null },preview) {
                        if(preview!=null) file.outputStream().buffered().use { render(it,1) }
                        else file.writeText(calendarText(table.id,table.name,events))
                    }
                }
            }
        }
    }
    fun copy(uri: Uri?) {
        val file = pending?.let { File(directory, it) } ?: return
        pending = null
        if (uri == null) return
        saving = true
        scope.launch {
            val success = withContext(Dispatchers.IO) {
                runCatching {
                    file.inputStream().use { input ->
                        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { input.copyTo(it) }
                    }
                }.isSuccess
            }
            message = if (success) "文件已保存" else "保存失败，请检查存储空间或选择其他目录"
            saving = false
        }
    }
    val png = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png"), ::copy)
    val ics = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/calendar"), ::copy)
    val output = result?.getOrNull()
    val enabled = !saving && output != null && (image || output.count > 0)
    fun prepare(action:(ExportFile)->Unit) {
        val item=output ?: return
        if(saving) return
        saving=true
        scope.launch {
            try {
                withContext(exportDispatcher) { item.generate() }
                action(item)
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { message="导出失败，请检查可用空间后重试" }
            finally { saving=false }
        }
    }
    BackHandler { if (!saving) close() }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
        PageTitle(if(examOnly) "分享考试" else "分享课表", close, !saving)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(table.name, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(image, { image = true }, { Text("高清图片") })
                FilterChip(!image, { image = false }, { Text("ICS 日历") })
            }
            if (!image && !examOnly) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(semester, { semester = true }, { Text("整个学期") })
                FilterChip(!semester, { semester = false }, { Text(weekTitle) })
            }
            if(!examOnly) Text(if (full) "${week.term.startsOn} 至 ${week.term.endsOn}" else "$weekTitle · ${week.monday} 至 ${week.monday.plusDays(6)}")
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(rooms, { rooms = it }); Text("教室")
                if(!examOnly) {
                Checkbox(teachers, { teachers = it }); Text("教师")
                Checkbox(tests && exams != null, { tests = it }, enabled = exams != null); Text("考试")
                }
            }
            if(examOnly) Text("导出当前筛选结果，不含座位号和个人备注。") else Text("含周末和实际调补课，不含个人备注、座号和背景照片。", style = MaterialTheme.typography.bodySmall)
            if (exams == null) Text("考试表读取失败，仅导出课程", color = MaterialTheme.colorScheme.error)
            else if (!image && tests && exams.any { it.timed() == null }) Text("时间未确定的考试无法导出")
            when {
                result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                output == null -> Text("生成失败，请检查课表与设备存储空间")
                else -> {
                    if(examOnly) Text("${if(image) exams.orEmpty().size else output.count} 场考试") else Text("${output.count - output.exams} 次课 · ${output.exams} 场考试" +
                        if (image) " · PNG 宽 2160 像素" else " · 武汉时间")
                    output.preview?.let { Image(it, "课表图片预览", Modifier.fillMaxWidth().aspectRatio(it.width.toFloat()/it.height)) }
                    if (!image) Text(if (output.count == 0) "所选范围内没有可导出的日程" else "保存后可用系统日历打开。文件不包含提醒。")
                }
            }
        }
        if (message.isNotBlank()) Text(message)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton({
                prepare { item ->
                pending = item.file.name
                if (image) png.launch(name) else ics.launch(name)
                }
            }, Modifier.weight(1f), enabled = enabled) { Text(if (saving) "保存中" else "保存到文件") }
            Button({
                prepare { item ->
                runCatching {
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", item.file, name)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = mime
                        putExtra(Intent.EXTRA_STREAM, uri)
                        clipData = ClipData.newUri(context.contentResolver, name, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, if(examOnly) "分享考试" else "分享课表"))
                }.onFailure { message = "无法打开分享菜单，请先保存到文件" }
                }
            }, Modifier.weight(1f), enabled = enabled) { Text("系统分享") }
        }
    }
}
