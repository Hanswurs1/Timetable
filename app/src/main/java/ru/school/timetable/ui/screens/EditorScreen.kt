@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package ru.school.timetable.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.school.timetable.R
import ru.school.timetable.domain.model.BellTime
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.Shift
import ru.school.timetable.domain.model.WeekParity
import ru.school.timetable.domain.model.resolveBellTime
import ru.school.timetable.ui.MainViewModel
import ru.school.timetable.ui.components.LessonContentDialog
import ru.school.timetable.ui.components.QrShareDialog
import ru.school.timetable.ui.components.SectionCard
import ru.school.timetable.ui.components.TimeButton
import ru.school.timetable.ui.components.TimePickerDialog
import ru.school.timetable.ui.components.formatMinuteOfDay
import java.time.DayOfWeek
import java.util.UUID
import kotlin.math.roundToInt

private enum class TimeTarget { START, END }

@Composable
fun EditorScreen(
    viewModel: MainViewModel,
    showMessage: (String) -> Unit,
) {
    val timetable by viewModel.timetable.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val templates by viewModel.templates.collectAsStateWithLifecycle()
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val weekdays = stringArrayResource(R.array.weekdays_short)
    val weekdaysFull = stringArrayResource(R.array.weekdays_full)
    val msgLessonSaved = stringResource(R.string.message_lesson_saved)
    val msgLessonDeleted = stringResource(R.string.message_lesson_deleted)
    val msgCopied = stringResource(R.string.message_copied)
    val msgCopyFailed = stringResource(R.string.message_copy_failed)
    val msgBellSaved = stringResource(R.string.message_bell_saved)
    val msgTemplateSaved = stringResource(R.string.message_template_saved)
    val msgTemplateApplied = stringResource(R.string.message_template_applied)
    val msgTemplateDeleted = stringResource(R.string.message_template_deleted)
    val msgLessonsSwapped = stringResource(R.string.message_lessons_swapped)
    val msgReordered = stringResource(R.string.message_reordered)
    val msgLessonsDeleted = stringResource(R.string.message_lessons_deleted)

    var selectedDayName by rememberSaveable { mutableStateOf(DayOfWeek.MONDAY.name) }
    val selectedDay = runCatching { DayOfWeek.valueOf(selectedDayName) }.getOrDefault(DayOfWeek.MONDAY)
    val snapshot = timetable
    if (snapshot == null) return
    val schedule = remember(snapshot, selectedDay) { snapshot.day(selectedDay) }
    val lessons = remember(snapshot, selectedDay) {
        snapshot.day(selectedDay).lessons
            .filter { it.shift == snapshot.activeShift }
            .sortedWith(compareBy({ it.number }, { it.startMinute }))
    }
    val bells = remember(snapshot) {
        snapshot.bellTimes
            .filter { it.shift == snapshot.activeShift }
            .sortedWith(compareBy({ it.number }, { it.dayOfWeek }))
    }
    val resolvedBells = remember(bells, snapshot.activeShift, selectedDay) {
        bells.map { it.number }.distinct().sorted()
            .mapNotNull { number ->
                resolveBellTime(bells, snapshot.activeShift, number, selectedDay.value)
            }
    }
    val emptyBells = remember(resolvedBells, lessons) {
        resolvedBells.filter { bell -> lessons.none { it.number == bell.number } }
    }

    var editingLesson by remember { mutableStateOf<Lesson?>(null) }
    var deletingLesson by remember { mutableStateOf<Lesson?>(null) }
    var editingBell by remember { mutableStateOf<BellTime?>(null) }
    var addingBell by remember { mutableStateOf(false) }
    var showCopyDialog by remember { mutableStateOf(false) }
    var showSaveTemplate by remember { mutableStateOf(false) }
    var showQrShare by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var deletingSelection by remember { mutableStateOf(false) }

    LaunchedEffect(snapshot.profileId, selectedDay) {
        selectedIds = emptySet()
    }

    val toggleSelection: (Lesson) -> Unit = { lesson ->
        selectedIds = if (lesson.id in selectedIds) {
            selectedIds - lesson.id
        } else {
            selectedIds + lesson.id
        }
    }

    val startNewLesson: (Int) -> Unit = { number ->
        val bell = resolveBellTime(bells, snapshot.activeShift, number, selectedDay.value)
        val start = bell?.startMinute ?: defaultStartMinute(snapshot.activeShift, number)
        editingLesson = Lesson(
            id = UUID.randomUUID().toString(),
            number = number,
            startMinute = start,
            endMinute = bell?.endMinute ?: (start + 45).coerceAtMost(1440),
            shift = snapshot.activeShift,
        )
    }

    val swapSelected: () -> Unit = {
        val ids = lessons.filter { it.id in selectedIds }.map { it.id }
        if (ids.size == 2) {
            viewModel.swapLessons(ids[0], ids[1])
            selectedIds = emptySet()
            showMessage(msgLessonsSwapped)
        }
    }

    val moveSelected: (Int) -> Unit = { delta ->
        if (selectedIds.size == 1) {
            val id = selectedIds.first()
            val index = lessons.indexOfFirst { it.id == id }
            val target = index + delta
            if (index >= 0 && target in lessons.indices) {
                val ids = lessons.map { it.id }.toMutableList()
                val moved = ids.removeAt(index)
                ids.add(target, moved)
                viewModel.reorderLessons(selectedDay, ids)
                showMessage(msgReordered)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (profiles.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                profiles.forEach { profile ->
                    FilterChip(
                        selected = profile.id == snapshot.profileId,
                        onClick = { viewModel.setActiveProfile(profile.id) },
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .background(Color(profile.colorArgb), CircleShape),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(profile.name)
                            }
                        },
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DayOfWeek.values().forEach { day ->
                val dayOff = snapshot.days[day]?.isDayOff != false
                FilterChip(
                    selected = day == selectedDay,
                    onClick = { selectedDayName = day.name },
                    label = {
                        Text(
                            text = weekdays.getOrElse(day.value - 1) { day.name.take(2) } +
                                if (dayOff) " ·" else "",
                        )
                    },
                )
            }
        }

        Text(
            text = weekdaysFull.getOrElse(selectedDay.value - 1) { selectedDay.name },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        if (selectedIds.isNotEmpty()) {
            SectionCard(
                title = stringResource(R.string.editor_selected_count, selectedIds.size),
            ) {
                Text(
                    text = stringResource(R.string.editor_selection_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(
                        onClick = { deletingSelection = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.action_delete))
                    }
                    OutlinedButton(
                        onClick = swapSelected,
                        enabled = selectedIds.size == 2,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.action_swap))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(
                        onClick = { moveSelected(-1) },
                        enabled = selectedIds.size == 1,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.action_move_up))
                    }
                    OutlinedButton(
                        onClick = { moveSelected(1) },
                        enabled = selectedIds.size == 1,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.action_move_down))
                    }
                    OutlinedButton(
                        onClick = { selectedIds = emptySet() },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.action_clear_selection))
                    }
                }
            }
        }

        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.editor_day_off),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(R.string.editor_day_off_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = schedule.isDayOff,
                    onCheckedChange = { viewModel.setDayOff(selectedDay, it) },
                )
            }
            if (schedule.isDayOff) {
                Text(
                    text = stringResource(R.string.editor_day_off_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        SectionCard(
            title = stringResource(R.string.editor_lessons_title, lessons.size),
        ) {
            if (lessons.isEmpty()) {
                Text(
                    text = stringResource(R.string.editor_no_lessons),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                lessons.forEach { lesson ->
                    key(lesson.id) {
                        LessonEditorRow(
                            lesson = lesson,
                            selected = lesson.id in selectedIds,
                            onToggle = { toggleSelection(lesson) },
                            onDoubleClick = {
                                val other = selectedIds.firstOrNull { it != lesson.id }
                                if (other != null) {
                                    viewModel.swapLessons(lesson.id, other)
                                    selectedIds = emptySet()
                                    showMessage(msgLessonsSwapped)
                                } else {
                                    selectedIds = selectedIds + lesson.id
                                }
                            },
                            onSwipeDelete = {
                                if (selectedIds.isNotEmpty()) {
                                    deletingSelection = true
                                } else {
                                    deletingLesson = lesson
                                }
                            },
                            onEdit = { editingLesson = lesson },
                            onDelete = { deletingLesson = lesson },
                        )
                    }
                }
            }
            Button(
                onClick = {
                    val nextNumber = (1..20).firstOrNull { number ->
                        lessons.none { it.number == number }
                    } ?: 20
                    startNewLesson(nextNumber)
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.editor_add_lesson))
            }
        }

        if (emptyBells.isNotEmpty()) {
            SectionCard(title = stringResource(R.string.editor_quick_add_title)) {
                Text(
                    text = stringResource(R.string.editor_quick_add_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    emptyBells.forEach { bell ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = { startNewLesson(bell.number) },
                                    onLongClick = { startNewLesson(bell.number) },
                                )
                                .background(
                                    MaterialTheme.colorScheme.surfaceContainerHigh,
                                    MaterialTheme.shapes.medium,
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.editor_quick_add_cell,
                                    bell.number,
                                    "${formatMinuteOfDay(bell.startMinute)}–" +
                                        formatMinuteOfDay(bell.endMinute),
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }

        SectionCard(title = stringResource(R.string.editor_bells_title)) {
            Text(
                text = stringResource(R.string.editor_bells_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (bells.isEmpty()) {
                Text(
                    text = stringResource(R.string.editor_bells_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                bells.forEach { bell ->
                    val dayLabel = if (bell.dayOfWeek == BellTime.ALL_DAYS) {
                        stringResource(R.string.editor_bell_all_days)
                    } else {
                        weekdays.getOrElse(bell.dayOfWeek - 1) { bell.dayOfWeek.toString() }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(
                                    R.string.editor_bell_row_days,
                                    bell.number,
                                    dayLabel,
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${formatMinuteOfDay(bell.startMinute)}–" +
                                    formatMinuteOfDay(bell.endMinute),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { editingBell = bell }) {
                            Text(stringResource(R.string.action_edit))
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = { addingBell = true },
                modifier = Modifier.fillMaxWidth(),
                enabled = bells.map { it.number }.distinct().size < 20,
            ) {
                Text(stringResource(R.string.editor_bell_add))
            }
        }

        if (lessons.isNotEmpty()) {
            OutlinedButton(
                onClick = { showCopyDialog = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.editor_copy_day))
            }
        }

        SectionCard(title = stringResource(R.string.editor_templates)) {
            if (templates.isEmpty()) {
                Text(
                    text = stringResource(R.string.editor_templates_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                templates.forEach { template ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = template.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = stringResource(R.string.editor_template_lessons, template.lessons.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = {
                                viewModel.applyTemplate(template.id, selectedDay)
                                showMessage(msgTemplateApplied)
                            },
                        ) {
                            Text(stringResource(R.string.editor_template_apply))
                        }
                        TextButton(
                            onClick = {
                                viewModel.deleteTemplate(template.id)
                                showMessage(msgTemplateDeleted)
                            },
                        ) {
                            Text(stringResource(R.string.action_delete))
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = { showSaveTemplate = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.editor_save_template))
            }
            OutlinedButton(
                onClick = { showQrShare = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.qr_share_button))
            }
        }

        Text(
            text = stringResource(
                R.string.editor_summary,
                lessons.sumOf { it.durationMinutes },
                lessons.size,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
    }

    editingLesson?.let { lesson ->
        LessonContentDialog(
            initial = lesson,
            existing = lessons,
            bells = bells,
            shift = snapshot.activeShift,
            dayOfWeek = selectedDay.value,
            onDismiss = { editingLesson = null },
            onSave = { updated ->
                viewModel.saveLesson(selectedDay, updated)
                editingLesson = null
                showMessage(msgLessonSaved)
            },
        )
    }

    deletingLesson?.let { lesson ->
        val lessonLabel = if (lesson.title.isBlank()) {
            stringResource(R.string.lesson_plain, lesson.number)
        } else {
            lesson.title
        }
        AlertDialog(
            onDismissRequest = { deletingLesson = null },
            title = { Text(stringResource(R.string.editor_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.editor_delete_text,
                        lesson.number,
                        lessonLabel,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteLesson(lesson.id)
                        deletingLesson = null
                        showMessage(msgLessonDeleted)
                    },
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingLesson = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (deletingSelection) {
        AlertDialog(
            onDismissRequest = { deletingSelection = false },
            title = { Text(stringResource(R.string.editor_delete_selected_title)) },
            text = {
                Text(stringResource(R.string.editor_delete_selected_text, selectedIds.size))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteLessons(selectedIds)
                        selectedIds = emptySet()
                        deletingSelection = false
                        showMessage(msgLessonsDeleted)
                    },
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingSelection = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showCopyDialog) {
        CopyDayDialog(
            source = selectedDay,
            weekdays = weekdays,
            onDismiss = { showCopyDialog = false },
            onCopy = { targets ->
                viewModel.copyDay(selectedDay, targets) { success ->
                    showMessage(if (success) msgCopied else msgCopyFailed)
                }
                showCopyDialog = false
            },
        )
    }

    if (showSaveTemplate) {
        SaveTemplateDialog(
            onDismiss = { showSaveTemplate = false },
            onSave = { name ->
                viewModel.saveTemplate(name, selectedDay)
                showSaveTemplate = false
                showMessage(msgTemplateSaved)
            },
        )
    }

    if (showQrShare) {
        QrShareDialog(
            timetable = snapshot,
            onDismiss = { showQrShare = false },
        )
    }

    editingBell?.let { bell ->
        BellTimeDialog(
            initial = bell,
            existing = bells,
            weekdays = weekdays,
            isNew = false,
            minuteStep = if (settings.minuteStepFive) 5 else 1,
            onDismiss = { editingBell = null },
            onSave = { updated, days ->
                viewModel.saveBellTime(updated, days, bell.dayOfWeek)
                editingBell = null
                showMessage(msgBellSaved)
            },
        )
    }

    if (addingBell) {
        val nextNumber = ((bells.maxOfOrNull { it.number } ?: 0) + 1).coerceAtMost(20)
        val start = bells.maxByOrNull { it.number }
            ?.endMinute?.plus(10)?.coerceIn(0, 22 * 60)
            ?: defaultStartMinute(snapshot.activeShift, nextNumber)
        BellTimeDialog(
            initial = BellTime(
                number = nextNumber,
                startMinute = start,
                endMinute = (start + 45).coerceAtMost(1440),
                shift = snapshot.activeShift,
            ),
            existing = bells,
            weekdays = weekdays,
            isNew = true,
            minuteStep = if (settings.minuteStepFive) 5 else 1,
            onDismiss = { addingBell = false },
            onSave = { updated, days ->
                viewModel.saveBellTime(updated, days)
                addingBell = false
                showMessage(msgBellSaved)
            },
        )
    }
}

@Composable
private fun LessonEditorRow(
    lesson: Lesson,
    selected: Boolean,
    onToggle: () -> Unit,
    onDoubleClick: () -> Unit,
    onSwipeDelete: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var dragOffset by remember(lesson.id) { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val thresholdPx = remember(density) { with(density) { 96.dp.toPx() } }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .offset { IntOffset(dragOffset.roundToInt(), 0) }
            .pointerInput(lesson.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (dragOffset >= thresholdPx) onSwipeDelete()
                        dragOffset = 0f
                    },
                    onDragCancel = { dragOffset = 0f },
                ) { change, dragAmount ->
                    change.consume()
                    dragOffset = (dragOffset + dragAmount).coerceAtLeast(0f)
                }
            }
            .combinedClickable(
                onClick = onToggle,
                onDoubleClick = onDoubleClick,
            )
            .background(
                color = if (selected) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    Color.Transparent
                },
                shape = MaterialTheme.shapes.medium,
            )
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() })
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (lesson.title.isBlank()) {
                    stringResource(R.string.lesson_plain, lesson.number)
                } else {
                    stringResource(R.string.lesson_named, lesson.number, lesson.title)
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            val parityText = when (lesson.parity) {
                WeekParity.EVERY -> null
                WeekParity.A -> stringResource(R.string.parity_a)
                WeekParity.B -> stringResource(R.string.parity_b)
            }
            Text(
                text = buildString {
                    append(formatMinuteOfDay(lesson.startMinute))
                    append("–")
                    append(formatMinuteOfDay(lesson.endMinute))
                    if (lesson.room.isNotBlank()) {
                        append(" · ")
                        append(lesson.room)
                    }
                    if (parityText != null) {
                        append(" · ")
                        append(parityText)
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onEdit) { Text(stringResource(R.string.action_edit)) }
        TextButton(onClick = onDelete) { Text(stringResource(R.string.action_delete)) }
    }
}

@Composable
private fun BellTimeDialog(
    initial: BellTime,
    existing: List<BellTime>,
    weekdays: Array<String>,
    isNew: Boolean,
    minuteStep: Int,
    onDismiss: () -> Unit,
    onSave: (BellTime, Set<DayOfWeek>) -> Unit,
) {
    var numberText by remember(initial) { mutableStateOf(initial.number.toString()) }
    var startMinute by remember(initial) { mutableIntStateOf(initial.startMinute) }
    var endMinute by remember(initial) { mutableIntStateOf(initial.endMinute) }
    var allDays by remember(initial) {
        mutableStateOf(initial.dayOfWeek == BellTime.ALL_DAYS)
    }
    var selectedDays by remember(initial) {
        mutableStateOf(
            if (initial.dayOfWeek == BellTime.ALL_DAYS) {
                emptySet()
            } else {
                setOfNotNull(DayOfWeek.entries.firstOrNull { it.value == initial.dayOfWeek })
            },
        )
    }
    var timeTarget by remember { mutableStateOf<TimeTarget?>(null) }

    val number = numberText.toIntOrNull()?.coerceIn(1, 20) ?: initial.number
    val duplicateNumber = if (isNew) {
        existing.any {
            it.shift == initial.shift &&
                it.number == number &&
                if (allDays) {
                    // Общий звонок может дополнять дневные: они точнее.
                    it.dayOfWeek == BellTime.ALL_DAYS
                } else {
                    it.dayOfWeek != BellTime.ALL_DAYS &&
                        selectedDays.any { day -> day.value == it.dayOfWeek }
                }
        }
    } else {
        // При правке нельзя молча перезаписать другой существующий звонок
        // этого же номера: его нужно редактировать отдельной строкой.
        !allDays && existing.any {
            it.shift == initial.shift &&
                it.number == number &&
                it.dayOfWeek != initial.dayOfWeek &&
                it.dayOfWeek != BellTime.ALL_DAYS &&
                selectedDays.any { day -> day.value == it.dayOfWeek }
        }
    }
    val invalidRange = endMinute <= startMinute
    val noDays = !allDays && selectedDays.isEmpty()
    val canSave = !invalidRange && !duplicateNumber && !noDays

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (isNew) R.string.editor_bell_new_title else R.string.editor_bell_edit_title,
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = numberText,
                    onValueChange = { numberText = it.filter(Char::isDigit).take(2) },
                    label = { Text(stringResource(R.string.editor_bell_number)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(120.dp),
                    singleLine = true,
                    enabled = isNew,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TimeButton(
                        label = stringResource(R.string.editor_start),
                        minuteOfDay = startMinute,
                        onClick = { timeTarget = TimeTarget.START },
                        modifier = Modifier.weight(1f),
                    )
                    TimeButton(
                        label = stringResource(R.string.editor_end),
                        minuteOfDay = endMinute,
                        onClick = { timeTarget = TimeTarget.END },
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = stringResource(R.string.editor_bell_days),
                    style = MaterialTheme.typography.labelMedium,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = allDays,
                        onClick = {
                            allDays = true
                            selectedDays = emptySet()
                        },
                        label = { Text(stringResource(R.string.editor_bell_all_days)) },
                    )
                    DayOfWeek.entries.forEach { day ->
                        FilterChip(
                            selected = !allDays && day in selectedDays,
                            onClick = {
                                allDays = false
                                selectedDays = if (day in selectedDays) {
                                    selectedDays - day
                                } else {
                                    selectedDays + day
                                }
                            },
                            label = {
                                Text(weekdays.getOrElse(day.value - 1) { day.name.take(2) })
                            },
                        )
                    }
                }
                if (invalidRange) {
                    Text(
                        text = stringResource(R.string.editor_invalid_time),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else if (noDays) {
                    Text(
                        text = stringResource(R.string.editor_bell_no_days),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else if (duplicateNumber) {
                    Text(
                        text = stringResource(R.string.editor_bell_duplicate),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val days = if (allDays) DayOfWeek.entries.toSet() else selectedDays
                    onSave(
                        initial.copy(
                            number = number,
                            startMinute = startMinute,
                            endMinute = endMinute,
                            dayOfWeek = if (allDays) {
                                BellTime.ALL_DAYS
                            } else {
                                selectedDays.firstOrNull()?.value ?: BellTime.ALL_DAYS
                            },
                        ),
                        days,
                    )
                },
                enabled = canSave,
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )

    timeTarget?.let { target ->
        TimePickerDialog(
            initialMinuteOfDay = if (target == TimeTarget.START) startMinute else endMinute,
            minuteStep = minuteStep,
            onDismiss = { timeTarget = null },
            onConfirm = { value ->
                if (target == TimeTarget.START) {
                    startMinute = value
                    if (endMinute <= value) endMinute = (value + 45).coerceAtMost(1440)
                } else {
                    endMinute = value
                }
                timeTarget = null
            },
            allowEndOfDay = target == TimeTarget.END,
        )
    }
}

private fun defaultStartMinute(shift: Shift, number: Int): Int {
    val base = if (shift == Shift.FIRST) 8 * 60 else 14 * 60
    return (base + (number - 1) * 55).coerceIn(0, 23 * 60 + 15)
}

@Composable
private fun CopyDayDialog(
    source: DayOfWeek,
    weekdays: Array<String>,
    onDismiss: () -> Unit,
    onCopy: (Set<DayOfWeek>) -> Unit,
) {
    var targets by remember { mutableStateOf(setOf<DayOfWeek>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editor_copy_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(
                        R.string.editor_copy_hint,
                        weekdays.getOrElse(source.value - 1) { source.name },
                    ),
                )
                DayOfWeek.values().filter { it != source }.forEach { day ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = day in targets,
                            onCheckedChange = { checked ->
                                targets = if (checked) targets + day else targets - day
                            },
                        )
                        Text(weekdays.getOrElse(day.value - 1) { day.name })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCopy(targets) },
                enabled = targets.isNotEmpty(),
            ) {
                Text(stringResource(R.string.action_copy))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun SaveTemplateDialog(
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editor_save_template)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                label = { Text(stringResource(R.string.editor_template_name)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name) },
                enabled = name.isNotBlank(),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
