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
internal fun Wallpaper(uri: String) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                fun stream() = context.contentResolver.openInputStream(Uri.parse(uri))
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                stream()?.use { BitmapFactory.decodeStream(it, null, opts) }
                require(opts.outWidth > 0 && opts.outHeight > 0)
                opts.inJustDecodeBounds = false
                while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 2048) opts.inSampleSize *= 2
                stream()?.use { BitmapFactory.decodeStream(it, null, opts)?.asImageBitmap() }
            }.getOrNull()
        }
        if (value == null) Toast.makeText(context, "图片读取失败，请重新选择背景", Toast.LENGTH_SHORT).show()
    }
    image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = .38f) }
}

@Composable
internal fun DisplaySettings(initial: DisplayOptions, courses: List<Course>,
                             close: () -> Unit, save: (DisplayOptions) -> Unit) {
    var draft by remember { mutableStateOf(initial) }
    var picker by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            draft = draft.copy(photo = uri.toString(), background = null)
        }.onFailure { Toast.makeText(context, "无法保留图片访问权限，请换一张图片", Toast.LENGTH_SHORT).show() }
    }
    AlertDialog(onDismissRequest = close, title = { Text("课表显示设置") },
        confirmButton = { TextButton({ save(draft) }) { Text("保存") } },
        dismissButton = {
            Row {
                TextButton({ draft = DisplayOptions() }) { Text("恢复默认") }
                TextButton(close) { Text("取消") }
            }
        }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("课程字号  ${draft.font} sp", fontSize = draft.font.sp)
                Slider(draft.font.toFloat(), { draft = draft.copy(font = it.roundToInt()) },
                    valueRange = 9f..20f, steps = 10)
                Text("每节高度  ${draft.height} dp")
                Slider(draft.height.toFloat(), { draft = draft.copy(height = it.roundToInt()) },
                    valueRange = 48f..140f, steps = 22)
                Toggle("显示关联考试", draft.showExams) { draft = draft.copy(showExams = it) }
                Toggle("显示周末", draft.weekends) { draft = draft.copy(weekends = it) }
                Toggle("显示非本周课程", draft.inactive) { draft = draft.copy(inactive = it) }
                Toggle("显示老师", draft.teacher) { draft = draft.copy(teacher = it) }
                Toggle("显示教室", draft.room) { draft = draft.copy(room = it) }
                Toggle("显示上课时间", draft.time) { draft = draft.copy(time = it) }
                HorizontalDivider()
                Text("背景", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ picker = "" }) { Text("选色") }
                    TextButton({ photo.launch(arrayOf("image/*")) }) { Text("相册") }
                    TextButton({ draft = draft.copy(photo = null, background = null) }) { Text("默认") }
                }
                if (draft.photo != null) Text("已选择图片，保存后显示")
                draft.background?.let { Box(Modifier.fillMaxWidth().height(24.dp).background(Color(it))) }
                Text("课程颜色", Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.titleMedium)
                courses.sortedBy { it.details.name }.forEach { course ->
                    Row(Modifier.fillMaxWidth().clickable { picker = course.id }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(22.dp).background(draft.color(course.id, course.details.name), CircleShape))
                        Spacer(Modifier.width(12.dp))
                        Text(listOfNotNull(course.details.name, course.details.teacher).joinToString(" · "))
                    }
                }
            }
        })
    picker?.let { id ->
        val course = courses.find { it.id == id }
        val current = if (course == null) draft.background ?: 0xFFD5E3F4.toInt()
            else draft.color(id, course.details.name).toArgb()
        var hex by remember(id) { mutableStateOf("%06X".format(current and 0xffffff)) }
        val rgb = hex.takeIf { it.length == 6 }?.toIntOrNull(16)?.or(0xff000000.toInt())
        AlertDialog(onDismissRequest = { picker = null }, title = { Text(course?.details?.name ?: "背景颜色") },
            text = {
                Column {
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
                    OutlinedTextField(hex, { hex = it.removePrefix("#").filter { c -> c in "0123456789abcdefABCDEF" }.take(6) },
                        label = { Text("六位色值 RRGGBB") }, singleLine = true,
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
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(value, change)
    }
}
