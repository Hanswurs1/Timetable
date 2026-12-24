@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package ru.school.timetable.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.school.timetable.R
import ru.school.timetable.core.TimeProvider
import ru.school.timetable.core.localDateAt
import ru.school.timetable.domain.model.LessonNote
import ru.school.timetable.ui.MainViewModel
import ru.school.timetable.ui.components.SectionCard
import ru.school.timetable.ui.components.rememberNow
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.UUID

@Composable
fun NotesScreen(
    viewModel: MainViewModel,
    showMessage: (String) -> Unit,
) {
    val timetable by viewModel.timetable.collectAsStateWithLifecycle()
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val now by rememberNow(viewModel.timeProvider)
    val zone = remember(viewModel) { viewModel.timeProvider.zone() }
    val today = remember(now, zone) { localDateAt(now, zone) }
    var editing by remember { mutableStateOf<LessonNote?>(null) }
    var deleting by remember { mutableStateOf<LessonNote?>(null) }
    val msgSaved = stringResource(R.string.message_note_saved)
    val msgDeleted = stringResource(R.string.message_note_deleted)
    val dateFormatter = remember {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault())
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
        Button(
            onClick = {
                editing = LessonNote(
                    id = UUID.randomUUID().toString(),
                    date = today,
                    subject = "",
                    text = "",
                    updatedAtEpochMillis = viewModel.timeProvider.now().toEpochMilli(),
                )
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.note_add))
        }

        if (notes.isEmpty()) {
            Text(
                text = stringResource(R.string.notes_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            notes.forEach { note ->
                SectionCard {
                    Text(
                        text = note.subject.ifBlank { stringResource(R.string.note_subject) },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = note.date.format(dateFormatter),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = note.text,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.surfaceContainerHigh,
                                RoundedCornerShape(10.dp),
                            )
                            .padding(10.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = { editing = note }) {
                            Text(stringResource(R.string.action_edit))
                        }
                        TextButton(onClick = { deleting = note }) {
                            Text(stringResource(R.string.action_delete))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }

    editing?.let { note ->
        NoteDialog(
            initial = note,
            subjects = subjects,
            timeProvider = viewModel.timeProvider,
            onDismiss = { editing = null },
            onSave = { updated ->
                viewModel.saveNote(updated)
                editing = null
                showMessage(msgSaved)
            },
        )
    }

    deleting?.let { note ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.note_delete_title)) },
            text = { Text(stringResource(R.string.note_delete_text, note.subject)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteNote(note.id)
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
private fun NoteDialog(
    initial: LessonNote,
    subjects: List<String>,
    timeProvider: TimeProvider,
    onDismiss: () -> Unit,
    onSave: (LessonNote) -> Unit,
) {
    var subject by remember(initial.id) { mutableStateOf(initial.subject) }
    var text by remember(initial.id) { mutableStateOf(initial.text) }
    var date by remember(initial.id) { mutableStateOf(initial.date) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    val canSave = subject.isNotBlank() && text.isNotBlank()
    val dateFormatter = remember {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initial.text.isBlank()) R.string.note_add else R.string.note_edit,
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it.take(80) },
                    label = { Text(stringResource(R.string.note_subject)) },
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
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(R.string.note_date) + ": " +
                            date.format(dateFormatter),
                    )
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(4000) },
                    label = { Text(stringResource(R.string.note_text)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        initial.copy(
                            subject = subject.trim(),
                            text = text.trim(),
                            date = date,
                            updatedAtEpochMillis = timeProvider.now().toEpochMilli(),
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
            initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { millis ->
                            date = Instant.ofEpochMilli(millis)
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
