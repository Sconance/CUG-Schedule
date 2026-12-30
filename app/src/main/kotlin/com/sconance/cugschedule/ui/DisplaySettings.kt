@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sconance.cugschedule.ui

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.core.net.toUri
import android.widget.Toast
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
internal fun Wallpaper(uri: String, opacity: Float) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, uri) {
        value = null
        value = withContext(Dispatchers.IO) {
            runCatching {
                fun stream() = context.contentResolver.openInputStream(uri.toUri())
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                stream()?.use { BitmapFactory.decodeStream(it, null, opts) }
                require(opts.outWidth > 0 && opts.outHeight > 0)
                opts.inJustDecodeBounds = false
                opts.inSampleSize = 1
                while (opts.outWidth.toLong() * opts.outHeight / opts.inSampleSize / opts.inSampleSize > 2_600_000L ||
                    maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 2880) opts.inSampleSize *= 2
                stream()?.use { BitmapFactory.decodeStream(it, null, opts)?.asImageBitmap() }
            }.getOrNull()
        }
        if (value == null) Toast.makeText(context, "图片读取失败，请重新选择背景", Toast.LENGTH_SHORT).show()
    }
    image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = opacity) }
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
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            draft = draft.copy(photo = uri.toString(), background = null)
        }.onFailure { Toast.makeText(context, "无法保留图片访问权限，请换一张图片", Toast.LENGTH_SHORT).show() }
    }
    FormPageDialog(onDismissRequest = cancel, title = { Text("课表显示设置") },
        confirmButton = { Button({
            save(draft)
        }) { Text("保存") } },
        dismissButton = {
            FlowRow(horizontalArrangement = Arrangement.End) {
                TextButton({ draft = DisplayOptions(colors = draft.colors) }) { Text("恢复默认") }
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
                val sample = if (draft.softCards) lerp(palette[1], MaterialTheme.colorScheme.surface, .63f) else palette[1]
                Surface(Modifier.fillMaxWidth().padding(vertical = 6.dp), color = sample,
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
                FormSection("背景")
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ picker = true }) { Text("选色") }
                    TextButton({ photo.launch(arrayOf("image/*")) }) { Text("相册") }
                    TextButton({ draft = draft.copy(photo = null, background = null) }) { Text("默认") }
                }
                if (draft.photo != null) {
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
