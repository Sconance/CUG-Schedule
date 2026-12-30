@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sconance.cugschedule.ui

import com.sconance.cugschedule.data.Wallpapers
import kotlinx.coroutines.launch
import android.widget.Toast
import androidx.core.graphics.get
import androidx.core.graphics.scale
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
    val image by produceState<Pair<ImageBitmap, Float>?>(null, uri, options.blur) {
        value = null
        value = withContext(Dispatchers.IO) {
            runCatching {
                val source = Wallpapers(context).read(uri)
                val thumb = source.scale(32, 32)
                val weights = FloatArray(36)
                val hsv = FloatArray(3)
                repeat(1024) { i ->
                    android.graphics.Color.colorToHSV(thumb[i % 32, i / 32], hsv)
                    weights[(hsv[0] / 10).toInt() % 36] += hsv[1] * hsv[2]
                }
                val hue = weights.indices.maxBy { weights[it] } * 10f + 5f
                val factor = 1 + options.blur
                // Filter progressively so small text and lines don't alias into the backdrop.
                var result = source
                if (factor > 1) {
                    val width = (source.width / factor).coerceAtLeast(1)
                    val height = (source.height / factor).coerceAtLeast(1)
                    while (result.width > width || result.height > height) {
                        result = result.scale(maxOf(width, result.width / 2), maxOf(height, result.height / 2))
                    }
                }
                result.asImageBitmap() to hue
            }.getOrNull()
        }
        if (value == null) Toast.makeText(context, "图片读取失败，请重新选择背景", Toast.LENGTH_SHORT).show()
    }
    image?.let { (bitmap, hue) ->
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
internal fun DisplaySettings(initial: DisplayOptions,
                             close: () -> Unit, save: (DisplayOptions) -> Unit) {
    var draft by remember { mutableStateOf(initial) }
    var picker by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var discard by remember { mutableStateOf(false) }
    val cancel = { if (draft != initial) discard = true else close() }
    var advanced by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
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
            save(draft)
        }, enabled = !loading) { Text("保存") } },
        dismissButton = {
            FlowRow(horizontalArrangement = Arrangement.End) {
                TextButton({ draft = DisplayOptions(colors = draft.colors) }, enabled = !loading) { Text("恢复默认") }
                TextButton(cancel) { Text("取消") }
            }
        }, text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FormSection("排版密度")
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(Triple("紧凑", 11, 60), Triple("标准", 12, 76), Triple("舒展", 14, 100)).forEach { (label, font, height) ->
                        FilterChip(draft.font == font && draft.height == height,
                            { draft = draft.copy(font = font, height = height) }, { Text(label) })
                    }
                }
                val preview = listOf(palette[1], Color(0xFF139AA5), Color(0xFFD57532), Color(0xFF8756C9))[draft.scheme]
                val sample = if (draft.softCards) lerp(preview, MaterialTheme.colorScheme.surface, .63f) else preview
                Surface(Modifier.fillMaxWidth().padding(vertical = 6.dp), color = sample.copy(alpha = draft.opacity / 100f),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(draft.cardRadius.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        val ink = if (sample.luminance() > .18f) Color.Black else Color.White
                        Text("示例课程 · 预览", color = ink, fontSize = draft.font.sp)
                        if (draft.room) Text("教学楼 101", color = ink, fontSize = draft.font.sp)
                        if (draft.time) Text("08:30", color = ink, fontSize = 11.sp)
                    }
                }
                HorizontalDivider()
                FormSection("显示内容")
                Toggle("尽量一屏显示全天", draft.fitScreen) { draft = draft.copy(fitScreen = it) }
                Toggle("显示关联考试", draft.showExams) { draft = draft.copy(showExams = it) }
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
                    TextButton({ photo.launch(arrayOf("image/*")) }, enabled = !loading) { Text(if (loading) "处理中" else "相册") }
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
                    Text("每节高度  ${draft.height} dp")
                    SettingSlider(draft.height, 48f..140f, 22) { draft = draft.copy(height = it) }
                    Text("课程圆角 ${draft.cardRadius} dp")
                    SettingSlider(draft.cardRadius, 2f..18f, 7) { draft = draft.copy(cardRadius = it) }
                    Toggle("柔和课程色", draft.softCards) { draft = draft.copy(softCards = it) }
                    Toggle("显示非本周课程", draft.inactive) { draft = draft.copy(inactive = it) }
                    Toggle("显示左侧时间", draft.showAxisTime) { draft = draft.copy(showAxisTime = it) }
                }
            }
        })
    ExitConfirmation(discard, { discard = false }, close)
    if (picker) {
        ColorChooser("背景颜色", draft.background ?: 0xFFD5E3F4.toInt(), { picker = false }) { rgb ->
            draft = draft.copy(background = rgb, photo = null)
            picker = false
        }
    }
}

@Composable
private fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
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
