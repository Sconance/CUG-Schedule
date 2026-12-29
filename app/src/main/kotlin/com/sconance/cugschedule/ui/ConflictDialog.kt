package com.sconance.cugschedule.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sconance.cugschedule.data.EventTime
import com.sconance.cugschedule.data.TimeConflict
import kotlinx.coroutines.*

internal class ConflictCheck(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
    var pending by mutableStateOf<List<TimeConflict>>(emptyList())
        private set
    private var commit: (() -> Unit)? = null

    fun run(check: suspend () -> List<TimeConflict>, save: (Boolean) -> Unit) {
        if (busy || pending.isNotEmpty()) return
        busy = true
        scope.launch {
            val conflicts = try {
                withContext(Dispatchers.Default) { check() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
                return@launch
            } finally { busy = false }
            if (conflicts.isEmpty()) save(false) else {
                commit = { save(true) }
                pending = conflicts
            }
        }
    }

    fun finish(confirmed: Boolean) {
        val action = commit
        commit = null
        pending = emptyList()
        if (confirmed) action?.invoke()
    }
}

@Composable
internal fun rememberConflictCheck(): ConflictCheck {
    val scope = rememberCoroutineScope()
    return remember(scope) { ConflictCheck(scope) }
}

private fun EventTime.summary() = "$title\n$start–$end  $place"

@Composable
internal fun ConflictDialog(check: ConflictCheck) {
    val conflicts = check.pending
    when {
        check.busy -> AlertDialog(onDismissRequest = {}, confirmButton = {},
            text = { Text("正在检查时间冲突…") })
        check.failed -> AlertDialog(onDismissRequest = { check.failed = false },
            text = { Text("无法读取完整安排，尚未保存。请返回后重试。") },
            confirmButton = { TextButton({ check.failed = false }) { Text("返回修改") } })
        conflicts.isNotEmpty() -> AlertDialog(onDismissRequest = { check.finish(false) },
            title = { Text("发现 ${conflicts.size} 处时间冲突") },
            text = {
                LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Text("继续保存会保留重叠的安排。") }
                    items(conflicts) { clash ->
                        HorizontalDivider()
                        Text("${clash.proposed.date} · ${clash.table}", style = MaterialTheme.typography.titleSmall)
                        Text(clash.proposed.summary())
                        Text(clash.existing.summary(), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            dismissButton = { TextButton({ check.finish(false) }) { Text("返回修改") } },
            confirmButton = { TextButton({ check.finish(true) }) { Text("继续保存") } })
    }
}
