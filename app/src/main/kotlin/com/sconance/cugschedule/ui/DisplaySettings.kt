@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sconance.cugschedule.ui

import com.sconance.cugschedule.data.Wallpapers
import com.sconance.cugschedule.contract.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import java.time.LocalDate
import kotlinx.coroutines.launch
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun Wallpaper(uri: String, options: DisplayOptions, accent: (Float) -> Unit) {
    val context = LocalContext.current
    var frame by remember(uri) { mutableStateOf(WallpaperCache.peek(uri, options.blur)) }
    LaunchedEffect(uri, options.blur) {
        if (WallpaperCache.peek(uri, options.blur) == null && frame != null) kotlinx.coroutines.delay(140)
        try {
            frame = WallpaperCache.prepare(context.applicationContext, uri, options.blur)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            Toast.makeText(context, "图片读取失败，请重新选择背景", Toast.LENGTH_SHORT).show()
        }
    }
    frame?.let { (image, hue) ->
        val bitmap = remember(image) { image.asImageBitmap() }
        LaunchedEffect(hue) { accent(hue) }
        val filter = remember(options.brightness) {
            val b = options.brightness / 100f
            if (b == 1f) null else ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(b, b, b, 1f) })
        }
        Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            colorFilter = filter, alpha = options.photoOpacity / 100f)
        if (options.mask > 0) Spacer(Modifier.fillMaxSize().background(
            MaterialTheme.colorScheme.surface.copy(alpha = options.mask / 100f)))
    }
}

@Composable
internal fun DisplaySettings(initial: DisplayOptions, week: WeekSchedule?,
                             close: () -> Unit, save: (DisplayOptions) -> Unit) {
    var draft by rememberSaveable { mutableStateOf(initial) }
    var examPicker by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var discard by remember { mutableStateOf(false) }
    val cancel = { if (draft != initial) discard = true else close() }
    var restore by remember { mutableStateOf(false) }
    if (restore) AlertDialog(onDismissRequest = { restore = false }, title = { Text("恢复默认显示设置？") },
        text = { Text("保留单门课程配色") }, confirmButton = { TextButton({ draft = DisplayOptions(colors = draft.colors,names=draft.names,rooms=draft.rooms); restore = false }) { Text("恢复") } },
        dismissButton = { TextButton({ restore = false }) { Text("取消") } })
    var advanced by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            loading = true
            val key = withContext(Dispatchers.IO) {
                runCatching { Wallpapers(context).importImage(uri) }.getOrNull()
            }
            loading = false
            if (key != null) draft = draft.copy(photo = key, background = null)
            else Toast.makeText(context, "图片保存失败，请检查图片或存储空间", Toast.LENGTH_SHORT).show()
        }
    }
    FormPageDialog(onDismissRequest = cancel, title = { Text("课表显示设置") },
        confirmButton = { Button({
            if (loading) return@Button
            val selected = draft
            loading = true
            scope.launch {
                try {
                    selected.photo?.let { WallpaperCache.prepare(context, it, selected.blur) }
                    save(selected)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    Toast.makeText(context, "图片读取失败，请重新选择背景", Toast.LENGTH_SHORT).show()
                } finally { loading = false }
            }
        }, enabled = !loading) { Text("保存") } },
        dismissButton = {
            FlowRow(horizontalArrangement = Arrangement.End) {
                TextButton({ restore = true }, enabled = !loading) { Text("恢复默认") }
                TextButton(cancel) { Text("取消") }
            }
        }, text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FormSection("排版密度")
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(Triple("紧凑", 11, 60), Triple("标准", 12, 76), Triple("舒展", 14, 100)).forEach { (label, font, height) ->
                        FilterChip(draft.font == font && draft.height == height,
                            { draft = draft.copy(font = font, height = height, compact = false) }, { Text(label) })
                    }
                }
                MiniWeek(draft, week)
                HorizontalDivider()
                FormSection("显示内容")
                Text("节次高度")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("自适应", "紧凑一屏", "自定义").forEachIndexed { i, label ->
                        FilterChip(if (i == 2) !draft.fitScreen else draft.fitScreen && draft.compact == (i == 1),
                            { draft = draft.copy(fitScreen = i != 2, compact = i == 1) }, { Text(label) })
                    }
                }
                if (!draft.fitScreen) {
                    Text("每节高度  ${draft.height} dp")
                    SettingSlider(draft.height, 48f..140f, 22) { draft = draft.copy(height = it) }
                }
                if (draft.room) Toggle("精简教室名称", draft.shortRooms) { draft = draft.copy(shortRooms = it) }
                Toggle("显示关联考试", draft.showExams) { draft = draft.copy(showExams = it) }
                if(draft.showExams) {
                    Toggle("考试卡片显示座位号",draft.showSeat){draft=draft.copy(showSeat=it)}
                    Toggle("显示考试方式",draft.examType){draft=draft.copy(examType=it)}
                    Row {
                        TextButton({examPicker=true}) { Text("考试颜色") }
                        if(draft.examColor!=null) TextButton({draft=draft.copy(examColor=null)}) { Text("恢复默认色") }
                    }
                }
                Toggle("显示每日安排数",draft.dailyCount){draft=draft.copy(dailyCount=it)}
                Toggle("显示课表网格线", draft.gridLines) { draft = draft.copy(gridLines = it) }
                Toggle("并排显示重叠课程与考试",draft.splitOverlap) { draft=draft.copy(splitOverlap=it) }
                Toggle("显示周末", draft.weekends) { draft = draft.copy(weekends = it) }
                Toggle("显示老师", draft.teacher) { draft = draft.copy(teacher = it) }
                Toggle("显示教室", draft.room) { draft = draft.copy(room = it) }
                Toggle("显示上课时间", draft.time) { draft = draft.copy(time = it) }
                HorizontalDivider()
                FormSection("今日动态")
                Toggle("当前时间线", draft.timeline) { draft = draft.copy(timeline = it) }
                Toggle("突出正在进行的课程和考试", draft.highlight) { draft = draft.copy(highlight = it) }
                Toggle("淡化今日已结束的课程", draft.fade) { draft = draft.copy(fade = it) }
                FormSection("课程配色")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("经典", "海风", "秋林", "暮色").forEachIndexed { i, label ->
                        FilterChip(draft.scheme == i, { draft = draft.copy(scheme = i) }, { Text(label) })
                    }
                }
                Text("课程卡片不透明度 ${draft.opacity}%")
                SettingSlider(draft.opacity, 40f..100f, 11) { draft = draft.copy(opacity = it) }
                FormSection("背景")
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ picker = true }, enabled = !loading) { Text("选色") }
                    TextButton({ photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !loading) { Text(if (loading) "处理中" else "相册") }
                    TextButton({ draft = draft.copy(photo = null, background = null) }, enabled = !loading) { Text("默认") }
                }
                if (draft.photo != null) {
                    Toggle("从壁纸提取课表主题色", draft.wallTheme) { draft = draft.copy(wallTheme = it) }
                    Text("模糊 ${draft.blur}")
                    SettingSlider(draft.blur, 0f..24f, 11) { draft = draft.copy(blur = it) }
                    Text("亮度 ${draft.brightness}%")
                    SettingSlider(draft.brightness, 40f..150f, 21) { draft = draft.copy(brightness = it) }
                    Text("遮罩 ${draft.mask}%")
                    SettingSlider(draft.mask, 0f..80f, 15) { draft = draft.copy(mask = it) }
                    Text("图片透明度 ${draft.photoOpacity}%")
                    SettingSlider(draft.photoOpacity, 10f..80f, 13) { draft = draft.copy(photoOpacity = it) }
                }
                draft.background?.let { Box(Modifier.fillMaxWidth().height(24.dp).background(Color(it))) }
                HorizontalDivider(Modifier.padding(top = 12.dp))
                TextButton({ advanced = !advanced }, Modifier.fillMaxWidth()) {
                    Text(if (advanced) "收起高级设置" else "展开高级设置")
                }
                if (advanced) {
                    Text("课程字号  ${draft.font} sp", fontSize = draft.font.sp)
                    SettingSlider(draft.font, 9f..20f, 10) { draft = draft.copy(font = it) }
                    Text("课程圆角 ${draft.cardRadius} dp")
                    SettingSlider(draft.cardRadius, 2f..18f, 7) { draft = draft.copy(cardRadius = it) }
                    Toggle("柔和课程色", draft.softCards) { draft = draft.copy(softCards = it) }
                    Toggle("显示非本周课程", draft.inactive) { draft = draft.copy(inactive = it) }
                    Toggle("显示左侧时间", draft.showAxisTime) { draft = draft.copy(showAxisTime = it) }
                }
            }
        })
    ExitConfirmation(discard, { discard = false }, close)
    if(examPicker) ColorChooser("考试颜色",draft.examColor ?: 0xFFB94A39.toInt(),{examPicker=false}) {
        draft=draft.copy(examColor=it);examPicker=false
    }
    if (picker) {
        ColorChooser("背景颜色", draft.background ?: 0xFFD5E3F4.toInt(), { picker = false }) { rgb ->
            draft = draft.copy(background = rgb, photo = null)
            picker = false
        }
    }
}

@Composable
internal fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value, role = Role.Switch, onValueChange = change).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        Switch(value, null)
    }
}

@Composable
private fun SettingSlider(value: Int, range: ClosedFloatingPointRange<Float>, steps: Int, update: (Int) -> Unit) {
    ValueSlider(value.toFloat(), range, steps) { update(it.roundToInt()) }
}

@Composable
internal fun ValueSlider(value: Float, range: ClosedFloatingPointRange<Float> = 0f..1f, steps: Int = 0,
                         update: (Float) -> Unit) {
    val state = rememberSliderState(value, steps, range)
    // Presets and reset can change the value without a drag.
    LaunchedEffect(value) { state.value = value }
    Slider(state, onValueChange = {
        state.value = it
        update(it)
    })
}

@Composable
private fun MiniWeek(options: DisplayOptions, week: WeekSchedule?) {
    val scheme = MaterialTheme.colorScheme
    val monday = week?.monday ?: LocalDate.now().with(java.time.DayOfWeek.MONDAY)
    val days = if (options.weekends) 7 else 5
    val entries = remember(week, days) {
        week?.lessons.orEmpty().filter { it.date.dayOfWeek.value <= days }.ifEmpty {
            listOf("高等数学", "地质学", "大学英语", "体育").mapIndexed { i, name ->
                val first = listOf(1, 3, 5, 1)[i]
                Lesson("sample$i", "sample$i", name, monday.plusDays(i.toLong()), first, first + 1,
                    "教${i+1}楼", "李老师")
            }
        }
    }
    val grid = remember(week, entries) {
        val source = week ?: WeekSchedule(Term("preview", monday, 1), 1, monday, Campus.NANWANGSHAN, entries)
        ExamGrid(source, emptyList(), source.days.keys.toList(), entries)
    }
    val colors = remember(week, options.scheme, options.colors) {
        options.resolved(week?.courses.orEmpty() + entries.filter { it.courseId.startsWith("sample") }
            .map { Course(it.courseId, CourseDraft(it.name, emptyList())) })
    }
    val height = (if (options.fitScreen) minOf((if (options.compact) 52 else options.height) * .28f, 245f / grid.height) else options.height * .28f).dp
    val font = ((if (options.compact && options.fitScreen) minOf(options.font, 12) else options.font) * .66f).sp
    val glass = LocalGlass.current
    Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
        .background(options.background?.let { lerp(Color(it), scheme.background, .5f) } ?: scheme.surfaceVariant)) {
        options.photo?.let { uri -> Box(Modifier.matchParentSize()) { Wallpaper(uri, options) { } } }
        Row(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            repeat(days) { n ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("一二三四五六日"[n].toString(), fontSize = 10.sp)
                    Box(Modifier.fillMaxWidth().height(height * grid.height)) {
                        if (options.gridLines) repeat(grid.height) { row ->
                            if (grid.top(row) < grid.height) Box(Modifier.fillMaxWidth()
                                .offset(y = height * grid.top(row)).height(height).border(.35.dp, scheme.outlineVariant))
                        }
                        entries.filter { it.date.dayOfWeek.value == n + 1 }.forEach { item ->
                            val accent = colors.color(item.courseId, item.name)
                            val fill = if (options.softCards) lerp(accent, scheme.surface, if (glass) .43f else .49f) else accent
                            val time = if (options.time) week?.timeOf(item)?.start?.toString() ?: "08:30" else null
                            val text = listOfNotNull(options.label(item), time).joinToString("\n")
                            Text(text, Modifier.fillMaxWidth().offset(y = height * grid.start(item))
                                .height(height * (grid.finish(item) - grid.start(item))).padding(.6.dp)
                                .clip(RoundedCornerShape((options.cardRadius * .5f).dp))
                                .background(fill.copy(alpha = options.opacity / 100f)).padding(2.dp),
                                color = if (fill.luminance() > .18f) Color.Black else Color.White,
                                fontSize = font, lineHeight = (options.font * .78f).sp, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
