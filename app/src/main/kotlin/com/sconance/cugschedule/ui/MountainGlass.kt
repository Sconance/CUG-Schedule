package com.sconance.cugschedule.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.sin

internal val LocalJade = staticCompositionLocalOf { false }
internal val LocalGlass = staticCompositionLocalOf { false }

// Keep ridge paths and brushes until the window or palette changes.
@Composable
internal fun Modifier.mountains(enabled: Boolean = LocalGlass.current, jade:Boolean=LocalJade.current): Modifier {
    if (!enabled) return this
    val night = MaterialTheme.colorScheme.background.luminance() < .5f
    val sky = if (night) listOf(Color(0xFF102344), Color(0xFF142439), Color(0xFF22516B))
        else if(jade) listOf(Color(0xFFCEE9DB),Color(0xFFFFFDF3),Color(0xFFDCEDE3))
        else listOf(Color(0xFFCDEAFF), Color(0xFFF3FAFF), Color(0xFFCEEEFA))
    return drawWithCache {
        val gradient = Brush.verticalGradient(sky)
        val w = size.width
        val h = size.height
        val amplitude = minOf(w * .23f, h * .13f)
        fun ridge(layer: Int, offset: Float): Path = Path().apply {
            for (i in 0..180) {
                val x = i / 180f
                val wave = sin(x * 7 + layer * 2f) * .32f + sin(x * 18 + layer) * .14f +
                    sin(x * 39 + layer * 3) * .04f + sin(x * 153) * .012f
                val y = h - amplitude * (1.85f - layer * .44f + wave - offset)
                if (i == 0) moveTo(0f, y) else lineTo(w * x, y)
            }
            if (offset == 0f) { lineTo(w, h); lineTo(0f, h); close() }
        }
        val layers = List(4) { ridge(it, 0f) }
        val lines = List(8) { ridge(2, (it + 1) * .115f) }
        val stroke = Stroke(.65.dp.toPx())
        onDrawBehind {
            drawRect(gradient)
            layers.forEachIndexed { i, path ->
                drawPath(path, (if(jade) Color(0xFF137555) else Color(0xFF159EC4)).copy(alpha = .11f + .045f * i))
            }
            lines.forEach { drawPath(it, Color.White.copy(alpha = .36f), style = stroke) }
        }
    }
}

@Composable
internal fun GlassStylePicker(glass: Boolean, select: (Boolean,Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf("晴川","山岚玻璃","青岚").forEachIndexed { index,label ->
            val style=index>0
            val jade=index==2
            val scheme = MaterialTheme.colorScheme
            val picked = style == glass && (!style || jade==LocalJade.current)
            Surface(Modifier.weight(1f), shape = RoundedCornerShape(18.dp),
                color = scheme.background, border = BorderStroke(if (picked) 2.dp else 1.dp,
                    if (picked) scheme.primary else scheme.outlineVariant)) {
                Column(Modifier.clickable { select(style,jade) }.padding(7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth().height(64.dp).mountains(style,jade).padding(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(5) { i ->
                            Spacer(Modifier.weight(1f).padding(top = (i * 13 % 30).dp)
                                .height(22.dp).background(palette[i % palette.size].copy(alpha = .7f), RoundedCornerShape(4.dp)))
                        }
                    }
                    Text((if (picked) "✓ " else "") + label,
                        color = if (picked) scheme.primary else scheme.onSurface,
                        style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
internal fun GlassAction(settings: Boolean) {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(21.dp).semantics {
        contentDescription = if (settings) "设置" else "课程管理"
    }) {
        val u = size.width / 24f
        val stroke = Stroke(1.8f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        if (settings) {
            drawCircle(ink, 7.7f * u, style = stroke)
            drawCircle(ink, 3f * u, style = stroke)
            repeat(8) { i ->
                rotate(45f * i) {
                    drawLine(ink, Offset(12*u, 2*u), Offset(12*u, 4*u), 2.5f*u, StrokeCap.Round)
                }
            }
        } else {
            val book = Path().apply {
                moveTo(12*u, 6*u)
                quadraticTo(7*u, 3*u, 2*u, 5*u)
                lineTo(2*u, 19*u)
                quadraticTo(7*u, 17*u, 12*u, 20*u)
                quadraticTo(17*u, 17*u, 22*u, 19*u)
                lineTo(22*u, 5*u)
                quadraticTo(17*u, 3*u, 12*u, 6*u)
                lineTo(12*u, 20*u)
            }
            drawPath(book, ink, style = stroke)
        }
    }
}
