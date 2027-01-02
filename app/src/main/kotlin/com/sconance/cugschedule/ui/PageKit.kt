package com.sconance.cugschedule.ui
import androidx.compose.ui.graphics.luminance

import android.content.SharedPreferences
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.contract.Campus

internal fun SharedPreferences.preferredCampus() =
    Campus.entries.firstOrNull { it.name == getString("defaultCampus", null) } ?: Campus.NANWANGSHAN

@Composable
internal fun defaultCampus(): Campus =
    LocalContext.current.getSharedPreferences("general", 0).preferredCampus()

@Composable
internal fun CampusPair(selected: Campus, default: Campus, select: (Campus) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup().background(scheme.surfaceVariant.copy(alpha = .65f),
        RoundedCornerShape(18.dp)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Campus.entries.forEach { campus ->
            val active = campus == selected
            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(15.dp))
                .background(if (active) scheme.primary else Color.Transparent)
                .selectable(active, role = Role.RadioButton) { select(campus) }
                .heightIn(min = 48.dp).padding(4.dp), contentAlignment = Alignment.Center) {
                val ink = if (active) scheme.onPrimary else scheme.onSurface
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(campus.label(), style = MaterialTheme.typography.labelLarge, color = ink)
                    if (campus == default) Text("（全局默认）", style = MaterialTheme.typography.labelSmall, color = ink)
                }
            }
        }
    }
}

@Composable
internal fun BackDisc(back: () -> Unit, enabled: Boolean = true, label: String = "返回") {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = back)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(38.dp).background(scheme.surface, CircleShape)) {
            val ink = scheme.onSurface.copy(alpha = if (enabled) 1f else .38f)
            val u = size.width / 38
            for (y in listOf(12, 26)) drawLine(ink, Offset(21*u, y*u), Offset(14*u, 19*u), 2.1f*u, StrokeCap.Round)
        }
    }
}

@Composable
internal fun PageTitle(title: String, back: () -> Unit, enabled: Boolean = true,
                       action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        BackDisc(back, enabled)
        Text(title, Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.headlineSmall)
        action()
    }
}

internal enum class Mark(val tint: Long) {
    Calendar(0xFF376DE0), Palette(0xFF7756D3), Import(0xFF008A76),
    Share(0xFF267AAE), Info(0xFF526187), Update(0xFFC36A24), Exam(0xFFD45177), File(0xFF087E96), Clear(0xFF447D84)
}

@Composable
internal fun MarkIcon(mark: Mark, plain:Boolean=false) {
    val tint = Color(mark.tint)
    val ink = if (!plain) Color.White else if (LocalGlass.current || MaterialTheme.colorScheme.surface.luminance()<.4f) MaterialTheme.colorScheme.primary else tint
    Canvas(if(plain) Modifier.size(23.dp) else Modifier.size(40.dp).background(tint, RoundedCornerShape(13.dp)).padding(8.dp)) {
        val u = size.width / 24f
        fun point(x: Int, y: Int) = Offset(x*u, y*u)
        fun line(a: Int,b: Int,c: Int,d: Int) =
            drawLine(ink, point(a,b), point(c,d), 1.8f*u, StrokeCap.Round)
        fun dot(x: Int,y: Int) = drawCircle(ink, 2.7f*u, point(x,y))
        val outline = androidx.compose.ui.graphics.drawscope.Stroke(1.7f*u)
        when (mark) {
            Mark.Calendar, Mark.File, Mark.Exam -> {
                drawRoundRect(ink, point(3,4), androidx.compose.ui.geometry.Size(18*u,17*u),
                    androidx.compose.ui.geometry.CornerRadius(3*u), style = outline)
                when (mark) {
                    Mark.Calendar -> { line(3,9,21,9); line(8,2,8,6); line(16,2,16,6); line(8,14,11,14) }
                    Mark.File -> { line(7,10,17,10); line(7,15,14,15) }
                    else -> { line(7,12,11,16); line(11,16,17,9) }
                }
            }
            Mark.Palette -> { drawCircle(ink, 9*u, style = outline); dot(9,9); dot(16,11); dot(10,16) }
            Mark.Share -> { dot(5,12); dot(18,5); dot(18,19); line(5,12,18,5); line(5,12,18,19) }
            Mark.Clear -> {
                line(4,6,20,6); line(9,3,15,3); line(6,6,7,21); line(18,6,17,21)
                line(7,21,17,21); line(10,10,10,17); line(14,10,14,17)
            }
            Mark.Info -> { drawCircle(ink, 9*u, style = outline); line(12,8,12,8); line(12,12,12,16) }
            Mark.Import, Mark.Update -> {
                val up = mark == Mark.Update
                val y = if (up) 4 else 16
                line(12,4,12,16); line(7,10,12,y); line(17,10,12,y); line(4,20,20,20)
            }
        }
    }
}
