@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.sconance.cugschedule.ui

import androidx.compose.foundation.*
import androidx.core.content.edit
import android.os.PowerManager
import com.sconance.cugschedule.data.forPage
import com.sconance.cugschedule.importer.timed
import com.sconance.cugschedule.data.actualLessons
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.presentation.*
import java.time.LocalDate
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.delay
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.drawBehind
import com.sconance.cugschedule.importer.Exam

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb

internal fun DisplayOptions.color(id: String, name: String) =
    colors[id]?.let { Color(it) } ?: palette[Math.floorMod(name.hashCode(), palette.size)]

// Alternate cool and warm hues early, then vary lightness as the timetable fills.
internal val palette = listOf(
    0xFF2678E8, 0xFFF28D24, 0xFF009C82, 0xFFE74984,
    0xFF7953D6, 0xFF84AD21, 0xFF00A7CC, 0xFFEB5144,
    0xFF424EB3, 0xFFD2A10C, 0xFF229344, 0xFFB646C2,
    0xFF096480, 0xFFBA6238, 0xFF41B99D, 0xFFA42C59,
    0xFF8990F5, 0xFF628234, 0xFF50B6EF, 0xFFFF785D
).map { Color(it) }

private fun automaticColors(count: Int, scheme: Int): List<Int> {
    val slots = (if (scheme == 0) palette else palette.take(12)).mapIndexedTo(linkedSetOf()) { i, color ->
        if (scheme == 0) color.toArgb() else {
            val center = when (scheme) { 1 -> 185; 2 -> 39; else -> 284 }
            Color.hsv((center + 360 + (i * 5 % 12 - 6) * 13) % 360f,
                if (i % 3 == 0) .52f else .78f, if (i % 2 == 0) .72f else .96f).toArgb()
        }
    }
    var i = 0
    while (slots.size < count) {
        val hue = ((i * 137.507764) % 360).toFloat().coerceAtMost(359.999f)
        val saturation = when (i % 3) { 0 -> .63f; 1 -> .9f; else -> .76f }
        val brightness = if (i % 2 == 0) .78f else .96f
        slots.add(Color.hsv(hue, saturation, brightness).toArgb())
        i++
    }
    return slots.toList()
}

// Resolve once per semester, never persist generated colours as manual overrides.
internal fun DisplayOptions.resolved(courses: List<Course>): DisplayOptions {
    if (courses.isEmpty()) return this
    val groups = courses.groupBy { it.details.name.trim() }
    val chosen = groups.mapValues { (_, group) -> group.firstNotNullOfOrNull { colors[it.id] } }
    // Reserve each course's original slot so recolouring one doesn't shift the entire palette.
    val slots = automaticColors(groups.size + chosen.values.count { it != null }, scheme)
    val used = chosen.values.toSet()
    val free = slots.filterNot { it in used }
    val reserved = groups.keys.mapIndexedNotNull { index, name ->
        slots[index % slots.size].takeIf { chosen[name] == null }
    }.toSet()
    val replacements = (free - reserved).ifEmpty { free }.ifEmpty { slots }
    var next = 0
    val assigned = mutableMapOf<String, Int>()
    groups.entries.forEachIndexed { index, (name, group) ->
        val color = chosen[name] ?: slots[index % slots.size].takeUnless { it in used }
            ?: replacements[next++ % replacements.size]
        group.forEach { assigned[it.id] = color }
    }
    return copy(colors = assigned)
}

private const val days = "一二三四五六日"

@Composable
fun ScheduleScreen(state: ScheduleUiState, onAction: (ScheduleAction) -> Unit,
                   exams: (WeekSchedule) -> List<Exam> = { emptyList() },
                   manageExams: () -> Unit = {},
                   inspectExam: (Exam) -> Unit = {},
                   hasLinkedExams: Boolean = false, allExams:List<Exam> = emptyList(),
                   quickImport: (() -> Unit)? = null,
                   quickTables: (() -> Unit)? = null,
                   searchableExams:List<Exam> = emptyList(),
                   refreshSchool:(()->Unit)?=null,
                   addExam: (() -> Unit)? = null,
                   editSemester: (() -> Unit)? = null,
                   quickSettings: (() -> Unit)? = null,
                   savedScroll: MutableIntState? = null,
                   editorFromSettings: String? = null, backToSettings: () -> Unit = {},
                   imports: @Composable (() -> Unit) -> Unit = {}) {
    val context = LocalContext.current
    val prefs = remember(state.activeTableId) {
        context.getSharedPreferences("display-${state.activeTableId}", 0)
    }
    var options by remember(prefs) { mutableStateOf(prefs.options()) }
    var settings by remember(prefs) { mutableStateOf(false) }
    if (settings) DisplaySettings(options, (state.content as? WeekContent.Ready)?.schedule,
        { settings = false }) { it.save(prefs); context.sendBroadcast(com.sconance.cugschedule.widgetRefresh(context)); options = it; settings = false }
    var addMenu by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val editorStates = rememberSaveableStateHolder()
    var stack by rememberSaveable(state.activeTableId, editorFromSettings) {
        mutableStateOf(when (editorFromSettings) {
            "add" -> listOf<Editor>(Editor.Form(null))
            "courses" -> listOf<Editor>(Editor.All)
            "records" -> listOf<Editor>(Editor.Records)
            else -> if(editorFromSettings?.startsWith("detail/")==true) listOf(Editor.Detail(editorFromSettings.substringAfter("/"))) else emptyList()
        })
    }
    val editor = stack.lastOrNull()
    val previousDepth = remember(state.activeTableId, editorFromSettings) { intArrayOf(0) }
    val returning = remember(stack.size) { stack.size < previousDepth[0] }
    androidx.compose.runtime.SideEffect { previousDepth[0] = stack.size }
    var tablePicker by remember { mutableStateOf(false) }
    fun open(page: Editor?) {
        onAction(ScheduleAction.ClearCourseResult)
        if (page == null) {
            editorStates.removeState(stack.size)
            stack = stack.dropLast(1)
            if (stack.isEmpty() && editorFromSettings != null) backToSettings()
        } else if (page != stack.lastOrNull()) {
            stack = stack + page
        }
    }
    val ready = (state.content as? WeekContent.Ready)?.schedule
    // Keep the last valid snapshot during reloads, never across a different table/term.
    var previous by remember(state.activeTableId, state.term) { mutableStateOf<WeekSchedule?>(null) }
    SideEffect { if (ready != null) previous = ready }
    val snapshot = ready ?: previous
    // On rename, retain the destination group's manual choice. New names keep their existing color.
    var previousNames by remember(prefs) { mutableStateOf<Map<String, String>>(emptyMap()) }
    LaunchedEffect(prefs, snapshot?.courses) {
        val courses = snapshot?.courses ?: return@LaunchedEffect
        val names = courses.associate { it.id to it.details.name.trim() }
        val changed = names.filter { (id, name) -> previousNames[id] != name }
        if (previousNames.isNotEmpty() && changed.isNotEmpty()) {
            val saved = options.colors
            val stable = names.mapNotNull { (id, name) ->
                saved[id]?.takeIf { previousNames[id] == name }?.let { name to it }
            }.toMap()
            val inherited = changed.mapNotNull { (id, name) -> stable[name]?.let { id to it } }.toMap()
            if (inherited.isNotEmpty()) {
                options = options.copy(colors = saved + inherited)
                prefs.edit { inherited.forEach { (id, rgb) -> putInt("course:$id", rgb) } }
            }
        }
        previousNames = names
    }
    val styled = remember(options, snapshot?.courses) { options.resolved(snapshot?.courses.orEmpty()) }
    fun jumpTo(date: LocalDate) {
        val term = state.term ?: return
        if (term.displayWeek(date) !in term.browsingWeeks) return
        stack.indices.forEach { editorStates.removeState(it + 1) }
        stack = emptyList()
        onAction(ScheduleAction.JumpDate(date))
    }
    var search by remember(state.activeTableId) { mutableStateOf(false) }
    if(search && snapshot!=null) StudySearch(snapshot,searchableExams,allExams,styled,state.today,{search=false},::jumpTo,
        {open(Editor.Detail(it))},inspectExam)
    var deleting by remember(state.activeTableId, state.term) { mutableStateOf<CourseEdit.Restore?>(null) }
    var beforeCancel by remember { mutableStateOf<CourseEdit?>(null) }
    var undo by remember(state.activeTableId, state.term) { mutableStateOf<CourseEdit?>(null) }
    LaunchedEffect(undo) { if (undo != null) { delay(7000); undo = null } }
    @Composable fun UndoBar() {
        undo?.let { restore ->
            Snackbar(action = { TextButton({
                undo = null
                onAction(ScheduleAction.EditCourse(restore))
            }) { Text("撤销", color = MaterialTheme.colorScheme.inversePrimary) } }) {
                Text(if(restore is CourseEdit.Restore) "已删除「${restore.course.details.name}」" else "已停课一次", maxLines = 2)
            }
        }
    }
    fun today() = onAction(ScheduleAction.GoToToday)
    LaunchedEffect(state.courseResult) {
        val saved = state.courseResult as? CourseResult.Saved
        if (saved != null) {
            val current = editor
            if (current is Editor.Confirm && current.edit is CourseEdit.Delete) undo = deleting
            if (current is Editor.Confirm && current.edit is CourseEdit.Cancel) {
                undo=beforeCancel
                beforeCancel=null
            }
            deleting = null
            if (current is Editor.Confirm && current.edit is CourseEdit.Delete && stack.getOrNull(stack.lastIndex - 1) is Editor.Detail) {
                editorStates.removeState(stack.size)
                stack = stack.dropLast(1)
            }
            if (stack.isNotEmpty()) open(null)
        }
    }
    editor?.let { page ->
        if (ready != null) editorStates.SaveableStateProvider(stack.size) {
            androidx.compose.runtime.CompositionLocalProvider(LocalReturningForm provides returning) {
                CourseEditor(page, ready, state.courseResult, state.pickedDate ?: state.today, styled, { course, color ->
                    com.sconance.cugschedule.WidgetChanges.dirty.set(true)
                    options = options.withCourseColor(ready.courses, course, color)
                    prefs.edit {
                        ready.courses.filter { it.details.name.trim() == course.details.name.trim() }.forEach {
                            val key = "course:" + it.id
                            if (color == null) remove(key) else putInt(key, color)
                        }
                    }
                }, ::open, ::jumpTo, allExams, { stack = emptyList(); inspectExam(it) }, { UndoBar() }) { edit ->
                    undo = null
                    if(edit is CourseEdit.Cancel) {
                        val previous=ready.courses.find { it.id==edit.id }?.changes?.find { it.occurrenceId==edit.occurrenceId }
                        val target=previous?.target
                        beforeCancel=when {
                            target==null -> CourseEdit.Undo(edit.id,edit.occurrenceId)
                            previous.originalWeek==null -> CourseEdit.Extra(edit.id,target)
                            else -> CourseEdit.Move(edit.id,edit.occurrenceId,target)
                        }
                    }
                    if (edit is CourseEdit.Delete) {
                        val i = ready.courses.indexOfFirst { it.id == edit.id }
                        if (i >= 0) deleting = CourseEdit.Restore(ready.courses[i], i, ready.term, ready.campus)
                    }
                    onAction(ScheduleAction.EditCourse(edit))
                }
            }
        }
    }
    if (editorFromSettings == "courses" || editorFromSettings == "records") {
        if (ready == null) androidx.activity.compose.BackHandler { backToSettings() }
        return
    }
    val count = state.term?.weekCount ?: 0
    val defaultScheme = MaterialTheme.colorScheme
    var hue by remember(options.photo) { mutableStateOf<Float?>(null) }
    val dark = defaultScheme.surface.luminance() < .4f
    val scheme = hue?.takeIf { options.wallTheme && options.photo != null }?.let {
        defaultScheme.copy(primary = Color.hsv(it, if (dark) .36f else .85f, if (dark) 1f else .46f),
            onPrimary = if (dark) Color.Black else Color.White,
            primaryContainer = Color.hsv(it, if (dark) .52f else .18f, if (dark) .35f else .99f))
    } ?: defaultScheme
    val glass = LocalGlass.current
    val tint = options.background?.let { Color(it) }
    val base = tint?.let { lerp(it, scheme.background, .50f) } ?: scheme.background
    val weekCounts = remember(snapshot?.term, snapshot?.courses) {
        mutableMapOf<Int, Int>()
    }
    var weekPicker by remember { mutableStateOf(false) }
    if (weekPicker && count > 0) FormPageDialog(onDismissRequest = { weekPicker = false },
        title = { Text("选择教学周") },
        confirmButton = { TextButton({ weekPicker = false; editSemester?.invoke() }, enabled = editSemester != null) { Text("修改学期起始周") } },
        dismissButton = { TextButton({ weekPicker = false }) { Text("关闭") } },
        text = {
            val courseDates by produceState(emptySet<LocalDate>(), snapshot?.term, snapshot?.courses) {
                val current = snapshot ?: return@produceState
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    buildSet {
                        current.courses.forEach { course ->
                            course.actualLessons(current.term).forEach { add(it.date) }
                        }
                    }
                }
            }
            val examDates = remember(allExams, options.showExams) {
                if (options.showExams) allExams.mapNotNull { it.timed()?.date }.toSet() else emptySet()
            }
            val columns = if (LocalDensity.current.fontScale > 1.15f) 1 else 2
            val startRow = ((state.week.coerceIn(1, count) - 1) / columns - 2).coerceAtLeast(0)
            Column {
            val anchor = snapshot?.monday ?: state.today
            DateField((state.pickedDate ?: state.today).takeIf { it in anchor..anchor.plusDays(6) } ?: anchor,
                "按日期跳转", lessons = courseDates, tests = examDates) {
                weekPicker = false
                jumpTo(it)
            }
            LazyColumn(Modifier.fillMaxWidth(), state = rememberLazyListState(startRow),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items((count - 1) / columns + 1) { index ->
                    val first = index * columns + 1
                    val row = first..minOf(count, first + columns - 1)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        row.forEach { number ->
                            FilterChip(number == state.week, {
                                onAction(ScheduleAction.SelectWeek(number)); weekPicker = false
                            }, {
                                Column(Modifier.padding(vertical = 6.dp)) {
                                    val total = snapshot?.let {
                                        weekCounts.getOrPut(number) { it.forPage(number).lessons.size }
                                    }
                                    Text("第${number}周 · ${total ?: 0}次课")
                                    snapshot?.term?.firstMonday?.plusWeeks(number - 1L)?.let { start ->
                                        val end = start.plusDays(6)
                                        Text("${start.monthValue}/${start.dayOfMonth} – ${end.monthValue}/${end.dayOfMonth}", fontSize = 12.sp)
                                    }
                                }
                            }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                        }
                        repeat(columns - row.count()) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            }
        })
    val backdrop = if (glass && tint == null && options.photo == null) Modifier else Modifier.background(Brush.verticalGradient(
        listOf(base, lerp(base, scheme.primaryContainer, .32f), scheme.background)))
    MaterialTheme(colorScheme = scheme) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.matchParentSize().stationaryWallpaper().then(backdrop)) {
            options.photo?.let { Wallpaper(it, options) { value -> hue = value } }
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().displayCutoutPadding()) {
            Surface(color = scheme.surface.copy(alpha = if (glass && options.photo == null) .30f else .88f)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 2.dp)) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val room = maxWidth - 150.dp * LocalDensity.current.fontScale
                        val narrow = room < 240.dp
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                val title = when {
                                    count == 0 -> "课程表"
                                    state.week < 1 -> "第0周"
                                    else -> "第${state.week}周"
                                }
                                Text(if (count > 0) "$title ▾" else title,
                                    Modifier.clickable(enabled = count > 0) { weekPicker = true },
                                    fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold,
                                    color = scheme.onSurface, maxLines = 1)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (count > 0 && state.week !in 1..count)
                                        Text(if (state.week < 1) "未开学" else "已结课", Modifier.padding(end = 5.dp), fontSize = 12.sp, color = scheme.onSurfaceVariant)
                                    Box(Modifier.weight(1f, fill = false)) {
                                        Text((state.catalog.tables.find { it.id == state.activeTableId }?.name ?: "选择课表") + " ▾",
                                            Modifier.fillMaxWidth().clickable { tablePicker = true }, fontSize = 12.sp,
                                            color = scheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if(tablePicker) ModalBottomSheet(onDismissRequest={tablePicker=false}) {
                                            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=16.dp,vertical=8.dp)) {
                                            Text("切换课表",Modifier.padding(horizontal=14.dp,vertical=8.dp),style=MaterialTheme.typography.titleLarge)
                                            state.catalog.tables.filterNot { it.archived }.forEach { table ->
                                                DropdownMenuItem({ Text((if (table.id == state.activeTableId) "✓ " else "") +
                                                    table.name + " · " + table.campus.label() + if(table.id==state.catalog.defaultId) " · 默认" else "") }, {
                                                    tablePicker = false; onAction(ScheduleAction.SelectTable(table.id))
                                                })
                                            }
                                            state.activeTableId?.let { id ->
                                                SyncRow(id,"刷新当前课表") { tablePicker=false;refreshSchool?.invoke() }
                                            }
                                            if (quickTables != null) {
                                                HorizontalDivider()
                                                DropdownMenuItem({ Text("管理所有课表") }, { tablePicker = false; quickTables() })
                                            }
                                            }
                                        }
                                    }
                                }
                            }
                            Row(if (glass) Modifier.background(scheme.surface.copy(alpha = .76f), RoundedCornerShape(28.dp))
                                .border(1.dp, scheme.surface, RoundedCornerShape(28.dp)) else Modifier) {
                                TextButton(::today, enabled = count > 0, modifier = Modifier.size(48.dp),
                                    contentPadding = PaddingValues(0.dp)) {
                                    Text("今日", fontSize = 13.sp, maxLines = 1)
                                }
                                Box {
                                    TextButton({ addMenu = true }, contentPadding = PaddingValues(0.dp),
                                        modifier = Modifier.size(48.dp).semantics { contentDescription = "新增安排" }) {
                                        Text("＋", fontSize = 23.sp)
                                    }
                                    DropdownMenu(addMenu, { addMenu = false }) {
                                        DropdownMenuItem({ Text("添加课程") }, { addMenu = false; open(Editor.Form(null)) }, enabled = ready != null)
                                        DropdownMenuItem({ Text("添加考试") }, { addMenu = false; addExam?.invoke() }, enabled = addExam != null)
                                        DropdownMenuItem({ Text("添加补课") }, { addMenu = false; open(Editor.ExtraPicker) },
                                            enabled = !ready?.courses.isNullOrEmpty())
                                    }
                                }
                                TextButton({ if (quickSettings != null) quickSettings() else settings = true },
                                    contentPadding = PaddingValues(horizontal = 4.dp), modifier = Modifier.size(48.dp)) { if (glass || narrow) GlassAction(true) else Text("设置", fontSize = 13.sp, maxLines = 1) }
                                Box {
                                    TextButton({ menu = true }, contentPadding = PaddingValues(horizontal = 4.dp),
                                        modifier = Modifier.size(48.dp).semantics { contentDescription = "更多课表操作" }) { Text("⋮", fontSize = 24.sp) }
                                    DropdownMenu(menu, { menu = false }, modifier = Modifier.heightIn(max = 480.dp)) {
                                        DropdownMenuItem({ Text("搜索课程与考试") }, { menu = false; search=true }, enabled = ready != null)

                                        HorizontalDivider()
                                        imports { menu = false }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = .6f))
            when {
                state.content == WeekContent.Error -> Button({ onAction(ScheduleAction.Retry) }) { Text("加载失败，重试") }
                state.content == WeekContent.NoTerms -> EmptySchedule(quickImport, quickTables)
                snapshot == null || count <= 0 -> DelayedProgress()
                else -> key(state.activeTableId, state.term?.id) {
                    if (snapshot.courses.isEmpty() && snapshot.lessons.isEmpty() && !hasLinkedExams && exams(snapshot).isEmpty()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            quickImport?.let { TextButton(it) { Text("导入与同步") } }
                            TextButton({ open(Editor.Form(null)) }) { Text("手动添加课程") }
                            quickTables?.let { TextButton(it) { Text("课表管理") } }
                        }
                    }
                    val range = snapshot.term.browsingWeeks
                    // Refresh the action target on settlement without invalidating every cell.
                    val editWeek by rememberUpdatedState(ready?.week?.takeIf { it == state.week })
                    val showEditor by rememberUpdatedState<(Editor) -> Unit> { open(it) }
                    val dispatch by rememberUpdatedState(onAction)
                    val selectDate = remember { { date: LocalDate -> dispatch(ScheduleAction.PickDate(date)) } }
                    LaunchedEffect(snapshot.term,snapshot.campus,snapshot.courses,state.week) {
                        delay(100)
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            for(number in listOf(state.week-1,state.week+1)) {
                                if(number in range) snapshot.forPage(number)
                            }
                        }
                    }
                    WeekPager(range.last - range.first + 1, state.week - range.first, { onAction(ScheduleAction.SelectWeek(it + range.first)) },
                        Modifier.fillMaxSize()) { page ->
                        val week = remember(snapshot.term, snapshot.campus, snapshot.courses, page) {
                            val number=page+range.first
                            snapshot.forPage(number)
                        }
                        val pageExams = remember(week, allExams, options.showExams) {
                            if (options.showExams) exams(week) else emptyList()
                        }
                        WeekGrid(week, state.today, state.pickedDate ?: state.today,
                            selectDate, state.revealWeekend, styled, pageExams, manageExams, inspectExam, allExams,
                            { date -> dispatch(ScheduleAction.JumpDate(date)) }, if (week.week == state.week) savedScroll else null,
                            { updated ->
                                options=options.copy(names=updated.names,rooms=updated.rooms)
                                options.save(prefs)
                                context.sendBroadcast(com.sconance.cugschedule.widgetRefresh(context))
                            }) { editor ->
                            // A neighbouring preview is not an edit target until the week is settled.
                            if (editWeek == week.week) showEditor(editor)
                        }
                    }
                }
            }
        }
        if (editor == null && undo != null) Box(Modifier.align(Alignment.BottomCenter).padding(12.dp)) { UndoBar() }
    }
    }
}

@Composable
private fun DateLabel(date: LocalDate, campus: Campus, ink: Color) {
    val day = if (date.dayOfMonth == 1) date.monthValue.toString() + "/1" else date.dayOfMonth.toString()
    val change = remember(campus, date) { campus.changeOn(date) }
    @Composable fun label(text: String) {
        Text(text, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            color = ink, fontWeight = FontWeight.Bold, fontSize = 12.sp,
            lineHeight = 14.sp, maxLines = 1, softWrap = false)
    }
    if (change == null) {
        label(day)
        return
    }
    val season = if (change == BellSchedule.SUMMER) "夏" else "冬"
    val context = LocalContext.current
    if (context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true ||
        !android.animation.ValueAnimator.areAnimatorsEnabled()) {
        label("$day$season")
        return
    }
    var showSeason by remember(date) { mutableStateOf(false) }
    LaunchedEffect(date) {
        while (true) {
            delay(if (showSeason) 1600L else 3000L)
            showSeason = !showSeason
        }
    }
    AnimatedContent(
        targetState = showSeason,
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = day + "，启用" + season + "季作息"
        },
        transitionSpec = {
            slideInVertically(tween(320)) { it } togetherWith slideOutVertically(tween(320)) { -it }
        },
        contentAlignment = Alignment.Center,
        label = "schedule-change"
    ) { seasonVisible -> label(if (seasonVisible) season else day) }
}

@Composable
private fun EmptySchedule(importAction: (() -> Unit)?, tables: (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Surface(color = scheme.surface.copy(alpha = .94f), shape = RoundedCornerShape(28.dp),
            border = BorderStroke(1.dp, scheme.outlineVariant)) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = RoundedCornerShape(20.dp), color = scheme.primaryContainer) {
                    Text("课", Modifier.padding(horizontal = 19.dp, vertical = 10.dp),
                        color = scheme.onPrimaryContainer, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                }
                Text("从这里开始你的课表", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                importAction?.let { Button(it, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("导入课表") } }
                tables?.let { TextButton(it) { Text("课表管理") } }
            }
        }
    }
}

@Composable
private fun WeekGrid(week: WeekSchedule, today: LocalDate, picked: LocalDate, pick: (LocalDate) -> Unit, revealWeekend: Boolean, options: DisplayOptions, exams: List<Exam>, manage: () -> Unit, inspectExam: (Exam) -> Unit, allExams:List<Exam>,jump:(LocalDate)->Unit,savedScroll: MutableIntState?, saveAliases:(DisplayOptions)->Unit, open: (Editor) -> Unit) {
    val revealToday = revealWeekend && picked in week.days && picked.dayOfWeek.value > 5
    val dates = remember(week, options.weekends, revealToday) {
        if (revealToday) week.days.keys.toList() else options.dates(week)
    }
    val now = if (today in dates && (options.timeline || options.highlight || options.fade)) {
        minuteClock().toLocalTime()
    } else null
    var selectedExams by remember { mutableStateOf<List<Exam>>(emptyList()) }
    val inactive = remember(week, options.inactive) { if (options.inactive) week.placeholders() else emptyList() }
    val grid = remember(week, exams, dates, inactive) { ExamGrid(week, exams, dates, week.lessons + inactive) }
    val visible = remember(week, dates, inactive) {
        (week.lessons + inactive).filter { it.date in dates }.groupBy { it.date }
    }
    val axis = picked.takeIf { it in dates } ?: today.takeIf { it in dates } ?: week.monday
    var selected by remember { mutableStateOf<List<Lesson>>(emptyList()) }
    var agenda by remember(week.monday) { mutableStateOf<LocalDate?>(null) }
    agenda?.let { date -> DayAgenda(date, week, exams, { agenda = null }, { selected = listOf(it) }, inspectExam) }
    var quick by remember { mutableStateOf<Lesson?>(null) }
    quick?.let { lesson ->
        week.courses.find { it.id == lesson.courseId }?.let { course ->
            fun action(page: Editor) { quick = null; open(page) }
            FormPageDialog(onDismissRequest = { quick = null }, sheet = true,
                title = { Text(lesson.name) }, confirmButton = { TextButton({ quick = null }) { Text("关闭") } },
                text = {
                    Column {
                        if (lesson !in inactive) {
                            TextButton({ action(Editor.Once(course, lesson.slot(), lesson.occurrenceId)) }) { Text("单次调课") }
                            TextButton({ action(Editor.Confirm("停上 ${lesson.date} 的这一次课？", CourseEdit.Cancel(course.id, lesson.occurrenceId))) }) { Text("停课一次") }
                        }
                        TextButton({ action(Editor.Once(course, lesson.slot(), null)) }) { Text("新增补课") }
                        TextButton({ action(Editor.Form(course)) }) { Text("编辑整门课") }
                    }
                })
        }
    }
    val glass = LocalGlass.current
    val side = (if (options.showAxisTime) 40.dp else 27.dp) * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(horizontal = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${axis.monthValue}月", Modifier.width(side), fontSize = 12.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            dates.forEachIndexed { i, date ->
                val active = date == picked
                Column(Modifier.weight(1f).background(
                    if (active) scheme.primary else scheme.surface.copy(alpha = .55f), RoundedCornerShape(10.dp))
                    .clickable { if (active) agenda = date else pick(date) }.semantics { this.selected = active }.padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    val ink = if (active) scheme.onPrimary else if (date == today) scheme.primary else scheme.onSurfaceVariant
                    Text(days[date.dayOfWeek.value - 1].toString(), color = ink, fontSize = 11.sp, lineHeight = 13.sp)
                    DateLabel(date, week.campus, ink)
                    if(options.dailyCount) {
                        val total=remember(week,date,exams) { week.lessons.count { it.date==date } + exams.count { it.timed()?.date==date } }
                        Text(total.toString()+"项",color=ink,fontSize=9.sp,lineHeight=11.sp)
                    }
                }
            }
        }
        if (grid.fallback.isNotEmpty()) ExamStrip(grid.fallback, manage)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val columnWidth = (maxWidth - side) / dates.size.toFloat()
            val minSlot = (if (options.fitScreen && options.compact) 38.dp else 44.dp) * fontScale
            val density = LocalDensity.current
            val available = constraints.maxHeight - with(density) { 1.dp.roundToPx() * 2 }
            val pixels = with(density) {
                val target = (if (options.fitScreen && options.compact) 52 else options.height).dp.roundToPx()
                (if (options.fitScreen) minOf(target, available / grid.height) else target).coerceAtLeast(minSlot.roundToPx())
            }
            val slot = with(density) { pixels.toDp() }
            val initialOffset = remember { savedScroll?.intValue ?: 0 }
            val scroll = rememberScrollState(initialOffset)
            DisposableEffect(scroll, savedScroll) {
                onDispose { savedScroll?.intValue = scroll.value }
            }
            val vertical = if (pixels * grid.height > available) Modifier.verticalScroll(scroll) else Modifier
            Row(Modifier.fillMaxWidth().then(vertical).padding(vertical = 1.dp)) {
                Column(Modifier.width(side), horizontalAlignment = Alignment.CenterHorizontally) {
                    week.gridPeriods(axis).forEach { period ->
                        Column(Modifier.height(slot), verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(period.number.toString(), fontWeight = FontWeight.SemiBold, color = scheme.onSurface, fontSize = 12.sp, lineHeight = 14.sp)
                            if (options.showAxisTime) for (time in listOf(period.start, period.end))
                                Text(time.toString(), fontSize = 9.sp, lineHeight = 11.sp, color = scheme.onSurfaceVariant)
                        }
                    }
                }
                dates.forEach { date ->
                    val blocks = remember(grid, date) { grid.blocks.filter { it.item.date == date } }
                    Box(Modifier.weight(1f).height(slot * grid.height)
                        .background(if (date == picked) scheme.primaryContainer.copy(alpha = .36f) else scheme.surface.copy(alpha = .25f), RoundedCornerShape(10.dp))) {
                        val add = rememberUpdatedState(open)
                        val allowed = date >= week.term.startsOn && week.week in 1..week.term.weekCount
                        val lines = scheme.outlineVariant.copy(alpha = .55f)
                        fun addPeriod(index: Int) {
                            add.value(Editor.Form(null, Meeting(date.dayOfWeek, index + 1, index + 1, (1..week.term.weekCount).filter { week.term.firstMonday.plusWeeks(it-1L).with(date.dayOfWeek)>=week.term.startsOn }.toSet(),
                                campus = Campus.FUTURE_CITY.takeIf { week.extended && index >= 10 })))
                        }
                        Canvas(Modifier.matchParentSize().then(if (!allowed) Modifier else Modifier
                            .pointerInput(grid, date, pixels) {
                                fun addAt(point: Offset) {
                                    val row = (point.y / pixels).toInt()
                                    week.periods.indices.firstOrNull { grid.top(it).toInt() == row }?.let(::addPeriod)
                                }
                                detectTapGestures(onTap = ::addAt, onLongPress = ::addAt)
                            }.semantics {
                                contentDescription = "周${days[date.dayOfWeek.value - 1]}空白课表"
                                customActions = week.periods.indices.map { n ->
                                    CustomAccessibilityAction("添加第${n+1}节课程") { addPeriod(n); true }
                                }
                            })) {
                            if (options.gridLines) {
                                val stroke = Stroke(.35.dp.toPx())
                                val inset = stroke.width / 2
                                week.periods.indices.forEach { n ->
                                    drawRoundRect(lines, Offset(inset, pixels * grid.top(n) + inset),
                                        Size(size.width - stroke.width, pixels - stroke.width),
                                        CornerRadius(5.dp.toPx()), style = stroke)
                                }
                            }
                        }
                        val layouts=remember(date,visible,grid,options.splitOverlap) {
                            arrangeCards(visible[date].orEmpty().map { CardSpan(grid.start(it),grid.finish(it),lesson=it) }+
                                blocks.map { CardSpan(it.top,it.bottom,exam=it) },options.splitOverlap)
                        }
                        layouts.forEach { card ->
                            val (item,cluster,lane,lanes,top,bottom)=card
                            val group=cluster.mapNotNull { it.lesson }
                            val tests=cluster.mapNotNull { it.exam?.item?.exam }
                            val width=columnWidth.value/lanes
                            val base=Modifier.offset(x=(width*lane).dp,y=slot*top)
                                .fillMaxWidth(1f/lanes).height(slot*(bottom-top))
                            fun selectAll() { selected=group;selectedExams=tests }
                            val block=item.exam
                            if(block!=null) {
                                ExamCard(block,options,if(lanes==1) cluster.size else 1,width,base,options.highlight && date==today &&
                                    now!=null && now>=block.item.start && now<block.item.end) {
                                    if(cluster.size==1) inspectExam(block.item.exam) else selectAll()
                                }
                                return@forEach
                            }
                            val first=requireNotNull(item.lesson)
                            val ghost = first in inactive
                            val times = if (now != null && date == today && !ghost) (if(lanes==1) group else listOf(first)).mapNotNull(week::timeOf) else emptyList()
                            val live = options.highlight && now != null && times.any { now >= it.start && now < it.end }
                            val faded = options.fade && now != null && times.isNotEmpty() && times.all { now >= it.end }
                            val accent = if (ghost) scheme.outline else options.color(first.courseId, first.name)
                            val color = if (ghost) scheme.surfaceVariant else if (options.softCards && scheme.surface.luminance()<.3f) lerp(accent,scheme.surface,.63f) else if (options.softCards)
                                lerp(accent, scheme.surface, if (glass) .43f else .49f) else accent
                            val fill = color.copy(alpha = options.opacity / 100f * if (faded) .48f else 1f)
                            val ink = if (fill.compositeOver(scheme.surface).luminance() > .18f) Color.Black else Color.White
                            val shadow = if (options.photo != null && fill.alpha < .76f) androidx.compose.ui.graphics.Shadow(
                                (if (ink == Color.White) Color.Black else Color.White).copy(alpha = .9f), blurRadius = 3f) else null
                            val shape = RoundedCornerShape(options.cardRadius.dp)
                            val inset = if (width < 44f * fontScale) 1.5f else 3f
                            val contentWidth = width - 3f - inset * 2
                            val font = if (options.compact && options.fitScreen) options.font.coerceAtMost(12).toFloat() else options.font.toFloat()
                            Column(base.padding(1.5.dp).clip(shape)
                                .background(fill)
                                .then(if(scheme.surface.luminance()<.3f && !ghost) Modifier.drawBehind {
                                    drawRect(accent, size=androidx.compose.ui.geometry.Size(2.dp.toPx(),size.height))
                                } else Modifier)
                                .border(if (live) 2.dp else 1.dp, if (live) scheme.primary else if (glass) Color.White.copy(alpha = .55f) else accent.copy(alpha = .6f), shape)
                                .combinedClickable(
                                    onClick = { selectAll() },
                                    onLongClickLabel = "课程快捷操作",
                                    onLongClick = {
                                        val course = week.courses.find { it.id == first.courseId }
                                        if (cluster.size == 1 && course != null) quick = first
                                        else selectAll()
                                    }
                                ).padding(horizontal = inset.dp, vertical = if (bottom - top < .8f) 1.dp else 4.dp)) {
                                val lines=((slot.value*(bottom-top)-11f)/((font+2.5f)*fontScale)).toInt().coerceAtLeast(1)
                                val room=first.room?.let { options.rooms[it] ?: it.roomLabel(options.shortRooms) }?.takeIf { options.room && it.isNotBlank() && lines>=2 && !(first.fixed!=null && options.time && lines==3) }
                                val teacher=first.teacher?.takeIf { options.teacher && it.isNotBlank() && lines>=6 }
                                val timeSize=denseTimeFont(contentWidth,fontScale,minOf(font,11f))
                                val range = first.fixed
                                val time = when {
                                    !options.time || ghost || timeSize == null -> null
                                    range != null && lines >= 3 -> range.start.toString() + "\n" + range.end
                                    lines >= 4 -> week.timeOf(first)?.start?.toString()
                                    else -> null
                                }
                                val timeLines = time?.lines()?.size ?: 0
                                val prefix=when {
                                    cluster.size>1 && lanes==1 -> "+${cluster.size-1} "
                                    ghost -> "非本周 "
                                    else -> ""
                                }
                                val align=if(glass) TextAlign.Center else TextAlign.Start
                                val caption=LocalTextStyle.current.copy(shadow=shadow,color=ink,textAlign=align)
                                val roomLines=if(lines>=5) 2 else 1
                                val titleLines=lines-(if(room!=null)roomLines else 0)-(if(teacher!=null)1 else 0)-timeLines
                                val campus=first.campus?.takeIf { it!=week.campus }?.label()
                                val shownName=options.names[first.name] ?: first.name
                                val wrapped=remember(shownName,contentWidth,font,fontScale){ balancedName(shownName,contentWidth,font*fontScale) }
                                Text(prefix+wrapped,
                                    Modifier.weight(1f,fill=false).fillMaxWidth(),style=caption,
                                    fontSize=font.sp,lineHeight=(font+2.5f).sp,fontWeight=FontWeight.SemiBold,
                                    maxLines=titleLines.coerceAtLeast(1),overflow=TextOverflow.Ellipsis)
                                if(room!=null || campus!=null && lines>=3) Text(listOfNotNull(campus,room?.let { "@$it" }).joinToString(" "),
                                    Modifier.fillMaxWidth(),style=caption,fontSize=font.sp,lineHeight=(font+2).sp,
                                    maxLines=roomLines,overflow=TextOverflow.Ellipsis)
                                if(teacher!=null) Text(teacher,Modifier.fillMaxWidth(),style=caption,fontSize=font.sp,
                                    lineHeight=(font+2).sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                                if(time!=null && timeSize!=null) Text(time,Modifier.fillMaxWidth(),style=caption,
                                    fontSize=timeSize.sp,lineHeight=(timeSize+2).sp,maxLines=timeLines,softWrap=false)
                            }
                        }
                        if (date == today && options.timeline && now != null) {
                            grid.clockPosition(today, now)?.let { y ->
                                val occupied = layouts.any { y>=it.top && y<it.bottom }
                                val line = Modifier.offset(y = slot * y - 1.dp).height(2.dp)
                                    .background(scheme.error, RoundedCornerShape(2.dp))
                                if (occupied) {
                                    Box(Modifier.offset(y = slot * y - 1.dp).fillMaxWidth().height(1.dp).background(scheme.error.copy(alpha = .42f)))
                                    Box(line.width(4.dp))
                                    Box(line.width(4.dp).align(Alignment.TopEnd))
                                } else Box(line.fillMaxWidth())
                            }
                        }
                    }
                }
            }
            if (week.week in 1..week.term.weekCount && visible.isEmpty() && exams.isEmpty() && week.lessons.isNotEmpty()) Text("周末课程已隐藏", Modifier.align(Alignment.Center))
        }
    }
    val clipboardContext=LocalContext.current
    fun copyText(value:String) {
        clipboardContext.getSystemService(android.content.ClipboardManager::class.java)
            ?.setPrimaryClip(android.content.ClipData.newPlainText("课表",value))
        if(android.os.Build.VERSION.SDK_INT<33) android.widget.Toast.makeText(clipboardContext,"已复制",android.widget.Toast.LENGTH_SHORT).show()
    }
    var alias by remember { mutableStateOf<Lesson?>(null) }
    alias?.let { lesson -> AliasDialog(lesson,options,{alias=null}) { saveAliases(it);alias=null } }
    fun dismiss() { selected = emptyList(); selectedExams = emptyList() }
    if (selected.isNotEmpty() || selectedExams.isNotEmpty()) FormPageDialog(onDismissRequest = ::dismiss, sheet = true,
        confirmButton = {
            val singleExam = selectedExams.singleOrNull()
            val singleCourse = selected.singleOrNull()?.let { lesson -> week.courses.find { it.id == lesson.courseId } }
            when {
                singleExam != null -> Button({ dismiss(); inspectExam(singleExam) }, Modifier.widthIn(min = 112.dp).heightIn(min = 48.dp)) { Text("管理考试") }
                selectedExams.isEmpty() && singleCourse != null ->
                    Button({ dismiss(); open(Editor.Form(singleCourse)) }, Modifier.widthIn(min = 112.dp).heightIn(min = 48.dp)) { Text("编辑课程") }
                else -> TextButton(::dismiss) { Text("关闭") }
            }
        }, dismissButton = {
            if (selectedExams.size == 1 || (selectedExams.isEmpty() && selected.size == 1)) TextButton(::dismiss) { Text("关闭") }
        },
        title = { Text(if (selectedExams.isEmpty()) "课程详情" else "考试详情") }, text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                selectedExams.forEach { exam ->
                    Text(exam.name, color = scheme.error, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(exam.time)
                    listOf("cdxqmc","cdmc").mapNotNull { exam.fields[it]?.ifBlank { null } }.joinToString(" ").takeIf { it.isNotBlank() }?.let { Text("考场  $it", Modifier.clickable(onClickLabel="复制考场"){copyText(it)}) }
                    exam.fields["zwh"]?.takeIf { it.isNotBlank() }?.let { Text("座号  $it") }
                    if (selectedExams.size > 1) Button({ dismiss(); inspectExam(exam) }) { Text("查看 / 编辑考试") }
                    listOf("ksfs", "ksbz").forEach { key -> exam.fields[key]?.takeIf { it.isNotBlank() }?.let { Text(it) } }
                    Spacer(Modifier.height(12.dp))
                }
                if (selectedExams.isNotEmpty() && selected.isNotEmpty()) Text("同一时段的课程")
                selected.forEach { lesson ->
                    Text(lesson.name, Modifier.combinedClickable(onClick={},onLongClickLabel="复制课程名称",onLongClick={copyText(lesson.name)}),fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    if (lesson in inactive) Text("非本周 · 周${days[lesson.date.dayOfWeek.value - 1]} ${lesson.fixed.label(lesson.firstPeriod, lesson.lastPeriod)}")
                    else Text("${lesson.date}  ${lesson.fixed.label(lesson.firstPeriod, lesson.lastPeriod)}")
                    if (lesson.fixed == null && lesson !in inactive) week.timeOf(lesson)?.let { Text("${it.start} – ${it.end}") }
                    Text("校区  " + (lesson.campus ?: week.campus).label())
                    lesson.room?.takeIf { it.isNotBlank() }?.let { Text("教室  $it", Modifier.clickable(onClickLabel="复制教室"){copyText(it)}) }
                    lesson.teacher?.takeIf { it.isNotBlank() }?.let { Text("教师  $it") }
                    week.courses.find { it.id == lesson.courseId }?.let { course ->
                        var expanded by remember(lesson) { mutableStateOf(false) }
                        TextButton({expanded=!expanded}) { Text(if(expanded) "收起" else "全部时段与进度") }
                        if(expanded) {
                        course.details.meetings.forEach { meeting ->
                            Text("周${days[meeting.day.value - 1]} · ${meeting.fixed.label(meeting.firstPeriod, meeting.lastPeriod)} · ${(meeting.campus ?: week.campus).label()} ${meeting.room.orEmpty()}\n第${meeting.weeks.compactWeeks()}周",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        CourseInfoText(course.details.info)
                        if(selected.size==1) CourseProgress(course,week,allExams,
                            { dismiss();jump(it) },{dismiss();inspectExam(it)})
                        }
                        fun edit(page: Editor) { dismiss(); open(page) }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton({ alias=lesson }) { Text("设置简称") }
                            TextButton({ edit(Editor.Detail(course.id)) }) { Text("课程详情及调整记录") }
                            if(selected.size>1 || selectedExams.isNotEmpty()) TextButton({ edit(Editor.Form(course)) }) { Text("编辑整门课") }
                            TextButton({ edit(Editor.Once(course, lesson.slot(), null)) }) { Text("新增补课") }
                        }
                        if (lesson !in inactive) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton({ edit(Editor.Once(course, lesson.slot(), lesson.occurrenceId)) }) { Text("单次调课") }
                            TextButton({ edit(Editor.Confirm("仅取消 ${lesson.date} ${lesson.fixed.label(lesson.firstPeriod, lesson.lastPeriod)}的「${lesson.name}」？",
                                CourseEdit.Cancel(course.id, lesson.occurrenceId))) }) { Text("停课一次") }
                        }
                        var more by remember(course.id) { mutableStateOf(false) }
                        Box {
                            TextButton({more=true}) { Text("更多 ⋯") }
                            DropdownMenu(more,{more=false}) {
                                DropdownMenuItem({Text("删除整门课程",color=scheme.error)},{
                                    more=false
                                    edit(Editor.Confirm("删除「${lesson.name}」的全部课次及调课记录？",CourseEdit.Delete(course.id)))
                                })
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        })
}

internal fun Set<Int>.compactWeeks(): String {
    val values = sorted()
    val chunks = mutableListOf<String>()
    var i = 0
    while (i < values.size) {
        val first = values[i]
        while (i < values.lastIndex && values[i + 1] == values[i] + 1) i++
        chunks += if (values[i] == first) first.toString() else "$first–${values[i]}"
        i++
    }
    return chunks.joinToString("、")
}

internal fun lessonGroups(day: List<Lesson>, grid: ExamGrid? = null): List<List<Lesson>> {
    val groups = mutableListOf<MutableList<Lesson>>()
    var end = -1f
    fun start(item: Lesson) = grid?.start(item) ?: (item.firstPeriod - 1f)
    for (lesson in day.sortedBy(::start)) {
        if (start(lesson) >= end) groups.add(mutableListOf())
        groups.last().add(lesson)
        end = maxOf(end, grid?.finish(lesson) ?: lesson.lastPeriod.toFloat())
    }
    return groups
}



@Composable
private fun ExamCard(block: ExamBlock, options: DisplayOptions, count: Int, widthDp: Float, modifier: Modifier, live: Boolean, open: () -> Unit) {
    val item = block.item
    val exam = item.exam
    val accent = options.examColor?.let { Color(it) } ?: if (MaterialTheme.colorScheme.surface.luminance() < .4f) Color(0xFFFF9889) else Color(0xFFB94A39)
    val color = if (options.softCards) lerp(accent, MaterialTheme.colorScheme.surface, .55f) else accent
    val ink = if (color.luminance() > .18f) Color.Black else Color.White
    val shape = RoundedCornerShape(options.cardRadius.dp)
    val centered=LocalGlass.current
    val alignment=if(centered) TextAlign.Center else TextAlign.Start
    Column(modifier.padding(1.5.dp).clip(shape).background(color).border(if (live) 2.dp else 1.dp,
        if (live) MaterialTheme.colorScheme.primary else accent.copy(alpha = .72f), shape)
        .clickable(onClick = open).padding(horizontal = 2.dp, vertical = 3.dp),horizontalAlignment=if(centered) Alignment.CenterHorizontally else Alignment.Start) {
        Text(if (count > 1) "考 +${count-1}" else "考试", color = ink, fontSize = 10.sp,
            fontWeight = FontWeight.Bold, lineHeight = 13.sp, maxLines = 1)
        val room = exam.fields["cdmc"].orEmpty()
        val seat=exam.fields["zwh"].orEmpty()
        val type=exam.fields["ksfs"].orEmpty()
        val suffix=buildString {
            if(options.showSeat && seat.isNotBlank()) append("\n座号 "+seat)
            if(options.room && room.isNotBlank()) append("\n@"+(options.rooms[room] ?: room.roomLabel(options.shortRooms)))
            if(options.examType && type.isNotBlank()) append("\n"+type)
        }
        Text(balancedName(options.names[exam.name] ?: exam.name,widthDp-7f,options.font*LocalDensity.current.fontScale) + suffix,
            Modifier.weight(1f, fill = false), textAlign=alignment, color = ink, fontSize = options.font.sp,
            fontWeight = FontWeight.Medium, lineHeight = (options.font + 3).sp, overflow = TextOverflow.Ellipsis)
        val timeSize = denseTimeFont(widthDp - 7f, LocalDensity.current.fontScale.coerceAtLeast(1f), 10f)
        if (options.time && timeSize != null) Text("${item.start}\n${item.end}", color = ink,
            fontSize = timeSize.sp, lineHeight = (timeSize + 2).sp, maxLines = 2, softWrap = false,
            overflow = TextOverflow.Clip)
    }
}

internal fun balancedName(name: String, width: Float, glyph: Float): String {
    if (name.length != 4 || width >= 4 * glyph + 1 || width < 2 * glyph ||
        !name.all { it in '一'..'龥' }) return name
    return name.take(2) + "\n" + name.takeLast(2)
}

// The timetable is intentionally dense. If a five-character time cannot fit, the full time remains
// on the axis and in details rather than presenting a misleading truncated digit.
internal fun denseTimeFont(availableDp: Float, scale: Float, preferred: Float): Float? {
    if (availableDp <= 0 || scale <= 0) return null
    val size = minOf(preferred, availableDp / (3.2f * scale))
    return size.takeIf { it >= 7f }
}
