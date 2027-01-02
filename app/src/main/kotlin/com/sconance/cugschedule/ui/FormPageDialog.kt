@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sconance.cugschedule.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

internal val LocalFormClose = staticCompositionLocalOf<() -> Unit> { {} }

/** Use a full-width page for long or interactive forms, leaving short confirmations as dialogs. */
@Composable
internal fun FormPageDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit = {},
    fullPage: Boolean = true,
    sheet: Boolean = false,
    animateClose: Boolean = false
) {
    if (sheet) {
        ModalBottomSheet(onDismissRequest = onDismissRequest,
            shape = MaterialTheme.shapes.extraLarge,
            sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = .97f)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ProvideTextStyle(MaterialTheme.typography.titleLarge) { title() }
                Box(Modifier.weight(1f, fill = false)) { text() }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    dismissButton()
                    confirmButton()
                }
            }
        }
        return
    }
    if (!fullPage) {
        AlertDialog(shape = MaterialTheme.shapes.extraLarge, onDismissRequest = onDismissRequest, title = title, text = text,
            confirmButton = confirmButton, dismissButton = dismissButton)
        return
    }
    val returning = LocalReturningForm.current
    val x = remember { Animatable(if (returning) -.32f else 1f) }
    val covers = LocalNavigation.current?.covers
    var closing by remember { mutableStateOf(false) }
    val dismiss: () -> Unit = if (animateClose) ({ closing = true }) else onDismissRequest
    val latestClose by rememberUpdatedState(onDismissRequest)
    DisposableEffect(covers, x) {
        val amount = { if (x.value < 0f) 0f else 1f - x.value }
        covers?.add(amount)
        onDispose { covers?.remove(amount) }
    }
    LaunchedEffect(closing) {
        x.animateTo(if (closing) 1f else 0f, slideSpec)
        if (closing) {
            latestClose()
            // A pending save can veto dismissal. Restore controls if still mounted.
            withFrameNanos { }
            closing = false
        }
    }
    Dialog(onDismissRequest = dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false,
            dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        val scheme = MaterialTheme.colorScheme
        val view = LocalView.current
        SideEffect {
            val window = (view.parent as? DialogWindowProvider)?.window
            if (window != null) {
                window.setDimAmount(0f)
                window.setWindowAnimations(0)
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                val light = scheme.background.luminance() > .5f
                controller.isAppearanceLightStatusBars = light
                controller.isAppearanceLightNavigationBars = light
            }
        }
        Surface(Modifier.fillMaxSize().formWindow { x.value }, color = scheme.background, contentColor = scheme.onBackground) {
            Column(Modifier.fillMaxSize().mountains().graphicsLayer { translationX = size.width * x.value }.safeDrawingPadding().imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(min = 56.dp)
                    .padding(start = 6.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    BackDisc(dismiss)
                    Box(Modifier.weight(1f).padding(start = 4.dp, top = 8.dp, bottom = 8.dp)) {
                        ProvideTextStyle(MaterialTheme.typography.titleLarge) { title() }
                    }
                }
                HorizontalDivider(color = scheme.outlineVariant)
                Box(Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)) {
                    CompositionLocalProvider(LocalReturningForm provides false) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium) { text() }
                    }
                }
                HorizontalDivider(color = scheme.outlineVariant)
                FlowRow(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    CompositionLocalProvider(LocalFormClose provides dismiss) {
                        dismissButton()
                        Spacer(Modifier.width(8.dp))
                        confirmButton()
                    }
                }
            }
        }
    }
}

@Composable
internal fun DiscardChanges(continueEditing: () -> Unit, discard: () -> Unit) {
    AlertDialog(onDismissRequest = continueEditing,
        title = { Text("放弃未保存的修改？") },
        confirmButton = { TextButton(discard) { Text("放弃修改") } },
        dismissButton = { TextButton(continueEditing) { Text("继续编辑") } })
}

@Composable
internal fun FormSection(title: String) {
    Row(Modifier.padding(top = 8.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.width(4.dp).height(15.dp).background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small))
        Text(title, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
internal fun ExitConfirmation(show: Boolean, hide: () -> Unit, close: () -> Unit) {
    if (show) DiscardChanges(hide) { hide(); close() }
}

@Composable
internal fun DelayedProgress() {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(180); visible = true }
    if (visible) LinearProgressIndicator(Modifier.fillMaxWidth())
}

@Composable
internal fun SaveShield() {
    Dialog(onDismissRequest = {}) { DelayedProgress() }
}
