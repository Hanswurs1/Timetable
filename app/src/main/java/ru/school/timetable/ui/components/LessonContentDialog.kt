package ru.school.timetable.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ru.school.timetable.R
import ru.school.timetable.domain.model.BellTime
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.Shift
import ru.school.timetable.domain.model.WeekParity
import ru.school.timetable.domain.model.resolveBellTime

/**
 * Редактирует только содержание урока. Время всегда берётся из звонка,
 * действующего в выбранный день недели, поэтому здесь нет выбора start/end.
 */
@Composable
fun LessonContentDialog(
    initial: Lesson,
    existing: List<Lesson>,
    bells: List<BellTime>,
    shift: Shift,
    dayOfWeek: Int,
    showParity: Boolean = true,
    onDismiss: () -> Unit,
    onSave: (Lesson) -> Unit,
) {
    var numberText by remember(initial.id) { mutableStateOf(initial.number.toString()) }
    var title by remember(initial.id) { mutableStateOf(initial.title) }
    var room by remember(initial.id) { mutableStateOf(initial.room) }
    var parity by remember(initial.id) { mutableStateOf(initial.parity) }

    val number = numberText.toIntOrNull()?.coerceIn(1, 20) ?: initial.number
    val bell = resolveBellTime(bells, shift, number, dayOfWeek)
    val duplicate = existing.any { other ->
        other.id != initial.id &&
            other.number == number &&
            other.shift == shift &&
            (
                !showParity ||
                    other.parity == WeekParity.EVERY ||
                    parity == WeekParity.EVERY ||
                    other.parity == parity
                )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editor_lesson_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = numberText,
                    onValueChange = { numberText = it.filter(Char::isDigit).take(2) },
                    label = { Text(stringResource(R.string.editor_lesson_number)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(120.dp),
                    singleLine = true,
                )
                Text(
                    text = if (bell != null) {
                        stringResource(
                            R.string.editor_bell_time,
                            formatMinuteOfDay(bell.startMinute),
                            formatMinuteOfDay(bell.endMinute),
                        )
                    } else {
                        stringResource(R.string.editor_bell_auto)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text(stringResource(R.string.editor_title_field)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = room,
                    onValueChange = { room = it.take(20) },
                    label = { Text(stringResource(R.string.editor_room)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                if (showParity) {
                    Text(
                        text = stringResource(R.string.editor_week_parity),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WeekParity.values().forEach { value ->
                            FilterChip(
                                selected = parity == value,
                                onClick = { parity = value },
                                label = {
                                    Text(
                                        when (value) {
                                            WeekParity.EVERY -> stringResource(R.string.parity_every)
                                            WeekParity.A -> stringResource(R.string.parity_a)
                                            WeekParity.B -> stringResource(R.string.parity_b)
                                        },
                                    )
                                },
                            )
                        }
                    }
                }
                if (duplicate) {
                    Text(
                        text = stringResource(R.string.editor_duplicate_number),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val start = bell?.startMinute ?: defaultStartMinute(shift, number)
                    val end = bell?.endMinute ?: (start + 45).coerceAtMost(1440)
                    onSave(
                        initial.copy(
                            number = number,
                            title = title.trim(),
                            room = room.trim(),
                            startMinute = start,
                            endMinute = end,
                            parity = if (showParity) parity else WeekParity.EVERY,
                        ),
                    )
                },
                enabled = !duplicate,
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

private fun defaultStartMinute(shift: Shift, number: Int): Int {
    val base = if (shift == Shift.FIRST) 8 * 60 else 14 * 60
    return (base + (number - 1) * 55).coerceIn(0, 23 * 60 + 15)
}
