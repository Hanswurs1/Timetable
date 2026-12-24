@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package ru.school.timetable.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.school.timetable.R
import ru.school.timetable.core.localDateAt
import ru.school.timetable.domain.model.Homework
import ru.school.timetable.domain.model.HomeworkKind
import ru.school.timetable.ui.MainViewModel
import ru.school.timetable.ui.components.SectionCard
import ru.school.timetable.ui.components.rememberNow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID

@Composable
fun HomeworkScreen(
    viewModel: MainViewModel,
    showMessage: (String) -> Unit,
) {
    val timetable by viewModel.timetable.collectAsStateWithLifecycle()
    val homework by viewModel.homework.collectAsStateWithLifecycle()
    val now by rememberNow(viewModel.timeProvider)
    val zone = remember(viewModel) { viewModel.timeProvider.zone() }
    val today = remember(now, zone) { localDateAt(now, zone) }
    var editing by remember { mutableStateOf<Homework?>(null) }
    var deleting by remember { mutableStateOf<Homework?>(null) }
    val msgSaved = stringResource(R.string.message_homework_saved)
    val msgDeleted = stringResource(R.string.message_homework_deleted)

    val sorted = remember(homework) {
        homework.sortedWith(
            compareBy<Homework> { it.done }
                .thenBy { it.dueDate }
                .thenBy { it.subject.lowercase() },
        )
    }
    val subjects = remember(timetable) {
        timetable?.days?.values
            ?.flatMap { it.lessons }
            ?.map { it.title.trim() }
            ?.filter { it.isNotBlank() }
            ?.distinct()
            ?.sorted()
            .orEmpty()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val pending = sorted.count { !it.done }
        val overdue = sorted.count { it.isOverdue(today) }
        SectionCard(title = stringResource(R.string.homework_title)) {
            Text(
                text = if (pending == 0) {
                    stringResource(R.string.home_homework_none)
                } else {
                    stringResource(R.string.analytics_homework_stats, sorted.size - pending, pending)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (overdue > 0) {
                Text(
                    text = stringResource(R.string.home_homework_overdue, overdue),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Button(
                onClick = {
                    editing = Homework(
                        id = UUID.randomUUID().toString(),
                        date = today,
                        lessonNumber = 0,
                        subject = "",
                        title = "",
                        dueDate = today.plusDays(1),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.homework_add))
            }
        }

        if (sorted.isEmpty()) {
            Text(
                text = stringResource(R.string.homework_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            sorted.forEach { item ->
                HomeworkRow(
                    item = item,
                    today = today,
                    onDone = { viewModel.setHomeworkDone(item.id, it) },
                    onEdit = { editing = item },
                    onDelete = { deleting = item },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
    }

    editing?.let { item ->
        HomeworkDialog(
            initial = item,
            subjects = subjects,
            today = today,
            onDismiss = { editing = null },
            onSave = { updated ->
                viewModel.saveHomework(updated)
                editing = null
                showMessage(msgSaved)
            },
        )
    }

    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.homework_delete_title)) },
            text = {
                Text(stringResource(R.string.homework_delete_text, item.title.ifBlank { item.subject }))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteHomework(item.id)
                        deleting = null
                        showMessage(msgDeleted)
                    },
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun HomeworkRow(
    item: Homework,
    today: LocalDate,
    onDone: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val overdue = item.isOverdue(today)
    val container = when {
        item.done -> MaterialTheme.colorScheme.surface
        overdue -> MaterialTheme.colorScheme.errorContainer
        item.isDueToday(today) -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(container, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = item.done, onCheckedChange = onDone)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.subject.ifBlank { stringResource(R.string.homework_subject) },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
            )
            if (item.title.isNotBlank()) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = dueLabel(item, today),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (overdue) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = kindLabel(item.kind),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column {
            TextButton(onClick = onEdit) { Text(stringResource(R.string.action_edit)) }
            TextButton(onClick = onDelete) { Text(stringResource(R.string.action_delete)) }
        }
    }
}

@Composable
private fun dueLabel(item: Homework, today: LocalDate): String {
    val dateFormatter = remember {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault())
    }
    return when {
        item.dueDate == today -> stringResource(R.string.homework_due_today)
        item.dueDate == today.plusDays(1) -> stringResource(R.string.homework_due_tomorrow)
        item.dueDate.isBefore(today) -> stringResource(
            R.string.homework_overdue_days,
            ChronoUnit.DAYS.between(item.dueDate, today).toInt().coerceAtLeast(1),
        )
        else -> stringResource(
            R.string.homework_due_on,
            item.dueDate.format(dateFormatter),
        )
    }
}

@Composable
private fun kindLabel(kind: HomeworkKind): String = when (kind) {
    HomeworkKind.TASK -> stringResource(R.string.kind_task)
    HomeworkKind.TEST -> stringResource(R.string.kind_test)
    HomeworkKind.PROJECT -> stringResource(R.string.kind_project)
    HomeworkKind.ORAL -> stringResource(R.string.kind_oral)
}

@Composable
private fun HomeworkDialog(
    initial: Homework,
    subjects: List<String>,
    today: LocalDate,
    onDismiss: () -> Unit,
    onSave: (Homework) -> Unit,
) {
    var subject by remember(initial.id) { mutableStateOf(initial.subject) }
    var title by remember(initial.id) { mutableStateOf(initial.title) }
    var dueDate by remember(initial.id) { mutableStateOf(initial.dueDate) }
    var kind by remember(initial.id) { mutableStateOf(initial.kind) }
    var lessonNumberText by remember(initial.id) {
        mutableStateOf(initial.lessonNumber.takeIf { it > 0 }?.toString().orEmpty())
    }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    val canSave = subject.isNotBlank() && title.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initial.title.isBlank() && initial.subject.isBlank()) R.string.homework_add
                    else R.string.homework_edit,
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it.take(80) },
                    label = { Text(stringResource(R.string.homework_subject)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (subjects.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        subjects.forEach { name ->
                            FilterChip(
                                selected = subject.equals(name, ignoreCase = true),
                                onClick = { subject = name },
                                label = { Text(name) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(200) },
                    label = { Text(stringResource(R.string.homework_name)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(R.string.homework_due) + ": " +
                            dueLabel(
                                initial.copy(dueDate = dueDate),
                                today,
                            ),
                    )
                }
                OutlinedTextField(
                    value = lessonNumberText,
                    onValueChange = { lessonNumberText = it.filter(Char::isDigit).take(2) },
                    label = { Text(stringResource(R.string.homework_lesson_number)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(R.string.homework_kind),
                    style = MaterialTheme.typography.labelMedium,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    HomeworkKind.values().forEach { value ->
                        FilterChip(
                            selected = kind == value,
                            onClick = { kind = value },
                            label = { Text(kindLabel(value)) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        initial.copy(
                            subject = subject.trim(),
                            title = title.trim(),
                            dueDate = dueDate,
                            kind = kind,
                            lessonNumber = lessonNumberText.toIntOrNull()?.coerceIn(1, 20) ?: 0,
                        ),
                    )
                },
                enabled = canSave,
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )

    if (showDatePicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = dueDate
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { millis ->
                            dueDate = Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                        }
                        showDatePicker = false
                    },
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        ) {
            DatePicker(state = state)
        }
    }
}
