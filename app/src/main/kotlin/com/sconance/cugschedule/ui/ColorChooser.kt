package com.sconance.cugschedule.ui

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private val swatches = listOf(0f, 25f, 47f, 90f, 143f, 170f, 194f, 217f, 243f, 270f, 302f, 334f)
    .flatMap { hue -> listOf(.25f to 1f, .55f to .97f, .78f to .86f, .85f to .59f)
        .map { (s, v) -> Color.hsv(hue, s, v) } } +
    listOf(Color.White, Color.LightGray, Color.Gray, Color.Black)

@Composable
internal fun ColorChooser(title: String, initial: Int, close: () -> Unit, apply: (Int?) -> Unit) {
    val hsv = remember(initial) { FloatArray(3).also { AndroidColor.colorToHSV(initial, it) } }
    var hue by remember(initial) { mutableFloatStateOf(hsv[0]) }
    var saturation by remember(initial) { mutableFloatStateOf(hsv[1]) }
    var brightness by remember(initial) { mutableFloatStateOf(hsv[2]) }
    val color = Color.hsv(hue, saturation, brightness)
    var discard by remember { mutableStateOf(false) }
    val cancel = { if (color.toArgb() != initial) discard = true else close() }
    FormPageDialog(onDismissRequest = cancel, title = { Text(title) },
        confirmButton = { Button({ apply(color.toArgb()) }) { Text("确定") } },
        dismissButton = { TextButton({ apply(null) }) { Text("恢复默认") }; TextButton(cancel) { Text("取消") } },
        text = {
            Column(Modifier.fillMaxSize()) {
                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = color) {
                    Text("颜色预览", Modifier.padding(16.dp),
                        color = if (color.luminance() > .18f) Color.Black else Color.White)
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    FormSection("常用颜色")
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val columns = (maxWidth / 48.dp).toInt().coerceIn(4, 8)
                        Column {
                            swatches.chunked(columns).forEach { row ->
                                Row {
                                    row.forEach { swatch ->
                                        val picked = swatch.toArgb() == color.toArgb()
                                        Box(Modifier.weight(1f).height(48.dp)
                                            .semantics { contentDescription = "色块 " + (swatches.indexOf(swatch) + 1); selected = picked }
                                            .clickable {
                                                val values = FloatArray(3)
                                                AndroidColor.colorToHSV(swatch.toArgb(), values)
                                                hue = values[0]; saturation = values[1]; brightness = values[2]
                                            }, contentAlignment = Alignment.Center) {
                                            Box(Modifier.size(35.dp).background(swatch, CircleShape)
                                                .border(1.dp, Color.Gray.copy(alpha = .28f), CircleShape),
                                                contentAlignment = Alignment.Center) {
                                                if (picked) Text("✓", color = if (swatch.luminance() > .18f) Color.Black else Color.White)
                                            }
                                        }
                                    }
                                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                    FormSection("微调")
                    Text("色相  " + hue.roundToInt() + "°")
                    ValueSlider(hue, 0f..360f) { hue = it }
                    Text("饱和度  " + (saturation * 100).roundToInt() + "%")
                    ValueSlider(saturation) { saturation = it }
                    Text("亮度  " + (brightness * 100).roundToInt() + "%")
                    ValueSlider(brightness) { brightness = it }
                }
            }
        })
    ExitConfirmation(discard, { discard = false }, close)
}
