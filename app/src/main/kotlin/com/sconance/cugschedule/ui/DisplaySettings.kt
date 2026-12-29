@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sconance.cugschedule.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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
import com.sconance.cugschedule.contract.Course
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
                fun stream() = context.contentResolver.openInputStream(Uri.parse(uri))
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
internal fun DisplaySettings(initial: DisplayOptions, courses: List<Course>,
                             close: () -> Unit, save: (DisplayOptions) -> Unit) {
    var draft by remember { mutableStateOf(initial) }
    val previewColors = remember(courses, draft.colors) { draft.resolved(courses) }
    var picker by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val appearance = remember(context) { context.getSharedPreferences("appearance", 0) }
    var theme by remember { mutableStateOf(appearance.themeMode()) }
    var glass by remember { mutableStateOf(appearance.getBoolean("glass", false)) }
    var advanced by remember { mutableStateOf(false) }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            draft = draft.copy(photo = uri.toString(), background = null)
        }.onFailure { Toast.makeText(context, "无法保留图片访问权限，请换一张图片", Toast.LENGTH_SHORT).show() }
    }
    FormPageDialog(onDismissRequest = close, title = { Text("课表显示设置") },
        confirmButton = { Button({
            appearance.edit().putString("mode", theme.name).putBoolean("glass", glass).apply()
            save(draft)
        }) { Text("保存") } },
        dismissButton = {
            FlowRow(horizontalArrangement = Arrangement.End) {
                TextButton({ draft = DisplayOptions(); theme = ThemeMode.SYSTEM; glass = false }) { Text("恢复默认") }
                TextButton(close) { Text("取消") }
            }
        }, text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FormSection("界面风格")
                GlassStylePicker(glass) { glass = it }
                FormSection("外观主题")
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ThemeMode.entries.forEach { mode -> FilterChip(theme == mode, { theme = mode }, { Text(mode.label) }) }
                }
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
                    TextButton({ picker = "" }) { Text("选色") }
                    TextButton({ photo.launch(arrayOf("image/*")) }) { Text("相册") }
                    TextButton({ draft = draft.copy(photo = null, background = null) }) { Text("默认") }
                }
                if (draft.photo != null) {
                    Text("图片透明度 ${draft.photoOpacity}%")
                    Slider(draft.photoOpacity.toFloat(), { draft = draft.copy(photoOpacity = it.roundToInt()) },
                        valueRange = 10f..80f, steps = 13)
                }
                draft.background?.let { Box(Modifier.fillMaxWidth().height(24.dp).background(Color(it))) }
                HorizontalDivider(Modifier.padding(top = 12.dp))
                TextButton({ advanced = !advanced }, Modifier.fillMaxWidth()) {
                    Text(if (advanced) "收起高级设置" else "展开高级设置")
                }
                if (advanced) {
                Text("课程字号  ${draft.font} sp", fontSize = draft.font.sp)
                Slider(draft.font.toFloat(), { draft = draft.copy(font = it.roundToInt()) },
                    valueRange = 9f..20f, steps = 10)
                Text("每节高度  ${draft.height} dp")
                Slider(draft.height.toFloat(), { draft = draft.copy(height = it.roundToInt()) },
                    valueRange = 48f..140f, steps = 22)
                    Text("课程圆角 ${draft.cardRadius} dp")
                    Slider(draft.cardRadius.toFloat(), { draft = draft.copy(cardRadius = it.roundToInt()) },
                        valueRange = 2f..18f, steps = 7)
                    Toggle("柔和课程色", draft.softCards) { draft = draft.copy(softCards = it) }
                    Toggle("显示非本周课程", draft.inactive) { draft = draft.copy(inactive = it) }
                    Toggle("显示左侧时间", draft.showAxisTime) { draft = draft.copy(showAxisTime = it) }
                }
                HorizontalDivider()
                FormSection("课程颜色")
                courses.sortedBy { it.details.name }.forEach { course ->
                    Row(Modifier.fillMaxWidth().clickable { picker = course.id }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(22.dp).background(previewColors.color(course.id, course.details.name), CircleShape))
                        Spacer(Modifier.width(12.dp))
                        Text(listOfNotNull(course.details.name, course.details.teacher).joinToString(" · "))
                    }
                }
            }
        })
    picker?.let { id ->
        val course = courses.find { it.id == id }
        val current = if (course == null) draft.background ?: 0xFFD5E3F4.toInt()
            else previewColors.color(id, course.details.name).toArgb()
        var hex by remember(id) { mutableStateOf("%06X".format(current and 0xffffff)) }
        val rgb = hex.takeIf { it.length == 6 }?.toIntOrNull(16)?.or(0xff000000.toInt())
        FormPageDialog(onDismissRequest = { picker = null }, title = { Text(course?.details?.name ?: "背景颜色") },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    FormSection("预设颜色")
                    (palette + listOf(Color(0xFFFBE8DD), Color(0xFFE1F3E9), Color(0xFFEDE4FE), Color.White))
                        .chunked(4).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                row.forEach { color ->
                                    TextButton({ hex = "%06X".format(color.toArgb() and 0xffffff) },
                                        Modifier.size(48.dp), contentPadding = PaddingValues(0.dp)) {
                                        Box(Modifier.size(32.dp).background(color, CircleShape)
                                            .border(1.dp, Color.Gray, CircleShape))
                                    }
                                }
                            }
                        }
                    FormSection("自定义颜色")
                    OutlinedTextField(hex, { hex = it.removePrefix("#").filter { c -> c in "0123456789abcdefABCDEF" }.take(6) },
                        Modifier.fillMaxWidth(), label = { Text("六位色值 RRGGBB") }, singleLine = true,
                        trailingIcon = { rgb?.let { Box(Modifier.size(24.dp).background(Color(it), CircleShape)) } })
                }
            }, confirmButton = {
                TextButton({
                    if (rgb != null) draft = if (course == null) draft.copy(background = rgb, photo = null)
                        else draft.copy(colors = draft.colors + (id to rgb))
                    picker = null
                }, enabled = rgb != null) { Text("确定") }
            }, dismissButton = { TextButton({ picker = null }) { Text("取消") } })
    }
}

@Composable
private fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value, role = Role.Switch, onValueChange = change).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        Switch(value, null)
    }
}
