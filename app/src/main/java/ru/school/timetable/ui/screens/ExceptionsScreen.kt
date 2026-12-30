package ru.school.timetable.ui.screens

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.school.timetable.R
import ru.school.timetable.core.localDateAt
import ru.school.timetable.domain.ScheduleEngine
import ru.school.timetable.domain.model.DateOverrideKind
import ru.school.timetable.domain.model.HolidayRange
import ru.school.timetable.domain.model.HolidayScope
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.Timetable
import ru.school.timetable.domain.model.WeekParity
import ru.school.timetable.domain.model.resolveBellTime
import ru.school.timetable.ui.MainViewModel
import ru.school.timetable.ui.components.LessonContentDialog
import ru.school.timetable.ui.components.SectionCard
import ru.school.timetable.ui.components.formatMinuteOfDay
import ru.school.timetable.ui.components.rememberNow
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.UUID

private data class CustomDayDraft(
    val date: LocalDate,
    val note: String,
    val lessons: List<Lesson>,
    val previousDate: LocalDate?,
)

@Composable
fun ExceptionsScreen(
    viewModel: MainViewModel,
    showMessage: (String) -> Unit,
) {
    val timetable by viewModel.timetable.collectAsStateWithLifecycle()
    val snapshot = timetable ?: return
    val msgDayOffAdded = stringResource(R.string.message_day_off_added)
    val msgHolidayAdded = stringResource(R.string.message_holiday_added)
    val msgCustomSaved = stringResource(R.string.message_custom_day_saved)
    val msgDeleted = stringResource(R.string.message_deleted)
    val msgInvalidRange = stringResource(R.string.message_invalid_range)

    var showDayOffDialog by remember { mutableStateOf(false) }
    var showHolidayDialog by remember { mutableStateOf(false) }
    var customDraft by remember { mutableStateOf<CustomDayDraft?>(null) }

    val formatter = remember {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault())
    }
    val now by rememberNow(viewModel.timeProvider)
    val zone = remember(viewModel) { viewModel.timeProvider.zone() }
    val today = remember(now, zone) { localDateAt(now, zone) }
    val overrides = snapshot.overrides.values
        .filter { !it.date.isBefore(today.minusDays(30)) }
        .sortedBy { it.date }
    val customDays = overrides.filter { it.kind == DateOverrideKind.CUSTOM_DAY }
    val dayOffs = overrides.filter { it.kind != DateOverrideKind.CUSTOM_DAY }
    val holidays = snapshot.holidays.sortedBy { it.start }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionCard(title = stringResource(R.string.exceptions_one_off_title)) {
            Text(
                text = stringResource(R.string.exceptions_one_off_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (customDays.isEmpty()) {
                Text(
                    text = stringResource(R.string.exceptions_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                customDays.forEach { override ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = override.date.format(formatter),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = stringResource(
                                    R.string.exceptions_custom_lessons,
                                    override.lessons.size,
                                ) + if (override.note.isBlank()) "" else " · ${override.note}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = {
                                customDraft = CustomDayDraft(
                                    date = override.date,
                                    note = override.note,
                                    lessons = override.lessons
                                        .filterNot { it.id in override.canceledLessonIds },
                                    previousDate = override.date,
                                )
                            },
                        ) {
                            Text(stringResource(R.string.action_edit))
                        }
                        TextButton(
                            onClick = {
                                viewModel.removeDateOverride(override.date)
                                showMessage(msgDeleted)
                            },
                        ) {
                            Text(stringResource(R.string.action_delete))
                        }
                    }
                }
            }
            Button(
                onClick = {
                    customDraft = CustomDayDraft(
                        date = today,
                        note = "",
                        lessons = emptyList(),
                        previousDate = null,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.exceptions_add_one_off))
            }
        }

        SectionCard(title = stringResource(R.string.exceptions_days_off)) {
            Text(
                text = stringResource(R.string.exceptions_days_off_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (dayOffs.isEmpty()) {
                Text(
                    text = stringResource(R.string.exceptions_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                dayOffs.forEach { override ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = override.date.format(formatter),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = when (override.kind) {
                                    DateOverrideKind.DAY_OFF ->
                                        stringResource(R.string.exceptions_kind_day_off)
                                    DateOverrideKind.CANCEL_LESSONS ->
                                        stringResource(R.string.exceptions_kind_canceled)
                                    DateOverrideKind.CUSTOM_DAY ->
                                        stringResource(R.string.exceptions_kind_custom)
                                } + if (override.note.isBlank()) "" else " · ${override.note}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = {
                                viewModel.removeDateOverride(override.date)
                                showMessage(msgDeleted)
                            },
                        ) {
                            Text(stringResource(R.string.action_delete))
                        }
                    }
                }
            }
            Button(onClick = { showDayOffDialog = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.exceptions_add_day_off))
            }
        }

        SectionCard(title = stringResource(R.string.exceptions_holidays)) {
            if (holidays.isEmpty()) {
                Text(
                    text = stringResource(R.string.exceptions_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                holidays.forEach { holiday ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = holiday.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = stringResource(
                                    R.string.exceptions_range,
                                    holiday.start.format(formatter),
                                    holiday.end.format(formatter),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = {
                                viewModel.deleteHoliday(holiday.id)
                                showMessage(msgDeleted)
                            },
                        ) {
                            Text(stringResource(R.string.action_delete))
                        }
                    }
                }
            }
            Button(onClick = { showHolidayDialog = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.exceptions_add_holiday))
            }
        }

        Text(
            text = stringResource(R.string.exceptions_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
    }

    customDraft?.let { draft ->
        CustomDayDialog(
            initial = draft,
            snapshot = snapshot,
            onDismiss = { customDraft = null },
            onSave = { date, note, lessons, previousDate ->
                viewModel.saveCustomDay(
                    date = date,
                    note = note,
                    lessons = lessons,
                    previousDate = previousDate,
                )
                customDraft = null
                showMessage(msgCustomSaved)
            },
        )
    }

    if (showDayOffDialog) {
        AddDayOffDialog(
            initialDate = today,
            onDismiss = { showDayOffDialog = false },
            onSave = { date, note ->
                viewModel.markDateOff(date, note)
                showDayOffDialog = false
                showMessage(msgDayOffAdded)
            },
        )
    }

    if (showHolidayDialog) {
        AddHolidayDialog(
            invalidRangeMessage = msgInvalidRange,
            initialStart = today,
            onDismiss = { showHolidayDialog = false },
            onSave = { title, start, end, scope ->
                viewModel.saveHoliday(
                    HolidayRange(
                        id = UUID.randomUUID().toString(),
                        title = title,
                        start = start,
                        end = end,
                    ),
                    scope = scope,
                )
                showHolidayDialog = false
                showMessage(msgHolidayAdded)
            },
        )
    }
}

@Composable
private fun CustomDayDialog(
    initial: CustomDayDraft,
    snapshot: Timetable,
    onDismiss: () -> Unit,
    onSave: (LocalDate, String, List<Lesson>, LocalDate?) -> Unit,
) {
    var date by remember(initial) { mutableStateOf(initial.date) }
    var note by remember(initial) { mutableStateOf(initial.note) }
    var lessons by remember(initial) { mutableStateOf(initial.lessons) }
    var editingLesson by remember { mutableStateOf<Lesson?>(null) }

    val engine = remember(snapshot) { ScheduleEngine(snapshot) }
    val bells = snapshot.bellTimes
        .filter { it.shift == snapshot.activeShift }
        .sortedWith(compareBy({ it.number }, { it.dayOfWeek }))
    val dayOfWeek = date.dayOfWeek.value
    val baseLessons = remember(snapshot, date) {
        val parity = engine.parityFor(date)
        snapshot.day(date.dayOfWeek).lessons
            .filter { it.shift == snapshot.activeShift }
            .filter { it.parity == WeekParity.EVERY || it.parity == parity }
            .sortedBy { it.number }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initial.previousDate == null) {
                        R.string.exceptions_add_one_off
                    } else {
                        R.string.exceptions_edit_one_off
                    },
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DateField(
                    label = stringResource(R.string.exceptions_date),
                    date = date,
                    onDateChange = { date = it },
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(80) },
                    label = { Text(stringResource(R.string.exceptions_note_field)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = {
                        lessons = baseLessons.map { it.copy(id = UUID.randomUUID().toString()) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = baseLessons.isNotEmpty(),
                ) {
                    Text(stringResource(R.string.exceptions_copy_base))
                }
                if (lessons.isEmpty()) {
                    Text(
                        text = stringResource(R.string.exceptions_custom_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    lessons.forEach { lesson ->
                        val bell = resolveBellTime(bells, snapshot.activeShift, lesson.number, dayOfWeek)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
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
                                Text(
                                    text = buildString {
                                        append(formatMinuteOfDay(bell?.startMinute ?: lesson.startMinute))
                                        append("–")
                                        append(formatMinuteOfDay(bell?.endMinute ?: lesson.endMinute))
                                        if (lesson.room.isNotBlank()) {
                                            append(" · ")
                                            append(lesson.room)
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { editingLesson = lesson }) {
                                Text(stringResource(R.string.action_edit))
                            }
                            TextButton(onClick = { lessons = lessons - lesson }) {
                                Text(stringResource(R.string.action_delete))
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = {
                        val nextNumber = (1..20).firstOrNull { number ->
                            lessons.none { it.number == number }
                        } ?: 1
                        val bell = resolveBellTime(bells, snapshot.activeShift, nextNumber, dayOfWeek)
                        val start = bell?.startMinute ?: (8 * 60)
                        editingLesson = Lesson(
                            id = UUID.randomUUID().toString(),
                            number = nextNumber,
                            startMinute = start,
                            endMinute = bell?.endMinute ?: (start + 45).coerceAtMost(1440),
                            shift = snapshot.activeShift,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.exceptions_add_lesson))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(date, note.trim(), lessons.sortedBy { it.number }, initial.previousDate)
                },
                enabled = lessons.isNotEmpty(),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )

    editingLesson?.let { lesson ->
        LessonContentDialog(
            initial = lesson,
            existing = lessons,
            bells = bells,
            shift = snapshot.activeShift,
            dayOfWeek = dayOfWeek,
            showParity = false,
            onDismiss = { editingLesson = null },
            onSave = { updated ->
                lessons = if (lessons.any { it.id == updated.id }) {
                    lessons.map { if (it.id == updated.id) updated else it }
                } else {
                    lessons + updated
                }
                editingLesson = null
            },
        )
    }
}

@Composable
private fun AddDayOffDialog(
    initialDate: LocalDate,
    onDismiss: () -> Unit,
    onSave: (LocalDate, String) -> Unit,
) {
    var date by remember { mutableStateOf(initialDate) }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.exceptions_add_day_off)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DateField(
                    label = stringResource(R.string.exceptions_date),
                    date = date,
                    onDateChange = { date = it },
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(80) },
                    label = { Text(stringResource(R.string.exceptions_note_field)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(date, note.trim()) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun AddHolidayDialog(
    invalidRangeMessage: String,
    initialStart: LocalDate,
    onDismiss: () -> Unit,
    onSave: (String, LocalDate, LocalDate, HolidayScope) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var start by remember { mutableStateOf(initialStart) }
    var end by remember { mutableStateOf(initialStart.plusDays(7)) }
    var scope by remember { mutableStateOf(HolidayScope.ACTIVE) }
    val invalid = end.isBefore(start)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.exceptions_add_holiday)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(60) },
                    label = { Text(stringResource(R.string.exceptions_title_field)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                DateField(
                    label = stringResource(R.string.exceptions_start),
                    date = start,
                    onDateChange = {
                        start = it
                        if (end.isBefore(it)) end = it
                    },
                )
                DateField(
                    label = stringResource(R.string.exceptions_end),
                    date = end,
                    onDateChange = { end = it },
                )
                Text(
                    text = stringResource(R.string.exceptions_holiday_scope),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    HolidayScope.values().forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = scope == option,
                                    onClick = { scope = option },
                                    role = Role.RadioButton,
                                )
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = scope == option,
                                onClick = null,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when (option) {
                                    HolidayScope.ACTIVE ->
                                        stringResource(R.string.exceptions_holiday_scope_active)
                                    HolidayScope.BOTH ->
                                        stringResource(R.string.exceptions_holiday_scope_both)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                if (invalid) {
                    Text(
                        text = invalidRangeMessage,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(title.trim(), start, end, scope) },
                enabled = title.isNotBlank() && !invalid,
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun DateField(
    label: String,
    date: LocalDate,
    onDateChange: (LocalDate) -> Unit,
) {
    val context = LocalContext.current
    val formatter = remember {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault())
    }
    OutlinedButton(
        onClick = {
            DatePickerDialog(
                context,
                { _, year, month, day ->
                    onDateChange(LocalDate.of(year, month + 1, day))
                },
                date.year,
                date.monthValue - 1,
                date.dayOfMonth,
            ).show()
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(12.dp))
            Text(
                text = date.format(formatter),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
